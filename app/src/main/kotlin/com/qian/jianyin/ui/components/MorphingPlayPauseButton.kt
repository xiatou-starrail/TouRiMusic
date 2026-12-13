package com.qian.jianyin.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.with
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.qian.jianyin.ui.shapes.Md3ShapePaths
import com.qian.jianyin.ui.shapes.PlayButtonShape
import com.qian.jianyin.ui.shapes.ShapeMorph
import kotlinx.coroutines.delay
import kotlin.math.floor

/** 每个异形停留的时长 */
private const val SHAPE_HOLD_MS = 2200L

/** 异形之间变形的时长 */
private const val SHAPE_CHANGE_MS = 950

/**
 * 播放/暂停按钮。
 *
 * 形状遵循 Material 3 Expressive 的标准形状语言：
 * 暂停时固定为标准圆形（MaterialShapes.Circle）。播放时：
 * [rotate] 打开 —— 自转，并在圆润的 MD3 异形之间循环变形；
 * [rotate] 关闭 —— 不自转，形状固定在 [shape] 选中的异形上。
 *
 * @param isPlaying 当前是否正在播放
 * @param onClick 点击回调
 * @param modifier 外部修饰符，尺寸由 [size] 控制
 * @param isLoading 音源加载中，此时不响应点击、容器保持圆形
 * @param size 按钮直径
 * @param shape 旋转关闭时固定使用的异形（也是循环的起始形状）
 * @param rotate 播放时是否自转并循环变形
 * @param shapes 循环时使用的异形集合
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun MorphingPlayPauseButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    size: Dp = 56.dp,
    shape: PlayButtonShape = PlayButtonShape.Cookie9Sided,
    rotate: Boolean = true,
    shapes: List<PlayButtonShape> = PlayButtonShape.entries
) {
    val containerColor = MaterialTheme.colorScheme.primary
    val contentColor = MaterialTheme.colorScheme.onPrimary
    // 系统关闭动画时直接切到终态，不做补间
    val animationsEnabled = remember { ValueAnimator.areAnimatorsEnabled() }

    // 循环顺序：从用户选中的形状开始，依次换到其它异形，形成闭合环
    val cycleOrder = remember(shapes, shape) {
        listOf(shape) + shapes.filter { it != shape }
    }
    // 循环链条：0 圆形→首个异形，之后第 i 段是第 i 个异形→下一个异形（末段回到第一个）
    val cycleSegments = remember(cycleOrder) {
        buildList {
            add(ShapeMorph(Md3ShapePaths.Circle, cycleOrder.first().cubics))
            cycleOrder.indices.forEach { index ->
                add(ShapeMorph(cycleOrder[index].cubics, cycleOrder[(index + 1) % cycleOrder.size].cubics))
            }
        }
    }
    // 固定链条：只有圆形→选中异形这一段
    val fixedSegments = remember(shape) {
        listOf(ShapeMorph(Md3ShapePaths.Circle, shape.cubics))
    }
    val segments = if (rotate) cycleSegments else fixedSegments
    // 沿链条的位置：整数处正好停在某个形状上，0 表示圆形
    val chainPosition = remember { Animatable(0f) }

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 1.06f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "PlayPausePressScale"
    )

    val active = isPlaying && !isLoading
    LaunchedEffect(active, rotate, shape, cycleSegments, fixedSegments, animationsEnabled) {
        if (!active) {
            // 暂停：回到标准圆形
            chainPosition.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = if (animationsEnabled) 320 else 0,
                    easing = FastOutSlowInEasing
                )
            )
            chainPosition.snapTo(0f)
            return@LaunchedEffect
        }
        if (!rotate) {
            // 关闭旋转：不自转、不循环，固定停在选中的异形上
            chainPosition.animateTo(
                targetValue = 1f,
                animationSpec = when {
                    !animationsEnabled -> tween(durationMillis = 0)
                    else -> spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                }
            )
            chainPosition.snapTo(1f)
            return@LaunchedEffect
        }
        // 打开旋转：先变成选中的异形，再按顺序循环，末尾绕回首形
        while (true) {
            var position = chainPosition.value
            if (position >= cycleSegments.size) {
                position -= cycleOrder.size
                chainPosition.snapTo(position)
            }
            val target = floor(position) + 1f
            val isEntry = position < 1f
            chainPosition.animateTo(
                targetValue = target,
                animationSpec = when {
                    !animationsEnabled -> tween(durationMillis = 0)
                    isEntry -> spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                    else -> tween(durationMillis = SHAPE_CHANGE_MS, easing = FastOutSlowInEasing)
                }
            )
            delay(SHAPE_HOLD_MS)
        }
    }

    // 播放时的缓慢自转，让异形轮廓持续变化
    val spin = if (rotate && active && animationsEnabled) {
        val transition = rememberInfiniteTransition(label = "PlayPauseSpin")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 14000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "PlayPauseSpinAngle"
        )
        angle
    } else {
        0f
    }

    val stateLabel = if (isPlaying) "暂停" else "播放"
    val shapePath = remember { Path() }

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = stateLabel,
                role = Role.Button
            ) {
                if (!isLoading) onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // 在绘制阶段读取位置，避免每帧触发重组
            val position = chainPosition.value
            val index = floor(position).toInt().coerceIn(0, segments.lastIndex)
            val progress = position - index
            segments[index].writeTo(progress, this.size, shapePath)
            rotate(degrees = spin) {
                drawPath(path = shapePath, color = containerColor)
            }
        }

        AnimatedContent(
            targetState = isLoading to isPlaying,
            transitionSpec = {
                (fadeIn(animationSpec = tween(durationMillis = 180)) + scaleIn(initialScale = 0.85f)) with
                    (fadeOut(animationSpec = tween(durationMillis = 120)) + scaleOut(targetScale = 0.85f))
            },
            label = "PlayPauseContent"
        ) { (loading, playing) ->
            if (loading) {
                CircularProgressIndicator(
                    color = contentColor,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier.size(size * 0.42f)
                )
            } else {
                Icon(
                    imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stateLabel,
                    tint = contentColor,
                    modifier = Modifier.size(size * 0.5f)
                )
            }
        }
    }
}
