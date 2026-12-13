package com.qian.jianyin

import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.rememberMochiNavigator

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.compose.rememberAsyncImagePainter
import coil.decode.GifDecoder
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.qian.jianyin.CacheManager
import com.qian.jianyin.DownloadSettingsStore
import com.qian.jianyin.FirstDayDialog
import com.qian.jianyin.HomePlaylistInfo
import com.qian.jianyin.OnboardingManager
import com.qian.jianyin.OnboardingScreen
import com.qian.jianyin.PermissionCheck
import com.qian.jianyin.PermissionManager
import com.qian.jianyin.PlaybackNotificationPermissionCheck
import com.qian.jianyin.PlaybackSettingsStore
import com.qian.jianyin.PlaylistDataStore
import com.qian.jianyin.PlaylistQueueItem
import com.qian.jianyin.PlaylistSyncManager
import com.qian.jianyin.ProgressBarStyle
import com.qian.jianyin.SongSource
import com.qian.jianyin.UserSyncedPlaylist
import com.qian.jianyin.VersionChecker
import com.qian.jianyin.VersionUpdate
import com.qian.jianyin.VersionUpdateDialog
import com.qian.jianyin.bili.BiliWebLoginHelper
import com.qian.jianyin.netease.NeteaseAlbumDetail
import com.qian.jianyin.netease.NeteaseArtistDetail
import com.qian.jianyin.netease.NeteaseSongSearchResult
import com.qian.jianyin.netease.api.NeteaseApiService
import com.qian.jianyin.playback.AudioPlaybackService
import com.qian.jianyin.playback.DesktopLyricService
import com.qian.jianyin.playback.DesktopLyricSettings
import com.qian.jianyin.ui.JianYinTheme
import com.qian.jianyin.ui.components.CrossfadeCover
import com.qian.jianyin.ui.components.CirroPlayerMotion
import com.qian.jianyin.ui.components.MorphingPlayPauseButton
import com.qian.jianyin.ui.components.rememberCoverPlaceholderPainter
import com.qian.jianyin.ui.components.rememberCoverPainterCache
import com.qian.jianyin.ui.shapes.PlayButtonShape
import com.qian.jianyin.ui.view.ShaderBackground
import com.qian.jianyin.util.VibrationManager
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import java.io.File
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiTabBar
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.defaultTextStyles




@UnstableApi

/**
 * 导航项数据类
 * 用于底部导航栏的导航项
 * @property label 导航项标签
 * @property selectedIcon 选中状态的图标
 * @property unselectedIcon 未选中状态的图标
 */
data class NavItem(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

/**
 * 启动统一的音频播放服务
 * 不再需要单独的保活 Worker —— 前台服务本身就提供了保活能力
 * @param context 上下文
 */
private fun startAudioPlaybackService(context: Context) {
    try {
        val intent = Intent(context, AudioPlaybackService::class.java)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        Log.d("MainActivity", "音频播放服务已启动")
    } catch (e: Exception) {
        Log.e("MainActivity", "启动音频播放服务失败", e)
    }
}

/**
 * 主活动类
 * 应用的入口点，负责初始化和 UI 渲染
 */
class MainActivity : ComponentActivity() {
    // 用于存储文件夹选择的结果
    var folderUriCallback: ((Uri) -> Unit)? = null
    // 用于存储下载路径选择的结果（SAF授权）
    var downloadPathCallback: ((Uri) -> Unit)? = null
    // 用于存储 ViewModel 引用，以便在 onActivityResult 中使用
    private var viewModel: MusicViewModel? = null
    // 待处理的音频 URI（viewModel 初始化前收到）
    private var pendingAudioUri: Uri? = null
    // 引导页里登录了网易云：那时 ViewModel 还没建，歌单同步等它起来再补一次
    private var pendingNeteaseSyncAfterOnboarding = false
    // 用于 B 站登录的 ActivityResultLauncher
    private lateinit var biliLoginLauncher: androidx.activity.result.ActivityResultLauncher<android.content.Intent>
    // 用于网易云登录的 ActivityResultLauncher
    private lateinit var neteaseLoginLauncher: androidx.activity.result.ActivityResultLauncher<android.content.Intent>

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: android.content.Intent) {
        if (intent.action == android.content.Intent.ACTION_VIEW) {
            val uri = intent.data
            if (uri != null) {
                Log.d("MainActivity", "handleIntent: 收到音频文件 intent: $uri")
                // 无论是否设置为默认播放器，都处理外部打开请求
                // 用户从文件管理器选择用本应用打开，就应该播放
                if (viewModel != null) {
                    viewModel?.playExternalAudio(uri)
                } else {
                    pendingAudioUri = uri
                }
            }
        }
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                moveTaskToBack(true)
            }
        })
        enableEdgeToEdge()

        // 记录应用启动（用户统计）
        val userStats = UserStatsManager(this)
        userStats.recordAppOpen()
        val isFirstDay = userStats.isFirstDay() && !userStats.isMilestoneShown("first_day")
        val consecutiveDays = userStats.getConsecutiveDays()
        val isWeekMilestone = consecutiveDays == 7 && !userStats.isMilestoneShown("week")
        val isMonthMilestone = consecutiveDays == 30 && !userStats.isMilestoneShown("month")
        val isYearMilestone = consecutiveDays == 365 && !userStats.isMilestoneShown("year")
        
        // 初始化网易云 API
        com.qian.jianyin.netease.api.NeteaseApiService.init(this)
        
        // 初始化 B 站登录的 ActivityResultLauncher
        biliLoginLauncher = registerForActivityResult(
            object : androidx.activity.result.contract.ActivityResultContract<android.content.Intent, String?>() {
                override fun createIntent(context: android.content.Context, input: android.content.Intent): android.content.Intent {
                    return input
                }

                override fun parseResult(resultCode: Int, intent: android.content.Intent?): String? {
                    if (resultCode == android.app.Activity.RESULT_OK) {
                        val cookieJson = intent?.getStringExtra(com.qian.jianyin.bili.BiliWebLoginHelper.Companion.RESULT_COOKIE)
                        Log.d("BiliLogin", "parseResult: 收到Cookie JSON: $cookieJson")
                        return cookieJson
                    }
                    Log.d("BiliLogin", "parseResult: 登录失败，resultCode: $resultCode")
                    return null
                }
            }
        ) { json ->
            Log.d("BiliLogin", "回调: 收到JSON: $json")
            if (json != null) {
                try {
                    val biliApi = com.qian.jianyin.bili.BiliApi.getInstance(this)
                    Log.d("BiliLogin", "回调: 调用saveCookiesFromJson")
                    val saved = biliApi.saveCookiesFromJson(json)
                    Log.d("BiliLogin", "回调: saveCookiesFromJson结果: $saved")
                    if (saved) {
                            android.widget.Toast.makeText(
                                this,
                                "登录成功",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                            lifecycleScope.launch {
                                Log.d("BiliLogin", "回调: 验证登录状态")
                                val loginValid = viewModel?.validateBiliLogin()
                                if (loginValid == true) {
                                    Log.d("BiliLogin", "回调: 开始同步 B 站歌单")
                                    val playlists = viewModel?.syncBiliPlaylists()
                                    if (playlists != null && playlists.isNotEmpty()) {
                                        Log.d("BiliLogin", "回调: 同步到 ${playlists.size} 个 B 站收藏")
                                        android.widget.Toast.makeText(
                                            this@MainActivity,
                                            "已获取到 ${playlists.size} 个收藏",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                        // 触发歌单更新，通知 UI 刷新
                                        viewModel?.playlistUpdateTrigger?.intValue = (viewModel?.playlistUpdateTrigger?.intValue ?: 0) + 1
                                    } else {
                                        Log.d("BiliLogin", "回调: 未同步到 B 站收藏")
                                        android.widget.Toast.makeText(
                                            this@MainActivity,
                                            "未获取到收藏",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        } else {
                            android.widget.Toast.makeText(
                                this,
                                "保存登录信息失败",
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                } catch (e: Exception) {
                    Log.e("BiliLogin", "回调: 保存Cookie时发生异常", e)
                    android.widget.Toast.makeText(
                        this,
                        "保存登录信息失败: ${e.message}",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            } else {
                Log.d("BiliLogin", "回调: 收到null JSON")
            }
        }

        // 初始化网易云登录的 ActivityResultLauncher
        neteaseLoginLauncher = registerForActivityResult(
            object : androidx.activity.result.contract.ActivityResultContract<android.content.Intent, String?>() {
                override fun createIntent(context: android.content.Context, input: android.content.Intent): android.content.Intent {
                    return input
                }

                override fun parseResult(resultCode: Int, intent: android.content.Intent?): String? {
                    if (resultCode == android.app.Activity.RESULT_OK) {
                        val cookieJson = intent?.getStringExtra(com.qian.jianyin.netease.NeteaseWebLoginActivity.RESULT_COOKIE_MAP_JSON)
                        Log.d("NeteaseLogin", "parseResult: 收到Cookie JSON: $cookieJson")
                        return cookieJson
                    }
                    Log.d("NeteaseLogin", "parseResult: 登录失败，resultCode: $resultCode")
                    return null
                }
            }
        ) { json ->
            Log.d("NeteaseLogin", "回调: 收到JSON: $json")
            if (json != null) {
                try {
                    val cookieMap = org.json.JSONObject(json)
                    val cookies = mutableMapOf<String, String>()
                    val keys = cookieMap.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        cookies[key] = cookieMap.getString(key)
                    }
                    val ok = com.qian.jianyin.netease.api.NeteaseApiService.setCookies(cookies)
                    if (ok) {
                        android.widget.Toast.makeText(this, "网易云登录成功", android.widget.Toast.LENGTH_SHORT).show()
                        lifecycleScope.launch {
                            Log.d("NeteaseLogin", "开始同步网易云歌单")
                            val synced = viewModel?.syncNeteaseUserPlaylists()
                            val merged = viewModel?.lastFavoritesMergeCount?.intValue ?: 0
                            val msg = when {
                                synced == null -> "同步失败"
                                merged > 0 -> "已同步 ${merged} 首"
                                else -> "同步完成"
                            }
                            android.widget.Toast.makeText(
                                this@MainActivity,
                                msg,
                                android.widget.Toast.LENGTH_SHORT
                            ).show()
                        }
                    } else {
                        android.widget.Toast.makeText(this, "Cookie 验证失败，请重新登录", android.widget.Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Log.e("NeteaseLogin", "回调: 保存Cookie时发生异常", e)
                    android.widget.Toast.makeText(
                        this,
                        "保存登录信息失败: ${e.message}",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            } else {
                Log.d("NeteaseLogin", "回调: 收到null JSON")
            }
        }
        
        // 初始化 Coil ImageLoader 以支持 GIF
        val imageLoader = coil.ImageLoader.Builder(this)
            .components {
                add(coil.decode.GifDecoder.Factory())
            }
            // 图片内存缓存按字节封顶。默认是堆上限的 25%，叠加 GIF 帧缓存后，
            // 长时间刷歌单会留下几百 MB 位图（像素在 native heap），
            // 用不到的时候照样被压进 zram，还拖累整个进程的内存水位。
            .memoryCache {
                coil.memory.MemoryCache.Builder(this)
                    .maxSizeBytes(24 * 1024 * 1024)
                    .build()
            }
            .build()
        coil.Coil.setImageLoader(imageLoader)
        
        // MediaSessionManager 由 MusicViewModel 初始化，回调在 setContent 内部设置
        startAudioPlaybackService(this)
        
        // 旧版公共下载目录缓存迁移到应用私有目录（内部已切 IO 线程）
        lifecycleScope.launch {
            CacheManager.migrateLegacyCache(this@MainActivity)
        }

        handleIntent(intent)

        setContent {
            val context = LocalContext.current
            DownloadSettingsStore.initDarkMode(context)
            DownloadSettingsStore.initFadeEnabled(context)
            DownloadSettingsStore.initFadeCurve(context)
            DownloadSettingsStore.initThemeSource(context)
            DownloadSettingsStore.initSeedColor(context)
            DownloadSettingsStore.initVibrationEnabled(context)
            val onboardingManager = remember { OnboardingManager(context) }
            val isFirstLaunch = remember { mutableStateOf(onboardingManager.isFirstLaunch()) }

            // 调试用：不是首次启动也想看引导，就带参数启动（参数值是起始页 0–7）
            //   adb shell am start -n com.qian.jianyin/.MainActivity --es onboarding 0
            val debugOnboardingPage = if (com.qian.jianyin.BuildConfig.DEBUG) {
                (context as? android.app.Activity)?.intent
                    ?.getStringExtra("onboarding")
                    ?.toIntOrNull()
                    ?.coerceIn(0, 7)
            } else {
                null
            }
            
            // 版本更新相关状态
            val showVersionUpdateDialog = remember { mutableStateOf(false) }
            val versionUpdate = remember { mutableStateOf<VersionUpdate?>(null) }
            
            // 第一天弹窗状态
            val showFirstDayDialog = remember { mutableStateOf(isFirstDay) }
            
            // 连续一周弹窗状态
            val showWeekDialog = remember { mutableStateOf(isWeekMilestone) }
            
            // 连续一月弹窗状态
            val showMonthDialog = remember { mutableStateOf(isMonthMilestone) }
            
            // 连续一年弹窗状态
            val showYearDialog = remember { mutableStateOf(isYearMilestone) }
            
            JianYinTheme {
                // 首次启动走完整引导；条款升版的老用户只补「确认条款」那一步，不再重复问音质 / 主题
                val needsOnboarding = remember {
                    mutableStateOf(
                        debugOnboardingPage != null ||
                            onboardingManager.isFirstLaunch() ||
                            onboardingManager.needsPolicyConsent()
                    )
                }
                if (needsOnboarding.value) {
                    OnboardingScreen(
                        onComplete = {
                            onboardingManager.markAsCompleted()
                            pendingNeteaseSyncAfterOnboarding =
                                com.qian.jianyin.netease.api.NeteaseApiService.isLoggedIn
                            isFirstLaunch.value = false
                            needsOnboarding.value = false
                        },
                        startPage = when {
                            debugOnboardingPage != null -> debugOnboardingPage
                            onboardingManager.isFirstLaunch() -> 0
                            else -> OnboardingManager.PAGE_PRIVACY
                        },
                        onNeteaseLogin = { startNeteaseLogin() }
                    )
                } else {
                    val vm: MusicViewModel = viewModel() // 获取 ViewModel 实例
                    // 保存 ViewModel 引用到成员变量
                    viewModel = vm

                    // 引导阶段登录的网易云：这里补一次歌单同步，登录完回来就能看到自己的歌单
                    LaunchedEffect(Unit) {
                        if (pendingNeteaseSyncAfterOnboarding &&
                            com.qian.jianyin.netease.api.NeteaseApiService.isLoggedIn
                        ) {
                            pendingNeteaseSyncAfterOnboarding = false
                            val synced = vm.syncNeteaseUserPlaylists()
                            if ((synced?.size ?: 0) > 0) {
                                Log.d("Onboarding", "引导登录后同步到 ${synced?.size} 个歌单")
                            }
                        }
                    }

    // 处理待播放的音频 URI
                    LaunchedEffect(Unit) {
                        pendingAudioUri?.let { uri ->
                            Log.d("MainActivity", "处理待播放音频: $uri")
                            vm.playExternalAudio(uri)
                            pendingAudioUri = null
                        }
                    }

                    // 在这里设置 MediaSessionManager 的回调
                    val mediaSessionManager = remember { MediaSessionManager.getInstance(context) }
                    
                    DisposableEffect(vm) {
                        val token = mediaSessionManager.attachControlCallback(object : MediaSessionManager.MediaControlCallback {
                            override fun onPlay() {
                                Log.d("MediaSession", "回调: 播放")
                                vm.play()
                            }
                            override fun onPause() {
                                Log.d("MediaSession", "回调: 暂停")
                                vm.pause()
                            }
                            override fun onNext() {
                                Log.d("MediaSession", "回调: 下一首")
                                vm.nextSong()
                            }
                            override fun onPrevious() {
                                Log.d("MediaSession", "回调: 上一首")
                                vm.previousSong()
                            }
                            override fun onStop() {
                                Log.d("MediaSession", "回调: 停止")
                                vm.pause()
                            }
                            override fun onSeekTo(position: Long) {
                                Log.d("MediaSession", "回调: 跳转到 $position")
                                vm.seekTo(position)
                            }
                        })
                        onDispose {
                            mediaSessionManager.detachControlCallback(token)
                        }
                    }
                    
                    // 版本检查
                    LaunchedEffect(Unit) {
                        // 调试用假数据：adb shell am start -n com.qian.jianyin/.MainActivity --es demo_update 1
                        // 直接看更新提示弹窗的样式，不去打 GitHub
                        val demoTag = if (com.qian.jianyin.BuildConfig.DEBUG) {
                            (context as? android.app.Activity)?.intent?.getStringExtra("demo_update")
                        } else {
                            null
                        }
                        if (demoTag != null) {
                            versionUpdate.value = VersionUpdate(
                                versionCode = 999,
                                versionName = "6.2.0-demo",
                                updateLog = "资料库页上线：我喜欢的 / 播放列表 / bilibili 三个入口，" +
                                    "最近最爱按播放次数摊开。\n" +
                                    "设置页整页改用 mochi 组件，账号管理、全屏播放器、音质都拆成二级页。\n" +
                                    "弹窗统一换成 mochi 的玻璃面板，下载位置与备份恢复同上。",
                                downloadUrl = "https://github.com/qianqianhhh3/jianyin/releases"
                            )
                            showVersionUpdateDialog.value = true
                            return@LaunchedEffect
                        }
                        val versionChecker = VersionChecker(context)
                        val update = versionChecker.checkForUpdates()
                        if (update != null) {
                            versionUpdate.value = update
                            showVersionUpdateDialog.value = true
                        }
                    }
                    
                    MainScreenFramework(vm)
                    
                    // 版本更新弹窗
                    VersionUpdateDialog(
                        isVisible = showVersionUpdateDialog.value,
                        versionUpdate = versionUpdate.value,
                        onDismissRequest = {
                            showVersionUpdateDialog.value = false
                        }
                    )
                    
                    // 第一天弹窗
                    FirstDayDialog(
                        isVisible = showFirstDayDialog.value,
                        onDismissRequest = {
                            showFirstDayDialog.value = false
                            userStats.markMilestoneShown("first_day")
                        }
                    )
                    
                    // 连续一周弹窗
                    FirstDayDialog(
                        isVisible = showWeekDialog.value,
                        title = "连续启动一周",
                        content = "你已经连续启动一周了！good",
                        onDismissRequest = {
                            showWeekDialog.value = false
                            userStats.markMilestoneShown("week")
                        }
                    )
                    
                    // 连续一月弹窗
                    FirstDayDialog(
                        isVisible = showMonthDialog.value,
                        title = "连续启动一个月",
                        content = "你已经连续启动一个月了！坚持就是胜利",
                        onDismissRequest = {
                            showMonthDialog.value = false
                            userStats.markMilestoneShown("month")
                        }
                    )
                    
                    // 连续一年弹窗
                    FirstDayDialog(
                        isVisible = showYearDialog.value,
                        title = "连续启动一年",
                        content = "你已经连续启动一年了！太强了",
                        onDismissRequest = {
                            showYearDialog.value = false
                            userStats.markMilestoneShown("year")
                        }
                    )
                }
            }
        }
    }
    
    // 处理活动结果，特别是文件夹选择器的结果
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1001 && resultCode == RESULT_OK) {
            data?.data?.let {
                folderUriCallback?.invoke(it)
            }
        } else if (requestCode == 1002 && resultCode == RESULT_OK) {
            data?.data?.let {lrcUri ->
                // 读取 LRC 文件内容
                contentResolver.openInputStream(lrcUri)?.use {inputStream ->
                    val lrcContent = inputStream.bufferedReader().use { it.readText() }
                    // 将 LRC 内容传递给音乐播放器
                    viewModel?.setLyrics(lrcContent)
                    // 持久化保存歌词
                    viewModel?.currentSong?.value?.url?.let { songUrl ->
                        SongCustomDataStore.saveLyrics(this, songUrl, lrcContent)
                    }
                    Toast.makeText(this, "已加载歌词文件", Toast.LENGTH_SHORT).show()
                }
            }
        } else if (requestCode == 1003 && resultCode == RESULT_OK) {
            data?.data?.let {coverUri ->
                // 方案B：拷贝文件到App私有目录（更稳妥）
                val contentResolver = applicationContext.contentResolver
                val inputStream = contentResolver.openInputStream(coverUri)
                if (inputStream != null) {
                    try {
                        // 创建封面存储目录
                        val coverDir = File(filesDir, "custom_covers")
                        if (!coverDir.exists()) {
                            coverDir.mkdirs()
                        }
                        // 生成唯一的文件名
                        val songUrl = viewModel?.currentSong?.value?.url ?: ""
                        val fileName = "cover_${songUrl.hashCode()}_${System.currentTimeMillis()}.jpg"
                        val coverFile = File(coverDir, fileName)
                        // 拷贝文件
                        inputStream.use { input ->
                            coverFile.outputStream().use { output ->
                                input.copyTo(output)
                            }
                        }
                        val finalPath = coverFile.absolutePath
                        // 保存并更新
                        viewModel?.currentSong?.value?.url?.let { songUrl ->
                            SongCustomDataStore.saveCover(this, songUrl, finalPath)
                        }
                        viewModel?.setCover(finalPath)
                        Toast.makeText(this, "已加载封面", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Log.e("MainActivity", "保存封面失败", e)
                        Toast.makeText(this, "保存封面失败", Toast.LENGTH_SHORT).show()
                    } finally {
                        inputStream.close()
                    }
                }
            }
        } else if (requestCode == 1004 && resultCode == RESULT_OK) {
            // SAF下载路径选择
            data?.data?.let {uri ->
                // 持久化授权
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                downloadPathCallback?.invoke(uri)
            }
        }
    }
    
    // 启动 B 站登录
    fun startBiliLogin() {
        BiliWebLoginHelper.startLoginWithExistingLauncher(this, biliLoginLauncher)
    }

    // 启动网易云登录
    fun startNeteaseLogin() {
        val intent = android.content.Intent(this, com.qian.jianyin.netease.NeteaseWebLoginActivity::class.java)
        neteaseLoginLauncher.launch(intent)
    }
    
    private val requestOverlayPermissionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
        val granted = checkOverlayPermission()
        Log.d("DesktopLyric", "requestOverlayPermission result: isGranted=$granted")
        if (granted) {
            Log.d("DesktopLyric", "Permission granted, starting lyric service")
            startDesktopLyricService()
            overlayPermissionCallback?.invoke(true)
        } else {
            Log.d("DesktopLyric", "Permission denied")
            overlayPermissionCallback?.invoke(false)
        }
    }
    
    // 悬浮窗权限请求回调
    private var overlayPermissionCallback: ((Boolean) -> Unit)? = null
    
    /**
     * 请求悬浮窗权限（带回调）
     */
    fun requestOverlayPermission(callback: (Boolean) -> Unit) {
        overlayPermissionCallback = callback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!checkOverlayPermission()) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                requestOverlayPermissionLauncher.launch(intent)
            } else {
                callback(true)
            }
        } else {
            callback(true)
        }
    }
    
    /**
     * 启动桌面歌词服务
     */
    fun startDesktopLyricService() {
        Log.d("DesktopLyric", "startDesktopLyricService called")
        try {
            startService(Intent(this, DesktopLyricService::class.java))
            Log.d("DesktopLyric", "Service started successfully")
            
            // 立即更新歌词
            val lyrics = viewModel?.currentLrc
            val index = viewModel?.currentLineIndex?.intValue ?: 0
            Log.d("DesktopLyric", "Updating lyric: lyrics.size=${lyrics?.size ?: 0}, index=$index")
            lyrics?.let {
                DesktopLyricService.updateLyric(it, index)
            }
            // 补一次封面：自动取色需要知道当前这首长什么样
            DesktopLyricService.updateSongCover(viewModel?.currentSong?.value?.pic)
        } catch (e: Exception) {
            Log.e("DesktopLyric", "启动桌面歌词服务失败", e)
            Toast.makeText(this, "启动桌面歌词失败", Toast.LENGTH_SHORT).show()
        }
    }
    
    /**
     * 停止桌面歌词服务
     */
    fun stopDesktopLyricService() {
        try {
            stopService(Intent(this, DesktopLyricService::class.java))
        } catch (e: Exception) {
            Log.e("MainActivity", "停止桌面歌词服务失败", e)
        }
    }
    
    /**
     * 检查悬浮窗权限
     */
    fun checkOverlayPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            android.provider.Settings.canDrawOverlays(this)
        } else {
            true
        }
    }

}

/**
 * 切换桌面歌词开关
 */
fun toggleDesktopLyric(
    context: Context,
    vm: MusicViewModel,
    isEnabled: androidx.compose.runtime.MutableState<Boolean>
) {
    Log.d("DesktopLyric", "toggleDesktopLyric called, current state: ${isEnabled.value}")
    
    if (isEnabled.value) {
        // 关闭桌面歌词
        Log.d("DesktopLyric", "Closing desktop lyric")
        (context as? MainActivity)?.stopDesktopLyricService()
        isEnabled.value = false
        Toast.makeText(context, "已关闭桌面歌词", Toast.LENGTH_SHORT).show()
        Log.d("DesktopLyric", "Desktop lyric closed")
    } else {
        // 开启桌面歌词
        Log.d("DesktopLyric", "Opening desktop lyric")
        if (context is MainActivity) {
            Log.d("DesktopLyric", "Checking overlay permission...")
            context.requestOverlayPermission { granted ->
                Log.d("DesktopLyric", "Permission result: $granted")
                if (granted) {
                    context.startDesktopLyricService()
                    isEnabled.value = true
                    // 立即更新歌词
                    DesktopLyricService.updateLyric(vm.currentLrc, vm.currentLineIndex.intValue)
                    Toast.makeText(context, "已开启桌面歌词", Toast.LENGTH_SHORT).show()
                    Log.d("DesktopLyric", "Desktop lyric opened successfully")
                } else {
                    Log.d("DesktopLyric", "Permission denied, cannot open lyric")
                }
            }
        } else {
            Log.d("DesktopLyric", "Context is not MainActivity")
        }
    }
}

/**
 * 音乐进度滑块
 * 用于显示和控制音乐播放进度
 * @param vm 音乐视图模型
 * @param style 样式参数，默认为 0
 */
@Composable
fun MusicSlider(vm: MusicViewModel) {
    // 进度条只在播放页可见时才值得 250ms 的位置快照；离开页面这里一撤，
    // ViewModel 的 ticker 立刻退回 1s，后台放歌不再空转主线程。
    DisposableEffect(Unit) {
        vm.attachPositionConsumer()
        onDispose { vm.detachPositionConsumer() }
    }

    val pos = vm.currentPosition.longValue.toFloat()
    val total = vm.totalDuration.longValue.coerceAtLeast(1L).toFloat()
    val colorScheme = MaterialTheme.colorScheme
    val primaryColor = colorScheme.primary
    val progress = (pos / total).coerceIn(0f, 1f)
    
    when (vm.progressBarStyle.value) {
        ProgressBarStyle.DEFAULT -> {
            // 默认样式
            Slider(
                value = pos.coerceIn(0f, total),
                onValueChange = { vm.seekTo(it.toLong()) },
                valueRange = 0f..total,
                colors = SliderDefaults.colors(
                    thumbColor = primaryColor,
                    activeTrackColor = primaryColor,
                    inactiveTrackColor = primaryColor.copy(alpha = 0.3f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        ProgressBarStyle.ROUND -> {
            // 圆条样式
            Slider(
                value = pos.coerceIn(0f, total),
                onValueChange = { vm.seekTo(it.toLong()) },
                valueRange = 0f..total,
                colors = SliderDefaults.colors(
                    thumbColor = primaryColor,
                    activeTrackColor = primaryColor,
                    inactiveTrackColor = primaryColor.copy(alpha = 0.3f)
                ),
                modifier = Modifier.fillMaxWidth().height(8.dp)
            )
        }
        ProgressBarStyle.WAVY -> {
            // 流动波浪样式：已播放段是一条向前滚动的波浪，暂停/拖动时收平
            WavyProgressSlider(vm)
        }
        ProgressBarStyle.AUDIO -> {
            // 音频波形：DJ 那种整段波形，已播放部分点亮，未播放压暗；高度平滑不噪
            val barCount = 56
            val songKey = vm.currentSong.value?.id.orEmpty() + vm.currentSong.value?.name.orEmpty()
            val heights = remember(songKey) {
                val rnd = java.util.Random(songKey.hashCode().toLong())
                val raw = FloatArray(barCount) { 0.22f + rnd.nextFloat() * 0.78f }
                // 相邻三点加权，去掉锯齿，看着像真波形的包络
                FloatArray(barCount) { i ->
                    val a = raw[(i - 1 + barCount) % barCount]
                    val b = raw[i]
                    val c = raw[(i + 1) % barCount]
                    ((a + b * 2f + c) / 4f).coerceIn(0.16f, 1f)
                }
            }
            val transition = rememberInfiniteTransition(label = "wave")
            val beat by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(2600, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "beat"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 0 until barCount) {
                        val played = (i + 0.5f) / barCount <= progress
                        // 低幅呼吸：播放时才轻轻起伏，拖动/暂停时不动
                        val breathe = if (vm.isPlaying.value) {
                            1f + 0.07f * kotlin.math.sin((beat + i / barCount.toFloat()) * Math.PI.toFloat() * 2f)
                        } else 1f
                        val fraction = (heights[i] * (if (played) 1f else 0.6f) * breathe).coerceIn(0.1f, 1f)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(fraction)
                                .clip(RoundedCornerShape(1.5.dp))
                                .background(
                                    if (played) primaryColor
                                    else primaryColor.copy(alpha = 0.24f)
                                )
                        )
                    }
                }
                // 点哪跳哪，拖也行
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(total) {
                            detectTapGestures { offset ->
                                val clickProgress = (offset.x / size.width).coerceIn(0f, 1f)
                                vm.seekTo((clickProgress * total).toLong())
                            }
                        }
                        .pointerInput(total) {
                            detectDragGestures { change, _ ->
                                val dragProgress = (change.position.x / size.width).coerceIn(0f, 1f)
                                vm.seekTo((dragProgress * total).toLong())
                            }
                        }
                )
            }
        }
    }
}

/**
 * 进度条样式选项行
 * 左侧样式预览、中间名称、右侧单选指示，选中时用主色容器高亮
 */
@Composable
private fun ProgressStyleOption(
    title: String,
    style: ProgressBarStyle,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onSelect)
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                else Color.Transparent
            )
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ProgressStylePreview(style = style, selected = selected)
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        RadioButton(
            selected = selected,
            onClick = onSelect,
            colors = RadioButtonDefaults.colors(
                selectedColor = MaterialTheme.colorScheme.primary,
                unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

/**
 * 播放列表页
 * 参考 Cirro 的队列面板：分「播放历史」与「继续播放」两段，当前曲的封面右下角叠播放跳动条，
 * 不显示序号；整页只占据播放器的歌词位置，背景与底部控件保持原样
 */
@Composable
private fun QueuePage(vm: MusicViewModel) {
    // 队列是 SnapshotStateList，这里直接读它：删一项、拖一下都立刻重组，不能再 remember 缓存成快照
    val queue = vm.playQueue
    val current = vm.currentSong.value
    val currentIndex = if (current == null) -1 else queue.indexOfFirst { it == current }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 历史按播放先后排：越早的越靠上，上一个播过的紧挨当前曲、在历史段最下面
    val historyCount = currentIndex.coerceAtLeast(0)
    val upcomingStart = if (currentIndex < 0) 0 else currentIndex
    val keys = queueKeys(queue)

    // 长按拖动排序：只在「继续播放」段生效（历史段的顺序是既定播放记录，不参与重排）
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragIndex by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragStepPx by remember { mutableFloatStateOf(0f) }

    fun rowKey(songKey: String) = "queue_$songKey"

    fun startDrag(songKey: String) {
        // 列表还在自己滚（手指刚滑完、或者在惯性里）时不进拖动，避免滑动被误判成长按
        if (listState.isScrollInProgress) return
        val index = keys.indexOf(songKey)
        if (index < upcomingStart) return
        val row = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == rowKey(songKey) }
        dragStepPx = ((row?.size ?: 0) + with(density) { 2.dp.toPx() }).takeIf { it > 0f }
            ?: with(density) { 62.dp.toPx() }
        draggingKey = songKey
        dragIndex = index
        dragOffset = 0f
        // 长按进入拖动才给一次确认触感
        VibrationManager.mediumTap(context)
    }

    fun dragBy(deltaY: Float) {
        val songKey = draggingKey ?: return
        dragOffset += deltaY
        // 跨过整行就换位：一次拖动可能连跨好几行
        while (true) {
            val steps = (dragOffset / dragStepPx).toInt()
            if (steps == 0) break
            val from = dragIndex.coerceAtLeast(upcomingStart)
            val to = (from + steps).coerceIn(upcomingStart, queue.lastIndex)
            if (to == from) {
                dragOffset = 0f
                break
            }
            vm.moveQueueItem(from, to)
            dragIndex = to
            dragOffset -= (to - from) * dragStepPx
        }
        // 拖到列表上下边缘时跟着滚，不然队列一长就拖不到远处
        val row = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == rowKey(songKey) } ?: return
        val info = listState.layoutInfo
        val rowTop = row.offset + dragOffset
        val rowBottom = rowTop + row.size
        val scroll = when {
            rowBottom > info.viewportEndOffset -> (rowBottom - info.viewportEndOffset).coerceAtMost(36.dp.value * density.density)
            rowTop < info.viewportStartOffset -> (rowTop - info.viewportStartOffset).coerceAtLeast(-36.dp.value * density.density)
            else -> 0f
        }
        if (scroll != 0f) {
            scope.launch { listState.scrollBy(scroll) }
        }
    }

    fun endDrag() {
        if (draggingKey != null) VibrationManager.lightTap(context)
        draggingKey = null
        dragIndex = -1
        dragOffset = 0f
    }

    // 切歌时把当前曲带回视野；拖动排序过程中不跟着跳
    LaunchedEffect(current?.id ?: current?.url) {
        if (draggingKey == null && currentIndex >= 0 && queue.isNotEmpty()) {
            // 当前曲在列表里的位置要算上「播放历史」「继续播放」两个分段标题；
            // 再往下压一点，让上面还能露出上一首，不至于顶到状态栏
            val headers = if (historyCount > 0) 2 else 0
            val target = (currentIndex + headers).coerceAtLeast(0)
            val pushDown = -with(density) { 56.dp.toPx() }.toInt()
            runCatching { listState.scrollToItem(target, scrollOffset = pushDown) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 8.dp, bottom = 4.dp)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                // 与歌词页同一款上下边缘渐隐
                .verticalEdgeFade(fadeHeight = 72.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(top = 20.dp, bottom = 20.dp)
        ) {
            if (historyCount > 0) {
                item(key = "header_history") {
                    QueueSectionHeader("播放历史", "$historyCount 首")
                }
                items(count = historyCount, key = { "history_" + keys[it] }) { index ->
                    val song = queue[index]
                    QueuePageRow(
                        song = song,
                        isCurrent = false,
                        onClick = { playQueueSong(vm, song) },
                        onRemove = { vm.removeFromQueue(song) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
            item(key = "header_upcoming") {
                QueueSectionHeader("继续播放", "${queue.size - upcomingStart} 首")
            }
            items(count = queue.size - upcomingStart, key = { rowKey(keys[upcomingStart + it]) }) { offset ->
                val index = upcomingStart + offset
                val song = queue[index]
                val songKey = keys[index]
                val isDragging = songKey == draggingKey
                QueuePageRow(
                    song = song,
                    isCurrent = index == currentIndex,
                    onClick = { playQueueSong(vm, song) },
                    onRemove = { vm.removeFromQueue(song) },
                    modifier = Modifier
                        .animateItem()
                        .zIndex(if (isDragging) 1f else 0f),
                    isDragging = isDragging,
                    dragOffsetY = if (isDragging) dragOffset else 0f,
                    dragModifier = Modifier.pointerInput(songKey) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { startDrag(songKey) },
                            onDrag = { change, amount ->
                                change.consume()
                                dragBy(amount.y)
                            },
                            onDragEnd = { endDrag() },
                            onDragCancel = { endDrag() }
                        )
                    }
                )
            }
        }
    }
}

/**
 * 队列每首歌的稳定 key：同一首歌在队列里出现多次也能区分（按出现次序编号）。
 * 用绝对索引当 key 的话，删一项后面所有行都会重建，滑出动画和滚动位置全乱。
 */
private fun queueKeys(queue: List<Song>): List<String> {
    val seen = HashMap<String, Int>()
    return queue.map { song ->
        val base = song.id.ifBlank { song.url }
        val n = (seen[base] ?: 0) + 1
        seen[base] = n
        "$base#$n"
    }
}

/**
 * 拦截整层的指针事件
 * 覆盖层显示时用它把点击、滑动、多指手势都挡住，避免穿透到底下的页面
 */
private fun Modifier.consumePointerEvents(): Modifier = this.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            event.changes.forEach { change -> change.consume() }
        }
    }
}

/** 队列里点歌：按音源分派，网络歌曲先解析可用链接 */
private fun playQueueSong(vm: MusicViewModel, song: Song) {
    if (song.source == SongSource.NETEASE) {
        vm.playNeteaseSong(song)
    } else {
        vm.playSong(song)
    }
}

/** 队列分段标题 */
@Composable
private fun QueueSectionHeader(title: String, subtitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
    }
}

/** 队列单行：封面 + 歌名/歌手，当前曲在封面角上显示跳动条 */
@Composable
private fun QueuePageRow(
    song: Song,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    isDragging: Boolean = false,
    dragOffsetY: Float = 0f,
    dragModifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                // 拖动中的行跟手位移，并略微抬起
                translationY = dragOffsetY
                val lifting = if (isDragging) 1.02f else 1f
                scaleX = lifting
                scaleY = lifting
            }
            .shadow(if (isDragging) 12.dp else 0.dp, RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .background(
                when {
                    isDragging -> MaterialTheme.colorScheme.surfaceContainerHigh
                    isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    else -> Color.Transparent
                }
            )
            .clickable(onClick = onClick)
            .then(dragModifier)
            .heightIn(min = 60.dp)
            .padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
        ) {
            val coverPlaceholder = rememberCoverPlaceholderPainter()
            AsyncImage(
                model = song.pic,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                placeholder = coverPlaceholder,
                error = coverPlaceholder
            )
            if (isCurrent) {
                // 播放跳动条叠加在封面右下角
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(16.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    PlayingBars(
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(9.dp).height(9.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.name,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artist,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        CompactIconButton(size = 34.dp, onClick = onRemove) {
            MochiIcon(
                name = "close",
                contentDescription = "移出播放列表",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                size = 16.dp,
                style = MochiIconStyle.Filled
            )
        }
    }
}

/** 三根起伏的小竖条，用作当前曲的播放指示 */
@Composable
private fun PlayingBars(color: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "queuePlayingBars")
    val weights = (0 until 3).map { index ->
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 420 + index * 120, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar$index"
        )
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        weights.forEach { value ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(value.value)
                    .clip(RoundedCornerShape(1.dp))
                    .background(color)
            )
        }
    }
}

/**
 * 进度条样式的小预览
 * 与播放器里的实际绘制保持一致，作为样式选择卡的视觉说明
 */
@Composable
private fun ProgressStylePreview(style: ProgressBarStyle, selected: Boolean) {
    val active = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val track = active.copy(alpha = 0.28f)
    Canvas(modifier = Modifier.width(56.dp).height(20.dp)) {
        val w = size.width
        val mid = size.height / 2f
        when (style) {
            ProgressBarStyle.DEFAULT -> {
                drawLine(track, Offset(0f, mid), Offset(w, mid), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawLine(active, Offset(0f, mid), Offset(w * 0.55f, mid), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(active, radius = 4.5.dp.toPx(), center = Offset(w * 0.55f, mid))
            }
            ProgressBarStyle.ROUND -> {
                val h = 6.dp.toPx()
                val r = CornerRadius(h / 2f, h / 2f)
                drawRoundRect(track, topLeft = Offset(0f, mid - h / 2f), size = Size(w, h), cornerRadius = r)
                drawRoundRect(active, topLeft = Offset(0f, mid - h / 2f), size = Size(w * 0.55f, h), cornerRadius = r)
            }
            ProgressBarStyle.AUDIO -> {
                val count = 9
                val step = w / count
                repeat(count) { i ->
                    val played = i / count.toFloat() < 0.55f
                    val barHeight = (4f + (i % 3) * 3f).dp.toPx()
                    drawRoundRect(
                        color = if (played) active else track,
                        topLeft = Offset(i * step + step / 4f, mid - barHeight / 2f),
                        size = Size(2.5.dp.toPx(), barHeight),
                        cornerRadius = CornerRadius(1.25.dp.toPx(), 1.25.dp.toPx())
                    )
                }
            }
            ProgressBarStyle.WAVY -> {
                val path = Path()
                var x = 0f
                val amp = 3.dp.toPx()
                val wavelength = 16.dp.toPx()
                var first = true
                while (x <= w * 0.55f) {
                    val y = mid + sin((x / wavelength) * 2f * Math.PI.toFloat()) * amp
                    if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
                    x += 1.5.dp.toPx()
                }
                drawPath(path, active, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                drawLine(track, Offset(w * 0.55f, mid), Offset(w, mid), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

/**
 * 流动波浪进度条
 * 参考 Cirro 的 WavyLinearProgress：已播放部分是向前滚动的波浪，暂停或拖动时收成直线，
 * 未播放部分保持细直线，位置头是一根圆角竖条
 * @param vm 音乐视图模型
 */
@Composable
private fun WavyProgressSlider(vm: MusicViewModel) {
    val pos = vm.currentPosition.longValue.toFloat()
    val total = vm.totalDuration.longValue.coerceAtLeast(1L).toFloat()
    val progress = (pos / total).coerceIn(0f, 1f)
    val isPlaying = vm.isPlaying.value
    val activeColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    val headColor = MaterialTheme.colorScheme.primary

    // 波浪相位只在绘制阶段读写，避免每帧重组
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var previous = 0L
        while (true) {
            withFrameNanos { now ->
                if (previous != 0L) {
                    val seconds = (now - previous) / 1_000_000_000f
                    phase.floatValue += seconds * 2.2f
                }
                previous = now
            }
        }
    }

    // 暂停/拖动时波幅收平
    val amplitudeScale by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
        label = "wavyAmplitude"
    )

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(total) {
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                    vm.seekTo((fraction * total).toLong())
                }
            }
            .pointerInput(total) {
                detectDragGestures { change, _ ->
                    val fraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    vm.seekTo((fraction * total).toLong())
                }
            }
    ) {
        val stroke = 4.dp.toPx()
        val cap = stroke / 2f
        val left = cap
        val right = (size.width - cap).coerceAtLeast(left)
        val head = left + progress * (right - left)
        val midY = size.height / 2f
        val amplitude = 4.5.dp.toPx() * amplitudeScale
        val wavelength = 40.dp.toPx()

        // 轨道：细直线
        drawLine(
            color = trackColor,
            start = Offset(head, midY),
            end = Offset(right, midY),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )

        // 已播放段：正弦波浪
        if (head > left + 0.5f) {
            val path = Path()
            val step = 2.dp.toPx()
            var x = left
            var first = true
            while (x < head) {
                val angle = (x / wavelength) * 2f * Math.PI.toFloat() + phase.floatValue
                val y = midY + sin(angle) * amplitude
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += step
            }
            val endAngle = (head / wavelength) * 2f * Math.PI.toFloat() + phase.floatValue
            path.lineTo(head, midY + sin(endAngle) * amplitude)
            drawPath(
                path = path,
                color = activeColor,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }

        // 位置头：圆角竖条
        drawRoundRect(
            color = headColor,
            topLeft = Offset(head - 2.dp.toPx(), midY - 10.dp.toPx()),
            size = Size(width = 4.dp.toPx(), height = 20.dp.toPx()),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        )
    }
}

/**
 * 主界面框架
 * 包含底部导航栏和页面切换逻辑
 * @param vm 音乐视图模型
 */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun MainScreenFramework(vm: MusicViewModel = viewModel()) {
    // 层级照设置页那套：MochiNavHost 的根路由就是主界面本身（有内容、滚动照常），
    // 专辑 / 歌手页是它上面推入的子路由，侧推、底页压暗、预见性返回、边缘侧滑都用库里那一份实现
    val collectionNav = rememberMochiNavigator(AppRoutes.CollectionRoot)

    // TODO 临时调试入口：adb shell am start -n com.qian.jianyin/.ui.MainActivity --es mochi_artist <id>
    if (com.qian.jianyin.BuildConfig.DEBUG) {
        val debugContext = LocalContext.current
        LaunchedEffect(Unit) {
            val debugIntent = (debugContext as? android.app.Activity)?.intent
            val artistId = debugIntent?.getStringExtra("mochi_artist")
            val albumId = debugIntent?.getStringExtra("mochi_album")
            if (collectionNav.backStack.size == 1) {
                when {
                    !artistId.isNullOrBlank() -> collectionNav.push(CollectionTarget.Artist(artistId).toRoute())
                    !albumId.isNullOrBlank() -> collectionNav.push(CollectionTarget.Album(albumId).toRoute())
                }
            }
        }
    }

    var selectedItem by rememberSaveable { mutableIntStateOf(0) }
    var refreshPlaylistTrigger by remember { mutableIntStateOf(0) }
    // 当前页面注册的「定位到正在播放」动作（歌单详情用）：非空时迷你播放器旁边长出定位按钮
    val locatePlayingAction = remember { mutableStateOf<(() -> Unit)?>(null) }
    
    // 根级不主动拦截返回；二级页/菜单的 callback 优先，没人处理时由 Activity 兜底回后台
    
    // 底栏标签项：mochi 的 MochiTabItem，选中用实心图标
    val mochiTabs = remember {
        persistentListOf(
            MochiTabItem(
                label = "首页",
                icon = { tint -> Icon(Icons.Outlined.Home, contentDescription = null, tint = tint) },
                selectedIcon = { tint -> Icon(Icons.Filled.Home, contentDescription = null, tint = tint) }
            ),
            // 推荐页：位置先占住，内容后面再填
            MochiTabItem(
                label = "推荐",
                icon = { tint -> Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = tint) },
                selectedIcon = { tint -> Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = tint) }
            ),
            MochiTabItem(
                label = "搜索",
                icon = { tint -> Icon(Icons.Outlined.Search, contentDescription = null, tint = tint) },
                selectedIcon = { tint -> Icon(Icons.Filled.Search, contentDescription = null, tint = tint) }
            ),
            MochiTabItem(
                label = "资料库",
                icon = { tint -> Icon(Icons.Outlined.LibraryMusic, contentDescription = null, tint = tint) },
                selectedIcon = { tint -> Icon(Icons.Filled.LibraryMusic, contentDescription = null, tint = tint) }
            )
        )
    }

    // 创建 HazeState
    val hazeState = remember { HazeState() }
    var playerVisible by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun MainContent() {
    CirroPlayerMotion(
        visible = playerVisible,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        base = {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        bottomBar = {
            // 底栏一直显示：歌单详情、听歌统计压在上面时它也留着（迷你播放器跟着走），
            // 大播放器由 CirroPlayerMotion 把整层缩小压暗
            run {
                // 胶囊标签栏：仅图标，仅选中项显示标签；迷你播放器挂在它自己的附件条上
                // 底栏后面垫一层向上渐隐的底，内容滚到底时不和胶囊、附件条打架
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.3f to MaterialTheme.colorScheme.background.copy(alpha = 0.55f),
                                0.55f to MaterialTheme.colorScheme.background.copy(alpha = 0.92f),
                                1f to MaterialTheme.colorScheme.background
                            )
                        )
                        .padding(top = 56.dp)
                ) {
                    Column {
                        AppMochiTheme {
                            val currentSong by remember { vm.currentSong }
                    MochiTabBar(
                        selectedIndex = selectedItem,
                        onSelect = {
                            // 换页时清掉上一页注册的定位动作，别让无效按钮跟到别的页
                            locatePlayingAction.value = null
                            selectedItem = it
                        },
                        items = mochiTabs,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        behavior = MochiTabBarDefaults.iconOnlyBehavior(selectedLabelOnly = true),
                        accessory = if (currentSong != null) {
                            { inline ->
                                MochiAccessoryRow(
                                    vm = vm,
                                    inline = inline,
                                    locateToPlaying = locatePlayingAction.value,
                                    onOpenPlayer = { playerVisible = true }
                                )
                            }
                        } else null
                    )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        // 关键：这里不再使用 .padding(innerPadding)，让内容可以穿透到导航栏下方
        Box(Modifier
            .fillMaxSize()
            .then(
                @OptIn(ExperimentalHazeApi::class)
                Modifier.hazeSource(state = hazeState)
            )
        ) {
            // 将页面切换放入 AnimatedContent
            AnimatedContent(
                targetState = selectedItem,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    if (targetState > initialState) {
                        slideInHorizontally(initialOffsetX = { it }) + fadeIn(animationSpec = tween(durationMillis = 300)) with
                            slideOutHorizontally(targetOffsetX = { -it }) + fadeOut(animationSpec = tween(durationMillis = 200))
                    } else {
                        slideInHorizontally(initialOffsetX = { -it }) + fadeIn(animationSpec = tween(durationMillis = 300)) with
                            slideOutHorizontally(targetOffsetX = { it }) + fadeOut(animationSpec = tween(durationMillis = 200))
                    }
                }
            ) {
                when (it) {
                    // 关键：把 innerPadding 传给子页面
                    0 -> HomeScreen(
                        vm = vm,
                        innerPadding = innerPadding,
                        onLocateActionChange = { locatePlayingAction.value = it }
                    )
                    1 -> RecommendMochiPage(
                        vm = vm,
                        bottomInset = innerPadding.calculateBottomPadding(),
                        onLocateActionChange = { locatePlayingAction.value = it }
                    )
                    2 -> SearchScreen(vm, innerPadding)
                    3 -> MyMusicScreenV2(
                        vm = vm,
                        innerPadding = innerPadding,
                        refreshTrigger = refreshPlaylistTrigger,
                        onLocateActionChange = { locatePlayingAction.value = it }
                    )
                }
            }
        }
    }
        },
        player = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { /* 播放器层独占指针，避免落到下层页面 */ }
            ) {
                FullPlayerScreen(
                    vm = vm,
                    isVisible = playerVisible,
                    closePlayerEnabled = !collectionNav.canPop,
                    onClosePlayer = { playerVisible = false },
                    refreshPlaylistTrigger = { refreshPlaylistTrigger++ },
                    onOpenCollection = { target -> collectionNav.push(target.toRoute()) }
                )
            }
        }
    )
    }

    MochiNavHost(
        navigator = collectionNav,
        modifier = Modifier.fillMaxSize(),
        predictiveBack = true
    ) { route ->
        when {
            route == AppRoutes.CollectionRoot -> MainContent()
            else -> route.toCollectionTarget()?.let { target ->
                CollectionDetailPage(
                    target = target,
                    vm = vm,
                    onBack = { collectionNav.pop() },
                    onOpenAlbum = { albumId ->
                        if (collectionNav.backStack.size < CollectionMaxDepth) {
                            collectionNav.push(CollectionTarget.Album(albumId).toRoute())
                        }
                    },
                    onOpenArtist = { artistId ->
                        if (collectionNav.backStack.size < CollectionMaxDepth) {
                            collectionNav.push(CollectionTarget.Artist(artistId).toRoute())
                        }
                    }
                )
            }
        }
    }


    // 下载进度弹窗
    DownloadProgressDialog(
        isVisible = DownloadStateManager.isDownloading ||
            DownloadStateManager.isCancelled ||
            DownloadStateManager.errorMessage.isNotEmpty(),
        onDismissRequest = {
            DownloadStateManager.resetState()
        }
    )
    
    // 权限检查
    PermissionCheck()
    PlaybackNotificationPermissionCheck(vm)
}

/**
 * 紧凑图标按钮
 * 不使用 IconButton 的最小触控区强制扩张，可按像素精确收紧顶部控件的占用空间
 * @param size 按钮容器边长
 * @param onClick 点击回调
 */
@Composable
private fun CompactIconButton(
    size: Dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * 圆形色调按钮
 * 在深色/浅色背景上都成立的低干扰容器，用于播放器里的次级操作
 * @param size 容器直径
 * @param onClick 点击回调
 * @param containerColor 容器底色
 */
@Composable
private fun CircleActionButton(
    size: Dp,
    onClick: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * 胶囊形次级按钮
 * 用于播放器的上一首/下一首：用横向伸展的形状占据控制行两侧，避免把按钮间距硬拉大
 * @param width 容器宽度
 * @param height 容器高度
 * @param onClick 点击回调
 * @param containerColor 容器底色
 */
@Composable
private fun PillActionButton(
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
    shape: Shape = RoundedCornerShape(percent = 50),
    // 按下时的位移方向：上一首 -1、下一首 +1，0 表示不做位移
    pressDirection: Float = 0f,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 按压进度：按下快速顶到位，松手带回弹（参照 Cirro 的 press 弹簧）
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (pressed) {
            spring(dampingRatio = 0.62f, stiffness = 900f)
        } else {
            spring(dampingRatio = 0.42f, stiffness = 620f)
        },
        label = "pillPress"
    )
    val density = LocalDensity.current
    val shiftPx = with(density) { 8.dp.toPx() }
    val iconShiftPx = with(density) { 4.dp.toPx() }

    Box(
        modifier = modifier
            .height(height)
            .graphicsLayer {
                // 静止时外扩 8dp，按下向中心收 8dp；同时轻微放大，形成「按压—回弹」的手感
                translationX = pressDirection * shiftPx * (1f - press)
                val scale = 1f + 0.03f * press
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(containerColor)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.graphicsLayer {
                translationX = pressDirection * iconShiftPx * press
            }
        ) {
            content()
        }
    }
}

/**
 * 全屏播放器界面
 * 显示完整播放器界面，包含封面、歌词、控制按钮等
 * @param vm 音乐视图模型
 */
@OptIn(ExperimentalAnimationApi::class, ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun FullPlayerScreen(
    vm: MusicViewModel,
    isVisible: Boolean = true,
    closePlayerEnabled: Boolean = false,
    onClosePlayer: () -> Unit = {},
    refreshPlaylistTrigger: (() -> Unit)? = null,
    onOpenCollection: (CollectionTarget) -> Unit = {}
) {
    val song = vm.currentSong.value ?: return
    var showLrc by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showProgressBarStyleDialog by remember { mutableStateOf(false) }
    var songAlbumId by remember(song.id) { mutableStateOf("") }
    var songArtistId by remember(song.id) { mutableStateOf("") }
    var songArtists by remember(song.id) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var showArtistPicker by remember(song.id) { mutableStateOf(false) }

    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showPlaybackSpeedDialog by remember { mutableStateOf(false) }
    var showPlayModeDialog by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    val sleepTimerJob = remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var isSleepTimerActive by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp

    // 当前曲的专辑/歌手 id：网易云歌曲在播放时按 id 补一次详情
    LaunchedEffect(song.id, song.source) {
        songAlbumId = ""
        songArtistId = ""
        if (song.source == SongSource.NETEASE && song.id.isNotBlank()) {
            runCatching { NeteaseApiService.getSongDetail(song.id) }.getOrNull()?.let { detail ->
                songAlbumId = detail.albumId
                songArtistId = detail.artistId
            }
            songArtists = runCatching { NeteaseApiService.getSongArtists(song.id) }.getOrDefault(emptyList())
        }
    }


    // 屏幕常亮控制
    val keepScreenOn = remember { PlaybackSettingsStore.isKeepScreenOnEnabled(context) }
    DisposableEffect(keepScreenOn) {
        val window = (context as Activity).window
        if (keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (keepScreenOn) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
    
    // 更多菜单和播放队列：先关面板，不退出播放器页
    PredictiveBackHandler(enabled = isVisible && (showMoreMenu || showQueue)) { progress: Flow<BackEventCompat> ->
        try {
            progress.collect { /* system preview */ }
            if (showMoreMenu) {
                showMoreMenu = false
            } else if (showQueue) {
                showQueue = false
            }
        } catch (_: CancellationException) { }
    }
    // 播放器是覆盖层，只在可见时抢占二级页面的 predictive back；关闭后立刻让出返回键
    PredictiveBackHandler(
        enabled = isVisible && closePlayerEnabled && !showMoreMenu && !showQueue
    ) { progress: Flow<BackEventCompat> ->
        try {
            progress.collect { /* system preview */ }
            onClosePlayer()
        } catch (_: CancellationException) { }
    }
    // 倍速 / 播放模式弹窗的返回键由 MochiDialog 自己接管（默认 dismissOnBack），这里不再重复注册 BackHandler

    val window = (context as Activity).window
    DisposableEffect(Unit) {
        val originalNavColor = window.navigationBarColor
        val originalContrastEnforced = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced
        } else false
        window.navigationBarColor = AndroidColor.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        onDispose {
            window.navigationBarColor = originalNavColor
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = originalContrastEnforced
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 流光着色器动态背景（Android 13+ RuntimeShader，低版本降级为纯色背景）
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            ShaderBackground(
                modifier = Modifier.fillMaxSize(),
                coverUrl = song.pic,
                isDark = isSystemInDarkTheme()
            )
        }

        // 读取渐变层亮度调整系数（0.1-2.0，1.0为原始亮度）
        val gradientBrightnessMultiplier = remember { 
            PlaybackSettingsStore.getGradientBrightnessMultiplier(context) 
        }
        
        Box(Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(
                MaterialTheme.colorScheme.surface.copy(PlaybackSettingsStore.DEFAULT_GRADIENT_TOP_ALPHA * gradientBrightnessMultiplier), 
                MaterialTheme.colorScheme.surface.copy(PlaybackSettingsStore.DEFAULT_GRADIENT_MIDDLE_ALPHA * gradientBrightnessMultiplier), 
                MaterialTheme.colorScheme.surface.copy(PlaybackSettingsStore.DEFAULT_GRADIENT_BOTTOM_ALPHA * gradientBrightnessMultiplier)
            ))
        ))

        // --- 标题/歌手淡出动画进度（歌词模式下渐隐） ---
        val titleAlpha by animateFloatAsState(
            // 队列页不是歌词模式，标题与歌手信息要继续显示
            targetValue = if (showLrc && !showQueue) 0f else 1f,
            animationSpec = tween(350, easing = FastOutSlowInEasing)
        )
        val titleOffsetY by animateFloatAsState(
            targetValue = if (showLrc && !showQueue) -60f else 0f,
            animationSpec = tween(350, easing = FastOutSlowInEasing)
        )

        SharedTransitionLayout {
            val coverShape = MochiRoundedRectangle(24.dp)
            val compactCoverShape = MochiRoundedRectangle(8.dp)
            val coverPlaceholder = rememberCoverPlaceholderPainter()
            val coverPainterCache = rememberCoverPainterCache()
            // 封面模式收窄左右边距，让封面更饱满；歌词模式保持 24dp 阅读边距
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 顶部栏 + 中间区域：包裹在 AnimatedContent 中实现共享元素切换
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    AnimatedContent(
                        targetState = when {
                            showQueue -> 2
                            showLrc -> 1
                            else -> 0
                        },
                        transitionSpec = {
                            (fadeIn(tween(280, easing = FastOutSlowInEasing)) +
                                slideInVertically(
                                    initialOffsetY = { it / 18 },
                                    animationSpec = tween(320, easing = FastOutSlowInEasing)
                                )) togetherWith
                                (fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                                    slideOutVertically(
                                        targetOffsetY = { -it / 24 },
                                        animationSpec = tween(240, easing = FastOutSlowInEasing)
                                    ))
                        },
                        label = "playerMode",
                        modifier = Modifier.fillMaxSize()
                    ) { playerMode ->
                        val isLrc = playerMode == 1
                        val isQueue = playerMode == 2
                        Column(Modifier.fillMaxSize()) {
                            // 顶部栏：封面模式不占用顶部空间；歌词模式显示小封面 + 标题 + 收藏 + 三点
                            if (isLrc) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .statusBarsPadding()
                                        .padding(top = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // 小封面（共享元素）+ 标题，点击回到封面模式
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { showLrc = !showLrc }
                                    ) {
                                        Card(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .sharedElement(
                                                    rememberSharedContentState(key = "fullscreen_cover"),
                                                    animatedVisibilityScope = this@AnimatedContent,
                                                    clipInOverlayDuringTransition = OverlayClip(compactCoverShape)
                                                )
                                                .clip(compactCoverShape),
                                            shape = compactCoverShape,
                                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                                        ) {
                                            CrossfadeCover(
                                                url = song.pic,
                                                placeholder = coverPlaceholder,
                                                cache = coverPainterCache,
                                                modifier = Modifier.fillMaxSize().clip(compactCoverShape),
                                                contentScale = ContentScale.Crop
                                            )
                                        }
                                        Column(modifier = Modifier.padding(start = 8.dp)) {
                                            Text(
                                                song.name,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                song.artist,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    // 收藏星标：收藏是实心主色，取消收藏是空心灰，点下去立刻换
                                    CompactIconButton(
                                        size = 44.dp,
                                        onClick = { vm.toggleFavoriteCurrentSong() }
                                    ) {
                                        val favorited = vm.isCurrentSongFavorited.value
                                        val busy = vm.isFavoriteBusy.value
                                        // 换态时轻轻弹一下，让「点了有效果」这件事一眼看得见
                                        val scale by animateFloatAsState(
                                            targetValue = if (favorited) 1f else 0.88f,
                                            animationSpec = spring(dampingRatio = 0.42f, stiffness = 900f),
                                            label = "favoriteScale"
                                        )
                                        MochiIcon(
                                            name = "star",
                                            contentDescription = if (favorited) "取消收藏" else "收藏",
                                            tint = if (favorited) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            size = 26.dp,
                                            style = if (favorited) MochiIconStyle.Filled else MochiIconStyle.Outline,
                                            modifier = Modifier.graphicsLayer {
                                                scaleX = scale
                                                scaleY = scale
                                                alpha = if (busy) 0.45f else 1f
                                            }
                                        )
                                    }
                                    CompactIconButton(size = 44.dp, onClick = { showMoreMenu = true }) {
                                        MochiIcon(
                                            name = "ellipsis-vertical",
                                            tint = MaterialTheme.colorScheme.primary,
                                            size = 26.dp,
                                            style = MochiIconStyle.Filled
                                        )
                                    }
                                }
                            }

                            // 中间区域：按可用空间计算封面边长，保证放大后仍不挤压底部控件
                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(top = if (isLrc) 0.dp else 12.dp)
                                    .padding(bottom = if (isLrc) 0.dp else 38.dp)
                                    // 歌词与进度条等底部控件共用 16dp 边距，保持左边缘对齐
                                    .clickable(
                                        enabled = !showQueue,
                                        indication = null,
                                        interactionSource = remember { MutableInteractionSource() }
                                    ) { showLrc = !showLrc },
                                contentAlignment = when {
                                    isQueue -> Alignment.TopStart
                                    isLrc -> Alignment.CenterStart
                                    else -> Alignment.BottomCenter
                                }
                            ) {
                                val coverSide = minOf(maxWidth * 0.97f, maxHeight)
                                if (isQueue) {
                                    // 播放列表：只替换歌词区，播放控件与背景保持不变
                                    QueuePage(vm = vm)
                                } else if (!isLrc) {
                                    // 封面模式：大封面（共享元素）
                                    Card(
                                        modifier = Modifier
                                            .size(coverSide)
                                            .sharedElement(
                                                rememberSharedContentState(key = "fullscreen_cover"),
                                                animatedVisibilityScope = this@AnimatedContent,
                                                clipInOverlayDuringTransition = OverlayClip(coverShape)
                                            )
                                            .clip(coverShape),
                                        shape = coverShape,
                                        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(coverShape)
                                        ) {
                                            // 新图解码完成后再和旧图交叉淡入，加载期间继续显示上一张
                                            CrossfadeCover(
                                                url = song.pic,
                                                placeholder = coverPlaceholder,
                                                cache = coverPainterCache,
                                                modifier = Modifier.fillMaxSize(),
                                                contentScale = ContentScale.Crop
                                            )
                                            // 分p视频胶囊标识
                                            if (song.isPartOfMultiPage && song.pageCount > 1) {
                                                MultiPageTaijiBadge(
                                                    pageIndex = song.pageIndex,
                                                    pageCount = song.pageCount,
                                                    modifier = Modifier
                                                        .align(Alignment.BottomEnd)
                                                        .padding(8.dp)
                                                )
                                            }
                                            // 试听片段标识
                                            if (song.isPreview) {
                                                PreviewBadge(
                                                    modifier = Modifier
                                                        .align(Alignment.BottomEnd)
                                                        .padding(8.dp)
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    // 歌词模式：歌词列表
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .fillMaxHeight(0.95f)
                                            .align(Alignment.TopStart),
                                        shape = RoundedCornerShape(0.dp),
                                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
                                    ) {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.CenterStart
                                        ) {
                                            LyricList(vm)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = (12f * (0.5f + titleAlpha * 0.833f)).dp)
            ) {
                // 标题行：左标题 + 艺术家，右侧星标收藏与三点菜单（歌词模式下整体淡出）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = (4f * titleAlpha).dp)
                        .graphicsLayer {
                            alpha = titleAlpha
                            translationY = titleOffsetY
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            song.name,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            song.artist,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    // 收藏：收藏是实心主色，取消收藏是空心灰，点下去立刻换
                    CircleActionButton(
                        size = 44.dp,
                        onClick = { vm.toggleFavoriteCurrentSong() }
                    ) {
                        val favorited = vm.isCurrentSongFavorited.value
                        val busy = vm.isFavoriteBusy.value
                        val scale by animateFloatAsState(
                            targetValue = if (favorited) 1f else 0.88f,
                            animationSpec = spring(dampingRatio = 0.42f, stiffness = 900f),
                            label = "favoriteScale"
                        )
                        MochiIcon(
                            name = "star",
                            contentDescription = if (favorited) "取消收藏" else "收藏",
                            tint = if (favorited) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            size = 24.dp,
                            style = if (favorited) MochiIconStyle.Filled else MochiIconStyle.Outline,
                            modifier = Modifier.graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                alpha = if (busy) 0.45f else 1f
                            }
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    CircleActionButton(size = 44.dp, onClick = { showMoreMenu = true }) {
                        MochiIcon(
                            name = "ellipsis-vertical",
                            contentDescription = "更多",
                            tint = MaterialTheme.colorScheme.primary,
                            size = 24.dp,
                            style = MochiIconStyle.Filled
                        )
                    }
                }
                Spacer(Modifier.height((12f * titleAlpha).dp))
                MusicSlider(vm)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Text(
                        formatTime(vm.currentPosition.longValue),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        fontSize = 13.sp
                    )
                    Text(
                        formatTime(vm.totalDuration.longValue),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        fontSize = 13.sp
                    )
                }

                Spacer(Modifier.height(12.dp))

                // 底部控制行：裸图标次级键 + 中间主播放键
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PillActionButton(
                        height = 64.dp,
                        onClick = { vm.previousSong(); VibrationManager.mediumTap(context) },
                        modifier = Modifier.width(100.dp),
                        pressDirection = -1f
                    ) {
                        MochiIcon(
                            name = "play-skip-back",
                            contentDescription = "上一首",
                            tint = MaterialTheme.colorScheme.primary,
                            size = 30.dp,
                            bold = true
                        )
                    }
                    Spacer(Modifier.width(22.dp))

                    // 播放/暂停：容器按 MD3 标准形状做补间（暂停=圆形，播放=九瓣饼干形）
                    val isPlaying by remember { vm.isPlaying }
                    val isLoading by remember { vm.isLoading }
                    // 设置里的“按钮旋转”：开启时自转并循环变换形状，关闭时固定为所选形状
                    val rotateSetting = PlaybackSettingsStore.playButtonRotateState.value
                    val buttonRotate = rotateSetting
                        ?: PlaybackSettingsStore.isPlayButtonRotateEnabled(context)
                    val shapeSetting = PlaybackSettingsStore.playButtonShapeState.value
                    val buttonShape = PlayButtonShape.fromKey(
                        shapeSetting ?: PlaybackSettingsStore.getPlayButtonShape(context)
                    )
                    MorphingPlayPauseButton(
                        isPlaying = isPlaying,
                        isLoading = isLoading,
                        shape = buttonShape,
                        rotate = buttonRotate,
                        size = 72.dp,
                        onClick = {
                            vm.togglePlay()
                            VibrationManager.lightTap(context)
                        }
                    )

                    Spacer(Modifier.width(22.dp))
                    PillActionButton(
                        height = 64.dp,
                        onClick = { vm.nextSong(); VibrationManager.mediumTap(context) },
                        modifier = Modifier.width(100.dp),
                        pressDirection = 1f
                    ) {
                        MochiIcon(
                            name = "play-skip-forward",
                            contentDescription = "下一首",
                            tint = MaterialTheme.colorScheme.primary,
                            size = 30.dp,
                            bold = true
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))

                // 底部辅助按钮行：整排是一条被切开的条带——两端半圆、相邻切口 10dp 圆角收口
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val tileColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                    // 条带图标跟着主题色走：主题源选「专辑封面」时，这个色就是当前封面的取色
                    val pillTint = MaterialTheme.colorScheme.primary
                    val bandHeight = 48.dp
                    val outerCorner = 24.dp
                    val innerCorner = 10.dp

                    // 播放模式聚合按钮（顺序/随机/单曲循环/心动模式）—— 条带最左段
                    PillActionButton(
                        height = bandHeight,
                        onClick = { showPlayModeDialog = true },
                        modifier = Modifier.weight(1f),
                        containerColor = tileColor,
                        shape = RoundedCornerShape(
                            topStart = outerCorner,
                            topEnd = innerCorner,
                            bottomEnd = innerCorner,
                            bottomStart = outerCorner
                        )
                    ) {
                        val mode = vm.playMode.value
                        MochiIcon(
                            name = mode.iconName(),
                            contentDescription = mode.label,
                            tint = pillTint,
                            size = 22.dp,
                            style = MochiIconStyle.Filled
                        )
                    }

                    // 倍速按钮 —— 中间段
                    PillActionButton(
                        height = bandHeight,
                        onClick = { showPlaybackSpeedDialog = true },
                        modifier = Modifier.weight(1f),
                        containerColor = tileColor,
                        shape = RoundedCornerShape(innerCorner)
                    ) {
                        MochiIcon(
                            name = "speedometer",
                            contentDescription = "播放速度",
                            tint = pillTint,
                            size = 22.dp,
                            style = MochiIconStyle.Filled
                        )
                    }

                    // 桌面歌词按钮 —— 中间段
                    val isLyricEnabled = remember { mutableStateOf(false) }
                    PillActionButton(
                        height = bandHeight,
                        onClick = { toggleDesktopLyric(context, vm, isLyricEnabled) },
                        modifier = Modifier.weight(1f),
                        containerColor = tileColor,
                        shape = RoundedCornerShape(innerCorner)
                    ) {
                        MochiIcon(
                            name = "chatbox-ellipses",
                            contentDescription = if (isLyricEnabled.value) "关闭桌面歌词" else "开启桌面歌词",
                            tint = if (isLyricEnabled.value) MaterialTheme.colorScheme.primary else pillTint,
                            size = 22.dp,
                            style = MochiIconStyle.Filled
                        )
                    }

                    // 播放列表按钮 —— 条带最右段，已展开时再点一次收回
                    PillActionButton(
                        height = bandHeight,
                        onClick = { showQueue = !showQueue },
                        modifier = Modifier.weight(1f),
                        containerColor = tileColor,
                        shape = RoundedCornerShape(
                            topStart = innerCorner,
                            topEnd = outerCorner,
                            bottomEnd = outerCorner,
                            bottomStart = innerCorner
                        )
                    ) {
                        MochiIcon(
                            name = "list-circle",
                            contentDescription = "播放列表",
                            tint = pillTint,
                            size = 22.dp,
                            style = MochiIconStyle.Filled
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
    }
    
    // 定时关闭对话框
    val currentTime = java.util.Calendar.getInstance()
    val timePickerState = rememberTimePickerState(
        initialHour = currentTime.get(java.util.Calendar.HOUR_OF_DAY),
        initialMinute = currentTime.get(java.util.Calendar.MINUTE),
        is24Hour = true,
    )
    
    // 定时关闭：mochi 的滚轮选择器，两列选时 / 分
    MochiSleepTimerDialog(
        visible = showSleepTimerDialog,
        initialHour = timePickerState.hour,
        initialMinute = timePickerState.minute,
        timerActive = isSleepTimerActive,
        onConfirm = { hour, minute ->
            val calendar = java.util.Calendar.getInstance()
            val currentHour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
            val currentMinute = calendar.get(java.util.Calendar.MINUTE)
            var delayInMillis = (hour - currentHour) * 3600000L + (minute - currentMinute) * 60000L
            // 目标时刻已经过去（或正好是现在）就顺延到明天
            if (delayInMillis <= 0) delayInMillis += 24 * 3600000L

            sleepTimerJob.value?.cancel()
            sleepTimerJob.value = scope.launch {
                isSleepTimerActive = true
                kotlinx.coroutines.delay(delayInMillis)
                if (vm.isPlaying.value) {
                    vm.togglePlay()
                }
                isSleepTimerActive = false
                sleepTimerJob.value = null
                Toast.makeText(context, "定时关闭已执行", Toast.LENGTH_SHORT).show()
            }
            isSleepTimerActive = true
            val label = "%02d:%02d".format(hour, minute)
            Toast.makeText(context, "已设置定时关闭：$label", Toast.LENGTH_SHORT).show()
            VibrationManager.heavyTap(context)
        },
        onCancelTimer = {
            sleepTimerJob.value?.cancel()
            sleepTimerJob.value = null
            isSleepTimerActive = false
            Toast.makeText(context, "已取消定时关闭", Toast.LENGTH_SHORT).show()
        },
        onDismiss = { showSleepTimerDialog = false }
    )

    // 遮罩与卡片阴影独立渐变，避免面板出现时阴影硬切
    val menuScrimAlpha by animateFloatAsState(
        targetValue = if (showMoreMenu) 0.26f else 0f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "menuScrimAlpha"
    )
    val menuShadow by animateDpAsState(
        targetValue = if (showMoreMenu) 6.dp else 0.dp,
        animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing),
        label = "menuShadowElevation"
    )

    // 常驻遮罩：只做透明度渐变，不参与面板滑动
    if (menuScrimAlpha > 0.01f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .consumePointerEvents()
                .background(Color.Black.copy(alpha = menuScrimAlpha))
                .then(
                    if (showMoreMenu) Modifier.clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { showMoreMenu = false } else Modifier
                )
        )
    }

    // 更多选项面板：mochi 的分组卡片，滑入动画沿用原来的曲线
    AnimatedVisibility(
        visible = showMoreMenu,
        enter = slideInVertically(
            initialOffsetY = { it },
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
        ) + fadeIn(animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)),
        exit = slideOutVertically(
            targetOffsetY = { it },
            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
        ) + fadeOut(animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing))
    ) {
        AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
            val background = MochiDefaults.groupedBackground()
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .heightIn(max = screenHeight * 0.78f)
                        .padding(horizontal = 12.dp)
                        .navigationBarsPadding()
                        .padding(bottom = 12.dp)
                        .clip(MochiRoundedRectangle(28.dp))
                        .background(background)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { }
                            .padding(horizontal = 16.dp)
                            .padding(top = 16.dp, bottom = 16.dp)
                    ) {
                        // 标题：歌名作副标题，右上角关闭
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "更多选项",
                                    style = MochiTheme.textStyles.titleLarge,
                                    color = MochiTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = song.name,
                                    style = MochiTheme.textStyles.footnote,
                                    color = MochiTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            MochiBarIconButton(onClick = { showMoreMenu = false }) {
                                MochiIcon(
                                    name = "close",
                                    contentDescription = "关闭",
                                    tint = MochiTheme.colorScheme.onSurface,
                                    size = 20.dp,
                                    style = MochiIconStyle.Filled
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))

                        // 全部条目排在同一张分组卡片里，不再按来源拆成多块
                        MochiListSection {
                            if (!song.isLocal) {
                                MochiListRow(
                                    title = if (isDownloading) "下载中…" else "下载歌曲",
                                    onClick = {
                                        if (!isDownloading) {
                                            val customUri = if (DownloadSettingsStore.isUsingCustomPath(context)) {
                                                DownloadSettingsStore.getCustomUri(context)
                                            } else {
                                                null
                                            }
                                            if (!PermissionManager.ensureDownloadStorage(context, customUri)) {
                                                showMoreMenu = false
                                                return@MochiListRow
                                            }
                                            isDownloading = true
                                            DownloadStateManager.startDownload(1)
                                            DownloadStateManager.updateCurrentSong(0, song.name)
                                            scope.launch {
                                                DownloadManager.downloadSong(
                                                    context = context,
                                                    song = song,
                                                    customUri = customUri,
                                                    progressCallback = { progress ->
                                                        DownloadStateManager.updateProgress(progress)
                                                    }
                                                )
                                                    .onSuccess {
                                                        Toast.makeText(context, "下载完成: ${song.name}", Toast.LENGTH_LONG).show()
                                                        DownloadStateManager.downloadComplete()
                                                        VibrationManager.success(context)
                                                    }
                                                    .onFailure { e ->
                                                        if (DownloadStateManager.isCancelled) {
                                                            DownloadStateManager.downloadCancelled()
                                                        } else {
                                                            Toast.makeText(context, "下载失败: ${e.message}", Toast.LENGTH_SHORT).show()
                                                            DownloadStateManager.downloadFailed(e.message ?: "未知错误")
                                                        }
                                                    }
                                                isDownloading = false
                                            }
                                            showMoreMenu = false
                                        }
                                    },
                                    leading = { MochiIcon("arrow-down-circle", style = MochiIconStyle.Filled) },
                                    trailing = if (isDownloading) {
                                        {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(20.dp),
                                                strokeWidth = 2.dp,
                                                color = MochiTheme.colorScheme.primary
                                            )
                                        }
                                    } else null
                                )
                            }
                            if (song.isLocal) {
                                MochiListRow(
                                    title = "选择 LRC 文件",
                                    chevron = true,
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                                        intent.type = "text/plain"
                                        intent.putExtra(
                                            Intent.EXTRA_MIME_TYPES,
                                            arrayOf("text/plain", "application/lrc", "text/lrc")
                                        )
                                        intent.addCategory(Intent.CATEGORY_OPENABLE)
                                        (context as? Activity)?.startActivityForResult(intent, 1002)
                                        showMoreMenu = false
                                    },
                                    leading = { MochiIcon("document-text", style = MochiIconStyle.Filled) }
                                )
                                MochiListRow(
                                    title = "选择封面",
                                    chevron = true,
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
                                        intent.type = "image/*"
                                        intent.putExtra(
                                            Intent.EXTRA_MIME_TYPES,
                                            arrayOf("image/jpeg", "image/png", "image/gif", "image/webp")
                                        )
                                        intent.addCategory(Intent.CATEGORY_OPENABLE)
                                        (context as? Activity)?.startActivityForResult(intent, 1003)
                                        showMoreMenu = false
                                    },
                                    leading = { MochiIcon("image", style = MochiIconStyle.Filled) }
                                )
                                MochiListRow(
                                    title = "恢复默认设置",
                                    onClick = {
                                        SongCustomDataStore.clearCustomData(context, song.url)
                                        Toast.makeText(context, "已恢复默认设置", Toast.LENGTH_SHORT).show()
                                        val localMusicManager = LocalMusicManager(context)
                                        val songFile = java.io.File(song.url)
                                        val updatedSong = localMusicManager.parseSongFromFile(songFile) ?: song
                                        val currentQueue = vm.playQueue.toList()
                                        val updatedQueue = currentQueue.map { if (it.url == song.url) updatedSong else it }
                                        vm.playSong(updatedSong, updatedQueue)
                                        refreshPlaylistTrigger?.invoke()
                                        showMoreMenu = false
                                    },
                                    leading = { MochiIcon("refresh", style = MochiIconStyle.Filled) }
                                )
                            }

                            val hasAlbum = song.source == SongSource.NETEASE && songAlbumId.isNotBlank()
                            val hasArtist = song.source == SongSource.NETEASE &&
                                (songArtistId.isNotBlank() || songArtists.isNotEmpty())
                            if (hasAlbum) {
                                MochiListRow(
                                    title = "前往专辑",
                                    subtitle = song.album.takeIf { it.isNotBlank() },
                                    chevron = true,
                                    onClick = {
                                        showMoreMenu = false
                                        onOpenCollection(CollectionTarget.Album(songAlbumId))
                                    },
                                    leadingStyle = MochiListLeadingStyle.Tile,
                                    leading = { MochiCover(url = song.pic, size = 26.dp, corner = 7.dp) }
                                )
                            }
                            if (hasArtist) {
                                MochiListRow(
                                    title = "前往歌手",
                                    subtitle = if (songArtists.size > 1) {
                                        "${song.artist}（${songArtists.size} 位）"
                                    } else {
                                        song.artist
                                    },
                                    chevron = true,
                                    onClick = {
                                        showMoreMenu = false
                                        if (songArtists.size > 1) {
                                            showArtistPicker = true
                                        } else {
                                            onOpenCollection(
                                                CollectionTarget.Artist(
                                                    songArtists.firstOrNull()?.first ?: songArtistId
                                                )
                                            )
                                        }
                                    },
                                    leadingStyle = MochiListLeadingStyle.Tile,
                                    leading = { MochiCover(url = song.pic, size = 26.dp, corner = 13.dp) }
                                )
                            }

                            MochiListRow(
                                title = "定时关闭",
                                subtitle = if (isSleepTimerActive) "已开启" else null,
                                chevron = !isSleepTimerActive,
                                onClick = {
                                    showSleepTimerDialog = true
                                    showMoreMenu = false
                                },
                                leading = { MochiIcon("timer", style = MochiIconStyle.Filled) },
                                trailing = if (isSleepTimerActive) {
                                    {
                                        Box(
                                            Modifier
                                                .size(32.dp)
                                                .clip(MochiRoundedRectangle(16.dp))
                                                .clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null
                                                ) {
                                                    sleepTimerJob.value?.cancel()
                                                    sleepTimerJob.value = null
                                                    isSleepTimerActive = false
                                                    showMoreMenu = false
                                                    Toast.makeText(context, "已取消定时关闭", Toast.LENGTH_SHORT).show()
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            MochiIcon(
                                                name = "close",
                                                contentDescription = "取消定时关闭",
                                                tint = MochiTheme.colorScheme.onSurfaceVariant,
                                                size = 18.dp,
                                                style = MochiIconStyle.Filled
                                            )
                                        }
                                    }
                                } else null
                            )
                            MochiListRow(
                                title = "进度条样式",
                                chevron = true,
                                onClick = {
                                    showProgressBarStyleDialog = true
                                    showMoreMenu = false
                                },
                                leading = { MochiIcon("stats-chart", style = MochiIconStyle.Filled) }
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }

    val queueState = rememberLazyListState()
    val currentSong = vm.currentSong.value
    var isPlaylistReorderMode by remember { mutableStateOf(false) }
    var isSongReorderMode by remember { mutableStateOf(false) }
    var draggedSongIndex by remember { mutableIntStateOf(-1) }
    var originalDraggedIndex by remember { mutableIntStateOf(-1) }
    var accumulatedDragOffsetY by remember { mutableFloatStateOf(0f) }
    var accumulatedForThreshold by remember { mutableFloatStateOf(0f) }
    var pendingDragSongIndex by remember { mutableIntStateOf(-1) }
    var showAddPlaylistDialog by remember { mutableStateOf(false) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedSongs by remember { mutableStateOf(setOf<String>()) }
    var showAddToPlaylistDialog by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var createPlaylistName by remember { mutableStateOf("") }
    
    LaunchedEffect(currentSong, showQueue) {
        if (showQueue && currentSong != null) {
            val index = vm.playQueue.indexOfFirst { it == currentSong }
            if (index != -1) {
                queueState.animateScrollToItem(index, scrollOffset = 30)
            }
        }
    }
    
    if (showAddPlaylistDialog) {
        AddPlaylistToQueueDialog(
            vm = vm,
            onDismiss = { showAddPlaylistDialog = false },
            onPlaylistSelected = { playlist ->
                vm.addPlaylistToQueue(playlist)
                showAddPlaylistDialog = false
            }
        )
    }

    if (showAddToPlaylistDialog) {
        // 跟着 revision 走：弹窗开着的时候别的页面加了歌单，这里也会换成新的
        val otherPlaylists = remember(PlaylistDataStore.revision) {
            PlaylistDataStore.getAll(context).filter {
                !it.id.startsWith("local_") || it.isLocalPlaylist
            }
        }
        AlertDialog(
            onDismissRequest = { showAddToPlaylistDialog = false },
            title = { Text("添加到歌单") },
            text = {
                Column {
                    if (otherPlaylists.isEmpty()) {
                        Text("没有其他歌单可添加", modifier = Modifier.padding(vertical = 16.dp))
                    } else {
                        otherPlaylists.take(5).forEach { targetPlaylist ->
                            ListItem(
                                headlineContent = { Text(targetPlaylist.name) },
                                supportingContent = { Text("${targetPlaylist.songs.size} 首歌曲") },
                                leadingContent = {
                                    val coverPlaceholder = rememberCoverPlaceholderPainter()
                                    val cover = targetPlaylist.coverPic.ifBlank { null }
                                    if (cover != null) {
                                        AsyncImage(
                                            model = cover,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentScale = ContentScale.Crop,
                                            placeholder = coverPlaceholder,
                                            error = coverPlaceholder
                                        )
                                    } else {
                                        Image(
                                            painter = coverPlaceholder,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentScale = ContentScale.Crop
                                        )
                                    }
                                },
                                modifier = Modifier.clickable {
                                    val songsToAdd = selectedSongs.mapNotNull { key ->
                                        vm.playQueue.find { (it.id.isNotBlank() && it.id == key) || it.url == key }
                                    }
                                    var addedCount = 0
                                    songsToAdd.forEach { s ->
                                        if (PlaylistDataStore.addSongToPlaylist(context, targetPlaylist.id, s)) {
                                            addedCount++
                                        }
                                    }
                                    showAddToPlaylistDialog = false
                                    isSelectionMode = false
                                    selectedSongs = emptySet()
                                    Toast.makeText(context, "已添加 $addedCount 首歌曲到 ${targetPlaylist.name}", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    ListItem(
                        headlineContent = { Text("创建新歌单", color = MaterialTheme.colorScheme.primary) },
                        leadingContent = {
                            Icon(Icons.Default.Add, null, tint = MaterialTheme.colorScheme.primary)
                        },
                        modifier = Modifier.clickable {
                            showAddToPlaylistDialog = false
                            createPlaylistName = ""
                            showCreatePlaylistDialog = true
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAddToPlaylistDialog = false }) {
                    Text("取消")
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text("创建新歌单") },
            text = {
                OutlinedTextField(
                    value = createPlaylistName,
                    onValueChange = { createPlaylistName = it },
                    label = { Text("歌单名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (createPlaylistName.isNotBlank()) {
                            val newPlaylist = PlaylistDataStore.createPlaylist(context, createPlaylistName.trim())
                            val songsToAdd = selectedSongs.mapNotNull { key ->
                                vm.playQueue.find { (it.id.isNotBlank() && it.id == key) || it.url == key }
                            }
                            var addedCount = 0
                            songsToAdd.forEach { s ->
                                if (PlaylistDataStore.addSongToPlaylist(context, newPlaylist.id, s)) {
                                    addedCount++
                                }
                            }
                            showCreatePlaylistDialog = false
                            isSelectionMode = false
                            selectedSongs = emptySet()
                            Toast.makeText(context, "已创建歌单并添加 $addedCount 首歌曲", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = createPlaylistName.isNotBlank()
                ) {
                    Text("创建并添加")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) {
                    Text("取消")
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
    
    // 播放列表改为嵌入播放器中间区域（替换歌词位），见 QueuePage
    
    // 多歌手歌曲：选择要前往的歌手
    val artistPickerScrim by animateFloatAsState(
        targetValue = if (showArtistPicker) 0.26f else 0f,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "artistPickerScrim"
    )
    if (artistPickerScrim > 0.01f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .consumePointerEvents()
                .background(Color.Black.copy(alpha = artistPickerScrim))
                .then(
                    if (showArtistPicker) Modifier.clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { showArtistPicker = false } else Modifier
                )
        )
    }
    AnimatedVisibility(
        visible = showArtistPicker && showMoreMenu.not(),
        enter = fadeIn(tween(180, easing = FastOutSlowInEasing)) +
            scaleIn(initialScale = 0.94f, animationSpec = tween(240, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(140, easing = FastOutSlowInEasing)) +
            scaleOut(targetScale = 0.96f, animationSpec = tween(160, easing = FastOutSlowInEasing))
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 12.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 2.dp,
                shadowElevation = 8.dp
            ) {
                Column(Modifier.padding(vertical = 10.dp)) {
                    Text(
                        text = "选择歌手",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 6.dp)
                    )
                    songArtists.forEach { (artistId, artistName) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable {
                                    showArtistPicker = false
                                    onOpenCollection(CollectionTarget.Artist(artistId))
                                }
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = artistName.take(1),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Text(
                                text = artistName,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
    }

    // 进度条样式选择：与更多菜单同一套悬浮卡片语言（渐入遮罩 + 圆角卡片 + 渐变投影）
    val styleScrimAlpha by animateFloatAsState(
        targetValue = if (showProgressBarStyleDialog) 0.26f else 0f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "styleScrimAlpha"
    )
    val styleShadow by animateDpAsState(
        targetValue = if (showProgressBarStyleDialog) 10.dp else 0.dp,
        animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing),
        label = "styleShadowElevation"
    )
    if (styleScrimAlpha > 0.01f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .consumePointerEvents()
                .background(Color.Black.copy(alpha = styleScrimAlpha))
                .then(
                    if (showProgressBarStyleDialog) Modifier.clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() }
                    ) { showProgressBarStyleDialog = false } else Modifier
                )
        )
    }
    AnimatedVisibility(
        visible = showProgressBarStyleDialog,
        enter = fadeIn(animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)) +
            scaleIn(initialScale = 0.94f, animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)),
        exit = fadeOut(animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing)) +
            scaleOut(targetScale = 0.96f, animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing))
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 2.dp,
                shadowElevation = styleShadow
            ) {
                Column(modifier = Modifier.padding(vertical = 12.dp)) {
                    Text(
                        text = "进度条样式",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 4.dp)
                    )
                    Text(
                        text = "选择播放器底部的进度条外观",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp)
                    )
                    ProgressStyleOption(
                        title = "默认样式",
                        style = ProgressBarStyle.DEFAULT,
                        selected = vm.progressBarStyle.value == ProgressBarStyle.DEFAULT,
                        onSelect = { vm.setProgressBarStyle(ProgressBarStyle.DEFAULT) }
                    )
                    ProgressStyleOption(
                        title = "圆条样式",
                        style = ProgressBarStyle.ROUND,
                        selected = vm.progressBarStyle.value == ProgressBarStyle.ROUND,
                        onSelect = { vm.setProgressBarStyle(ProgressBarStyle.ROUND) }
                    )
                    ProgressStyleOption(
                        title = "音频波形图样式",
                        style = ProgressBarStyle.AUDIO,
                        selected = vm.progressBarStyle.value == ProgressBarStyle.AUDIO,
                        onSelect = { vm.setProgressBarStyle(ProgressBarStyle.AUDIO) }
                    )
                    ProgressStyleOption(
                        title = "流动波浪样式",
                        style = ProgressBarStyle.WAVY,
                        selected = vm.progressBarStyle.value == ProgressBarStyle.WAVY,
                        onSelect = { vm.setProgressBarStyle(ProgressBarStyle.WAVY) }
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, top = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showProgressBarStyleDialog = false }) {
                            Text("完成", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // 播放速度调节弹窗：mochi 拖动条 + 快捷档位芯片，松手即生效
    MochiSpeedDialog(
        visible = showPlaybackSpeedDialog,
        speed = vm.playbackSpeed.value,
        onApply = { vm.setPlaybackSpeed(it) },
        onDismiss = { showPlaybackSpeedDialog = false }
    )

    // 播放模式选择弹窗：mochi 单选列表，点行即时生效，弹窗留着读说明
    MochiPlayModeDialog(
        visible = showPlayModeDialog,
        current = vm.playMode.value,
        onSelect = { vm.setPlayMode(it) },
        onDismiss = { showPlayModeDialog = false }
    )
}

/**
 * 分p视频胶囊标识，与歌单详情页样式一致
 */
@Composable
fun MultiPageTaijiBadge(
    pageIndex: Int,
    pageCount: Int,
    modifier: Modifier = Modifier
) {
    Badge(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier
    ) {
        Text("P$pageIndex/$pageCount", fontSize = 11.sp)
    }
}

@Composable
fun PreviewBadge(modifier: Modifier = Modifier) {
    Badge(
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier
    ) {
        Text("试听", fontSize = 11.sp)
    }
}

/**
 * 逐字歌词列表（仿 Neri AppleMusicLyric）。
 * 外层仅依赖 currentIndex（VM 每 500ms 更新一次），避免逐帧重组。
 * 当前行内的逐字动画由 AppleMusicActiveLine 内部自行驱动。
 */
@Composable
fun LyricList(vm: MusicViewModel) {
    val listState = rememberLazyListState()
    val currentIndex by vm.currentLineIndex
    // currentPosition 读取仅用于传递给当前行做内部动画，不用于外层重组判断
    val currentPositionMs by remember { derivedStateOf { vm.currentPosition.longValue } }

    LaunchedEffect(currentIndex) {
        if (vm.currentLrc.isNotEmpty())
            listState.animateScrollToItem(currentIndex)
    }

    val transByIndex = remember(vm.currentLrc.size, vm.currentTranslatedLrc.size) {
        matchTranslationsToLineIndices(vm.currentLrc, vm.currentTranslatedLrc)
    }
    // 罗马音与主歌词的时间轴对齐
    val romaByIndex = remember(vm.currentLrc.size, vm.currentRomaLrc.size) {
        matchTranslationsToLineIndices(vm.currentLrc, vm.currentRomaLrc)
    }

    val activeColor = MaterialTheme.colorScheme.primary
    val playedColor = Color.White.copy(alpha = 0.55f)
    val inactiveColor = Color.White.copy(alpha = 0.30f)

    // 读取歌词字体大小设置
    val context = LocalContext.current
    val lyricFontSize = remember {
        mutableStateOf(PlaybackSettingsStore.getLyricFontSize(context))
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .verticalEdgeFade(fadeHeight = 72.dp),
        contentAlignment = Alignment.Center
    ) {
        val centerPad = maxHeight / 5f
        val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.Start,
            contentPadding = PaddingValues(top = centerPad, bottom = centerPad + navBarPadding)
        ) {
            itemsIndexed(vm.currentLrc, key = { idx, line -> "${line.startTimeMs}:${line.endTimeMs}:$idx" }) { index, line ->
                val isCurrent by remember {
                    derivedStateOf { index == currentIndex }
                }
                val isPlayed by remember {
                    derivedStateOf { index < currentIndex }
                }

                Column(
                    horizontalAlignment = Alignment.Start,
                    modifier = Modifier
                        .fillMaxWidth()
                        // 点击跳转的水波纹裁到圆角里，行内命中区域不变
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { vm.seekTo(line.startTimeMs) }
                        .padding(vertical = 8.dp)
                ) {
                    if (isCurrent) {
                        AppleMusicActiveLine(
                            line = line,
                            currentTimeMs = currentPositionMs,
                            activeColor = activeColor,
                            inactiveColor = activeColor.copy(alpha = 0.30f),
                            fontSize = lyricFontSize.value.sp,
                            fadeWidth = 12.dp
                        )
                    } else {
                        Text(
                            text = line.text,
                            color = if (isPlayed) playedColor else inactiveColor,
                            fontSize = lyricFontSize.value.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    transByIndex[index]?.let { t ->
                        Text(
                            text = t.text,
                            color = if (isCurrent) activeColor.copy(alpha = 0.85f)
                                    else Color.White.copy(alpha = if (isPlayed) 0.55f else 0.30f),
                            fontSize = (lyricFontSize.value * 0.78f).sp,
                            fontWeight = FontWeight.Normal,
                            textAlign = TextAlign.Start,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 4.dp, bottom = 2.dp).fillMaxWidth()
                        )
                    }
                    // 罗马音：固定在翻译下方，比翻译再低一档；当前行有逐字时间戳时同样逐字
                    romaByIndex[index]?.let { r ->
                        if (isCurrent && !r.words.isNullOrEmpty()) {
                            AppleMusicActiveLine(
                                line = r,
                                currentTimeMs = currentPositionMs,
                                activeColor = activeColor.copy(alpha = 0.9f),
                                inactiveColor = Color.White.copy(alpha = 0.28f),
                                fontSize = (lyricFontSize.value * 0.72f).sp,
                                fadeWidth = 10.dp
                            )
                        } else {
                            Text(
                                text = r.text,
                                color = if (isCurrent) activeColor.copy(alpha = 0.72f)
                                        else Color.White.copy(alpha = if (isPlayed) 0.46f else 0.26f),
                                fontSize = (lyricFontSize.value * 0.72f).sp,
                                fontWeight = FontWeight.Normal,
                                textAlign = TextAlign.Start,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp).fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 歌词控件上下边界渐变模糊
 * 参考 NeriPlayer 实现，使用 DstIn 混合模式绘制垂直渐变遮罩
 */
private fun Modifier.verticalEdgeFade(fadeHeight: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val edge = (fadeHeight.toPx() / size.height).coerceIn(0f, 0.5f)
        val brush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f       to Color.Transparent,
                edge       to Color.Black,
                (1f - edge) to Color.Black,
                1.0f       to Color.Transparent
            )
        )
        drawRect(brush = brush, size = size, blendMode = BlendMode.DstIn)
    }

/**
 * 格式化时间
 * 将毫秒转换为 mm:ss 格式
 * @param ms 毫秒数
 * @return 格式化后的时间字符串
 */
fun formatTime(ms: Long): String {
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%02d:%02d".format(min, sec)
}

@Composable
fun AddPlaylistToQueueDialog(
    vm: MusicViewModel,
    isVisible: Boolean = true,
    onDismiss: () -> Unit,
    onPlaylistSelected: (PlaylistQueueItem) -> Unit
) {
    val context = LocalContext.current
    var userPlaylists by remember { mutableStateOf<List<UserSyncedPlaylist>>(emptyList()) }
    var homePlaylists by remember { mutableStateOf<List<HomePlaylistInfo>>(emptyList()) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    
    LaunchedEffect(Unit) {
        isLoading = true
        userPlaylists = PlaylistDataStore.getAll(context)
        homePlaylists = PlaylistSyncManager.getAllHomePlaylists()
        isLoading = false
    }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加到播放队列") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    TabRow(selectedTabIndex = selectedTab) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text("我的歌单") }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("推荐歌单") }
                        )
                    }
                    
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    when (selectedTab) {
                        0 -> {
                            if (userPlaylists.isEmpty()) {
                                Text(
                                    "暂无歌单",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 32.dp)
                                )
                            } else {
                                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                                    items(userPlaylists, key = { it.id.ifBlank { it.name } }) { playlist ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    onPlaylistSelected(
                                                        PlaylistQueueItem(
                                                            id = playlist.id,
                                                            name = playlist.name,
                                                            coverPic = playlist.coverPic,
                                                            songs = playlist.songs
                                                        )
                                                    )
                                                }
                                                .padding(vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AsyncImage(
                                                model = playlist.coverPic,
                                                contentDescription = null,
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .clip(RoundedCornerShape(8.dp)),
                                                contentScale = ContentScale.Crop,
                                                placeholder = rememberCoverPlaceholderPainter(),
                                                error = rememberCoverPlaceholderPainter()
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = playlist.name,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    fontSize = 15.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${playlist.songs.size} 首",
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    fontSize = 12.sp
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.Default.Add,
                                                contentDescription = "添加",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        Divider(color = MaterialTheme.colorScheme.onSurface.copy(0.1f))
                                    }
                                }
                            }
                        }
                        1 -> {
                            LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                                items(homePlaylists, key = { it.playlistId.ifBlank { it.name } }) { playlist ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                scope.launch {
                                                    val songs = PlaylistSyncManager.fetchPlaylist(playlist.playlistId, context)
                                                    if (!songs.isNullOrEmpty()) {
                                                        onPlaylistSelected(
                                                            PlaylistQueueItem(
                                                                id = playlist.playlistId,
                                                                name = playlist.name,
                                                                coverPic = playlist.coverUrl,
                                                                songs = songs
                                                            )
                                                        )
                                                    }
                                                }
                                            }
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AsyncImage(
                                            model = playlist.coverUrl,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(RoundedCornerShape(8.dp)),
                                            contentScale = ContentScale.Crop,
                                            placeholder = rememberCoverPlaceholderPainter(),
                                            error = rememberCoverPlaceholderPainter()
                                        )
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = playlist.name,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontSize = 15.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = playlist.subTitle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.Default.Add,
                                            contentDescription = "添加",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Divider(color = MaterialTheme.colorScheme.onSurface.copy(0.1f))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}
