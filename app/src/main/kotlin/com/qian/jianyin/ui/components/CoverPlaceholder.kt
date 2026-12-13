package com.qian.jianyin.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter

/** 封面加载中/加载失败时的纯色占位，跟随当前主题。 */
@Composable
internal fun rememberCoverPlaceholderPainter(): Painter {
    val color = MaterialTheme.colorScheme.surfaceVariant
    return remember(color) { ColorPainter(color) }
}
