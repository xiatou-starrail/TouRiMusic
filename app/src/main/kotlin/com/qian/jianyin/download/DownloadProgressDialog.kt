package com.qian.jianyin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiProgressRing
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme

/**
 * 下载进度弹窗（mochi 版）
 *
 * 环形进度做视觉重心，中间是百分比；上面一行是「第几首 / 共几首」，下面是当前歌名。
 * 下载中不允许点外面关掉，但提供「取消下载」；取消会断开当前网络请求并删除半截文件。
 */
@Composable
fun DownloadProgressDialog(
    isVisible: Boolean,
    onDismissRequest: () -> Unit
) {
    if (!isVisible) return

    val progress = DownloadStateManager.currentProgress
    val index = DownloadStateManager.currentSongIndex
    val total = DownloadStateManager.totalSongs
    val name = DownloadStateManager.currentSongName
    val error = DownloadStateManager.errorMessage
    val isDownloading = DownloadStateManager.isDownloading
    val isCancelled = DownloadStateManager.isCancelled
    val isCancelling = isDownloading && isCancelled

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = {
                if (!DownloadStateManager.isDownloading) onDismissRequest()
            },
            title = when {
                isCancelling -> "正在取消…"
                isCancelled -> "已取消下载"
                isDownloading -> "正在下载"
                error.isNotEmpty() -> "下载失败"
                else -> "下载完成"
            },
            message = buildString {
                append(if (total > 0) "${index + 1} / $total" else "准备中")
                if (name.isNotBlank()) {
                    append(" · ")
                    append(name)
                }
                if (isCancelling) {
                    append("\n正在断开连接并清理未完成文件")
                }
            },
            icon = {
                MochiIcon(
                    name = when {
                        isCancelling -> "close-circle-outline"
                        isDownloading -> "cloud-download-outline"
                        isCancelled || error.isNotEmpty() -> "close-circle-outline"
                        else -> "checkmark-circle-outline"
                    },
                    tint = MochiTheme.colorScheme.primary,
                    size = 30.dp
                )
            },
            actions = if (isCancelling) {
                persistentListOf(
                    MochiDialogAction(
                        label = "取消中…",
                        role = MochiDialogActionRole.Destructive,
                        enabled = false
                    )
                )
            } else if (isCancelled) {
                persistentListOf(
                    MochiDialogAction(
                        label = "关闭",
                        role = MochiDialogActionRole.Primary,
                        onClick = onDismissRequest
                    )
                )
            } else if (isDownloading) {
                persistentListOf(
                    MochiDialogAction(
                        label = "取消下载",
                        role = MochiDialogActionRole.Destructive,
                        onClick = { DownloadStateManager.cancelDownload() }
                    )
                )
            } else {
                persistentListOf(
                    MochiDialogAction(
                        label = "关闭",
                        role = MochiDialogActionRole.Primary,
                        onClick = onDismissRequest
                    )
                )
            },
            dismissOnOutsideTap = false,
            content = {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    MochiProgressRing(
                        progress = when {
                            isDownloading -> progress
                            isCancelled -> 0f
                            else -> 1f
                        },
                        size = 96.dp,
                        strokeWidth = 7.dp
                    ) {
                        Text(
                            text = "${(progress.coerceIn(0f, 1f) * 100).toInt()}%",
                            style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MochiTheme.colorScheme.onSurface
                        )
                    }
                    if (error.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = error,
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.error
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        )
    }
}
