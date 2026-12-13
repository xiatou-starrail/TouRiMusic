package com.qian.jianyin.ui.components

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ui.feice.mochi.theme.MochiTheme
import kotlin.math.ceil
import kotlin.math.min

/** 右侧 Y 轴刻度标签预留的宽度 */
private val YAxisWidth = 34.dp

/** 底部 X 轴标签预留的高度 */
private val XAxisHeight = 20.dp

/** 柱子顶部的连续圆角 */
private val BarCorner = 4.dp

/**
 * 播放次数柱状图，照 mochi 的 BarMark 观感画：
 * - 顶部两个角是圆角、0 基线那端是平的，柱子等宽分槽；
 * - 右侧 Y 轴刻度、淡网格线，底部 X 轴标签按密度自动抽稀；
 * - 进场时从基线弹起来（弹簧），数据换了从当前高度继续，不闪回去；
 * - 点一下或横向拖动选中某天：一条竖线加一个胶囊气泡显示当天首数。
 *
 * 库里的 `MochiBarChart` 属于 0.4.0 的 chart 包，0.3.0 的 AAR 里没有，所以这里按同一套观感自绘。
 *
 * @param labels X 轴标签，长度不足时按空串补
 * @param values 每天的首数
 */
@Composable
fun PlayCountBarChart(
    labels: List<String>,
    values: List<Int>,
    modifier: Modifier = Modifier,
    barColor: Color = MochiTheme.colorScheme.primary
) {
    if (values.isEmpty()) return
    val scheme = MochiTheme.colorScheme
    val gridColor = scheme.surfaceContainerHighest
    val axisColor = scheme.onSurfaceVariant
    val bubbleColor = scheme.inverseSurface
    val bubbleOnColor = scheme.inverseOnSurface

    val growth = remember { Animatable(0f) }
    LaunchedEffect(values) {
        // 数据变化时从当前进度接着长，不归零
        growth.animateTo(1f, CirroSprings.smooth(720, 0.0, 0.01f))
    }
    var selected by remember(values) { mutableStateOf<Int?>(null) }

    val axisMax = remember(values) {
        val peak = values.maxOrNull() ?: 0
        (ceil(peak / 4f).toInt() * 4).coerceAtLeast(4)
    }
    val stride = remember(values.size) {
        when {
            values.size <= 7 -> 1
            values.size <= 14 -> 2
            else -> 5
        }
    }

    val yPaint = remember { Paint().apply { isAntiAlias = true; textAlign = Paint.Align.RIGHT } }
    val xPaint = remember { Paint().apply { isAntiAlias = true; textAlign = Paint.Align.CENTER } }
    val bubblePaint = remember { Paint().apply { isAntiAlias = true; textAlign = Paint.Align.CENTER } }
    val bubbleBgPaint = remember { Paint().apply { isAntiAlias = true } }

    Canvas(
        modifier
            .pointerInput(values.size) {
                detectTapGestures { offset ->
                    val index = slotIndex(offset.x, size.width.toFloat(), values.size)
                    selected = if (selected == index) null else index
                }
            }
            .pointerInput(values.size) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        selected = slotIndex(offset.x, size.width.toFloat(), values.size)
                    },
                    onHorizontalDrag = { change, _ ->
                        selected = slotIndex(change.position.x, size.width.toFloat(), values.size)
                    },
                    onDragEnd = { selected = null },
                    onDragCancel = { selected = null }
                )
            }
    ) {
        val yAxisPx = YAxisWidth.toPx()
        val xAxisPx = XAxisHeight.toPx()
        val chartW = (size.width - yAxisPx).coerceAtLeast(1f)
        val chartH = (size.height - xAxisPx).coerceAtLeast(1f)
        val slot = chartW / values.size
        val barW = (slot * 0.56f).coerceAtLeast(1f)
        val corner = min(BarCorner.toPx(), barW / 2f)
        val yTextPx = 10.sp.toPx()

        // 网格 + 右侧刻度
        yPaint.textSize = yTextPx
        yPaint.color = axisColor.copy(alpha = 0.75f).toArgb()
        for (tick in 0..4) {
            val value = axisMax * tick / 4
            val y = chartH - chartH * tick / 4f
            drawLine(
                color = gridColor.copy(alpha = if (tick == 0) 0.55f else 0.3f),
                start = Offset(0f, y),
                end = Offset(chartW, y),
                strokeWidth = 1.dp.toPx()
            )
            drawContext.canvas.nativeCanvas.drawText(
                value.toString(),
                size.width,
                y + yTextPx / 3f,
                yPaint
            )
        }

        // 柱子：顶部圆角、基线平
        values.forEachIndexed { index, value ->
            if (value <= 0) return@forEachIndexed
            val barH = chartH * (value.toFloat() / axisMax) * growth.value
            if (barH <= 0.5f) return@forEachIndexed
            val left = slot * index + (slot - barW) / 2f
            val top = chartH - barH
            val path = Path().apply {
                moveTo(left, chartH)
                lineTo(left, top + corner)
                quadraticBezierTo(left, top, left + corner, top)
                lineTo(left + barW - corner, top)
                quadraticBezierTo(left + barW, top, left + barW, top + corner)
                lineTo(left + barW, chartH)
                close()
            }
            drawPath(path, barColor)
        }

        // X 轴标签：按步长抽稀，最后一个始终显示
        xPaint.textSize = yTextPx
        xPaint.color = axisColor.toArgb()
        labels.indices.forEach { index ->
            if (index % stride != 0 && index != labels.lastIndex) return@forEach
            val cx = slot * index + slot / 2f
            drawContext.canvas.nativeCanvas.drawText(
                labels[index],
                cx,
                size.height - 4.dp.toPx(),
                xPaint
            )
        }

        // 选中：竖线 + 胶囊气泡
        selected?.let { index ->
            val value = values.getOrNull(index) ?: return@let
            val cx = slot * index + slot / 2f
            drawLine(
                color = barColor.copy(alpha = 0.35f),
                start = Offset(cx, 0f),
                end = Offset(cx, chartH),
                strokeWidth = 1.dp.toPx()
            )
            val text = "$value 首"
            bubblePaint.textSize = 11.sp.toPx()
            bubblePaint.color = bubbleOnColor.toArgb()
            val bubbleW = bubblePaint.measureText(text) + 20.dp.toPx()
            val bubbleH = 24.dp.toPx()
            val barH = chartH * (value.toFloat() / axisMax) * growth.value
            val top = (chartH - barH - bubbleH - 6.dp.toPx()).coerceAtLeast(0f)
            val rect = RectF(cx - bubbleW / 2f, top, cx + bubbleW / 2f, top + bubbleH)
            bubbleBgPaint.color = bubbleColor.toArgb()
            drawContext.canvas.nativeCanvas.drawRoundRect(rect, bubbleH / 2f, bubbleH / 2f, bubbleBgPaint)
            drawContext.canvas.nativeCanvas.drawText(
                text,
                cx,
                top + bubbleH / 2f + bubblePaint.textSize / 3f,
                bubblePaint
            )
        }
    }
}

/** 手指位置落在第几个槽：按图表宽度（去掉右侧刻度区）等比换算 */
private fun PointerInputScope.slotIndex(x: Float, widthPx: Float, count: Int): Int {
    val chartW = (widthPx - YAxisWidth.toPx()).coerceAtLeast(1f)
    return ((x / chartW) * count).toInt().coerceIn(0, count - 1)
}
