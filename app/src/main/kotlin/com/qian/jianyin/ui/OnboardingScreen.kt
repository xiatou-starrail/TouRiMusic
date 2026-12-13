package com.qian.jianyin

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.qian.jianyin.netease.api.NeteaseApiService
import com.qian.jianyin.ui.ThemeColorUtil
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.core.Angle
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.Spread
import nl.dionsegijn.konfetti.core.emitter.Emitter
import nl.dionsegijn.konfetti.core.models.Shape
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiPageControl
import ui.feice.mochi.basic.MochiPageControlDefaults
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import java.util.concurrent.TimeUnit

/**
 * 引导页管理器
 *
 * 记住两件事：引导是否走完、隐私条款确认到哪一版。
 * 版本号提升后 [needsPolicyConsent] 会重新变成 true，老用户下次启动只会被要求确认条款，
 * 不会被重新问一遍音质/主题这些已经选过的东西。
 */
class OnboardingManager(private val context: Context) {
    private val sharedPreferences: SharedPreferences by lazy {
        context.getSharedPreferences("onboarding", Context.MODE_PRIVATE)
    }

    /** 是否首次启动（从没走完引导） */
    fun isFirstLaunch(): Boolean = sharedPreferences.getBoolean(KEY_FIRST_LAUNCH, true)

    /** 引导已走完 */
    fun markAsCompleted() {
        sharedPreferences.edit()
            .putBoolean(KEY_FIRST_LAUNCH, false)
            .putLong(KEY_COMPLETED_AT, System.currentTimeMillis())
            .apply()
    }

    /** 条款是否确认到当前版本 */
    fun needsPolicyConsent(): Boolean =
        sharedPreferences.getInt(KEY_POLICY_VERSION, 0) < POLICY_VERSION

    /** 记下条款确认（版本 + 时间戳，时间戳留作争议时的凭据） */
    fun acceptPolicy() {
        sharedPreferences.edit()
            .putInt(KEY_POLICY_VERSION, POLICY_VERSION)
            .putLong(KEY_POLICY_ACCEPTED_AT, System.currentTimeMillis())
            .apply()
    }

    /** 条款确认时间，没确认过返回 0 */
    fun policyAcceptedAt(): Long = sharedPreferences.getLong(KEY_POLICY_ACCEPTED_AT, 0L)

    /** 清空引导状态：调试或「重新看一遍引导」用 */
    fun reset() {
        sharedPreferences.edit().clear().apply()
    }

    companion object {
        private const val KEY_FIRST_LAUNCH = "first_launch"
        private const val KEY_COMPLETED_AT = "completed_at"
        private const val KEY_POLICY_VERSION = "policy_version"
        private const val KEY_POLICY_ACCEPTED_AT = "policy_accepted_at"

        /** 只要求确认条款时从这里开始（老用户、条款升版） */
        const val PAGE_PRIVACY = 6
    }
}

// ── 页面序号 ──

private const val PAGE_WELCOME = 0
private const val PAGE_LOGIN = 1
private const val PAGE_AUDIO = 2
private const val PAGE_LOOK = 3
private const val PAGE_HABITS = 4
private const val PAGE_PERMISSIONS = 5
private const val PAGE_PRIVACY = 6
private const val PAGE_DONE = 7
private const val PAGE_COUNT = 8

/** 顶部那行「第 n 步 · 标题」，页面标题和它共用一份，别两处各写一边 */
private val stepCaptions = listOf(
    "开始",
    "账号",
    "听感",
    "外观",
    "习惯",
    "权限",
    "条款",
    "完成"
)

/**
 * 引导页（mochi 版）
 *
 * 八步：欢迎 → 登录网易云 → 听感（音质 / 进度条）→ 外观（深色模式 / 主题色）→
 * 使用习惯 → 权限与下载目录 → 隐私条款 → 完成。
 *
 * 设计上的三个取舍：
 * 1. 登录放在第二页，是整条流程里唯一一张「大卡 + 主按钮」，后面每一页顶部还会补一条
 *    未登录提示，随时能一键跳回去登录 —— 引导阶段是拉登录意愿成本最低的时刻。
 * 2. 个性化全部直接读写各 Store：点一下界面立刻变，完成时不需要再批量回写，
 *    也不存在「选了但没生效」的错觉。
 * 3. 条款单独一页、必须显式同意才能继续；不同意可以退出应用，不用走完剩下的步骤。
 *
 * @param onComplete 引导完成（条款已确认、状态已落盘）后的回调
 * @param startPage 起始页；老用户条款升版时传 [OnboardingManager.PAGE_PRIVACY]，只让他确认条款
 * @param onNeteaseLogin 触发网易云网页登录（由 Activity 提供，登录态靠 ON_RESUME 重读）
 */
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    startPage: Int = 0,
    onNeteaseLogin: () -> Unit = {}
) {
    val context = LocalContext.current
    val onboardingManager = remember { OnboardingManager(context) }

    // 外面是 JianYinTheme（Material 配色），这里换成同一套颜色的 mochi 配色：
    // 引导页里所有控件、图标、文字都从 MochiTheme 取色，主题色一改整页跟着变
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        ProvideMochiOverscroll {
            OnboardingContent(
                context = context,
                manager = onboardingManager,
                startPage = startPage,
                onNeteaseLogin = onNeteaseLogin,
                onComplete = onComplete
            )
        }
    }
}

@Composable
private fun OnboardingContent(
    context: Context,
    manager: OnboardingManager,
    startPage: Int,
    onNeteaseLogin: () -> Unit,
    onComplete: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    // 引导页整屏浅底色：状态栏图标跟着主题明暗走，系统是深色、app 里选了浅色时别留一排看不见的白图标
    val view = LocalView.current
    DisposableEffect(view, scheme.isDark) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = !scheme.isDark
        onDispose {
            if (previous != null) controller.isAppearanceLightStatusBars = previous
        }
    }

    val pagerState = rememberPagerState(
        initialPage = startPage.coerceIn(0, PAGE_COUNT - 1)
    ) { PAGE_COUNT }
    val currentPage = pagerState.currentPage

    // ── 个性化草稿：改一下就写盘，完成时不用再回写 ──
    var playQuality by remember { mutableStateOf(DownloadSettingsStore.getPlayQuality(context)) }
    var downloadQuality by remember { mutableStateOf(DownloadSettingsStore.getDownloadQuality(context)) }
    var darkMode by remember { mutableIntStateOf(DownloadSettingsStore.getDarkMode(context)) }
    var themeSource by remember { mutableIntStateOf(DownloadSettingsStore.getThemeSource(context)) }
    var seedColor by remember { mutableLongStateOf(DownloadSettingsStore.getSeedColor(context)) }
    var progressStyle by remember { mutableStateOf(readProgressStyle(context)) }

    var autoPlayOnStart by remember { mutableStateOf(DownloadSettingsStore.isAutoPlayOnStartEnabled(context)) }
    var keepPlaylist by remember { mutableStateOf(DownloadSettingsStore.isKeepPlaylistOnExitEnabled(context)) }
    var autoCache by remember { mutableStateOf(DownloadSettingsStore.isAutoCacheEnabled(context)) }
    var fadeEnabled by remember { mutableStateOf(DownloadSettingsStore.isFadeEnabled(context)) }

    var consentAccepted by remember { mutableStateOf(false) }
    var openDocument by remember { mutableStateOf<PolicyDocument?>(null) }
    var showPathDialog by remember { mutableStateOf(false) }
    var showCookieLoginDialog by remember { mutableStateOf(false) }
    var showPhoneCodeLoginDialog by remember { mutableStateOf(false) }

    // 登录、权限都在别的 Activity / 系统页面里改，回到引导页时重读一遍
    var neteaseLoggedIn by remember { mutableStateOf(NeteaseApiService.isLoggedIn) }
    var notificationsGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    var allFilesGranted by remember { mutableStateOf(hasManageStorageAccess()) }
    var batteryUnrestricted by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                neteaseLoggedIn = NeteaseApiService.isLoggedIn
                notificationsGranted = hasNotificationPermission(context)
                allFilesGranted = hasManageStorageAccess()
                batteryUnrestricted = isIgnoringBatteryOptimizations(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsGranted = granted
        Toast.makeText(
            context,
            if (granted) "通知权限已开启" else "没开通知，播放控制不会显示在通知栏",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun requestNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            Toast.makeText(context, "当前系统无需单独申请通知权限", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestAllFiles() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                .setData(Uri.fromParts("package", context.packageName, null))
        )
    }

    fun requestBatteryWhitelist() {
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        intent.data = Uri.parse("package:${context.packageName}")
        runCatching { context.startActivity(intent) }
            .onFailure {
                Toast.makeText(context, "系统不允许直接申请，请手动设置", Toast.LENGTH_SHORT).show()
            }
    }

    fun finishOnboarding() {
        // 条款确认和「引导完成」一起落盘：能走到最后一步，说明已经在条款页点过同意
        manager.acceptPolicy()
        manager.markAsCompleted()
        onComplete()
    }

    // 返回键先回上一页，回到第一页才退出
    BackHandler(enabled = currentPage > PAGE_WELCOME) {
        scope.launch { pagerState.animateScrollToPage(currentPage - 1) }
    }

    val canContinue = currentPage != PAGE_PRIVACY || consentAccepted

    Box(
        Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground())
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            // 顶栏只报位置，不给跳过：引导需要逐页走完，选项都在这里定下来
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "第 ${currentPage + 1} / $PAGE_COUNT 步 · ${stepCaptions[currentPage]}",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant
                )
            }

            // 未登录提示：第 3–6 步常驻，点一下回登录页
            AnimatedVisibility(
                visible = currentPage in (PAGE_LOGIN + 1)..PAGE_PERMISSIONS && !neteaseLoggedIn,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 8.dp)) {
                    LoginNudge(
                        onGoLogin = {
                            scope.launch { pagerState.animateScrollToPage(PAGE_LOGIN) }
                        }
                    )
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f),
                beyondViewportPageCount = 1,
                // 只走「继续 / 上一步」：手势翻页会让人半路滑过去，漏掉要确认的那几步
                userScrollEnabled = false
            ) { page ->
                when (page) {
                    PAGE_WELCOME -> WelcomeStep()

                    PAGE_LOGIN -> LoginStep(
                        loggedIn = neteaseLoggedIn,
                        onLogin = onNeteaseLogin,
                        onCookieLogin = { showCookieLoginDialog = true },
                        onPhoneCodeLogin = { showPhoneCodeLoginDialog = true }
                    )

                    PAGE_AUDIO -> AudioStep(
                        playQuality = playQuality,
                        downloadQuality = downloadQuality,
                        progressStyle = progressStyle,
                        loggedIn = neteaseLoggedIn,
                        onPlayQuality = { quality ->
                            playQuality = quality
                            DownloadSettingsStore.setPlayQuality(context, quality)
                        },
                        onDownloadQuality = { quality ->
                            downloadQuality = quality
                            DownloadSettingsStore.setDownloadQuality(context, quality)
                        },
                        onProgressStyle = { style ->
                            progressStyle = style
                            writeProgressStyle(context, style)
                        }
                    )

                    PAGE_LOOK -> LookStep(
                        darkMode = darkMode,
                        themeSource = themeSource,
                        seedColor = seedColor,
                        onDarkMode = { mode ->
                            darkMode = mode
                            DownloadSettingsStore.setDarkMode(context, mode)
                        },
                        onBuiltInColor = {
                            // 回到应用自带配色：种子色留着不删，切回来选中的还是上一次挑的那支
                            DownloadSettingsStore.setThemeSource(context, 0)
                            themeSource = 0
                        },
                        onPresetColor = { argb ->
                            seedColor = argb
                            DownloadSettingsStore.setSeedColor(context, argb)
                            DownloadSettingsStore.setThemeSource(context, 3)
                            themeSource = 3
                        },
                        onWallpaperColor = {
                            // 解码壁纸 + Palette 取色放到 IO 上，别让界面顿一下
                            scope.launch {
                                val color = withContext(Dispatchers.IO) {
                                    ThemeColorUtil.extractFromWallpaper(context)
                                }
                                if (color != null) {
                                    seedColor = color
                                    DownloadSettingsStore.setSeedColor(context, color)
                                    DownloadSettingsStore.setThemeSource(context, 1)
                                    themeSource = 1
                                    Toast.makeText(context, "已按壁纸配色", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "无法读取系统壁纸，可换一张壁纸或直接选预设颜色", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onCoverColor = {
                            DownloadSettingsStore.setThemeSource(context, 2)
                            themeSource = 2
                            Toast.makeText(context, "之后跟随专辑封面变色", Toast.LENGTH_SHORT).show()
                        }
                    )

                    PAGE_HABITS -> HabitsStep(
                        autoPlayOnStart = autoPlayOnStart,
                        keepPlaylist = keepPlaylist,
                        autoCache = autoCache,
                        fadeEnabled = fadeEnabled,
                        onAutoPlayChange = {
                            autoPlayOnStart = it
                            DownloadSettingsStore.setAutoPlayOnStartEnabled(context, it)
                        },
                        onKeepPlaylistChange = {
                            keepPlaylist = it
                            DownloadSettingsStore.setKeepPlaylistOnExitEnabled(context, it)
                        },
                        onAutoCacheChange = {
                            autoCache = it
                            DownloadSettingsStore.setAutoCacheEnabled(context, it)
                        },
                        onFadeChange = {
                            fadeEnabled = it
                            DownloadSettingsStore.setFadeEnabled(context, it)
                        }
                    )

                    PAGE_PERMISSIONS -> PermissionsStep(
                        notificationsGranted = notificationsGranted,
                        allFilesGranted = allFilesGranted,
                        batteryUnrestricted = batteryUnrestricted,
                        onRequestNotification = ::requestNotification,
                        onRequestAllFiles = ::requestAllFiles,
                        onRequestBattery = ::requestBatteryWhitelist,
                        onOpenDownloadPath = { showPathDialog = true }
                    )

                    PAGE_PRIVACY -> PrivacyStep(
                        consentAccepted = consentAccepted,
                        onConsentChange = { consentAccepted = it },
                        onOpenDocument = { openDocument = it },
                        onDecline = {
                            (context as? android.app.Activity)?.finishAffinity()
                        }
                    )

                    else -> DoneStep(
                        summary = OnboardingSummary(
                            loggedIn = neteaseLoggedIn,
                            playQualityLabel = qualityLabel(playQuality),
                            lookLabel = lookLabel(darkMode, themeSource),
                            habitCount = listOf(
                                autoPlayOnStart, keepPlaylist, autoCache, fadeEnabled
                            ).count { it }
                        )
                    )
                }
            }

            OnboardFooter(
                pagerState = pagerState,
                page = currentPage,
                enabled = canContinue,
                primaryLabel = when (currentPage) {
                    PAGE_DONE -> "开始使用"
                    PAGE_LOGIN -> if (neteaseLoggedIn) "继续" else "暂不登录，继续"
                    else -> "继续"
                },
                primaryStyle = if (currentPage == PAGE_LOGIN && !neteaseLoggedIn) {
                    MochiButtonStyle.Tonal
                } else {
                    MochiButtonStyle.Filled
                },
                onBack = { scope.launch { pagerState.animateScrollToPage(currentPage - 1) } },
                onPrimary = {
                    if (currentPage == PAGE_DONE) {
                        finishOnboarding()
                    } else {
                        scope.launch { pagerState.animateScrollToPage(currentPage + 1) }
                    }
                }
            )
        }

        // 条款整页盖上来：长文要能滚着读，关掉还回到刚才那一步
        AnimatedVisibility(
            visible = openDocument != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            openDocument?.let { document ->
                PolicyDocumentScreen(document = document, onClose = { openDocument = null })
            }
        }
    }

    if (showPathDialog) {
        MochiDownloadPathDialog(visible = true, onDismiss = { showPathDialog = false })
    }

    NeteaseCookieLoginDialog(
        show = showCookieLoginDialog,
        onDismiss = { showCookieLoginDialog = false },
        onLogin = { rawCookie ->
            val ok = NeteaseApiService.loginByCookie(rawCookie)
            if (ok) neteaseLoggedIn = true
            ok
        }
    )

    NeteasePhoneCodeLoginDialog(
        show = showPhoneCodeLoginDialog,
        onDismiss = { showPhoneCodeLoginDialog = false },
        onSendCode = { phone -> NeteaseApiService.sendLoginCode(phone) },
        onLogin = { phone, code ->
            val ok = NeteaseApiService.loginByPhoneCode(phone, code)
            if (ok) neteaseLoggedIn = true
            ok
        }
    )
}

// ────────────────────────────── 页面 ──────────────────────────────

/** 欢迎页：品牌、一句话定位、三件事说清楚这个 app 是什么 */
@Composable
private fun WelcomeStep() {
    val scheme = MochiTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(20.dp))

        // 首屏只留应用图标：不加渐变底板和装饰，图标本身就是这一屏的视觉重心
        Box(
            Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.icon),
                contentDescription = "TouRiMusic",
                modifier = Modifier
                    .size(116.dp)
                    .clip(MochiRoundedRectangle(32.dp))
            )
        }

        Spacer(Modifier.height(26.dp))
        Text(
            text = "TouRiMusic",
            style = MochiTheme.textStyles.largeTitle.copy(fontWeight = FontWeight.ExtraBold),
            color = scheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "一个简洁的音乐播放器，在线曲库由网易云音乐提供。",
            style = MochiTheme.textStyles.body,
            color = scheme.onSurfaceVariant
        )

        Spacer(Modifier.height(24.dp))

        FeatureRow(
            icon = "albums",
            title = "网易云曲库",
            subtitle = "搜索、歌单与播放地址均取自网易云音乐"
        )
        FeatureRow(
            icon = "sync",
            title = "账号同步",
            subtitle = "登录后可同步歌单与收藏，并读取账号对应的音质"
        )
        FeatureRow(
            icon = "shield-checkmark",
            title = "数据保存在本机",
            subtitle = "应用没有开发者服务器，歌单与播放记录不上传"
        )

        Spacer(Modifier.height(20.dp))
        Text(
            text = "引导共 8 步，依次为：登录、音质、外观、使用习惯、权限、隐私条款。全部设置都可以在设置页修改。",
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(28.dp))
    }
}

/**
 * 登录页：整条引导里唯一的主按钮就在这。
 *
 * 说明里刻意把「密码不经过TouRiMusic」写出来 —— 登录页最容易被当成钓鱼的地方，
 * 说清楚是官方网页登录，比任何催促都更能让人愿意登。
 */
@Composable
private fun LoginStep(
    loggedIn: Boolean,
    onLogin: () -> Unit,
    onCookieLogin: () -> Unit,
    onPhoneCodeLogin: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    var showLoginMethods by remember { mutableStateOf(false) }
    StepScaffold(
        icon = "person-circle",
        title = "登录网易云",
        subtitle = "登录后可同步歌单与收藏，并使用账号对应的曲库与音质。"
    ) {
        // 平台卡
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MochiRoundedRectangle(24.dp))
                .background(scheme.surfaceContainerHigh)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { showLoginMethods = true }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(52.dp)
                    .clip(MochiRoundedRectangle(16.dp))
                    .background(Color(0xFFDD001B)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_netease_cloud_music),
                    contentDescription = "网易云音乐",
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "网易云音乐",
                    style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold),
                    color = scheme.onSurface
                )
                Text(
                    text = if (loggedIn) "已登录，完成后自动同步歌单" else "未登录",
                    style = MochiTheme.textStyles.footnote,
                    color = if (loggedIn) scheme.primary else scheme.onSurfaceVariant
                )
            }
            MochiIcon(
                name = "chevron-forward",
                tint = scheme.onSurfaceVariant,
                size = 20.dp
            )
        }

        Spacer(Modifier.height(20.dp))

        FeatureRow(icon = "albums", title = "歌单与收藏同步", subtitle = "登录后可读取账号歌单与收藏，加歌删歌同步回账号")
        FeatureRow(icon = "headset", title = "账号对应的音质", subtitle = "无损、Hi-Res 等档位需要账号权限")
        FeatureRow(icon = "sparkles", title = "个性化推荐", subtitle = "私人漫游与每日推荐按账号的收听记录生成")

        Spacer(Modifier.height(24.dp))

        MochiButton(
            onClick = { showLoginMethods = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            style = MochiButtonStyle.Filled
        ) {
            MochiIcon(
                name = "log-in",
                style = MochiIconStyle.Filled,
                tint = scheme.onPrimary,
                size = 20.dp
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (loggedIn) "切换登录方式" else "选择登录方式",
                style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Bold),
                color = scheme.onPrimary
            )
        }

        Spacer(Modifier.height(14.dp))

        // 登录安全的说明：放在按钮下面，不拦路，但要一眼能看到
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MochiRoundedRectangle(18.dp))
                .background(scheme.surfaceContainerLow)
                .padding(14.dp)
        ) {
            MochiIcon(
                name = "lock-closed",
                style = MochiIconStyle.Filled,
                tint = scheme.primary,
                size = 18.dp
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "登录通过网易云官方网页完成，密码不会经过本应用；登录凭证加密保存在本机，退出登录后立即清除。",
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = "也可以暂不登录：搜索与试听仍然可用，之后可在设置 → 账号管理中登录。",
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant
        )
    }

    NeteaseLoginMethodDialog(
        visible = showLoginMethods,
        loggedIn = loggedIn,
        onScanLogin = onLogin,
        onPhoneCodeLogin = onPhoneCodeLogin,
        onCookieLogin = onCookieLogin,
        onDismiss = { showLoginMethods = false }
    )
}

/** 听感页：播放 / 下载音质 + 播放器进度条样式 */
@Composable
private fun AudioStep(
    playQuality: String,
    downloadQuality: String,
    progressStyle: String,
    loggedIn: Boolean,
    onPlayQuality: (String) -> Unit,
    onDownloadQuality: (String) -> Unit,
    onProgressStyle: (String) -> Unit
) {
    val scheme = MochiTheme.colorScheme
    StepScaffold(
        icon = "musical-notes",
        title = "听感",
        subtitle = "选择播放与下载音质，以及播放器进度条的显示样式。"
    ) {
        SectionLabel("播放音质")
        MochiSegmentedControl(
            selectedIndex = qualityIndex(playQuality),
            onSelect = { index -> onPlayQuality(qualityKey(index)) },
            items = persistentListOf("标准", "较高", "极高", "无损"),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(18.dp))

        SectionLabel("下载音质")
        MochiSegmentedControl(
            selectedIndex = qualityIndex(downloadQuality),
            onSelect = { index -> onDownloadQuality(qualityKey(index)) },
            items = persistentListOf("标准", "较高", "极高", "无损"),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(10.dp))
        Text(
            text = if (loggedIn) {
                "无损文件体积较大（单曲约 30–50 MB），存储空间紧张时建议选择极高。"
            } else {
                "未登录时高音质可能无法获取播放地址，登录后才会按所选档位返回。"
            },
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant
        )

        Spacer(Modifier.height(24.dp))

        SectionLabel("播放器进度条")
        // 预览：选中的样式画在卡片里，不点也能看出差别
        Box(
            Modifier
                .fillMaxWidth()
                .clip(MochiRoundedRectangle(22.dp))
                .background(scheme.surfaceContainerHigh)
                .padding(horizontal = 20.dp, vertical = 22.dp),
            contentAlignment = Alignment.Center
        ) {
            ProgressStylePreview(style = progressStyle, modifier = Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(12.dp))
        MochiChipGroup(
            wrap = true,
            contentPadding = PaddingValues(0.dp)
        ) {
            progressStyleOptions.forEach { (key, label) ->
                MochiChip(
                    label = label,
                    selected = progressStyle == key,
                    onClick = { onProgressStyle(key) }
                )
            }
        }
    }
}

/** 外观页：深色模式 + 主题色来源 */
@Composable
private fun LookStep(
    darkMode: Int,
    themeSource: Int,
    seedColor: Long,
    onDarkMode: (Int) -> Unit,
    onBuiltInColor: () -> Unit,
    onPresetColor: (Long) -> Unit,
    onWallpaperColor: () -> Unit,
    onCoverColor: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    StepScaffold(
        icon = "color-palette",
        title = "外观",
        subtitle = "修改后立即生效，无需重启应用。"
    ) {
        SectionLabel("明暗")
        MochiSegmentedControl(
            selectedIndex = darkMode.coerceIn(0, 2),
            onSelect = onDarkMode,
            items = persistentListOf("跟随系统", "浅色", "深色"),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(20.dp))

        SectionLabel("配色来源")
        // 先选来源，内置配色选中后才展开可选颜色 —— 顺序反了会让人先挑颜色再挑来源
        MochiChipGroup(wrap = true, contentPadding = PaddingValues(0.dp)) {
            MochiChip(
                label = "内置配色",
                selected = themeSource == 0 || themeSource == 3,
                onClick = onBuiltInColor
            )
            MochiChip(
                label = "壁纸取色",
                selected = themeSource == 1,
                onClick = onWallpaperColor
            )
            MochiChip(
                label = "跟随专辑封面",
                selected = themeSource == 2,
                onClick = onCoverColor
            )
        }

        AnimatedVisibility(
            visible = themeSource == 0 || themeSource == 3,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = if (themeSource == 3) "可选颜色（当前：${themeSourceLabel(themeSource)}）" else "可选颜色",
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 2.dp, bottom = 10.dp)
                )
                SeedColorSwatches(
                    themeSource = themeSource,
                    seedColor = seedColor,
                    onPick = onPresetColor
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = "「内置配色」里选的是应用自带的配色；壁纸与封面取色会跟随系统壁纸和当前播放的封面变化。",
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant
        )
    }
}

/** 习惯页：一屏把「每天都碰得到」的开关过一遍 */
@Composable
private fun HabitsStep(
    autoPlayOnStart: Boolean,
    keepPlaylist: Boolean,
    autoCache: Boolean,
    fadeEnabled: Boolean,
    onAutoPlayChange: (Boolean) -> Unit,
    onKeepPlaylistChange: (Boolean) -> Unit,
    onAutoCacheChange: (Boolean) -> Unit,
    onFadeChange: (Boolean) -> Unit
) {
    val scheme = MochiTheme.colorScheme
    StepScaffold(
        icon = "options",
        title = "使用习惯",
        subtitle = "以下选项决定应用启动与播放时的默认行为，之后可在设置中修改。"
    ) {
        MochiListSection {
            MochiListRow(
                title = "启动时继续播放",
                subtitle = "打开应用后继续播放上次的歌曲",
                leading = { MochiIcon("play-circle", style = MochiIconStyle.Filled, tint = scheme.primary) },
                trailing = { MochiSwitch(checked = autoPlayOnStart, onCheckedChange = onAutoPlayChange) }
            )
            MochiListRow(
                title = "离开后保留播放列表",
                subtitle = "关闭后每次启动时播放列表为空",
                leading = { MochiIcon("list", style = MochiIconStyle.Filled, tint = scheme.primary) },
                trailing = { MochiSwitch(checked = keepPlaylist, onCheckedChange = onKeepPlaylistChange) }
            )
            MochiListRow(
                title = "自动缓存常听歌曲",
                subtitle = "按播放次数缓存，无网络时也可播放",
                leading = { MochiIcon("cloud-download", style = MochiIconStyle.Filled, tint = scheme.primary) },
                trailing = { MochiSwitch(checked = autoCache, onCheckedChange = onAutoCacheChange) }
            )
            MochiListRow(
                title = "切歌淡入淡出",
                subtitle = "歌曲首尾做淡入淡出过渡",
                leading = { MochiIcon("pulse", style = MochiIconStyle.Filled, tint = scheme.primary) },
                trailing = { MochiSwitch(checked = fadeEnabled, onCheckedChange = onFadeChange) }
            )
        }
    }
}

/**
 * 权限页不自动拉系统权限，只保留手动开启入口。
 *
 * 首次进入主页统一自动申请一次基础权限；之后真正用到播放通知、下载目录、
 * 桌面歌词等能力时，再到对应入口申请。用户也可以在这里主动逐项开启。
 */
@Composable
private fun PermissionsStep(
    notificationsGranted: Boolean,
    allFilesGranted: Boolean,
    batteryUnrestricted: Boolean,
    onRequestNotification: () -> Unit,
    onRequestAllFiles: () -> Unit,
    onRequestBattery: () -> Unit,
    onOpenDownloadPath: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    StepScaffold(
        icon = "lock-closed",
        title = "权限与目录",
        subtitle = "首次进入主页会统一自动申请一次；也可以在这里直接开启，之后只在功能用到时再申请。"
    ) {
        MochiListSection {
            PermissionRow(
                icon = "notifications",
                title = "通知",
                granted = notificationsGranted,
                subtitle = "播放控制与下载进度显示在通知栏",
                onClick = onRequestNotification
            )
            PermissionRow(
                icon = "folder-open",
                title = "存储 / 所有文件访问",
                granted = allFilesGranted,
                subtitle = "默认公共目录下载使用，自定义目录免申请",
                onClick = onRequestAllFiles
            )
            PermissionRow(
                icon = "battery-charging",
                title = "后台不被清理",
                granted = batteryUnrestricted,
                subtitle = "减少长时间后台播放被系统中断的情况",
                onClick = onRequestBattery
            )
            MochiListRow(
                title = "下载目录",
                subtitle = "默认 Download/jianyin，可指定其他文件夹",
                chevron = true,
                onClick = onOpenDownloadPath,
                leading = { MochiIcon("download", style = MochiIconStyle.Filled, tint = scheme.primary) }
            )
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = "蓝牙权限在连接耳机时由系统询问；悬浮窗权限仅在开启桌面歌词时使用。",
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant
        )
    }
}

/** 条款页：要点 + 两份可展开的全文 + 必须显式同意 */
@Composable
private fun PrivacyStep(
    consentAccepted: Boolean,
    onConsentChange: (Boolean) -> Unit,
    onOpenDocument: (PolicyDocument) -> Unit,
    onDecline: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    StepScaffold(
        icon = PolicyIcons.Shield,
        title = "隐私与条款",
        subtitle = "继续之前，请阅读并同意以下条款。TouRiMusic没有开发者服务器，也没有账号体系。"
    ) {
        FeatureRow(
            icon = PolicyIcons.Lock,
            title = "登录凭证仅保存在本机",
            subtitle = "加密存储，退出登录后立即清除，不上传"
        )
        FeatureRow(
            icon = PolicyIcons.Server,
            title = "歌单与播放记录不上传",
            subtitle = "保存在本机数据库，仅用于界面显示与统计"
        )
        FeatureRow(
            icon = PolicyIcons.Document,
            title = "仅崩溃信息会发送出去",
            subtitle = "由腾讯 Bugly 收集崩溃堆栈，不包含账号与歌单"
        )

        Spacer(Modifier.height(15.dp))

        MochiListSection {
            MochiListRow(
                title = PrivacyPolicyDocument.quotedTitle,
                subtitle = "版本 ${PrivacyPolicyDocument.version}.0 · ${PrivacyPolicyDocument.updatedAt} 更新",
                chevron = true,
                onClick = { onOpenDocument(PrivacyPolicyDocument) },
                leading = { MochiIcon(PolicyIcons.Shield, style = MochiIconStyle.Filled, tint = scheme.primary) }
            )
            MochiListRow(
                title = TermsDocument.quotedTitle,
                subtitle = "版本 ${TermsDocument.version}.0 · ${TermsDocument.updatedAt} 更新",
                chevron = true,
                onClick = { onOpenDocument(TermsDocument) },
                leading = { MochiIcon(PolicyIcons.Document, style = MochiIconStyle.Filled, tint = scheme.primary) }
            )
            MochiListRow(
                title = "我已阅读并同意上述条款",
                subtitle = "包含《隐私政策》与《用户协议》；如不同意，可选择退出应用",
                onClick = { onConsentChange(!consentAccepted) },
                leading = {
                    MochiIcon(
                        name = if (consentAccepted) "checkmark-circle" else PolicyIcons.Shield,
                        style = MochiIconStyle.Filled,
                        tint = if (consentAccepted) scheme.primary else scheme.onSurfaceVariant
                    )
                },
                trailing = {
                    MochiSwitch(checked = consentAccepted, onCheckedChange = onConsentChange)
                }
            )
        }

        Spacer(Modifier.height(10.dp))
        MochiButton(onClick = onDecline, style = MochiButtonStyle.Text) {
            Text(
                text = "不同意并退出",
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

/** 完成页：把刚才的选择摊开给用户看，然后收尾 */
@Composable
private fun DoneStep(summary: OnboardingSummary) {
    val scheme = MochiTheme.colorScheme
    val confettiColors = remember(scheme.primary) {
        listOf(
            scheme.primary,
            scheme.tertiary,
            scheme.secondary,
            scheme.primaryContainer,
            Color(0xFFFCE18A),
            Color(0xFF82ECFF)
        ).map { it.toArgb() }
    }
    val parties = remember(confettiColors) {
        listOf(
            Party(
                speed = 0f,
                maxSpeed = 15f,
                damping = 0.9f,
                angle = Angle.BOTTOM,
                spread = Spread.ROUND,
                colors = confettiColors,
                shapes = listOf(Shape.Square, Shape.Circle, Shape.Rectangle(0.2f)),
                emitter = Emitter(duration = 2, TimeUnit.SECONDS).perSecond(90),
                position = Position.Relative(0.0, 0.0).between(Position.Relative(1.0, 0.0))
            ),
            Party(
                speed = 10f,
                maxSpeed = 26f,
                damping = 0.9f,
                angle = Angle.RIGHT - 45,
                spread = 60,
                colors = confettiColors,
                shapes = listOf(Shape.Square, Shape.Circle),
                emitter = Emitter(duration = 2, TimeUnit.SECONDS).perSecond(70),
                position = Position.Relative(0.0, 1.0)
            )
        )
    }

    Box(Modifier.fillMaxSize()) {
        KonfettiView(modifier = Modifier.fillMaxSize(), parties = parties)

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(40.dp))
            OnboardIconTile(name = "checkmark-circle", size = 88.dp)
            Spacer(Modifier.height(22.dp))
            Text(
                text = "设置好了",
                style = MochiTheme.textStyles.largeTitle.copy(
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                ),
                color = scheme.onBackground
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "以上设置均可在设置页修改。",
                style = MochiTheme.textStyles.body.copy(textAlign = TextAlign.Center),
                color = scheme.onSurfaceVariant
            )

            Spacer(Modifier.height(26.dp))

            MochiListSection {
                MochiListRow(
                    title = "网易云账号",
                    value = if (summary.loggedIn) "已登录" else "未登录",
                    leading = {
                        MochiIcon(
                            name = "person-circle",
                            style = MochiIconStyle.Filled,
                            tint = if (summary.loggedIn) scheme.primary else scheme.onSurfaceVariant
                        )
                    }
                )
                MochiListRow(
                    title = "播放音质",
                    value = summary.playQualityLabel,
                    leading = { MochiIcon("musical-notes", style = MochiIconStyle.Filled, tint = scheme.primary) }
                )
                MochiListRow(
                    title = "外观",
                    value = summary.lookLabel,
                    leading = { MochiIcon("color-palette", style = MochiIconStyle.Filled, tint = scheme.primary) }
                )
                MochiListRow(
                    title = "已开启的播放习惯",
                    value = "${summary.habitCount} 项",
                    leading = { MochiIcon("options", style = MochiIconStyle.Filled, tint = scheme.primary) }
                )
            }

            if (!summary.loggedIn) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "当前未登录网易云。需要同步歌单时，可在设置 → 账号管理中登录。",
                    style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                    color = scheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(40.dp))
        }
    }
}

// ────────────────────────────── 零件 ──────────────────────────────

/**
 * 每一步的外壳：图标块 + 大标题 + 一句说明 + 内容。
 *
 * 图标统一实心、圆角、颜色取主题主色 —— 全页只有这一处图标风格，上下滑动时不会跳。
 */
@Composable
private fun StepScaffold(
    icon: String,
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MochiTheme.colorScheme

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        OnboardIconTile(name = icon)
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            style = MochiTheme.textStyles.largeTitle.copy(fontWeight = FontWeight.ExtraBold),
            color = scheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = subtitle,
            style = MochiTheme.textStyles.body,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(22.dp))

        content()
        Spacer(Modifier.height(28.dp))
    }
}

/** 图标块：G2 圆角方块 + 实心图标，颜色全部从主题来 */
@Composable
private fun OnboardIconTile(
    name: String,
    size: Dp = 64.dp
) {
    val scheme = MochiTheme.colorScheme
    Box(
        Modifier
            .size(size)
            .clip(MochiRoundedRectangle(size * 0.32f))
            .background(scheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) {
        MochiIcon(
            name = name,
            style = MochiIconStyle.Filled,
            tint = scheme.primary,
            size = size * 0.46f
        )
    }
}

/** 一行「图标 + 标题 + 说明」，欢迎页和登录页的卖点用它 */
@Composable
private fun FeatureRow(
    icon: String,
    title: String,
    subtitle: String
) {
    val scheme = MochiTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(MochiRoundedRectangle(13.dp))
                .background(scheme.primary.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center
        ) {
            MochiIcon(name = icon, style = MochiIconStyle.Filled, tint = scheme.primary, size = 20.dp)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold),
                color = scheme.onBackground
            )
            Text(
                text = subtitle,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

/** 小标题：分组上方那行字，字号和设置页一致 */
@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MochiTheme.textStyles.navTitle,
        color = MochiTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = MochiListDefaults.HeaderGap)
    )
}

/**
 * 未登录提示：登录页之后的几步，顶部一直挂一条，点一下回登录页。
 *
 * 放在根布局而不是每页里，是为了让它在滑动过程中位置和高度都不动 —— 翻页时提示跟着跳一下会很脏。
 */
@Composable
private fun LoginNudge(onGoLogin: () -> Unit) {
    val scheme = MochiTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MochiRoundedRectangle(18.dp))
            .background(scheme.tertiaryContainer.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onGoLogin
            )
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MochiIcon(name = "person-circle", style = MochiIconStyle.Filled, tint = scheme.onTertiaryContainer, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            text = "未登录网易云，暂时无法同步歌单",
            style = MochiTheme.textStyles.footnote,
            color = scheme.onTertiaryContainer,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "去登录",
            style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Bold),
            color = scheme.onTertiaryContainer
        )
    }
}

/** 权限行：用户主动点击时才触发申请或跳转系统设置。 */
@Composable
private fun PermissionRow(
    icon: String,
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    MochiListRow(
        title = title,
        subtitle = subtitle,
        onClick = onClick,
        leading = {
            MochiIcon(
                name = icon,
                style = MochiIconStyle.Filled,
                tint = if (granted) scheme.primary else scheme.onSurfaceVariant
            )
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (granted) {
                    MochiIcon("checkmark-circle", style = MochiIconStyle.Filled, tint = scheme.primary, size = 20.dp)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = if (granted) "已开启" else "去开启",
                    style = MochiTheme.textStyles.footnote.copy(
                        fontWeight = if (granted) FontWeight.Normal else FontWeight.Bold
                    ),
                    color = if (granted) scheme.onSurfaceVariant else scheme.primary
                )
            }
        }
    )
}

/** 底部：页点 + 上一步 / 继续 */
@Composable
private fun OnboardFooter(
    pagerState: PagerState,
    page: Int,
    enabled: Boolean,
    primaryLabel: String,
    primaryStyle: MochiButtonStyle,
    onBack: () -> Unit,
    onPrimary: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    val scope = rememberCoroutineScope()

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        MochiPageControl(
            pageCount = PAGE_COUNT,
            position = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
            onPageSelect = { target -> scope.launch { pagerState.animateScrollToPage(target) } },
            modifier = Modifier.align(Alignment.CenterHorizontally),
            maxVisible = PAGE_COUNT,
            colors = MochiPageControlDefaults.colors(
                active = scheme.primary,
                inactive = scheme.onSurfaceVariant.copy(alpha = 0.3f)
            )
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (page > PAGE_WELCOME) {
                MochiButton(onClick = onBack, style = MochiButtonStyle.Text) {
                    Text(
                        text = "上一步",
                        style = MochiTheme.textStyles.body,
                        color = scheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            MochiButton(
                onClick = onPrimary,
                enabled = enabled,
                modifier = Modifier
                    .height(52.dp)
                    .widthIn(min = 150.dp),
                style = primaryStyle
            ) {
                Text(
                    text = primaryLabel,
                    style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Bold),
                    color = if (primaryStyle == MochiButtonStyle.Filled) scheme.onPrimary else scheme.primary
                )
            }
        }
    }
}

/**
 * 进度条样式预览：四种画法各画各的，用主题色。
 *
 * 不引第三方组件，直接用 Canvas 画 —— 进度条本来就是几根线，
 * 这里的重点是让人在选之前看出「波形」和「波浪」的区别。
 */
@Composable
private fun ProgressStylePreview(
    style: String,
    modifier: Modifier = Modifier
) {
    val scheme = MochiTheme.colorScheme
    val active = scheme.primary
    val track = scheme.onSurfaceVariant.copy(alpha = 0.22f)
    val progress = 0.62f

    Canvas(modifier = modifier.height(40.dp)) {
        val w = size.width
        val h = size.height
        val cy = h / 2f
        when (style) {
            PROGRESS_ROUND -> {
                val barHeight = 10.dp.toPx()
                val radius = barHeight / 2f
                drawRoundRect(
                    color = track,
                    topLeft = Offset(0f, cy - radius),
                    size = Size(w, barHeight),
                    cornerRadius = CornerRadius(radius, radius)
                )
                drawRoundRect(
                    color = active,
                    topLeft = Offset(0f, cy - radius),
                    size = Size(w * progress, barHeight),
                    cornerRadius = CornerRadius(radius, radius)
                )
            }

            PROGRESS_AUDIO -> {
                val count = 34
                val gap = 2.dp.toPx()
                val barWidth = (w - gap * (count - 1)) / count
                for (i in 0 until count) {
                    // 固定的伪随机高度：同一个位置每次画出来一样，不会闪
                    val seed = ((i * 37) % 11) / 11f
                    val barHeight = (h * (0.28f + seed * 0.72f)).coerceAtMost(h)
                    val played = i.toFloat() / count <= progress
                    drawRoundRect(
                        color = if (played) active else track,
                        topLeft = Offset(i * (barWidth + gap), cy - barHeight / 2f),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }

            PROGRESS_WAVY -> {
                val path = Path()
                val playedPath = Path()
                val amplitude = h * 0.22f
                val steps = 64
                for (i in 0..steps) {
                    val x = w * i / steps
                    val y = cy + amplitude * kotlin.math.sin(i / steps.toFloat() * 6.2f * 1.5f)
                    if (i == 0) {
                        path.moveTo(x, y)
                        playedPath.moveTo(x, y)
                    } else {
                        path.lineTo(x, y)
                        if (x <= w * progress) playedPath.lineTo(x, y)
                    }
                }
                drawPath(path, track, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                drawPath(playedPath, active, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }

            else -> {
                drawRoundRect(
                    color = track,
                    topLeft = Offset(0f, cy - 2.dp.toPx()),
                    size = Size(w, 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
                drawRoundRect(
                    color = active,
                    topLeft = Offset(0f, cy - 2.dp.toPx()),
                    size = Size(w * progress, 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
                drawCircle(
                    color = active,
                    radius = 7.dp.toPx(),
                    center = Offset(w * progress, cy)
                )
                drawCircle(
                    color = scheme.surface,
                    radius = 3.dp.toPx(),
                    center = Offset(w * progress, cy)
                )
            }
        }
    }
}

// ────────────────────────────── 数据与小工具 ──────────────────────────────

/** 完成页摊开的四条摘要 */
private data class OnboardingSummary(
    val loggedIn: Boolean,
    val playQualityLabel: String,
    val lookLabel: String,
    val habitCount: Int
)

private const val PROGRESS_DEFAULT = "DEFAULT"
private const val PROGRESS_ROUND = "ROUND"
private const val PROGRESS_AUDIO = "AUDIO"
private const val PROGRESS_WAVY = "WAVY"

private val progressStyleOptions = listOf(
    PROGRESS_DEFAULT to "默认",
    PROGRESS_ROUND to "圆条",
    PROGRESS_AUDIO to "波形",
    PROGRESS_WAVY to "波浪"
)

/** 引导页给的四个档位，够覆盖常见需求；更细的档位去设置页挑 */
private val onboardingQualities = listOf("standard", "higher", "exhigh", "lossless")

private fun qualityIndex(level: String): Int =
    onboardingQualities.indexOf(level).takeIf { it >= 0 } ?: 2

private fun qualityKey(index: Int): String =
    onboardingQualities.getOrElse(index) { "exhigh" }

private fun qualityLabel(level: String): String = when (level) {
    "standard" -> "标准"
    "higher" -> "较高"
    "exhigh" -> "极高"
    "lossless" -> "无损"
    "hires" -> "Hi-Res"
    "jyeffect" -> "高清环绕"
    "sky" -> "沉浸环绕"
    "jymaster" -> "母带"
    else -> level
}

private fun themeSourceLabel(source: Int): String = when (source) {
    1 -> "按壁纸配色"
    2 -> "跟随专辑封面"
    3 -> "自选的内置色"
    else -> "内置配色"
}

private fun lookLabel(darkMode: Int, themeSource: Int): String {
    val mode = when (darkMode) {
        1 -> "浅色"
        2 -> "深色"
        else -> "跟随系统"
    }
    return "$mode · ${themeSourceLabel(themeSource)}"
}

private const val PLAYER_PREFS = "music_player_prefs"
private const val KEY_PROGRESS_STYLE = "progress_bar_style"

private fun readProgressStyle(context: Context): String {
    val saved = context.getSharedPreferences(PLAYER_PREFS, Context.MODE_PRIVATE)
        .getString(KEY_PROGRESS_STYLE, PROGRESS_AUDIO)
    return if (progressStyleOptions.any { it.first == saved }) saved!! else PROGRESS_AUDIO
}

private fun writeProgressStyle(context: Context, style: String) {
    context.getSharedPreferences(PLAYER_PREFS, Context.MODE_PRIVATE)
        .edit().putString(KEY_PROGRESS_STYLE, style).apply()
}

private fun hasNotificationPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

private fun hasManageStorageAccess(): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        true
    }

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return powerManager.isIgnoringBatteryOptimizations(context.packageName)
}
