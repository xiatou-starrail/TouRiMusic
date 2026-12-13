package com.qian.jianyin

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme

/**
 * 版本更新弹窗（mochi 版）
 *
 * 和设置里的其它弹窗同一套：`MochiDialog` 的厚实玻璃面板、胶囊按钮，
 * 版本号写在标题下面，更新日志放在一张分组卡片里，按钮是「立即更新 / 暂不更新」。
 *
 * @param isVisible 是否显示弹窗
 * @param versionUpdate 版本更新信息
 * @param onDismissRequest 关闭弹窗的回调
 */
@Composable
fun VersionUpdateDialog(
    isVisible: Boolean,
    versionUpdate: VersionUpdate?,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val update = versionUpdate
    if (!isVisible || update == null) return

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismissRequest,
            title = "发现新版本",
            message = "当前 ${BuildConfig.VERSION_NAME} → ${update.versionName}",
            icon = {
                MochiIcon(
                    name = "cloud-download-outline",
                    tint = MochiTheme.colorScheme.primary,
                    size = 30.dp
                )
            },
            actions = persistentListOf(
                MochiDialogAction(
                    label = "立即更新",
                    role = MochiDialogActionRole.Primary,
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(update.downloadUrl))
                        context.startActivity(intent)
                    }
                ),
                MochiDialogAction("暂不更新", MochiDialogActionRole.Cancel)
            ),
            dismissOnOutsideTap = true,
            content = {
                Column(Modifier.fillMaxWidth()) {
                    if (update.updateLog.isNotBlank()) {
                        MochiListSection(header = "更新内容") {
                            Text(
                                text = update.updateLog,
                                style = MochiTheme.textStyles.footnote,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        )
    }
}
