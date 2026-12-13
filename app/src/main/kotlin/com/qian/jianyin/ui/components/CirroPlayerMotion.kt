package com.qian.jianyin.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 大片播放器的 Cirro 式呈现。
 *
 * 照 [CirroPageMotion] 里 [CirroPageStack] 的做法：
 * - 播放器自己从屏幕下方整幅推上来（弹簧 + 收敛阈值按像素高度换算，最后 1px 也走完）；
 * - 底下那层页面同时缩到 [underlayScale]、往下让一点、压一层 [scrimColor] 的暗底（iOS / Cirro 的面板观感）；
 * - 过渡期间两层都带 [cornerRadius] 圆角并单独合成，静止后恢复直角，不留层。
 *
 * 和直接叠一个 AnimatedVisibility 的区别：底页是被"压"下去的，底栏、迷你播放器都留在原位，
 * 关下来时它们原样回来，不会出现两套动画各走各的断层。
 *
 * @param visible 播放器是否在场；false 时内容保留到最后一段退场动画结束
 * @param underlayScale 底页最多缩到多少
 * @param scrimAlpha 压暗强度
 * @param cornerRadius 过渡期间的圆角
 * @param base 底下的主界面
 * @param player 大播放器内容
 */
@Composable
fun CirroPlayerMotion(
    visible: Boolean,
    modifier: Modifier = Modifier,
    underlayScale: Float = 0.92f,
    scrimAlpha: Float = 0.55f,
    scrimColor: Color = Color.Black,
    cornerRadius: Dp = 26.dp,
    base: @Composable () -> Unit,
    player: @Composable () -> Unit
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val hostHeightPx = constraints.maxHeight
            .takeIf { it in 1 until Int.MAX_VALUE }
            ?.toFloat()
            ?: 1f

        val slide = remember { Animatable(0f) }
        val lift = remember { Animatable(0f) }
        var mounted by remember { mutableStateOf(visible) }

        // 进：推入 375ms 无回弹；底页 350ms 跟上。出：350ms、bounce 0.1 收尾带一点过冲
        val enterSlideSpec = remember(hostHeightPx) {
            CirroSprings.smooth<Float>(375, 0.0, 1f / hostHeightPx)
        }
        val enterLiftSpec = remember(hostHeightPx) {
            CirroSprings.smooth<Float>(350, 0.0, 0.05f / hostHeightPx)
        }
        val exitSpec = remember(hostHeightPx) {
            CirroSprings.smooth<Float>(350, 0.1, 0.05f / hostHeightPx)
        }

        LaunchedEffect(visible) {
            if (visible) {
                mounted = true
                coroutineScope {
                    launch { slide.animateTo(1f, enterSlideSpec) }
                    launch { lift.animateTo(1f, enterLiftSpec) }
                }
            } else {
                coroutineScope {
                    launch { slide.animateTo(0f, exitSpec) }
                    launch { lift.animateTo(0f, exitSpec) }
                }
                mounted = false
            }
        }

        // 底页：跟着面板一起缩、让、压暗；过渡结束就还原，不做常驻离屏层
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val progress = lift.value
                    val scale = 1f - (1f - underlayScale) * progress
                    scaleX = scale
                    scaleY = scale
                    translationY = 10.dp.toPx() * progress
                    val transforming = progress > 0.001f
                    shape = RoundedCornerShape(cornerRadius)
                    clip = transforming
                    compositingStrategy = if (transforming) {
                        CompositingStrategy.Offscreen
                    } else {
                        CompositingStrategy.Auto
                    }
                }
                .drawWithContent {
                    drawContent()
                    val progress = lift.value.coerceIn(0f, 1f)
                    if (progress > 0f && scrimAlpha > 0f) {
                        drawRect(scrimColor.copy(alpha = scrimAlpha * progress))
                    }
                }
        ) {
            base()
        }

        if (mounted) {
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .graphicsLayer {
                        val progress = slide.value
                        translationY = (1f - progress) * hostHeightPx
                        val transforming = progress < 0.999f
                        shape = RoundedCornerShape(cornerRadius)
                        clip = transforming
                        compositingStrategy = if (transforming) {
                            CompositingStrategy.Offscreen
                        } else {
                            CompositingStrategy.Auto
                        }
                    }
            ) {
                player()
            }
        }
    }
}
