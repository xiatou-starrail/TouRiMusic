package com.qian.jianyin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInParent
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.effect.metaball.MochiBlob
import ui.feice.mochi.effect.metaball.MochiMetaballColors
import ui.feice.mochi.effect.metaball.MochiMetaballFrame
import ui.feice.mochi.effect.metaball.drawMochiMetaball
import ui.feice.mochi.effect.metaball.proximityFuse
import ui.feice.mochi.effect.metaball.rememberMochiMetaballRenderer
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurCrossfade
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.theme.MochiTheme

/**
 * 标签栏附件条里的迷你播放器
 *
 * 和 demo 的做法一致：整条挂在 [ui.feice.mochi.basic.MochiTabBar] 的 accessory 槽上，
 * 细长形态（[inline]）里只留歌名和一个 44dp 播放键，条宽了再补封面与歌手。
 * 点整条（歌名/封面区）打开大播放器，点右侧播放键只切播放/暂停，两者分开，不会误触。
 *
 * @param inline 标签栏处于收窄形态时为 true
 * @param onOpenPlayer 打开大播放器
 */
@Composable
internal fun MochiMiniPlayer(
    vm: MusicViewModel,
    inline: Boolean,
    onOpenPlayer: () -> Unit
) {
    val song by remember { vm.currentSong }
    val playing by remember { vm.isPlaying }
    val scheme = MochiTheme.colorScheme
    val current = song ?: return

    Row(
        // 播放键（44dp）中心离右端 = 胶囊半高，和圆头同心
        Modifier
            .fillMaxSize()
            .mochiPressDeform()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onOpenPlayer() }
            .padding(start = if (inline) 18.dp else 8.dp, end = if (inline) 10.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!inline) {
            MochiCover(url = current.pic, size = 32.dp, corner = 8.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = current.name,
                style = MochiTheme.textStyles.labelLarge,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!inline) {
                Text(
                    text = current.artist,
                    style = MochiTheme.textStyles.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            Modifier
                .size(44.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { vm.togglePlay() },
            contentAlignment = Alignment.Center
        ) {
            MochiBlurCrossfade(playing) { isPlaying ->
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "暂停" else "播放",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * 标签栏附件条：迷你播放器 + 需要时的定位按钮，两者用融球（metaball）连成一体。
 *
 * 定位按钮只在当前页面能定位时出现（歌单详情里注册），弹出来的时候和迷你播放器之间
 * 会有一根液态的颈连上，缩回去就断开 —— 就是 mochi 那套 smooth-min 融球。
 *
 * @param locateToPlaying 非空时显示定位按钮并执行跳转
 * @param onOpenPlayer 打开大播放器
 */
@Composable
internal fun MochiAccessoryRow(
    vm: MusicViewModel,
    inline: Boolean,
    locateToPlaying: (() -> Unit)?,
    onOpenPlayer: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    // 迷你播放器跟底栏同一块底（它就是标签栏的一部分），定位按钮才有自己的底色；
    // 融球把这两者连起来：分开时是「栏 + 按钮」，黏合时中间长出液体的颈
    val playerFill = MochiTabBarDefaults.colors().container
    val locateFill = scheme.primaryContainer
    val renderer = rememberMochiMetaballRenderer()
    var playerRect by remember { mutableStateOf(Rect.Zero) }
    var locateRect by remember { mutableStateOf(Rect.Zero) }
    val locateRequested = locateToPlaying != null
    // 退出歌单页时动作先被清空，按钮要先把「缩回去」这一段播完再从布局里摘掉
    var locateMounted by remember { mutableStateOf(false) }
    LaunchedEffect(locateRequested) {
        if (locateRequested) {
            locateMounted = true
        } else {
            kotlinx.coroutines.delay(420)
            locateMounted = false
        }
    }
    // 0 = 还缩在迷你播放器里，1 = 完全分开。用带回弹的弹簧，最后一下会稍稍过冲再落定
    val separation by animateFloatAsState(
        targetValue = if (locateRequested) 1f else 0f,
        animationSpec = MochiSprings.bouncy(430, extraBounce = -0.08),
        label = "locateSeparation"
    )
    val sep = separation.coerceIn(0f, 1.15f)

    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val a = playerRect
                val b = locateRect
                if (sep > 0.02f && a.width > 0f && b.width > 0f) {
                    val proximity = proximityFuse(a, b, restGap = 30.dp.toPx())
                    // 颈最后一段才断：分离到 60% 之后快速收细，落到 1 时正好拉断
                    val neck = 1f - mochiSmoothstep(0.55f, 0.98f, sep)
                    drawMochiMetaball(
                        renderer = renderer,
                        frame = MochiMetaballFrame(
                            a = MochiBlob(a, a.height / 2f),
                            b = MochiBlob(b, b.height / 2f),
                            fuse = 26.dp.toPx() * proximity * neck,
                            // 还黏在一起时颜色往按钮那边融，分开后各是各的
                            merge = (1f - sep.coerceAtMost(1f)) * 0.7f
                        ),
                        colors = MochiMetaballColors(
                            a = playerFill,
                            b = locateFill,
                            shadow = Color.Transparent
                        )
                    )
                }
            }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(MochiCapsule)
                    .background(playerFill)
                    .onGloballyPositioned { playerRect = it.boundsInParent() }
            ) {
                MochiMiniPlayer(vm, inline, onOpenPlayer)
            }
            if (locateMounted) {
                // 让位：按钮一开始宽 0（藏在播放器右端里），随分离进度把播放器挤窄。
                // 宽度封在 44dp（和高一致，落定是正圆）；弹簧过冲的那点弹性交给下面的等比缩放
                val share = sep.coerceIn(0f, 1f)
                val overshoot = (sep - 1f).coerceAtLeast(0f)
                Box(
                    Modifier
                        .padding(start = LocateGap * share)
                        .width(LocateSize * share)
                        // 高度锁在 44dp：父条比 44 高的话，fillMaxSize 会被拉成椭圆
                        .height(LocateSize)
                        .align(Alignment.CenterVertically)
                        .onGloballyPositioned { locateRect = it.boundsInParent() }
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(locateFill)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { locateToPlaying?.invoke() }
                            )
                            .graphicsLayer {
                                // 等比缩放，圆始终是圆；过冲那一下稍微放大再回落
                                val growth = 0.6f + 0.4f * share + overshoot * 0.1f
                                scaleX = growth
                                scaleY = growth
                                alpha = share
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_shiroko_face),
                            contentDescription = "定位到正在播放",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                        )
                    }
                }
            }
        }
    }
}

/** 定位按钮与迷你播放器之间的间距 */
private val LocateGap = 6.dp

/** 定位按钮直径 */
private val LocateSize = 44.dp

/** 三次平滑：分离动效里用来定“颈什么时候断” */
private fun mochiSmoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val span = (edge1 - edge0).takeIf { it > 0f } ?: return if (x >= edge1) 1f else 0f
    val t = ((x - edge0) / span).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
