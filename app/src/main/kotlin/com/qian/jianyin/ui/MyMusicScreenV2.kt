package com.qian.jianyin

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qian.jianyin.ui.shapes.PlayButtonShape
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.abs
import kotlin.math.roundToInt
import com.qian.jianyin.bili.BiliWebLoginHelper
import com.qian.jianyin.bili.BiliApi
import com.qian.jianyin.netease.api.NeteaseApiService
import com.qian.jianyin.sync.PlaylistChangeSync
import com.qian.jianyin.R
import com.qian.jianyin.MainActivity
import com.qian.jianyin.BuildConfig
import com.qian.jianyin.ui.ThemeColorUtil
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import com.qian.jianyin.util.VibrationManager
import android.app.Activity


/** 淡入淡出曲线名称，与 DownloadSettingsStore 中的 0/1/2 对应。 */
private fun fadeCurveName(curve: Int): String = when (curve) {
    1 -> "平滑"
    2 -> "线性"
    else -> "等功率"
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalAnimationApi::class, ExperimentalHazeApi::class)
@Composable
fun MyMusicScreenV2(
    vm: MusicViewModel,
    innerPadding: PaddingValues,
    refreshTrigger: Int,
    onLocateActionChange: ((() -> Unit)?) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme

    // 歌单数据状态
    val syncedPlaylists = remember { mutableStateListOf<UserSyncedPlaylist>() }

    // 歌单排序模式：true=按播放次数，false=手动顺序
    var sortPlaylistsByPlays by remember {
        mutableStateOf(PlaylistDataStore.isPlaylistSortedByPlays(context))
    }
    var showPlaylistSortMenu by remember { mutableStateOf(false) }


    // 弹窗与菜单状态
    var isSyncingAll by remember { mutableStateOf(false) }

    var selectedPlaylistForMenu by remember { mutableStateOf<UserSyncedPlaylist?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var newNameInput by remember { mutableStateOf("") }

    // 新增：设置相关状态
    var showDownloadPathDialog by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    // 音质设置相关状态

    // 歌词来源设置相关状态
    var showLyricSourceDialog by remember { mutableStateOf(false) }
    var selectedLyricSource by remember {
        mutableStateOf(
            DownloadSettingsStore.getLyricSource(
                context
            )
        )
    } // 0: 内嵌, 1: 网络

    // 歌词字体大小设置相关状态
    var showLyricFontSizeDialog by remember { mutableStateOf(false) }
    var lyricFontSize by remember {
        mutableStateOf(
            PlaybackSettingsStore.getLyricFontSize(context)
        )
    }

    // 屏幕常亮设置相关状态
    var keepScreenOnEnabled by remember {
        mutableStateOf(
            PlaybackSettingsStore.isKeepScreenOnEnabled(context)
        )
    }

    // 播放按钮旋转与形状设置
    var playButtonRotateEnabled by remember {
        mutableStateOf(
            PlaybackSettingsStore.isPlayButtonRotateEnabled(context)
        )
    }
    var playButtonShapeKey by remember {
        mutableStateOf(
            PlaybackSettingsStore.getPlayButtonShape(context)
        )
    }
    var showPlayButtonShapeDialog by remember { mutableStateOf(false) }


    // 渐变层亮度设置相关状态
    var showGradientBrightnessDialog by remember { mutableStateOf(false) }
    var gradientBrightnessMultiplier by remember {
        mutableStateOf(
            PlaybackSettingsStore.getGradientBrightnessMultiplier(context)
        )
    }

    // 歌曲淡入淡出设置
    var fadeEnabled by remember {
        mutableStateOf(
            DownloadSettingsStore.isFadeEnabled(context)
        )
    }
    var fadeDuration by remember {
        mutableStateOf(
            DownloadSettingsStore.getFadeDuration(context)
        )
    }
    var fadeCurve by remember {
        mutableStateOf(
            DownloadSettingsStore.getFadeCurve(context)
        )
    }
    var showFadeDurationDialog by remember { mutableStateOf(false) }


    // 自动缓存设置
    var autoCacheEnabled by remember {
        mutableStateOf(
            DownloadSettingsStore.isAutoCacheEnabled(context)
        )
    }

    // 默认音乐打开方式设置
    var defaultOpenerEnabled by remember {
        mutableStateOf(
            DownloadSettingsStore.isDefaultMusicOpenerEnabled(context)
        )
    }

    // Haze效果开关
    var hazeEffectEnabled by remember {
        mutableStateOf(
            DownloadSettingsStore.isHazeEffectEnabled(context)
        )
    }

    // 备用音源设置相关状态
    var showBackupAudioDialog by remember { mutableStateOf(false) }
    var backupAudioApiUrl by remember {
        mutableStateOf(
            DownloadSettingsStore.getBackupAudioApiUrl(context)
        )
    }

    // 深色模式设置相关状态
    var showDarkModeDialog by remember { mutableStateOf(false) }
    var selectedDarkMode by remember {
        mutableStateOf(
            DownloadSettingsStore.getDarkMode(context)
        )
    } // 0: 跟随系统, 1: 浅色, 2: 深色

    // 主题色设置相关状态
    var showThemeDialog by remember { mutableStateOf(false) }
    var selectedThemeSource by remember { mutableStateOf(DownloadSettingsStore.getThemeSource(context)) }
    var selectedSeedColor by remember { mutableStateOf(DownloadSettingsStore.getSeedColor(context)) }

    // 启动设置相关状态
    var showStartupSettingsDialog by remember { mutableStateOf(false) }
    var showNeteaseCookieDialog by remember { mutableStateOf(false) }
    var showNeteasePhoneCodeDialog by remember { mutableStateOf(false) }
    var neteaseLoggedIn by remember { mutableStateOf(NeteaseApiService.isLoggedIn) }
    var showAccountExpand by remember { mutableStateOf(false) }
    var showPlayerExpand by remember { mutableStateOf(false) }
    var keepPlaylistOnExitEnabled by remember {
        mutableStateOf(
            DownloadSettingsStore.isKeepPlaylistOnExitEnabled(context)
        )
    }
    var autoPlayOnStartEnabled by remember {
        mutableStateOf(
            DownloadSettingsStore.isAutoPlayOnStartEnabled(context)
        )
    }

    // 从 PackageManager 获取应用版本号，并自动添加 debug/release 后缀
    val appVersion = remember {
        try {
            val versionName =
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
                    ?: "未知版本"
            val buildType = if (BuildConfig.DEBUG) "debug" else "release"
            "$versionName-$buildType"
        } catch (e: Exception) {
            "未知版本"
        }
    }

    // 本地音乐管理
    val localMusicManager = remember { LocalMusicManager(context) }
    var isScanningLocalMusic by remember { mutableStateOf(false) }
    var folderUri by remember { mutableStateOf<Uri?>(null) }

    // 从分享内容中提取歌单ID
    fun extractPlaylistId(shareContent: String): String? {
        // 尝试从URL中提取id参数
        val regex = Regex("id=([0-9]+)")
        val matchResult = regex.find(shareContent)
        return matchResult?.groupValues?.get(1)
    }

    // 处理文件夹选择结果
    LaunchedEffect(folderUri) {
        folderUri?.let { uri ->
            // 从Uri获取文件夹路径
            val folderPath = localMusicManager.getPathFromUri(uri)

            if (folderPath != null) {
                // 扫描本地歌曲
                isScanningLocalMusic = true
                try {
                    val songs = localMusicManager.scanFolder(folderPath)
                    if (songs.isNotEmpty()) {
                        // 创建本地歌单
                        val playlistId = "local_${System.currentTimeMillis()}"
                        val playlistName = "本地歌单_${songs.size}首"
                        val newPlaylist = UserSyncedPlaylist(
                            id = playlistId,
                            name = playlistName,
                            coverPic = "", // 本地歌单默认无封面
                            songs = songs
                        )
                        PlaylistDataStore.save(context, newPlaylist)
                        syncedPlaylists.clear()
                        syncedPlaylists.addAll(PlaylistDataStore.getAll(context))
                        Toast.makeText(
                            context,
                            "本地歌单导入成功，共 ${songs.size} 首歌曲",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        Toast.makeText(context, "未找到音乐文件", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(context, "扫描失败：${e.message}", Toast.LENGTH_SHORT).show()
                } finally {
                    isScanningLocalMusic = false
                    folderUri = null
                }
            }
        }
    }

    /**
     * 歌单只在 IO 线程读一份，读完整块换上去。
     *
     * 原来每个入口（首次进入、refreshTrigger、playlistUpdateTrigger、回到根页、同步完）
     * 各自 `clear()` + `addAll(getAll())`：getAll 在主线程解析整份 JSON，歌单一多就卡一帧；
     * clear 和 addAll 还是两次改动，列表会闪一下。
     */
    suspend fun reloadPlaylists() {
        val fresh = withContext(Dispatchers.IO) {
            // 确保「我喜欢的」这张收藏歌单存在（不存在时这里会补建，顺手 bump revision）
            PlaylistDataStore.getFavoritesPlaylist(context)
            PlaylistDataStore.getAll(context)
        }
        Snapshot.withMutableSnapshot {
            syncedPlaylists.clear()
            syncedPlaylists.addAll(fresh)
        }
    }

    // 唯一的刷新入口：PlaylistDataStore 里任何一次写入都会让 revision +1，
    // 播放器红心、搜索页加歌单、账号同步、删除/排序全都算，不用每个操作各自记得通知这一页
    LaunchedEffect(PlaylistDataStore.revision, refreshTrigger, vm.playlistUpdateTrigger.intValue) {
        reloadPlaylists()
    }

    // 从别的 Activity 回来（登录网易云 / B 站）也重读一次；有缓存时这一步几乎不花时间
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                neteaseLoggedIn = NeteaseApiService.isLoggedIn
                scope.launch { reloadPlaylists() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 歌单显示列表：按播放次数排序或保持手动顺序
    val displayPlaylists by remember {
        derivedStateOf {
            if (sortPlaylistsByPlays) {
                // 读一下统计版本号：播放次数变了这里就重排（计数有缓存，不会每次重解析 JSON）
                PlaylistDataStore.playStatsRevision
                val counts = PlaylistDataStore.getPlayCounts(context)
                syncedPlaylists.sortedByDescending { counts[it.id] ?: 0L }
            } else {
                syncedPlaylists.toList()
            }
        }
    }

    // 资料库的三个入口：我喜欢的 / 网易云歌单 / B 站收藏夹
    val favoritesPlaylist = syncedPlaylists.firstOrNull { PlaylistDataStore.isFavoritesPlaylist(it.id) }
    val neteasePlaylists = displayPlaylists.filter { it.id.toLongOrNull() != null }
    val biliPlaylists = displayPlaylists.filter { it.id.startsWith("bili_") }

    // 资料库右上角的同步：网易云歌单 + 收藏、B 站收藏夹，拉完重读本地歌单
    val syncLibraryAccounts: () -> Unit = {
        if (!isSyncingAll) {
            scope.launch {
                isSyncingAll = true
                try {
                    val neteaseLoggedIn = NeteaseApiService.isLoggedIn
                    val biliLoggedIn = vm.biliLoginState.value == MusicViewModel.BiliLoginState.LoggedIn
                    // 手动同步连歌曲一起拉：只同步元数据的话，同步完歌单里还是本地旧顺序
                    if (neteaseLoggedIn) vm.syncNeteaseUserPlaylists(refreshSongs = true)
                    if (biliLoggedIn) vm.syncBiliPlaylists(refreshSongs = true)
                    reloadPlaylists()
                    Toast.makeText(
                        context,
                        if (neteaseLoggedIn || biliLoggedIn) "同步完成" else "请先登录账号",
                        Toast.LENGTH_SHORT
                    ).show()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(context, "同步失败：${e.message}", Toast.LENGTH_SHORT).show()
                } finally {
                    // 异常也要解锁，不然右上角那个按钮会一直转圈
                    isSyncingAll = false
                }
            }
        }
    }

    // 页面栈：资料库（自带导航）+ 设置 / 设置子页，Cirro 式推入过渡
            LibraryMochiScreen(
                vm = vm,
                bottomInset = innerPadding.calculateBottomPadding(),
                onLocateActionChange = onLocateActionChange,
                favorites = favoritesPlaylist,
                neteasePlaylists = neteasePlaylists,
                biliPlaylists = biliPlaylists,
                isSyncing = isSyncingAll,
                onSync = syncLibraryAccounts,
                onPlaylistMore = { selectedPlaylistForMenu = it },
                // 回到根页兜底重读一次（revision 通常已经触发过了，这里只防外部直接改文件）
                onBackToRoot = { scope.launch { reloadPlaylists() } },
                settingsContent = { route, nav ->
                    SettingsRoutes(
                        route = route,
                        nav = nav,
                        state = SettingsState(
                            appVersion = appVersion,
                            neteaseLoggedIn = neteaseLoggedIn,
                            biliStatus = when (vm.biliLoginState.value) {
                                MusicViewModel.BiliLoginState.LoggedIn -> "已登录"
                                MusicViewModel.BiliLoginState.NotLoggedIn -> "未登录"
                                MusicViewModel.BiliLoginState.Expired -> "已过期"
                                MusicViewModel.BiliLoginState.Unknown -> "检查中"
                            },
                            fadeEnabled = fadeEnabled,
                            fadeSummary = if (fadeEnabled) {
                                "${fadeDuration}ms · ${fadeCurveName(fadeCurve)}"
                            } else {
                                "已关闭 · 点击设置时长"
                            },
                            autoCacheEnabled = autoCacheEnabled,
                            backupAudioStatus = if (backupAudioApiUrl.isBlank()) "未设置" else "已设置",
                            darkMode = when (selectedDarkMode) {
                                1 -> "浅色"
                                2 -> "深色"
                                else -> "跟随系统"
                            },
                            theme = when (selectedThemeSource) {
                                1 -> "壁纸取色"
                                2 -> "专辑封面"
                                else -> "内置配色"
                            },
                            lyricFontSize = "${lyricFontSize.toInt()}sp",
                            gradientBrightness = "${(gradientBrightnessMultiplier * 100).toInt()}%",
                            keepScreenOn = keepScreenOnEnabled,
                            playButtonRotate = playButtonRotateEnabled,
                            playButtonShape = PlayButtonShape.fromKey(playButtonShapeKey).label
                        ),
                        actions = SettingsActions(
                            onBack = { nav.pop() },
                            onNeteaseAccount = { (context as MainActivity).startNeteaseLogin() },
                            onNeteasePhoneCodeLogin = { showNeteasePhoneCodeDialog = true },
                            onNeteaseCookieLogin = { showNeteaseCookieDialog = true },
                            onNeteaseLogout = {
                                NeteaseApiService.logout()
                                neteaseLoggedIn = false
                                Toast.makeText(context, "已退出网易云登录", Toast.LENGTH_SHORT).show()
                            },
                            onBiliLogin = { (context as MainActivity).startBiliLogin() },
                            onBiliLogout = {
                                com.qian.jianyin.bili.BiliApi.getInstance(context).clearCookies()
                                vm.biliLoginState.value = MusicViewModel.BiliLoginState.NotLoggedIn
                                Toast.makeText(context, "已退出B站登录", Toast.LENGTH_SHORT).show()
                            },
                            onBackup = { showBackupDialog = true },
                            onLyricFontSize = {
                                lyricFontSize = PlaybackSettingsStore.getLyricFontSize(context)
                                showLyricFontSizeDialog = true
                            },
                            onGradientBrightness = {
                                gradientBrightnessMultiplier =
                                    PlaybackSettingsStore.getGradientBrightnessMultiplier(context)
                                showGradientBrightnessDialog = true
                            },
                            onKeepScreenOnToggle = { enabled ->
                                keepScreenOnEnabled = enabled
                                PlaybackSettingsStore.setKeepScreenOnEnabled(context, enabled)
                            },
                            onPlayButtonRotateToggle = { enabled ->
                                playButtonRotateEnabled = enabled
                                PlaybackSettingsStore.setPlayButtonRotateEnabled(context, enabled)
                            },
                            onPlayButtonShape = {
                                playButtonShapeKey = PlaybackSettingsStore.getPlayButtonShape(context)
                                showPlayButtonShapeDialog = true
                            },
                            onFadeToggle = { enabled ->
                                fadeEnabled = enabled
                                DownloadSettingsStore.setFadeEnabled(context, enabled)
                            },
                            onFadeDetail = {
                                fadeDuration = DownloadSettingsStore.getFadeDuration(context)
                                showFadeDurationDialog = true
                            },
                            onStartup = { showStartupSettingsDialog = true },
                            onDownloadPath = { showDownloadPathDialog = true },
                            onAutoCacheToggle = { enabled ->
                                autoCacheEnabled = enabled
                                DownloadSettingsStore.setAutoCacheEnabled(context, enabled)
                            },
                            onBackupAudio = {
                                backupAudioApiUrl = DownloadSettingsStore.getBackupAudioApiUrl(context)
                                showBackupAudioDialog = true
                            },
                            onDarkMode = {
                                selectedDarkMode = DownloadSettingsStore.getDarkMode(context)
                                showDarkModeDialog = true
                            },
                            onTheme = {
                                selectedThemeSource = DownloadSettingsStore.getThemeSource(context)
                                selectedSeedColor = DownloadSettingsStore.getSeedColor(context)
                                showThemeDialog = true
                            },
                        ),
                        neteaseIcon = painterResource(R.drawable.ic_netease_cloud_music),
                        biliIcon = painterResource(R.drawable.ic_bilibili)
                    )
                }
            )

                // --- 歌单菜单：mochi 弹窗 ---
                if (selectedPlaylistForMenu != null) {
                    val target = selectedPlaylistForMenu!!
                    val isFavoritesPlaylist = PlaylistDataStore.isFavoritesPlaylist(target.id)
                    val index = syncedPlaylists.indexOfFirst { it.id == target.id }
                    MochiActionsDialog(
                        visible = true,
                        title = target.name,
                        actions = buildList {
                            add(
                                MochiDialogAction(
                                    label = "重命名",
                                    enabled = !isFavoritesPlaylist,
                                    onClick = {
                                        newNameInput = target.name
                                        showRenameDialog = true
                                    }
                                )
                            )
                            add(
                                MochiDialogAction(
                                    label = "上移",
                                    enabled = index > 0,
                                    onClick = {
                                        if (index > 0) {
                                            val temp = syncedPlaylists[index]
                                            syncedPlaylists[index] = syncedPlaylists[index - 1]
                                            syncedPlaylists[index - 1] = temp
                                            PlaylistDataStore.savePlaylistsOrder(context, syncedPlaylists.toList())
                                        }
                                        selectedPlaylistForMenu = null
                                    }
                                )
                            )
                            add(
                                MochiDialogAction(
                                    label = "下移",
                                    enabled = index in 0 until syncedPlaylists.lastIndex,
                                    onClick = {
                                        if (index in 0 until syncedPlaylists.lastIndex) {
                                            val temp = syncedPlaylists[index]
                                            syncedPlaylists[index] = syncedPlaylists[index + 1]
                                            syncedPlaylists[index + 1] = temp
                                            PlaylistDataStore.savePlaylistsOrder(context, syncedPlaylists.toList())
                                        }
                                        selectedPlaylistForMenu = null
                                    }
                                )
                            )
                            add(
                                MochiDialogAction(
                                    label = "删除歌单",
                                    role = MochiDialogActionRole.Destructive,
                                    enabled = !isFavoritesPlaylist,
                                    onClick = {
                                        if (!isFavoritesPlaylist) {
                                            PlaylistDataStore.safeDelete(context, target.id)
                                            syncedPlaylists.remove(target)
                                        }
                                        selectedPlaylistForMenu = null
                                    }
                                )
                            )
                            add(MochiDialogAction("取消", MochiDialogActionRole.Cancel))
                        },
                        onDismiss = { selectedPlaylistForMenu = null }
                    )
                }

                // --- 重命名：mochi 输入弹窗 ---
                if (showRenameDialog) {
                    MochiInputDialog(
                        visible = true,
                        title = "重命名歌单",
                        message = "改完立刻生效，账号歌单只改本地名字。",
                        value = newNameInput,
                        placeholder = "歌单名称",
                        onValueChange = { newNameInput = it },
                        onDismiss = {
                            showRenameDialog = false
                            selectedPlaylistForMenu = null
                        },
                        onConfirm = {
                            selectedPlaylistForMenu?.let { playlist ->
                                val updated = playlist.copy(name = newNameInput.trim())
                                if (PlaylistDataStore.safeUpdate(context, updated)) {
                                    val idx = syncedPlaylists.indexOfFirst { p -> p.id == playlist.id }
                                    if (idx != -1) syncedPlaylists[idx] = updated
                                }
                            }
                            showRenameDialog = false
                            selectedPlaylistForMenu = null
                        }
                    )
                }

        // 备用音源：一个输入框
        MochiInputDialog(
            visible = showBackupAudioDialog,
            title = "备用音源",
            message = "官方音源放不出声时，用这里的 meting-api 地址兜底。",
            value = backupAudioApiUrl,
            placeholder = "输入 API 地址",
            onValueChange = { backupAudioApiUrl = it },
            onDismiss = { showBackupAudioDialog = false },
            onConfirm = {
                DownloadSettingsStore.setBackupAudioApiUrl(context, backupAudioApiUrl)
                showBackupAudioDialog = false
                Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
            },
            extraAction = if (backupAudioApiUrl.isNotBlank()) {
                MochiDialogAction(
                    label = "清除",
                    role = MochiDialogActionRole.Destructive,
                    onClick = {
                        backupAudioApiUrl = ""
                        DownloadSettingsStore.setBackupAudioApiUrl(context, "")
                        showBackupAudioDialog = false
                    }
                )
            } else null
        )

        // 下载位置：默认路径 / 自定义目录，选目录仍走系统选择器
        MochiDownloadPathDialog(
            visible = showDownloadPathDialog,
            onDismiss = { showDownloadPathDialog = false }
        )

        // 歌词来源
        MochiChoiceDialog(
            visible = showLyricSourceDialog,
            title = "本地音乐歌词来源",
            options = listOf(0 to "音频内嵌歌词", 1 to "网络歌词"),
            selected = selectedLyricSource,
            onSelect = { selectedLyricSource = it },
            onDismiss = { showLyricSourceDialog = false }
        )

        // 歌词字号
        MochiSliderDialog(
            visible = showLyricFontSizeDialog,
            title = "歌词字体大小",
            value = lyricFontSize,
            valueRange = 12f..32f,
            valueText = "${lyricFontSize.toInt()}sp",
            onValueChange = {
                lyricFontSize = it
                PlaybackSettingsStore.setLyricFontSize(context, it)
            },
            onDismiss = { showLyricFontSizeDialog = false }
        )

        // 播放按钮形状
        MochiStringChoiceDialog(
            visible = showPlayButtonShapeDialog,
            title = "播放按钮形状",
            options = PlayButtonShape.entries.map { it.key to it.label },
            selected = playButtonShapeKey,
            onSelect = {
                playButtonShapeKey = it
                PlaybackSettingsStore.setPlayButtonShape(context, it)
            },
            onDismiss = { showPlayButtonShapeDialog = false }
        )

        // 渐变层亮度
        MochiSliderDialog(
            visible = showGradientBrightnessDialog,
            title = "渐变层亮度",
            value = gradientBrightnessMultiplier,
            valueRange = 0.2f..2f,
            valueText = "${(gradientBrightnessMultiplier * 100).toInt()}%",
            onValueChange = {
                gradientBrightnessMultiplier = it
                PlaybackSettingsStore.setGradientBrightnessMultiplier(context, it)
            },
            onDismiss = { showGradientBrightnessDialog = false }
        )

        // 淡入淡出：开关 + 时长 + 曲线
        MochiFadeDialog(
            visible = showFadeDurationDialog,
            enabled = fadeEnabled,
            duration = fadeDuration,
            curve = fadeCurve,
            onEnabledChange = {
                fadeEnabled = it
                DownloadSettingsStore.setFadeEnabled(context, it)
            },
            onDurationChange = {
                fadeDuration = it
                DownloadSettingsStore.setFadeDuration(context, it)
            },
            onCurveChange = {
                fadeCurve = it
                DownloadSettingsStore.setFadeCurve(context, it)
            },
            onDismiss = { showFadeDurationDialog = false }
        )

        // 深色模式
        MochiChoiceDialog(
            visible = showDarkModeDialog,
            title = "深色模式",
            options = listOf(0 to "跟随系统", 1 to "浅色", 2 to "深色"),
            selected = selectedDarkMode,
            onSelect = {
                selectedDarkMode = it
                DownloadSettingsStore.setDarkMode(context, it)
            },
            onDismiss = { showDarkModeDialog = false }
        )

        // 主题色：内置 / 壁纸 / 专辑封面 / 自选预设色，和引导页是同一套
        MochiThemeDialog(
            visible = showThemeDialog,
            themeSource = selectedThemeSource,
            seedColor = selectedSeedColor,
            onSourceChange = { source ->
                selectedThemeSource = source
                DownloadSettingsStore.setThemeSource(context, source)
            },
            onSeedChange = { color, source ->
                selectedSeedColor = color
                DownloadSettingsStore.setSeedColor(context, color)
                DownloadSettingsStore.setThemeSource(context, source)
                selectedThemeSource = source
            },
            onDismiss = { showThemeDialog = false }
        )

        // 启动设置
        MochiSwitchDialog(
            visible = showStartupSettingsDialog,
            title = "启动设置",
            rows = listOf(
                MochiSwitchRow(
                    title = "退出后保留歌单",
                    subtitle = "杀掉应用再打开，队列还在",
                    checked = keepPlaylistOnExitEnabled
                ),
                MochiSwitchRow(
                    title = "启动自动播放",
                    subtitle = "打开应用接着放上次那首",
                    checked = autoPlayOnStartEnabled
                )
            ),
            onToggle = { index, checked ->
                if (index == 0) {
                    keepPlaylistOnExitEnabled = checked
                    DownloadSettingsStore.setKeepPlaylistOnExitEnabled(context, checked)
                } else {
                    autoPlayOnStartEnabled = checked
                    DownloadSettingsStore.setAutoPlayOnStartEnabled(context, checked)
                }
            },
            onDismiss = { showStartupSettingsDialog = false }
        )

    NeteaseCookieLoginDialog(
        show = showNeteaseCookieDialog,
        onDismiss = { showNeteaseCookieDialog = false },
        onLogin = { rawCookie ->
            val ok = NeteaseApiService.loginByCookie(rawCookie)
            if (ok) {
                neteaseLoggedIn = true
                scope.launch {
                    val synced = vm.syncNeteaseUserPlaylists()
                    reloadPlaylists()
                    if ((synced?.size ?: 0) > 0) {
                        Toast.makeText(
                            context,
                            "已同步 ${synced?.size} 个网易云歌单",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            ok
        }
    )

    NeteasePhoneCodeLoginDialog(
        show = showNeteasePhoneCodeDialog,
        onDismiss = { showNeteasePhoneCodeDialog = false },
        onSendCode = { phone -> NeteaseApiService.sendLoginCode(phone) },
        onLogin = { phone, code ->
            val ok = NeteaseApiService.loginByPhoneCode(phone, code)
            if (ok) {
                neteaseLoggedIn = true
                scope.launch {
                    val synced = vm.syncNeteaseUserPlaylists()
                    reloadPlaylists()
                    if ((synced?.size ?: 0) > 0) {
                        Toast.makeText(
                            context,
                            "已同步 ${synced?.size} 个网易云歌单",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
            ok
        }
    )

    MochiBackupDialog(
        visible = showBackupDialog,
        onDismiss = { showBackupDialog = false }
    )
    }


/**
 * 进入歌单时按来源重新拉取歌曲并写回本地存储。
 * 收藏歌单是本地维护的数据（不来自服务器），不参与刷新。
 * @return 内容有变化时返回更新后的歌单，无变化或失败返回 null
 */
internal suspend fun refreshPlaylistSongs(
    context: Context,
    playlist: UserSyncedPlaylist
): UserSyncedPlaylist? = withContext(Dispatchers.IO) {
    if (PlaylistDataStore.isFavoritesPlaylist(playlist.id)) return@withContext null

    val songs: List<Song>? = when {
        playlist.id.startsWith("local_") && !playlist.isLocalPlaylist -> {
            val firstUrl = playlist.songs.firstOrNull()?.url.orEmpty()
            val folderPath = if (firstUrl.isNotEmpty()) File(firstUrl).parent else null
            if (folderPath == null) {
                null
            } else {
                LocalMusicManager(context).scanFolder(folderPath).map { song ->
                    val customCover = SongCustomDataStore.getCover(context, song.url)
                    if (customCover.isNotEmpty()) song.copy(pic = customCover) else song
                }
            }
        }

        playlist.id.startsWith("local_") -> null   // 用户自建歌单是本地数据，不刷新

        playlist.id.startsWith("bili_") -> {
            val folderId = playlist.id.removePrefix("bili_").toLongOrNull()
            if (folderId == null) null
            else BiliPlaylistSyncManager.fetchPlaylistItems(context, folderId)
        }

        else -> PlaylistSyncManager.fetchPlaylist(playlist.id, context)
    }

    if (songs.isNullOrEmpty()) return@withContext null
    // 歌曲 id 序列一致就当作没变化，避免每次进入都写盘 + 触发重组
    if (songs.size == playlist.songs.size &&
        songs.map { it.id } == playlist.songs.map { it.id }
    ) {
        return@withContext null
    }

    val updated = playlist.copy(
        songs = songs,
        coverPic = songs.first().pic.ifEmpty { playlist.coverPic }
    )
    PlaylistDataStore.update(context, updated)
    updated
}
