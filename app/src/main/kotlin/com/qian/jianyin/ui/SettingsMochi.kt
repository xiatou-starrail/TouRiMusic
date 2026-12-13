package com.qian.jianyin

import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.Icons
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme

/**
 * 设置页要显示的值。每次进页面从各 Store 读一遍，改完再回填。
 */
internal data class SettingsState(
    val appVersion: String,
    val neteaseLoggedIn: Boolean,
    val biliStatus: String,
    val fadeEnabled: Boolean,
    val fadeSummary: String,
    val autoCacheEnabled: Boolean,
    val backupAudioStatus: String,
    val darkMode: String,
    val theme: String,
    val lyricFontSize: String,
    val gradientBrightness: String,
    val keepScreenOn: Boolean,
    val playButtonRotate: Boolean,
    val playButtonShape: String
)

/**
 * 设置页每个条目的动作。开关类传新值，其余是打开对应的弹窗。
 */
internal class SettingsActions(
    val onBack: () -> Unit,
    val onNeteaseAccount: () -> Unit,
    val onNeteasePhoneCodeLogin: () -> Unit,
    val onNeteaseCookieLogin: () -> Unit,
    val onNeteaseLogout: () -> Unit,
    val onBiliLogin: () -> Unit,
    val onBiliLogout: () -> Unit,
    val onBackup: () -> Unit,
    val onLyricFontSize: () -> Unit,
    val onGradientBrightness: () -> Unit,
    val onKeepScreenOnToggle: (Boolean) -> Unit,
    val onPlayButtonRotateToggle: (Boolean) -> Unit,
    val onPlayButtonShape: () -> Unit,
    val onFadeToggle: (Boolean) -> Unit,
    val onFadeDetail: () -> Unit,
    val onStartup: () -> Unit,
    val onDownloadPath: () -> Unit,
    val onAutoCacheToggle: (Boolean) -> Unit,
    val onBackupAudio: () -> Unit,
    val onDarkMode: () -> Unit,
    val onTheme: () -> Unit,
)

/**
 * 设置页（mochi 版）
 *
 * 和主页同一套层级：`rememberMochiNavigator` + `MochiNavHost` 管根页与二级页 ——
 * 选项多的两处（账号管理、全屏播放器设置）以及音质、关于都做成二级整页，推入 / 预测性返回和歌单页一致；
 * 单条目的开关留在根页，点条目开的还是弹窗，但弹窗本身换成了 mochi 的那套（见 [MochiChoiceDialog] 等）。
 *
 * @param neteaseIcon 网易云图标（drawable）
 * @param biliIcon B 站图标（drawable）
 */
/**
 * 设置的整组路由：根页 + 账号管理 / 全屏播放器 / 音质 / 关于四个二级页。
 *
 * 二级页不是自己开的导航，而是和资料库共用同一个 `MochiNavHost`：
 * 从资料库点齿轮推入设置、设置里再点进二级页，动画和歌单页那一层完全一致。
 *
 * @param route 当前路由，由外层 MochiNavHost 传入
 * @param nav 外层导航器，用来推入二级页 / 返回
 */
@Composable
internal fun SettingsRoutes(
    route: String,
    nav: ui.feice.mochi.navigation.MochiNavigator,
    state: SettingsState,
    actions: SettingsActions,
    neteaseIcon: Painter,
    biliIcon: Painter
) {
    when (route) {
        AppRoutes.SettingsAccounts -> SettingsAccountsPage(
            state = state,
            actions = actions,
            neteaseIcon = neteaseIcon,
            biliIcon = biliIcon,
            onBack = { nav.pop() }
        )

        AppRoutes.SettingsPlayer -> SettingsPlayerPage(
            state = state,
            actions = actions,
            onBack = { nav.pop() }
        )

        AppRoutes.SettingsQuality -> MochiQualityPage(onBack = { nav.pop() })

        AppRoutes.SettingsAbout -> AboutScreen(
            onBack = { nav.pop() },
            appVersion = state.appVersion
        )

        else -> SettingsRootPage(
            state = state,
            actions = actions,
            onOpenAccounts = { nav.push(AppRoutes.SettingsAccounts) },
            onOpenPlayer = { nav.push(AppRoutes.SettingsPlayer) },
            onOpenQuality = { nav.push(AppRoutes.SettingsQuality) },
            onOpenAbout = { nav.push(AppRoutes.SettingsAbout) }
        )
    }
}

/** 根页：账号 / 播放 / 下载与缓存 / 外观与反馈 */
@Composable
private fun SettingsRootPage(
    state: SettingsState,
    actions: SettingsActions,
    onOpenAccounts: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val listState = rememberLazyListState()
    ProvideMochiOverscroll {
        MochiLazyLargeTitleScaffold(
            title = "设置",
            subtitle = state.appVersion,
            listState = listState,
            navigationIcon = { MochiBackButton(onClick = actions.onBack) }
        ) {
            item(key = "account") {
                MochiListSection {
                    MochiListRow(
                        title = "账号管理",
                        subtitle = if (state.neteaseLoggedIn) "网易云已登录" else "网易云未登录",
                        chevron = true,
                        onClick = onOpenAccounts,
                        leading = { MochiIcon("person-circle", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "备份与恢复",
                        chevron = true,
                        onClick = actions.onBackup,
                        leading = { MochiIcon("cloud-upload", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "关于",
                        value = state.appVersion,
                        chevron = true,
                        onClick = onOpenAbout,
                        leading = { MochiIcon("information-circle", style = MochiIconStyle.Filled) }
                    )
                }
            }

            item(key = "playback") {
                SettingsSection(header = "播放") {
                    MochiListRow(
                        title = "全屏播放器设置",
                        subtitle = "歌词、亮度、常亮与播放键",
                        chevron = true,
                        onClick = onOpenPlayer,
                        leading = { MochiIcon("expand", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "歌曲淡入淡出",
                        subtitle = state.fadeSummary,
                        onClick = actions.onFadeDetail,
                        trailing = {
                            MochiSwitch(
                                checked = state.fadeEnabled,
                                onCheckedChange = actions.onFadeToggle
                            )
                        }
                    )
                    MochiListRow(
                        title = "音质设置",
                        subtitle = "下载和播放音质",
                        chevron = true,
                        onClick = onOpenQuality,
                        leading = { MochiIcon("musical-notes", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "启动设置",
                        subtitle = "应用启动时的播放行为",
                        chevron = true,
                        onClick = actions.onStartup,
                        leading = { MochiIcon("power", style = MochiIconStyle.Filled) }
                    )
                }
            }

            item(key = "download") {
                SettingsSection(header = "下载与缓存") {
                    MochiListRow(
                        title = "下载位置",
                        subtitle = "下载文件保存路径",
                        chevron = true,
                        onClick = actions.onDownloadPath,
                        leading = { MochiIcon("folder", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "自动缓存",
                        subtitle = "按播放次数自动缓存听得多",
                        trailing = {
                            MochiSwitch(
                                checked = state.autoCacheEnabled,
                                onCheckedChange = actions.onAutoCacheToggle
                            )
                        },
                        leading = { MochiIcon("cloud-download", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "备用音源",
                        value = state.backupAudioStatus,
                        chevron = true,
                        onClick = actions.onBackupAudio,
                        leading = { MochiIcon("link", style = MochiIconStyle.Filled) }
                    )
                }
            }

            item(key = "appearance") {
                SettingsSection(header = "外观与反馈") {
                    MochiListRow(
                        title = "深色模式",
                        value = state.darkMode,
                        chevron = true,
                        onClick = actions.onDarkMode,
                        leading = { MochiIcon("moon", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "主题色",
                        value = state.theme,
                        chevron = true,
                        onClick = actions.onTheme,
                        leading = { MochiIcon("color-palette", style = MochiIconStyle.Filled) }
                    )
                }
            }

            item(key = "tail") { Spacer(Modifier.height(200.dp)) }
        }
    }
}

/** 二级页：账号管理 */
@Composable
private fun SettingsAccountsPage(
    state: SettingsState,
    actions: SettingsActions,
    neteaseIcon: Painter,
    biliIcon: Painter,
    onBack: () -> Unit
) {
    val listState = rememberLazyListState()
    var showNeteaseLoginMethods by remember { mutableStateOf(false) }
    var showBiliAccountDialog by remember { mutableStateOf(false) }
    val accountContext = LocalContext.current
    var webTick by remember { mutableStateOf(0) }
    var webAccount by remember { mutableStateOf<WebAccount?>(null) }
    // 先问怎么登录，再决定开网页还是填 Cookie
    var webMethod by remember { mutableStateOf<WebAccount?>(null) }
    var webCookie by remember { mutableStateOf<WebAccount?>(null) }
    val webStatus = remember(webTick) {
        WebAccount.entries.associateWith { WebAccountStore.isLoggedIn(accountContext, it) }
    }
    val webLabel = remember(webTick) {
        WebAccount.entries.associateWith { WebAccountStore.label(accountContext, it) }
    }
    ProvideMochiOverscroll {
        MochiLazyLargeTitleScaffold(
            title = "账号管理",
            subtitle = "登录后可同步歌单与收藏",
            listState = listState,
            navigationIcon = { MochiBackButton(onClick = onBack) }
        ) {
            item(key = "accounts") {
                MochiListSection {
                    MochiListRow(
                        title = "网易云账号",
                        value = if (state.neteaseLoggedIn) "已登录" else "未登录",
                        chevron = true,
                        onClick = { showNeteaseLoginMethods = true },
                        leading = {
                            Icon(
                                painter = neteaseIcon,
                                contentDescription = "网易云",
                                tint = Color(0xFFDD001B)
                            )
                        }
                    )
                    MochiListRow(
                        title = "B站账号",
                        value = state.biliStatus,
                        chevron = true,
                        onClick = { showBiliAccountDialog = true },
                        leading = {
                            Icon(
                                painter = biliIcon,
                                contentDescription = "B站",
                                tint = Color.Unspecified
                            )
                        }
                    )
                    WebAccount.entries.forEach { acc ->
                        MochiListRow(
                            title = acc.title,
                            subtitle = webLabel[acc]?.takeIf { it.isNotBlank() }.orEmpty(),
                            value = if (webStatus[acc] == true) "已登录" else "未登录",
                            chevron = true,
                            onClick = { webMethod = acc },
                            leading = { WebAccountBadge(acc, 26) }
                        )
                    }
                }
            }

            item(key = "tail") { Spacer(Modifier.height(160.dp)) }
        }
    }

    NeteaseLoginMethodDialog(
        visible = showNeteaseLoginMethods,
        loggedIn = state.neteaseLoggedIn,
        onScanLogin = actions.onNeteaseAccount,
        onPhoneCodeLogin = actions.onNeteasePhoneCodeLogin,
        onCookieLogin = actions.onNeteaseCookieLogin,
        onLogout = actions.onNeteaseLogout,
        onDismiss = { showNeteaseLoginMethods = false }
    )

    BiliAccountDialog(
        visible = showBiliAccountDialog,
        status = state.biliStatus,
        onLogin = actions.onBiliLogin,
        onLogout = actions.onBiliLogout,
        onDismiss = { showBiliAccountDialog = false }
    )

    webMethod?.let { acc ->
        WebAccountMethodDialog(
            account = acc,
            loggedIn = webStatus[acc] == true,
            onScan = {
                webMethod = null
                webAccount = acc
            },
            onCookie = {
                webMethod = null
                webCookie = acc
            },
            onLogout = {
                WebAccountStore.clear(accountContext, acc)
                webTick++
                webMethod = null
            },
            onDismiss = { webMethod = null }
        )
    }

    webCookie?.let { acc ->
        WebCookieLoginDialog(
            account = acc,
            onDismiss = { webCookie = null },
            onSaved = { webTick++ }
        )
    }

    webAccount?.let { acc ->
        if (acc == WebAccount.QQ) {
            QqScanLoginDialog(
                onDismiss = { webAccount = null },
                onSaved = { webTick++ }
            )
        } else if (acc.hasWebLogin) {
            WebLoginDialog(
                account = acc,
                onDismiss = { webAccount = null },
                onSaved = { webTick++ }
            )
        } else {
            NoWebLoginDialog(account = acc, onDismiss = { webAccount = null })
        }
    }
}

/** 二级页：全屏播放器设置 */
@Composable
private fun SettingsPlayerPage(
    state: SettingsState,
    actions: SettingsActions,
    onBack: () -> Unit
) {
    val listState = rememberLazyListState()
    ProvideMochiOverscroll {
        MochiLazyLargeTitleScaffold(
            title = "全屏播放器",
            subtitle = "歌词、亮度、常亮与播放键",
            listState = listState,
            navigationIcon = { MochiBackButton(onClick = onBack) }
        ) {
            item(key = "player") {
                MochiListSection {
                    MochiListRow(
                        title = "歌词字体大小",
                        value = state.lyricFontSize,
                        chevron = true,
                        onClick = actions.onLyricFontSize,
                        leading = { MochiIcon("text", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "渐变层亮度",
                        value = state.gradientBrightness,
                        chevron = true,
                        onClick = actions.onGradientBrightness,
                        leading = { MochiIcon("sunny", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "屏幕常亮",
                        subtitle = "仅全屏播放器生效",
                        trailing = {
                            MochiSwitch(
                                checked = state.keepScreenOn,
                                onCheckedChange = actions.onKeepScreenOnToggle
                            )
                        },
                        leading = { MochiIcon("eye", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "按钮旋转",
                        subtitle = if (state.playButtonRotate) "播放时旋转并循环换形状" else "固定所选形状",
                        trailing = {
                            MochiSwitch(
                                checked = state.playButtonRotate,
                                onCheckedChange = actions.onPlayButtonRotateToggle
                            )
                        },
                        leading = { MochiIcon("sync", style = MochiIconStyle.Filled) }
                    )
                    MochiListRow(
                        title = "按钮形状",
                        value = state.playButtonShape,
                        chevron = true,
                        onClick = actions.onPlayButtonShape,
                        leading = { MochiIcon("shapes", style = MochiIconStyle.Filled) }
                    )
                }
            }

            item(key = "tail") { Spacer(Modifier.height(160.dp)) }
        }
    }
}

/** 分组卡片上方的小标题 + 卡片，间距照库里的 HeaderGap */
@Composable
private fun SettingsSection(
    header: String,
    content: @Composable () -> Unit
) {
    Column {
        Text(
            text = header,
            style = MochiTheme.textStyles.navTitle,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = MochiListDefaults.HeaderGap)
        )
        MochiListSection(content = content)
    }
}

/**
 * 音质设置（mochi 版）：下载音质、播放音质各一张分组卡片，选中即写盘。
 *
 * @param onBack 返回设置根页
 */
@Composable
private fun MochiQualityPage(onBack: () -> Unit) {
    val context = LocalContext.current
    var downloadQuality by remember {
        mutableStateOf(DownloadSettingsStore.getDownloadQuality(context))
    }
    var playQuality by remember {
        mutableStateOf(DownloadSettingsStore.getPlayQuality(context))
    }
    val options = DownloadSettingsStore.qualityOptions
    val listState = rememberLazyListState()

    ProvideMochiOverscroll {
        MochiLazyLargeTitleScaffold(
            title = "音质设置",
            subtitle = "下载与播放分开设",
            listState = listState,
            navigationIcon = { MochiBackButton(onClick = onBack) }
        ) {
            item(key = "download_quality") {
                MochiListSection(header = "下载音质") {
                    options.forEach { quality ->
                        QualityRow(
                            label = DownloadSettingsStore.netEaseQualityLabel(quality),
                            selected = downloadQuality == quality,
                            onClick = {
                                downloadQuality = quality
                                DownloadSettingsStore.setDownloadQuality(context, quality)
                            }
                        )
                    }
                }
            }

            item(key = "play_quality") {
                MochiListSection(header = "播放音质") {
                    options.forEach { quality ->
                        QualityRow(
                            label = DownloadSettingsStore.netEaseQualityLabel(quality),
                            selected = playQuality == quality,
                            onClick = {
                                playQuality = quality
                                DownloadSettingsStore.setPlayQuality(context, quality)
                            }
                        )
                    }
                }
            }

            item(key = "note") {
                Row(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    MochiIcon("information-circle", style = MochiIconStyle.Filled)
                    Text(
                        text = "高音质需登录网易云账号，部分歌曲可能因版权或会员限制而降级。",
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item(key = "tail") { Spacer(Modifier.height(160.dp)) }
        }
    }
}

/** 音质选项的一行：选中打勾，点了立刻生效 */
@Composable
private fun QualityRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    MochiListRow(
        title = label,
        onClick = onClick,
        trailing = if (selected) {
            {
                Icon(
                    androidx.compose.material.icons.Icons.Filled.Check,
                    contentDescription = null,
                    tint = MochiTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else null
    )
}
