package com.qian.jianyin

import ui.feice.mochi.picker.MochiWheelPicker
import ui.feice.mochi.picker.MochiWheelPickerGroup

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import com.qian.jianyin.ui.ThemeColorUtil
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiConfirmationDialog
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import ui.feice.mochi.icons.MochiIconStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 设置里所有弹窗的 mochi 外壳。
 *
 * 每个都自己套 [AppMochiTheme]：这些弹窗挂在整个页面栈的最外层，外面没有 mochi 主题，
 * 不套的话会退回库的默认配色，跟 app 主题对不上。
 */

/** 一组单选：点一行就选中并回写，右上「完成」关掉 */
@Composable
internal fun MochiChoiceDialog(
    visible: Boolean,
    title: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    message: String? = null
) {
    if (!visible) return
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = title,
            message = message,
            actions = persistentListOf(
                MochiDialogAction("完成", MochiDialogActionRole.Primary)
            ),
            dismissOnOutsideTap = true,
            content = {
                MochiListSection {
                    options.forEach { (value, label) ->
                        MochiListRow(
                            title = label,
                            onClick = { onSelect(value) },
                            trailing = if (selected == value) {
                                {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MochiTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            } else null
                        )
                    }
                }
            }
        )
    }
}

/**
 * 预设主题色：暖、冷、绿、紫各留一个，避免只能挑到同一色系。
 *
 * 引导页和设置页共用这一份，两处选到的颜色不会有出入。
 */
internal val MochiPresetSeedColors = listOf(
    0xFFFF5252L,
    0xFFFF7043L,
    0xFFFFA726L,
    0xFF66BB6AL,
    0xFF26C6DAL,
    0xFF42A5F5L,
    0xFF5C6BC0L,
    0xFFAB47BCL
)

/**
 * 主题色弹窗：内置配色 / 壁纸取色 / 专辑封面 / 自选颜色。
 *
 * 自选那一排放的是预设色块而不是取色轮 —— 挑一个就能用，选中的颜色立刻写进种子色，
 * 弹窗后面的界面同步换色，不用先保存再预览。
 *
 * @param themeSource 当前来源：0 内置、1 壁纸、2 专辑封面、3 自选
 * @param seedColor 当前种子色（ARGB，0 表示还没选过）
 * @param onSourceChange 选内置（0）或专辑封面（2）时回调
 * @param onSeedChange 选了具体颜色时回调，同时给出新的来源（1 壁纸 / 3 自选）
 */
@Composable
internal fun MochiThemeDialog(
    visible: Boolean,
    themeSource: Int,
    seedColor: Long,
    onSourceChange: (Int) -> Unit,
    onSeedChange: (Long, Int) -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var extracting by remember { mutableStateOf(false) }

    fun pickWallpaper() {
        if (extracting) return
        extracting = true
        scope.launch {
            // 解码壁纸 + Palette 取色要几十毫秒，放到 IO 上，别卡住弹窗
            val color = withContext(Dispatchers.IO) { ThemeColorUtil.extractFromWallpaper(context) }
            extracting = false
            if (color != null) {
                onSeedChange(color, 1)
            } else {
                Toast.makeText(context, "无法读取系统壁纸", Toast.LENGTH_SHORT).show()
            }
        }
    }

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        val scheme = MochiTheme.colorScheme
        // 内置配色这条包含「自选那一支内置色」：选了内置色，来源仍旧算内置
        val builtInSelected = themeSource == 0 || themeSource == 3

        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = "主题色",
            message = "先选配色来源；选内置配色时，再挑具体用哪一支。",
            actions = persistentListOf(
                MochiDialogAction("完成", MochiDialogActionRole.Primary)
            ),
            dismissOnOutsideTap = true,
            content = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    MochiListSection {
                        ThemeSourceRow(
                            title = "内置配色",
                            subtitle = if (themeSource == 3) {
                                "当前：自选的内置色"
                            } else {
                                "应用自带的一支配色，可再挑具体颜色"
                            },
                            selected = builtInSelected
                        ) { onSourceChange(0) }
                        ThemeSourceRow(
                            title = "壁纸取色",
                            subtitle = if (extracting) "正在读取当前壁纸…" else "从系统壁纸里提取主色",
                            selected = themeSource == 1,
                            enabled = !extracting
                        ) { pickWallpaper() }
                        ThemeSourceRow(
                            title = "专辑封面",
                            subtitle = "跟随当前播放歌曲的封面变色",
                            selected = themeSource == 2
                        ) { onSourceChange(2) }
                        ThemeSourceRow(
                            title = "系统取色（Monet）",
                            subtitle = if (android.os.Build.VERSION.SDK_INT >= 31) {
                                "直接取手机壁纸的颜色，跟系统一致"
                            } else {
                                "需要 Android 12 及以上"
                            },
                            selected = themeSource == 4,
                            enabled = android.os.Build.VERSION.SDK_INT >= 31
                        ) { onSourceChange(4) }
                    }

                    // 只有「内置配色」选中时才展开颜色：没选中还摊着一排色块，等于让人先选颜色再选来源
                    AnimatedVisibility(
                        visible = builtInSelected,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column {
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = "可选颜色",
                                style = MochiTheme.textStyles.navTitle,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp, bottom = 10.dp)
                            )
                            SeedColorSwatches(
                                themeSource = themeSource,
                                seedColor = seedColor,
                                onPick = { argb -> onSeedChange(argb, 3) }
                            )
                            if (themeSource == 3) {
                                MochiButton(
                                    onClick = { onSourceChange(0) },
                                    style = MochiButtonStyle.Text
                                ) {
                                    Text(
                                        text = "恢复默认配色",
                                        style = MochiTheme.textStyles.footnote,
                                        color = scheme.primary
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }
            }
        )
    }
}

/**
 * 一排内置配色：选中那支打勾。
 *
 * 引导页外观步骤和设置页弹窗共用，两处颜色顺序与选中态不会走样。
 *
 * @param themeSource 当前来源，只有 3（自选内置色）才会点亮某一支
 */
@Composable
internal fun SeedColorSwatches(
    themeSource: Int,
    seedColor: Long,
    onPick: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        MochiPresetSeedColors.forEach { argb ->
            val selected = themeSource == 3 && seedColor == argb
            Box(
                Modifier
                    .size(36.dp)
                    .clip(MochiCapsule)
                    .background(Color(argb.toInt()))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onPick(argb) },
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    MochiIcon(
                        name = "checkmark",
                        style = MochiIconStyle.Filled,
                        tint = Color.White,
                        size = 16.dp
                    )
                }
            }
        }
    }
}

/** 主题色弹窗里的一行来源选项：选中打勾，未选留空 */
@Composable
private fun ThemeSourceRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    MochiListRow(
        title = title,
        subtitle = subtitle,
        enabled = enabled,
        onClick = onClick,
        trailing = if (selected) {
            {
                MochiIcon(
                    name = "checkmark-circle",
                    style = MochiIconStyle.Filled,
                    tint = scheme.primary,
                    size = 20.dp
                )
            }
        } else null
    )
}

/** 拖动条：值实时回写，右上「完成」关掉 */
@Composable
internal fun MochiSliderDialog(
    visible: Boolean,
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
    onDismiss: () -> Unit,
    message: String? = null,
    steps: Int = 0
) {
    if (!visible) return
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = title,
            message = message,
            actions = persistentListOf(
                MochiDialogAction("完成", MochiDialogActionRole.Primary)
            ),
            dismissOnOutsideTap = true,
            content = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = valueText,
                            style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MochiTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    MochiSlider(
                        value = value,
                        onValueChange = onValueChange,
                        valueRange = valueRange,
                        steps = steps,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        )
    }
}

/** 若干开关行：一按即生效 */
@Composable
internal fun MochiSwitchDialog(
    visible: Boolean,
    title: String,
    rows: List<MochiSwitchRow>,
    onToggle: (index: Int, checked: Boolean) -> Unit,
    onDismiss: () -> Unit,
    message: String? = null
) {
    if (!visible) return
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = title,
            message = message,
            actions = persistentListOf(
                MochiDialogAction("完成", MochiDialogActionRole.Primary)
            ),
            dismissOnOutsideTap = true,
            content = {
                MochiListSection {
                    rows.forEachIndexed { index, row ->
                        MochiListRow(
                            title = row.title,
                            subtitle = row.subtitle,
                            trailing = {
                                MochiSwitch(
                                    checked = row.checked,
                                    onCheckedChange = { onToggle(index, it) }
                                )
                            }
                        )
                    }
                }
            }
        )
    }
}

/** 一行开关的描述 */
internal data class MochiSwitchRow(
    val title: String,
    val subtitle: String?,
    val checked: Boolean
)

/** 文本输入：确认键执行 onConfirm，值由调用方持有 */
@Composable
internal fun MochiInputDialog(
    visible: Boolean,
    title: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    message: String? = null,
    confirmLabel: String = "保存",
    extraAction: MochiDialogAction? = null
) {
    if (!visible) return
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = title,
            message = message,
            actions = persistentListOf(
                *listOfNotNull(
                    extraAction,
                    MochiDialogAction(confirmLabel, MochiDialogActionRole.Primary, onClick = onConfirm),
                    MochiDialogAction("取消", MochiDialogActionRole.Cancel)
                ).toTypedArray()
            ),
            dismissOnOutsideTap = true,
            content = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    MochiTextField(
                        value = value,
                        onValueChange = onValueChange,
                        placeholder = placeholder,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }
        )
    }
}

/** 纯动作弹窗：删除、登出这类确认 */
@Composable
internal fun MochiActionsDialog(
    visible: Boolean,
    title: String,
    actions: List<MochiDialogAction>,
    onDismiss: () -> Unit,
    message: String? = null
) {
    if (!visible) return
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = title,
            message = message,
            actions = persistentListOf(*actions.toTypedArray()),
            dismissOnOutsideTap = true
        )
    }
}

/** 网易云登录方式选择：扫码、验证码、Cookie 三项，统一从账号条目弹出 */
@Composable
internal fun NeteaseLoginMethodDialog(
    visible: Boolean,
    loggedIn: Boolean,
    onScanLogin: () -> Unit,
    onPhoneCodeLogin: () -> Unit,
    onCookieLogin: () -> Unit,
    onLogout: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val actions = mutableListOf<MochiDialogAction>()
    actions += MochiDialogAction("扫码登录") { onScanLogin() }
    actions += MochiDialogAction("验证码登录") { onPhoneCodeLogin() }
    actions += MochiDialogAction("Cookie 登录") { onCookieLogin() }
    if (loggedIn && onLogout != null) {
        actions += MochiDialogAction("退出登录", MochiDialogActionRole.Destructive) { onLogout() }
    }
    actions += MochiDialogAction("取消", MochiDialogActionRole.Cancel)

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiConfirmationDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = "网易云账号",
            message = if (loggedIn) {
                "当前已登录。可切换账号，或退出当前登录。"
            } else {
                "选择一种登录方式。扫码会打开网易云官方网页。"
            },
            actions = persistentListOf(*actions.toTypedArray())
        )
    }
}

/** B站账号：网页登录 / 切换账号 / 退出登录，和新版网易云账号弹窗保持一致 */
@Composable
internal fun BiliAccountDialog(
    visible: Boolean,
    status: String,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val canLogout = status == "已登录" || status == "已过期"
    val actions = mutableListOf<MochiDialogAction>()
    actions += MochiDialogAction(
        when (status) {
            "已登录" -> "切换账号"
            "已过期" -> "重新登录"
            else -> "网页登录"
        }
    ) { onLogin() }
    if (canLogout) {
        actions += MochiDialogAction("退出登录", MochiDialogActionRole.Destructive) { onLogout() }
    }
    actions += MochiDialogAction("取消", MochiDialogActionRole.Cancel)

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiConfirmationDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = "B站账号",
            message = when (status) {
                "已登录" -> "当前已登录。可切换账号，或退出当前登录。"
                "已过期" -> "登录已过期，重新登录后可继续同步收藏。"
                "检查中" -> "正在检查登录状态。"
                else -> "通过 B站官方网页登录，登录后可同步收藏夹。"
            },
            actions = persistentListOf(*actions.toTypedArray())
        )
    }
}

/** 本地记住一个数值，弹窗里拖动时用 */
@Composable
internal fun rememberDraftFloat(initial: Float): Pair<Float, (Float) -> Unit> {
    var value by remember(initial) { mutableStateOf(initial) }
    return value to { value = it }
}

/** 一组单选的字符串版：播放按钮形状这种 key/label 的用它 */
@Composable
internal fun MochiStringChoiceDialog(
    visible: Boolean,
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    message: String? = null
) {
    if (!visible) return
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = title,
            message = message,
            actions = persistentListOf(
                MochiDialogAction("完成", MochiDialogActionRole.Primary)
            ),
            dismissOnOutsideTap = true,
            content = {
                MochiListSection {
                    options.forEach { (key, label) ->
                        MochiListRow(
                            title = label,
                            onClick = { onSelect(key) },
                            trailing = if (selected == key) {
                                {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MochiTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            } else null
                        )
                    }
                }
            }
        )
    }
}

/** 淡入淡出：开关 + 时长滑条 + 曲线选择，都在同一个弹窗里 */
@Composable
internal fun MochiFadeDialog(
    visible: Boolean,
    enabled: Boolean,
    duration: Long,
    curve: Int,
    onEnabledChange: (Boolean) -> Unit,
    onDurationChange: (Long) -> Unit,
    onCurveChange: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = "播放淡入淡出",
            message = "播放 / 暂停时音量渐变",
            actions = persistentListOf(
                MochiDialogAction("完成", MochiDialogActionRole.Primary)
            ),
            dismissOnOutsideTap = true,
            content = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "启用",
                            style = MochiTheme.textStyles.body,
                            color = MochiTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        MochiSwitch(
                            checked = enabled,
                            onCheckedChange = onEnabledChange
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "${duration}ms",
                        style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MochiTheme.colorScheme.primary
                    )
                    MochiSlider(
                        value = duration.toFloat(),
                        onValueChange = { raw ->
                            // 每 100ms 一档
                            val stepped = (raw.toInt() / 100 * 100).coerceIn(100, 3000).toLong()
                            if (stepped != duration) onDurationChange(stepped)
                        },
                        valueRange = 100f..3000f,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                    MochiListSection {
                        listOf(0 to "等功率", 1 to "平滑", 2 to "线性").forEach { (value, label) ->
                            MochiListRow(
                                title = label,
                                onClick = { onCurveChange(value) },
                                trailing = if (curve == value) {
                                    {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MochiTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                } else null
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        )
    }
}

/**
 * 备份与恢复（mochi 版）：一个「创建备份」按钮，下面列出已有的备份文件，点一条就恢复。
 */
@Composable
internal fun MochiBackupDialog(
    visible: Boolean,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backupManager = remember { BackupManager(context) }
    var backupFiles by remember { mutableStateOf(backupManager.getBackupFiles()) }
    var isBackingUp by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = "备份与恢复",
            message = "备份歌单、收藏、听歌次数与历史记录",
            actions = persistentListOf(
                MochiDialogAction("关闭", MochiDialogActionRole.Cancel)
            ),
            dismissOnOutsideTap = true,
            content = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    MochiButton(
                        onClick = {
                            if (isBackingUp) return@MochiButton
                            scope.launch {
                                isBackingUp = true
                                result = try {
                                    backupManager.backupData()
                                    backupFiles = backupManager.getBackupFiles()
                                    "备份成功"
                                } catch (e: Exception) {
                                    "备份失败：${e.message}"
                                } finally {
                                    isBackingUp = false
                                }
                            }
                        },
                        enabled = !isBackingUp,
                        style = MochiButtonStyle.Filled,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isBackingUp) "备份中…" else "创建备份",
                            style = MochiTheme.textStyles.body,
                            color = MochiTheme.colorScheme.onPrimary
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    if (backupFiles.isEmpty()) {
                        Text(
                            text = "还没有备份文件",
                            style = MochiTheme.textStyles.footnote,
                            color = MochiTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        MochiListSection(header = "恢复备份") {
                            backupFiles.forEach { file ->
                                MochiListRow(
                                    title = file.name,
                                    subtitle = java.text.SimpleDateFormat(
                                        "yyyy-MM-dd HH:mm",
                                        java.util.Locale.getDefault()
                                    ).format(java.util.Date(file.lastModified())),
                                    onClick = {
                                        val ok = backupManager.restoreData(file)
                                        Toast.makeText(
                                            context,
                                            if (ok) "恢复成功，重启应用生效" else "恢复失败",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        if (ok) onDismiss()
                                    }
                                )
                            }
                        }
                    }
                    result?.let {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = it,
                            style = MochiTheme.textStyles.footnote,
                            color = if (it.contains("成功")) {
                                MochiTheme.colorScheme.primary
                            } else {
                                MochiTheme.colorScheme.error
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        )
    }
}

/**
 * 下载位置（mochi 版）：默认路径 / 自定义目录二选一，自定义那条可以拉起系统的目录选择器。
 */
@Composable
internal fun MochiDownloadPathDialog(
    visible: Boolean,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val context = LocalContext.current
    var useCustomPath by remember { mutableStateOf(DownloadSettingsStore.isUsingCustomPath(context)) }
    var customUri by remember { mutableStateOf(DownloadSettingsStore.getCustomUri(context)) }
    val defaultPath = remember { DownloadManager.getDownloadDirectory(context).absolutePath }
    val customLabel = customUri?.let { uri -> uri.path ?: uri.toString() } ?: "未选择"

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = "下载位置",
            message = "选自定义目录时，需要给目录写入权限",
            actions = persistentListOf(
                MochiDialogAction(
                    label = "保存",
                    role = MochiDialogActionRole.Primary,
                    onClick = {
                        DownloadSettingsStore.setCustomUri(
                            context,
                            if (useCustomPath) customUri else null
                        )
                    }
                ),
                MochiDialogAction("取消", MochiDialogActionRole.Cancel)
            ),
            dismissOnOutsideTap = true,
            content = {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    MochiListSection {
                        MochiListRow(
                            title = "默认路径",
                            subtitle = defaultPath,
                            onClick = { useCustomPath = false },
                            trailing = if (!useCustomPath) {
                                {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MochiTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            } else null
                        )
                        MochiListRow(
                            title = "自定义目录",
                            subtitle = customLabel,
                            onClick = { useCustomPath = true },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (useCustomPath) {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MochiTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Box(
                                        Modifier
                                            .size(32.dp)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) {
                                                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                                                intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                                                (context as? MainActivity)?.downloadPathCallback = { uri ->
                                                    customUri = uri
                                                    useCustomPath = true
                                                }
                                                (context as? android.app.Activity)
                                                    ?.startActivityForResult(intent, 1004)
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        MochiIcon("folder-open-outline", tint = MochiTheme.colorScheme.primary)
                                    }
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        )
    }
}

/**
 * 定时关闭（mochi 版）
 *
 * 用库里的滚轮选择器做「小时 / 分钟」两列，选的是当天的这个时刻；
 * 已经设过定时的时候，底部多一个「取消定时」。
 *
 * @param initialHour 打开时的初始小时
 * @param onConfirm 确认后回调选中的时刻
 * @param onCancelTimer 取消已设置的定时
 */
@Composable
internal fun MochiSleepTimerDialog(
    visible: Boolean,
    initialHour: Int,
    initialMinute: Int,
    timerActive: Boolean,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val hours = remember { (0..23).map { it.toString().padStart(2, '0') }.toPersistentList() }
    val minutes = remember { (0..59).map { it.toString().padStart(2, '0') }.toPersistentList() }
    var hourIndex by remember(visible, initialHour) { mutableStateOf(initialHour.coerceIn(0, 23)) }
    var minuteIndex by remember(visible, initialMinute) { mutableStateOf(initialMinute.coerceIn(0, 59)) }

    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = true,
            onDismissRequest = onDismiss,
            title = "定时关闭",
            message = if (timerActive) "已经有一个定时了，再选一个会替换掉它" else "到点就暂停播放",
            icon = {
                MochiIcon(
                    name = "timer-outline",
                    tint = MochiTheme.colorScheme.primary,
                    size = 30.dp
                )
            },
            actions = persistentListOf(
                *listOfNotNull(
                    if (timerActive) {
                        MochiDialogAction(
                            label = "取消定时",
                            role = MochiDialogActionRole.Destructive,
                            onClick = onCancelTimer
                        )
                    } else null,
                    MochiDialogAction(
                        label = "确定",
                        role = MochiDialogActionRole.Primary,
                        onClick = { onConfirm(hourIndex, minuteIndex) }
                    ),
                    MochiDialogAction("取消", MochiDialogActionRole.Cancel)
                ).toTypedArray()
            ),
            dismissOnOutsideTap = true,
            content = {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    MochiWheelPickerGroup(modifier = Modifier.fillMaxWidth()) {
                        MochiWheelPicker(
                            items = hours,
                            selectedIndex = hourIndex,
                            onSelectedIndexChange = { hourIndex = it },
                            modifier = Modifier.weight(1f),
                            label = "时"
                        )
                        MochiWheelPicker(
                            items = minutes,
                            selectedIndex = minuteIndex,
                            onSelectedIndexChange = { minuteIndex = it },
                            modifier = Modifier.weight(1f),
                            label = "分"
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "会在 ${hours[hourIndex]}:${minutes[minuteIndex]} 暂停",
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                }
            }
        )
    }
}

/** IntRange → PersistentList，滚轮选择器要不可变列表 */
private fun List<String>.toPersistentList() = kotlinx.collections.immutable.persistentListOf(*this.toTypedArray())
