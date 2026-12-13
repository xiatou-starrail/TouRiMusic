package com.qian.jianyin

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.IntentFilter
import android.os.Environment
import android.media.AudioManager
import android.net.Uri
import android.util.Log
import java.io.File
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory
import retrofit2.http.GET
import retrofit2.http.Url
import com.qian.jianyin.bili.BiliApi
import com.qian.jianyin.data.remote.AltMusicSource
import com.qian.jianyin.bili.BiliWebLoginHelper
import com.qian.jianyin.bili.BiliAudioStreamInfo
import com.qian.jianyin.bili.SavedCookieAuthState
import com.qian.jianyin.netease.NeteaseSongSearchResult
import com.qian.jianyin.netease.NeteasePlaylistResult
import com.qian.jianyin.netease.api.NeteaseApiService
import com.qian.jianyin.playback.AudioPlaybackService
import com.qian.jianyin.playback.AudioFader
import com.qian.jianyin.playback.BluetoothDisconnectReceiver
import com.qian.jianyin.playback.FadeCurve
import com.qian.jianyin.ui.ThemeColorUtil
import com.qian.jianyin.DownloadSettingsStore
import com.qian.jianyin.sync.PlaylistChangeSync
import com.qian.jianyin.util.VibrationManager
import android.widget.Toast
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 播放页可见时的位置快照周期。
 * 全屏进度条按这个精度推进足够顺滑（4 分钟的歌，250ms 只走 0.1%），
 * 行内逐字高亮由 AppleMusicActiveLine 自己帧级插值，不吃快照频率。
 */
private const val POSITION_TICK_FOREGROUND_MS = 250L

/** 纯后台时的周期：只用来推进歌词行和桌面歌词。 */
private const val POSITION_TICK_BACKGROUND_MS = 1000L

/** 搜索范围：只搜网易云、只搜 bilibili，或者两边聚合 */
enum class SearchScope { NETEASE, BILI, KUWO, KUGOU, QQ, ALL }

/** 一次搜索最多留多少首：多源合并、按匹配度排序后截这一刀 */
private const val SEARCH_RESULT_LIMIT = 200

/** bilibili 搜索结果翻几页（接口每页 20 条，翻页才能拿到更多） */
private const val SEARCH_BILI_PAGES = 3

/** 酷我/酷狗一次搜索拉多少条 */
private const val SEARCH_ALT_PAGE = 40

/** 网易云一次取多少首（接口单页上限 100） */
private const val SEARCH_NETEASE_PAGE = 100

// 歌单队列项数据类
data class PlaylistQueueItem(
    val id: String,
    val name: String,
    val coverPic: String,
    val songs: List<Song>
)

// 分p选择对话框状态
data class MultiPageSelectionState(
    val show: Boolean = false,
    val song: Song? = null,
    val pages: List<Song> = emptyList()
)

// 进度条样式枚举
enum class ProgressBarStyle {
    DEFAULT,          // 默认样式
    ROUND,            // 圆条样式
    AUDIO,            // 音频波形图样式
    WAVY              // 流动波浪样式（参考 Cirro 的 WavyLinearProgress）
}

class MusicViewModel(application: Application) : AndroidViewModel(application) {

    // 音频管理器
    private val audioManager: AudioManager by lazy {
        getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    
    private val mediaSessionManager = MediaSessionManager.getInstance(application)
    
    // --- 状态订阅 ---
    val searchResults = mutableStateListOf<Song>()
    val historyList = mutableStateListOf<Song>()    
    val searchHistory = mutableStateListOf<String>() 
    
    val playQueue = mutableStateListOf<Song>()      // 播放队列
    var currentQueueIndex = mutableIntStateOf(-1)   // 当前播放索引

    val isSearching = mutableStateOf(false)
    val currentSong = mutableStateOf<Song?>(null)
    val isPlaying = mutableStateOf(false)
    val isLoading = mutableStateOf(false)
    
    // 标记用户是否主动暂停
    private var userPaused = false

    // 进度与歌词
    val currentLrc = mutableStateListOf<LyricEntry>()
    val currentTranslatedLrc = mutableStateListOf<LyricEntry>()
    // 罗马音歌词（网易云 romalrc / yromalrc），逐字或逐行
    val currentRomaLrc = mutableStateListOf<LyricEntry>()
    val currentLineIndex = mutableIntStateOf(0)
    var currentPosition = mutableLongStateOf(0L)
    var totalDuration = mutableLongStateOf(0L)

    // --- 播放模式 ---
    val playMode = mutableStateOf(PlaybackMode.SEQUENCE)
    
    // --- 随机播放洗牌算法 ---
    private var shuffledIndices = mutableListOf<Int>()
    private var shuffleIndex = -1
    
    // --- 进度条样式 ---
    val progressBarStyle = mutableStateOf(ProgressBarStyle.AUDIO)
    
    // --- 播放速度 ---
    val playbackSpeed = mutableStateOf(1.0f)  // 当前播放速度，默认为1.0x

    // Toast 消息
    val toastMessage = mutableStateOf<String?>(null)

    val currentPlayingList = mutableStateListOf<Song>()   // 当前播放歌曲的来源列表
    val currentPlayingListIndex = mutableIntStateOf(-1)    // 当前歌曲在来源列表中的索引
    
    // 歌单队列（用于持续播放模式）
    val playlistQueue = mutableStateListOf<PlaylistQueueItem>()  // 歌单队列
    var currentPlaylistIndex = mutableIntStateOf(-1)              // 当前播放的歌单索引
    
    // 歌单更新触发器，用于通知 UI 刷新歌单列表
    val playlistUpdateTrigger = mutableIntStateOf(0)

    // 最近一次账号同步时并入「我喜欢的音乐」的歌曲数量
    val lastFavoritesMergeCount = mutableIntStateOf(0)

        // 收藏状态
    val isCurrentSongFavorited = mutableStateOf(false)

    /** 红心请求还在路上：星标压暗、不接受重复点击 */
    val isFavoriteBusy = mutableStateOf(false)

    // 推荐搜索词
    val recommendedSearches = listOf("周杰伦", "陈奕迅", "林俊杰", "五月天", "邓紫棋", "告白气球", "十周年", "平凡之路")

    // B站相关状态
    val biliLoginState = mutableStateOf<BiliLoginState>(BiliLoginState.Unknown)
    private val biliApi: BiliApi by lazy { BiliApi.getInstance(application) }
    
    // 分p选择状态
    val multiPageSelectionState = mutableStateOf(MultiPageSelectionState())

    enum class BiliLoginState {
        Unknown,    // 未知状态
        NotLoggedIn, // 未登录
        LoggedIn,   // 已登录
        Expired     // 登录已过期
    }

    val player: ExoPlayer by lazy {
        BiliPlayerHelper.createPlayer(application, biliApi)
    }
    private val prefs = application.getSharedPreferences("music_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()
    private var progressJob: Job? = null
    private var searchJob: Job? = null

    /** 当前登记了高频位置消费者的界面数（播放页可见时为 1）。 */
    @Volatile
    private var foregroundPositionConsumers = 0

    // 音量包络：播放/暂停、切歌、音频焦点的渐变统一由它处理
    private val audioFader by lazy {
        AudioFader(viewModelScope) { gain -> player.volume = gain }
    }
    
    private var bluetoothDisconnectReceiver: BluetoothDisconnectReceiver? = null

    private val retrofit = Retrofit.Builder()
        .baseUrl("https://api.qijieya.cn/")
        .addConverterFactory(ScalarsConverterFactory.create())
        .addConverterFactory(GsonConverterFactory.create())
        .build()
    private val api = retrofit.create(MetingApi::class.java)

    // 音频焦点变化监听器
    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                Log.d("MusicVM", "音频焦点获取: 重新获得焦点")
                // 只改基准状态，由包络平滑恢复，不直接写 player.volume
                audioFader.setDucked(false)
                // 只有在非用户主动暂停的情况下才自动恢复播放
                if (!player.isPlaying && currentSong.value != null && !userPaused) {
                    player.play()
                    isPlaying.value = true
                    applyFadeIn()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                Log.d("MusicVM", "音频焦点丢失: 永久失去焦点")
                userPaused = false
                isPlaying.value = false
                applyFadeOut {
                    player.pause()
                    mediaSessionManager.updatePlaybackState(false, player.currentPosition)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                Log.d("MusicVM", "音频焦点丢失: 暂时失去焦点")
                userPaused = false
                isPlaying.value = false
                applyFadeOut {
                    player.pause()
                    mediaSessionManager.updatePlaybackState(false, player.currentPosition)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                Log.d("MusicVM", "音频焦点丢失: 可以降低音量")
                audioFader.setDucked(true)
            }
        }
    }

    init {
        loadDataFromPrefs()

        // 换歌就把红心状态重新读一遍：只在某一条播放路径里检查会漏
        // （上一首 / 下一首、恢复上次播放、从推送启动），星标就会停在上一首的状态上
        viewModelScope.launch {
            snapshotFlow { currentSong.value?.id to currentSong.value?.url }
                .distinctUntilChanged()
                .collect { checkIfCurrentSongIsFavorited() }
        }

        // 加载保存的进度条样式
        loadProgressBarStyle()
        
        // 加载保存的播放速度
        loadPlaybackSpeed()
        
        // 恢复播放状态（仅在开启"离开后保留列表"时）
        restorePlaybackStateOnStartup()
        
        initializeMediaSession()
        
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlayingNow: Boolean) {
                isPlaying.value = isPlayingNow
                if (isPlayingNow) {
                    totalDuration.longValue = player.duration
                    startProgressUpdater()

                    // 真正出声之后才起淡入：解码慢的时候不会白白浪费渐变，
                    // 也保证任何 play 路径（通知栏、耳机键、焦点恢复）都有淡入
                    startFadeInIfSilent()

                    mediaSessionManager.updatePlaybackState(true, player.currentPosition)
                    AudioPlaybackService.acquireWakeLock(getApplication())
                    AudioPlaybackService.notifyPlayState(true)
                } else {
                    progressJob?.cancel()

                    mediaSessionManager.updatePlaybackState(false, player.currentPosition)
                    AudioPlaybackService.releaseWakeLock(getApplication())
                    AudioPlaybackService.notifyPlayState(false)
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                // 歌曲播放自然结束，触发切歌
                if (state == Player.STATE_ENDED) {
                    Log.d("MusicVM", "歌曲播放结束，自动下一首")
                    nextSong()
                }
                
                // 更新加载状态
                isLoading.value = state == Player.STATE_BUFFERING
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                // 更新媒体会话的播放位置
                mediaSessionManager.updatePlaybackState(
                    isPlaying = player.isPlaying,
                    position = player.currentPosition
                )
            }

            override fun onEvents(player: Player, events: Player.Events) {
                // 当歌曲准备好时，更新总时长
                if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) &&
                    player.playbackState == Player.STATE_READY) {

                    val duration = player.duration
                    if (duration > 0 && currentSong.value != null) {
                        totalDuration.longValue = duration

                        currentSong.value?.let { song ->
                            val context = getApplication<Application>()
                            val localCoverPath = if (song.isLocal) null else CacheManager.getCachedCoverPath(context, song)
                            mediaSessionManager.updateMetadata(
                                title = song.name,
                                artist = song.artist,
                                album = song.album.ifBlank { "专辑" },
                                duration = duration,
                                artworkUrl = localCoverPath ?: song.pic
                            )
                        }

                        Log.d("MusicVM", "歌曲已准备好，时长: $duration")
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e("MusicVM", "播放错误: ${error.errorCodeName}")
                currentSong.value?.let { song ->
                    if (song.source == SongSource.NETEASE) {
                        val backupApiUrl = DownloadSettingsStore.getBackupAudioApiUrl(getApplication())
                        if (backupApiUrl.isNotBlank()) {
                            Log.d("MusicVM", "播放失败，尝试备用音源: ${song.name}")
                            viewModelScope.launch {
                                val backupUrl = fetchBackupAudioUrl(song.id, backupApiUrl)
                                if (backupUrl.isNotBlank()) {
                                    Log.d("MusicVM", "备用音源获取成功，重新播放: ${song.name}")
                                    val updatedSong = song.copy(url = backupUrl, isPreview = false)
                                    currentSong.value = updatedSong
                                    playSong(updatedSong)
                                } else {
                                    Log.e("MusicVM", "备用音源获取失败: ${song.name}")
                                }
                            }
                        }
                    }
                }
            }
        })

        // 初始化B站登录状态监听
        initializeBiliLoginStateListener()
        
        // 注册蓝牙断开监听
        registerBluetoothDisconnectReceiver()
    }
    
    private fun registerBluetoothDisconnectReceiver() {
        bluetoothDisconnectReceiver = BluetoothDisconnectReceiver {
            if (player.isPlaying) {
                Log.d("MusicVM", "蓝牙设备断开，自动暂停播放")
                isPlaying.value = false
                // 输出设备已经没了，淡出只是让残余缓冲收个尾
                applyFadeOut { player.pause() }
                mediaSessionManager.updatePlaybackState(false, player.currentPosition)
            }
        }
        
        val intentFilter = IntentFilter().apply {
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                getApplication<Application>().registerReceiver(
                    bluetoothDisconnectReceiver,
                    intentFilter,
                    Context.RECEIVER_NOT_EXPORTED
                )
            } else {
                getApplication<Application>().registerReceiver(
                    bluetoothDisconnectReceiver,
                    intentFilter
                )
            }
            Log.d("MusicVM", "蓝牙断开监听已注册")
        } catch (e: Exception) {
            Log.e("MusicVM", "注册蓝牙断开监听失败", e)
        }
    }

    private fun initializeBiliLoginStateListener() {
        viewModelScope.launch {
            biliApi.authHealthFlow.collect { health ->
                val newState = when (health.state) {
                    SavedCookieAuthState.Missing -> BiliLoginState.NotLoggedIn
                    SavedCookieAuthState.Valid -> BiliLoginState.LoggedIn
                    SavedCookieAuthState.Expired, SavedCookieAuthState.Invalid -> {
                        if (health.loginCookieKeys.isNotEmpty()) {
                            BiliLoginState.Expired
                        } else {
                            BiliLoginState.NotLoggedIn
                        }
                    }
                }
                if (biliLoginState.value != newState) {
                    biliLoginState.value = newState
                    Log.d("MusicVM", "B站登录状态变更: $newState")
                    if (newState == BiliLoginState.Expired) {
                        clearBiliPlaylists()
                    }
                }
            }
        }

        viewModelScope.launch {
            validateBiliLogin()
        }
    }

    suspend fun validateBiliLogin(): Boolean = withContext(Dispatchers.IO) {
        try {
            val isValid = biliApi.validateLoginSession()
            val state = if (isValid == true) BiliLoginState.LoggedIn else BiliLoginState.NotLoggedIn
            biliLoginState.value = state
            state == BiliLoginState.LoggedIn
        } catch (e: Exception) {
            Log.e("MusicVM", "验证B站登录失败", e)
            biliLoginState.value = BiliLoginState.NotLoggedIn
            false
        }
    }

    private fun clearBiliPlaylists() {
        val context = getApplication<Application>()
        val playlists = PlaylistDataStore.getAll(context)
        val biliPlaylists = playlists.filter { it.id.startsWith("bili_") }
        biliPlaylists.forEach { playlist ->
            PlaylistDataStore.delete(context, playlist.id)
        }
        Log.d("MusicVM", "已清除${biliPlaylists.size}个过期的B站歌单")
    }

    /**
     * 同步 B 站收藏夹。
     *
     * @param refreshSongs 手动同步传 true：连每个收藏夹的视频一起拉（分 p 展开较慢，所以同时最多 2 个），
     *   按云端顺序覆盖本地；自动同步仍只拉元数据。
     */
    suspend fun syncBiliPlaylists(
        refreshSongs: Boolean = false
    ): List<UserSyncedPlaylist>? = withContext(Dispatchers.IO) {
        try {
            val context = getApplication<Application>()
            val metas = BiliPlaylistSyncManager.getUserPlaylistMetas(context)
            if (metas != null) {
                // 手动同步：先把没推上去的本地增删推掉，再拉云端顺序；缓存也一并作废
                if (refreshSongs) {
                    BiliPlaylistSyncManager.clearCache(context)
                    metas.map { it.id }.forEach { id ->
                        runCatching { PlaylistChangeSync.flush(context, id) }
                    }
                }
                val cloudSongsById = if (refreshSongs) {
                    prefetchBiliSongs(context, metas.map { it.id })
                } else {
                    emptyMap()
                }
                // 倒序保存，保持服务端返回的顺序（save 是头插）
                metas.asReversed().forEach { meta ->
                    val existing = PlaylistDataStore.getPlaylistById(context, meta.id)
                    val keptSongs = cloudSongsById[meta.id]?.takeIf { it.isNotEmpty() }
                        ?: existing?.songs ?: emptyList()
                    val keptCover = meta.coverPic.ifBlank {
                        existing?.coverPic.orEmpty().ifBlank {
                            keptSongs.firstOrNull()?.pic.orEmpty()
                        }
                    }
                    PlaylistDataStore.save(
                        context,
                        meta.copy(songs = keptSongs, coverPic = keptCover)
                    )
                }
                withContext(Dispatchers.Main) {
                    playlistUpdateTrigger.intValue++
                }
            }
            metas
        } catch (e: Exception) {
            Log.e("MusicVM", "同步B站歌单失败", e)
            null
        }
    }

    /** 并发拉一批 B 站收藏夹的视频；失败或空结果保留本地旧数据 */
    private suspend fun prefetchBiliSongs(
        context: Context,
        playlistIds: List<String>
    ): Map<String, List<Song>> = coroutineScope {
        val permits = Semaphore(2)
        playlistIds
            .map { id ->
                async {
                    permits.withPermit {
                        val folderId = id.removePrefix("bili_").toLongOrNull()
                        val songs = if (folderId == null) {
                            emptyList()
                        } else {
                            runCatching {
                                BiliPlaylistSyncManager.fetchPlaylistItems(
                                    context,
                                    folderId,
                                    forceRefresh = true
                                )
                            }.getOrNull().orEmpty()
                        }
                        id to songs
                    }
                }
            }
            .awaitAll()
            .filter { it.second.isNotEmpty() }
            .toMap()
    }

    /**
     * 同步网易云账号的歌单。
     *
     * @param refreshSongs 手动同步（资料库右上角）传 true：连每个歌单的歌曲一起拉，
     *   按云端顺序覆盖本地。只拉元数据的话，同步完点进歌单看到的还是本地旧顺序，
     *   跟云端对不上 —— 这就是「同步了但顺序不对」的来源。
     *   登录后的自动同步保持 false：几十个歌单全量拉一遍太慢。
     */
    suspend fun syncNeteaseUserPlaylists(
        refreshSongs: Boolean = false
    ): List<UserSyncedPlaylist>? = withContext(Dispatchers.IO) {
        try {
            val context = getApplication<Application>()
            val userId = NeteaseApiService.getCurrentUserId()
            val playlists = NeteaseApiService.getUserPlaylists(userId)
            if (playlists.isEmpty()) return@withContext null

            var mergedCount = 0
            lastFavoritesMergeCount.intValue = 0
            val likedPlaylist = playlists.firstOrNull { isLikedPlaylist(it, userId) }
            val syncedPlaylists = mutableListOf<UserSyncedPlaylist>()

            // 手动同步：先把本地攒着没推的增删推上去，再拉云端。
            // 队列里堆着历史条目的话（以前 flush 从来没被调用过），云端拿回来的不是最终状态，
            // 顺序也会跟着不对。
            if (refreshSongs) {
                (listOf(PlaylistDataStore.FAVORITES_PLAYLIST_ID) + playlists.map { it.id })
                    .forEach { id -> runCatching { PlaylistChangeSync.flush(context, id) } }
            }

            // 手动同步：把各歌单的云端歌曲并发拉下来（同时最多 3 个）
            val cloudSongsById = if (refreshSongs) {
                prefetchNeteaseSongs(context, playlists.map { it.id }.filter { it != likedPlaylist?.id })
            } else {
                emptyMap()
            }

            // 倒序保存，保持服务端返回的顺序（save 是头插）
            playlists.asReversed().forEach { pl ->
                if (likedPlaylist != null && pl.id == likedPlaylist.id) {
                    // 账号本人的「我喜欢的音乐」：按 like 关系取全量后并入本地收藏，
                    // 不单独占一个歌单；收藏来的别人歌单走普通分支。
                    val likedSongs = NeteaseApiService
                        .getLikedSongs(userId, pl.id)
                        .map { it.toSong() }
                    if (likedSongs.isNotEmpty()) {
                        if (refreshSongs) {
                            // 手动同步：本地增删刚推完，就按云端顺序整份重建。
                            // 合并那套是往最前面插新歌、老歌原地不动，同步几次顺序必然和云端不一样。
                            if (PlaylistChangeSync.hasPending(
                                    context,
                                    PlaylistDataStore.FAVORITES_PLAYLIST_ID
                                )
                            ) {
                                Log.w("MusicVM", "收藏还有没推上去的增删，这次先并进去，顺序下次对齐")
                                mergedCount +=
                                    PlaylistDataStore.mergeIntoSyncFavorites(context, likedSongs)
                            } else {
                                PlaylistDataStore.replaceFavorites(context, likedSongs)
                                Log.i("MusicVM", "我喜欢的按云端顺序重建 ${likedSongs.size} 首")
                            }
                        } else {
                            mergedCount += PlaylistDataStore.mergeIntoSyncFavorites(context, likedSongs)
                        }
                    }
                    PlaylistDataStore.delete(context, pl.id)
                    return@forEach
                }
                val existing = PlaylistDataStore.getPlaylistById(context, pl.id)
                val cloudSongs = cloudSongsById[pl.id]?.takeIf { it.isNotEmpty() }
                cloudSongs?.let { Log.i("MusicVM", "歌单「${pl.name}」按云端顺序刷成 ${it.size} 首") }
                val playlist = UserSyncedPlaylist(
                    id = pl.id,
                    name = pl.name,
                    coverPic = pl.picUrl.ifBlank { existing?.coverPic.orEmpty() },
                    songs = cloudSongs ?: existing?.songs ?: emptyList()
                )
                PlaylistDataStore.save(context, playlist)
                syncedPlaylists.add(playlist)
            }
            lastFavoritesMergeCount.intValue = mergedCount
            withContext(Dispatchers.Main) {
                playlistUpdateTrigger.intValue++
            }
            syncedPlaylists.asReversed()
        } catch (e: Exception) {
            Log.e("MusicVM", "同步网易云歌单失败", e)
            null
        }
    }

    /** 并发拉一批网易云歌单的歌曲；拉失败或空结果的不放进 map，保留本地旧数据 */
    private suspend fun prefetchNeteaseSongs(
        context: Context,
        playlistIds: List<String>
    ): Map<String, List<Song>> = coroutineScope {
        val permits = Semaphore(3)
        playlistIds
            .map { id ->
                async {
                    permits.withPermit {
                        id to (runCatching { PlaylistSyncManager.fetchPlaylist(id) }
                            .getOrNull().orEmpty())
                    }
                }
            }
            .awaitAll()
            .filter { it.second.isNotEmpty() }
            .toMap()
    }

    /**
     * 只同步网易云账号的「我喜欢的音乐」到本地收藏，不处理其它歌单
     * 登录后自动同步与界面手动同步都走这里，比全量同步快得多
     * @return 新增的歌曲数量；未登录或接口失败返回 null
     */
    suspend fun syncNeteaseLikedSongsToFavorites(): Int? = withContext(Dispatchers.IO) {
        try {
            val context = getApplication<Application>()
            val userId = NeteaseApiService.getCurrentUserId()
            if (userId <= 0L) return@withContext null

            val playlists = NeteaseApiService.getUserPlaylists(userId)
            val liked = playlists.firstOrNull { isLikedPlaylist(it, userId) }
                ?: return@withContext null

            val songs = NeteaseApiService.getLikedSongs(userId, liked.id).map { it.toSong() }
            if (songs.isEmpty()) return@withContext null
            val merged = PlaylistDataStore.mergeIntoSyncFavorites(context, songs)
            // 旧版本可能把它存成独立歌单，顺手清掉
            PlaylistDataStore.delete(context, liked.id)

            lastFavoritesMergeCount.intValue = merged
            withContext(Dispatchers.Main) {
                playlistUpdateTrigger.intValue++
            }
            merged
        } catch (e: Exception) {
            Log.e("MusicVM", "同步网易云收藏失败", e)
            null
        }
    }

    /**
     * 网易云账号自己的「我喜欢的音乐」。
     *
     * 只认 specialType == 5，并且创建者必须是当前登录账号：
     * 自己收藏的别人的歌单也会出现在 [NeteaseApiService.getUserPlaylists] 里，
     * 那些歌单名称里可能同样带「我喜欢的音乐」，按名字匹配会把它整单并进收藏。
     * creatorId 缺失时（旧接口字段不全）仍以 specialType 为准。
     */
    private fun isLikedPlaylist(playlist: NeteasePlaylistResult, userId: Long): Boolean {
        if (playlist.specialType != 5) return false
        return playlist.creatorId <= 0L || playlist.creatorId == userId
    }

    /**
     * 初始化媒体会话
     */
    private fun initializeMediaSession() {
        mediaSessionManager.controlCallback = object : MediaSessionManager.MediaControlCallback {
            override fun onPlay() {
                Log.d("MusicVM", "从通知栏收到播放命令")
                if (!player.isPlaying) {
                    togglePlay()
                }
            }
            
            override fun onPause() {
                Log.d("MusicVM", "从通知栏收到暂停命令")
                if (player.isPlaying) {
                    togglePlay()
                }
            }
            
            override fun onNext() {
                Log.d("MusicVM", "从通知栏收到下一首命令")
                nextSong()
            }
            
            override fun onPrevious() {
                Log.d("MusicVM", "从通知栏收到上一首命令")
                previousSong()
            }
            
            override fun onStop() {
                Log.d("MusicVM", "从通知栏收到停止命令")
                isPlaying.value = false
                applyFadeOut {
                    player.pause()
                    player.seekTo(0)
                }
                mediaSessionManager.hideNotification()
            }
            
            override fun onSeekTo(position: Long) {
                Log.d("MusicVM", "从通知栏收到跳转命令: $position")
                seekTo(position)
            }
        }
        
        mediaSessionManager.initialize()
    }

    // 切换模式方法
    fun togglePlayMode() {
        val nextMode = playMode.value.next()
        playMode.value = nextMode
        Log.d("MusicVM", "播放模式切换为: ${playMode.value}")
        
        if (nextMode == PlaybackMode.HEARTBEAT) {
            initializeHeartbeatMode()
        }
        if (nextMode == PlaybackMode.RANDOM || nextMode == PlaybackMode.HEARTBEAT) {
            initShuffledIndices()
        }
    }
    
    /** 直接设置播放模式 */
    fun setPlayMode(mode: PlaybackMode) {
        if (playMode.value == mode) return
        playMode.value = mode
        Log.d("MusicVM", "播放模式设置为: $mode")
        if (mode == PlaybackMode.HEARTBEAT) {
            initializeHeartbeatMode()
        }
        if (mode == PlaybackMode.RANDOM || mode == PlaybackMode.HEARTBEAT) {
            initShuffledIndices()
        }
    }
    
    /**
     * 初始化洗牌列表
     * 使用 Fisher-Yates 洗牌算法，确保每个歌曲在一轮中只出现一次
     */
    private fun initShuffledIndices() {
        if (playQueue.isEmpty()) {
            shuffledIndices.clear()
            shuffleIndex = -1
            return
        }
        
        shuffledIndices = (0 until playQueue.size).toMutableList()
        
        for (i in shuffledIndices.size - 1 downTo 1) {
            val j = (0..i).random()
            val temp = shuffledIndices[i]
            shuffledIndices[i] = shuffledIndices[j]
            shuffledIndices[j] = temp
        }
        
        val currentIdx = currentQueueIndex.intValue
        shuffleIndex = shuffledIndices.indexOf(currentIdx)
        if (shuffleIndex == -1) {
            shuffleIndex = 0
        }
        
        Log.d("MusicVM", "洗牌列表已初始化，共 ${shuffledIndices.size} 首歌曲")
    }
    
    /**
     * 重置洗牌列表（队列变化时调用）
     */
    fun resetShuffledIndices() {
        shuffledIndices.clear()
        shuffleIndex = -1
    }
    
    /**
     * 心动模式 - 从多个来源按比例随机获取歌曲
     * 比例：个性化推荐(60%) : 用户曲库(40%)
     * 使用交错插入算法混合，避免风格断层
     */
    private fun initializeHeartbeatMode() {
        Log.d("MusicVM", "初始化心动模式")
        viewModelScope.launch {
            try {
                val personalizedSongs = fetchPersonalizedSongs()
                Log.d("MusicVM", "个性化推荐歌曲数: ${personalizedSongs.size}")
                
                val librarySongs = fetchLibrarySongs()
                Log.d("MusicVM", "用户曲库歌曲数: ${librarySongs.size}")
                
                val totalCount = 50
                val personalizedRatio = 0.6
                
                val maxPersonalized = personalizedSongs.size
                val maxLibrary = librarySongs.size
                
                var personalizedCount = (totalCount * personalizedRatio).toInt()
                var libraryCount = totalCount - personalizedCount
                
                if (personalizedCount > maxPersonalized) {
                    personalizedCount = maxPersonalized
                    libraryCount = minOf(totalCount - personalizedCount, maxLibrary)
                }
                if (libraryCount > maxLibrary) {
                    libraryCount = maxLibrary
                    personalizedCount = minOf(totalCount - libraryCount, maxPersonalized)
                }
                
                val selectedPersonalized = personalizedSongs.shuffled().take(personalizedCount).toMutableList()
                val selectedLibrary = librarySongs.shuffled().take(libraryCount).toMutableList()
                
                val usedIds = mutableSetOf<String>()
                val dedupedPersonalized = mutableListOf<Song>()
                selectedPersonalized.forEach {
                    if (!usedIds.contains(it.id)) {
                        usedIds.add(it.id)
                        dedupedPersonalized.add(it)
                    }
                }
                
                val dedupedLibrary = mutableListOf<Song>()
                selectedLibrary.forEach {
                    if (!usedIds.contains(it.id)) {
                        usedIds.add(it.id)
                        dedupedLibrary.add(it)
                    }
                }
                
                val heartbeatQueue = interleaveSongs(dedupedPersonalized, dedupedLibrary)
                
                Log.d("MusicVM", "心动模式队列构建完成，总歌曲数: ${heartbeatQueue.size}")
                Log.d("MusicVM", "个性化推荐选取: ${dedupedPersonalized.size}, 用户曲库选取: ${dedupedLibrary.size}")
                
                if (heartbeatQueue.isNotEmpty()) {
                    playQueue.clear()
                    playQueue.addAll(heartbeatQueue)
                    currentQueueIndex.intValue = 0
                    
                    if (isPlaying.value) {
                        val firstSong = heartbeatQueue[0]
                        if (firstSong.source == SongSource.NETEASE) {
                            val songWithUrl = fetchNeteaseSongUrl(firstSong)
                            if (songWithUrl.url.isNotBlank()) {
                                playQueue[0] = songWithUrl
                                startPlaying(songWithUrl, playQueue)
                            }
                        } else {
                            startPlaying(firstSong, playQueue)
                        }
                    }
                    
                    toastMessage.value = "心动模式已开启，共${heartbeatQueue.size}首歌曲"
                } else {
                    toastMessage.value = "暂无足够歌曲，无法开启心动模式"
                    playMode.value = PlaybackMode.SEQUENCE
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "初始化心动模式失败", e)
                toastMessage.value = "开启心动模式失败: ${e.message}"
                playMode.value = PlaybackMode.SEQUENCE
            }
        }
    }
    
    
    /**
     * 获取个性化推荐歌单的歌曲
     */
    private suspend fun fetchPersonalizedSongs(): List<Song> {
        val allSongs = mutableListOf<Song>()
        try {
            // 获取推荐歌单列表
            val playlists = NeteaseApiService.getRecommendedPlaylists(5) // 获取5个推荐歌单
            
            for (playlist in playlists) {
                try {
                    val songs = PlaylistSyncManager.fetchPlaylist(playlist.id)
                    if (songs != null && songs.isNotEmpty()) {
                        allSongs.addAll(songs)
                    }
                } catch (e: Exception) {
                    Log.e("MusicVM", "获取歌单 ${playlist.name} 失败", e)
                }
            }
        } catch (e: Exception) {
            Log.e("MusicVM", "获取个性化推荐失败", e)
        }
        return allSongs.distinctBy { it.id } // 去重
    }
    
    /**
     * 获取用户曲库中的歌曲
     */
    private suspend fun fetchLibrarySongs(): List<Song> {
        val context = getApplication<Application>()
        val songs = mutableListOf<Song>()
        
        try {
            // 获取用户收藏的歌曲
            val favoritesPlaylist = PlaylistDataStore.getFavoritesPlaylist(context)
            songs.addAll(favoritesPlaylist.songs)
            
            // 获取用户所有歌单中的歌曲
            val playlists = PlaylistDataStore.getAll(context)
            for (playlist in playlists) {
                if (!playlist.id.startsWith("bili_") && !PlaylistDataStore.isFavoritesPlaylist(playlist.id)) { // 排除B站歌单和收藏歌单（已单独处理）
                    songs.addAll(playlist.songs)
                }
            }
        } catch (e: Exception) {
            Log.e("MusicVM", "获取用户曲库失败", e)
        }
        
        return songs.distinctBy { it.id } // 去重
    }
    
    // 切换进度条样式
    fun setProgressBarStyle(style: ProgressBarStyle) {
        progressBarStyle.value = style
        saveProgressBarStyle(style)
        Log.d("MusicVM", "进度条样式切换为: ${style}")
    }

    // 保存进度条样式到SharedPreferences
    private fun saveProgressBarStyle(style: ProgressBarStyle) {
        val sharedPreferences = getApplication<Application>().getSharedPreferences("music_player_prefs", Context.MODE_PRIVATE)
        sharedPreferences.edit().putString("progress_bar_style", style.name).apply()
    }

    // 从SharedPreferences加载进度条样式
    private fun loadProgressBarStyle() {
        val sharedPreferences = getApplication<Application>().getSharedPreferences("music_player_prefs", Context.MODE_PRIVATE)
        val savedStyle = sharedPreferences.getString("progress_bar_style", ProgressBarStyle.AUDIO.name)
        val style = ProgressBarStyle.valueOf(savedStyle ?: ProgressBarStyle.AUDIO.name)
        progressBarStyle.value = style
        Log.d("MusicVM", "加载进度条样式: ${style}")
    }
    
    // --- 播放速度控制 ---
    
    /**
     * 设置播放速度
     * @param speed 播放速度，范围 0.25f 到 4.0f（Media3限制）
     */
    fun setPlaybackSpeed(speed: Float) {
        val clampedSpeed = speed.coerceIn(0.25f, 4.0f)
        val roundedSpeed = (clampedSpeed * 10).toInt().toFloat() / 10.0f
        playbackSpeed.value = roundedSpeed
        player.setPlaybackSpeed(roundedSpeed)
        // 会话按这个速率外推位置，不传的话系统面板的进度会走偏
        AudioPlaybackService.updatePlaybackSpeed(roundedSpeed)
        savePlaybackSpeed(roundedSpeed)
        Log.d("MusicVM", "设置播放速度: ${roundedSpeed}x")
    }
    
    /**
     * 获取当前播放速度
     */
    fun getPlaybackSpeed(): Float {
        return playbackSpeed.value
    }
    
    /**
     * 保存播放速度到SharedPreferences
     */
    private fun savePlaybackSpeed(speed: Float) {
        val sharedPreferences = getApplication<Application>().getSharedPreferences("music_player_prefs", Context.MODE_PRIVATE)
        sharedPreferences.edit().putFloat("playback_speed", speed).apply()
    }
    
    /**
     * 从SharedPreferences加载播放速度
     */
    private fun loadPlaybackSpeed() {
        val sharedPreferences = getApplication<Application>().getSharedPreferences("music_player_prefs", Context.MODE_PRIVATE)
        val savedSpeed = sharedPreferences.getFloat("playback_speed", 1.0f)
        playbackSpeed.value = savedSpeed
        player.setPlaybackSpeed(savedSpeed)
        AudioPlaybackService.updatePlaybackSpeed(savedSpeed)
        Log.d("MusicVM", "加载播放速度: ${savedSpeed}x")
    }
    
        /**
     * 切换当前歌曲的收藏状态。
     *
     * 顺序是「界面先动，网络再追」：
     * 1. 星标和本地「我喜欢的」立刻改（资料库靠 PlaylistDataStore.revision 自己刷新）；
     * 2. 登录了网易云，就马上把这一首推给 /api/radio/like（eapi，见 NeteaseClient.likeSong）；
     * 3. 推送失败就把本地和星标退回原样，变更留在待推队列里，下次进歌单补。
     * 以前只写本地、从来不发请求，所以点了收藏云端一直没动。
     */
    fun toggleFavoriteCurrentSong() {
        val song = currentSong.value ?: return
        val context = getApplication<Application>()
        VibrationManager.doubleTap(context)
        // 上一次请求还没回来就别叠着发，免得图标和云端对不上
        if (isFavoriteBusy.value) return

        val nextLiked = !PlaylistDataStore.isSongInFavorites(context, song)
        isCurrentSongFavorited.value = nextLiked
        if (nextLiked) PlaylistDataStore.addToFavorites(context, song)
        else PlaylistDataStore.removeFromFavorites(context, song)
        Log.d("MusicVM", if (nextLiked) "收藏: ${song.name}" else "取消收藏: ${song.name}")

        // 本地文件、B 站视频没有网易云的云端对端，纯本地收藏就够了
        val hasCloudSide = song.source == SongSource.NETEASE &&
            (song.id.toLongOrNull() ?: 0L) > 0L &&
            NeteaseApiService.isLoggedIn
        if (!hasCloudSide) return

        isFavoriteBusy.value = true
        viewModelScope.launch {
            val ok = PlaylistChangeSync.pushLikeNow(context, song, nextLiked)
            if (!ok) {
                // 云端没写进去：图标和本地都退回去，别让用户以为已经同步好了
                if (currentSong.value?.id == song.id) isCurrentSongFavorited.value = !nextLiked
                if (nextLiked) PlaylistDataStore.removeFromFavorites(context, song)
                else PlaylistDataStore.addToFavorites(context, song)
                Toast.makeText(
                    getApplication(),
                    if (nextLiked) "收藏没同步到网易云，稍后重试" else "取消收藏没同步到网易云，稍后重试",
                    Toast.LENGTH_SHORT
                ).show()
            }
            isFavoriteBusy.value = false
        }
    }
    
    /**
     * 检查当前歌曲是否在收藏中
     */
    private fun checkIfCurrentSongIsFavorited() {
        val song = currentSong.value ?: return
        val context = getApplication<Application>()
        isCurrentSongFavorited.value = PlaylistDataStore.isSongInFavorites(context, song)
    }


    fun executeSearch(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch {
            isSearching.value = true
            try {
                val results = NeteaseApiService.searchSongs(query)
                searchResults.clear()
                results.forEach { neteaseSong ->
                    searchResults.add(Song(
                        id = neteaseSong.id,
                        name = neteaseSong.name,
                        artist = neteaseSong.artist,
                        url = "",
                        pic = neteaseSong.picUrl,
                        source = SongSource.NETEASE
                    ))
                }
                if (!searchHistory.contains(query)) {
                    searchHistory.add(0, query)
                    saveSearchHistory()
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "网易云搜索失败", e)
            } finally {
                isSearching.value = false
            }
        }
    }

    fun executeNeteaseSearch(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch {
            isSearching.value = true
            try {
                val results = NeteaseApiService.searchSongs(query)
                searchResults.clear()
                results.forEach { neteaseSong ->
                    searchResults.add(Song(
                        id = neteaseSong.id,
                        name = neteaseSong.name,
                        artist = neteaseSong.artist,
                        url = "",
                        pic = neteaseSong.picUrl,
                        source = SongSource.NETEASE
                    ))
                }
                if (!searchHistory.contains(query)) {
                    searchHistory.add(0, query)
                    saveSearchHistory()
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "网易云搜索失败", e)
            } finally {
                isSearching.value = false
            }
        }
    }

    fun searchWithoutHistory(query: String) {
        if (query.isBlank()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            isSearching.value = true
            try {
                val results = NeteaseApiService.searchSongs(query)
                searchResults.clear()
                results.forEach { neteaseSong ->
                    searchResults.add(Song(
                        id = neteaseSong.id,
                        name = neteaseSong.name,
                        artist = neteaseSong.artist,
                        url = "",
                        pic = neteaseSong.picUrl,
                        source = SongSource.NETEASE
                    ))
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "网易云搜索失败", e)
            } finally {
                isSearching.value = false
            }
        }
    }

    fun executeBiliSearch(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch {
            isSearching.value = true
            try {
                val biliApi = BiliApi.getInstance(getApplication())
                val searchResult = biliApi.searchVideos(query, page = 1)
                searchResults.clear()
                searchResult.items.forEach { item ->
                    searchResults.add(Song(
                        id = item.bvid,
                        name = item.title,
                        artist = item.owner,
                        url = "",
                        pic = item.pic,
                        source = SongSource.BILI,
                        isBiliVideo = true,
                        bvid = item.bvid,
                        cid = item.cid
                    ))
                }
                if (!searchHistory.contains(query)) {
                    searchHistory.add(0, query)
                    saveSearchHistory()
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "B站搜索失败", e)
            } finally {
                isSearching.value = false
            }
        }
    }

    fun executeLocalSearch(query: String) {
        if (query.isBlank()) return
        viewModelScope.launch {
            isSearching.value = true
            try {
                val localManager = LocalMusicManager(getApplication())
                val musicFolder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).absolutePath
                val downloadFolder = "${Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)}/jianyin"
                
                val allSongs = mutableListOf<Song>()
                
                if (File(musicFolder).exists()) {
                    allSongs.addAll(localManager.scanFolder(musicFolder, null))
                }
                if (File(downloadFolder).exists()) {
                    allSongs.addAll(localManager.scanFolder(downloadFolder, null))
                }
                
                val lowerQuery = query.lowercase()
                val filtered = allSongs.filter { song ->
                    song.name.lowercase().contains(lowerQuery) ||
                    song.artist.lowercase().contains(lowerQuery) ||
                    song.album.lowercase().contains(lowerQuery)
                }.distinctBy { it.id }
                
                searchResults.clear()
                searchResults.addAll(filtered)
                if (!searchHistory.contains(query)) {
                    searchHistory.add(0, query)
                    saveSearchHistory()
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "本地搜索失败", e)
            } finally {
                isSearching.value = false
            }
        }
    }
    
    fun executeMultiSourceSearch(
        query: String,
        saveHistory: Boolean = true,
        scope: SearchScope = SearchScope.ALL
    ) {
        if (query.isBlank()) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            isSearching.value = true
            searchResults.clear()
            
            val lowerQuery = query.lowercase()
            
            val neteaseResults = if (scope != SearchScope.ALL && scope != SearchScope.NETEASE) emptyList() else try {
                withContext(Dispatchers.IO) {
                    val results = NeteaseApiService.searchSongs(query, limit = SEARCH_NETEASE_PAGE)
                    results.map { neteaseSong ->
                        Song(
                            id = neteaseSong.id,
                            name = neteaseSong.name,
                            artist = neteaseSong.artist,
                            url = "",
                            pic = neteaseSong.picUrl,
                            source = SongSource.NETEASE
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "网易云搜索失败", e)
                emptyList()
            }
            
            val biliResults = if (scope != SearchScope.ALL && scope != SearchScope.BILI) emptyList() else try {
                withContext(Dispatchers.IO) {
                    val biliApi = BiliApi.getInstance(getApplication())
                    val songs = mutableListOf<Song>()
                    val seen = HashSet<String>()
                    // 接口一页只给 20 条，往下翻几页凑数量；某一页失败就停在已经拿到的那些
                    for (page in 1..SEARCH_BILI_PAGES) {
                        val pageResult = try {
                            biliApi.searchVideos(query, page = page)
                        } catch (e: Exception) {
                            Log.e("MusicVM", "B站搜索第 $page 页失败: ${e.message}", e)
                            break
                        }
                        Log.d("MusicVM", "B站搜索第 $page 页: ${pageResult.items.size} 条")
                        pageResult.items.forEach { item ->
                            if (!seen.add(item.bvid)) return@forEach
                            val coverUrl = if (item.pic.startsWith("//")) "https:${item.pic}" else item.pic
                            songs.add(
                                Song(
                                    id = item.bvid,
                                    name = item.title,
                                    artist = item.owner,
                                    url = "",
                                    pic = coverUrl,
                                    source = SongSource.BILI,
                                    isBiliVideo = true,
                                    bvid = item.bvid,
                                    cid = item.cid
                                )
                            )
                        }
                        // 不满一页说明到头了，别再空翻
                        if (pageResult.items.size < 20) break
                    }
                    Log.d("MusicVM", "B站搜索完成: query=$query, 结果数=${songs.size}")
                    songs
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "B站搜索失败: ${e.message}", e)
                emptyList()
            }
            
            val kuwoResults = if (scope == SearchScope.KUWO) try {
                AltMusicSource.searchKuwo(query, limit = SEARCH_ALT_PAGE)
            } catch (e: Exception) {
                Log.e("MusicVM", "酷我搜索失败", e)
                emptyList()
            } else emptyList()

            val qqResults = if (scope == SearchScope.QQ) try {
                AltMusicSource.searchQq(query, limit = SEARCH_ALT_PAGE)
            } catch (e: Exception) {
                Log.e("MusicVM", "QQ 搜索失败", e)
                emptyList()
            } else emptyList()

            val kugouResults = if (scope == SearchScope.KUGOU) try {
                AltMusicSource.searchKugou(query, limit = SEARCH_ALT_PAGE)
            } catch (e: Exception) {
                Log.e("MusicVM", "酷狗搜索失败", e)
                emptyList()
            } else emptyList()

            // 检查协程是否仍活跃，避免已取消的协程覆盖新结果
            if (!isActive) return@launch
            
            // 只搜在线音源：本地曲库不再混进搜索结果
            val allResults = mutableListOf<Song>()
            allResults.addAll(neteaseResults)
            allResults.addAll(biliResults)
            allResults.addAll(kuwoResults)
            allResults.addAll(kugouResults)
            allResults.addAll(qqResults)
            
            Log.d("MusicVM", "搜索结果汇总: 网易云=${neteaseResults.size}, B站=${biliResults.size}, 酷我=${kuwoResults.size}, 酷狗=${kugouResults.size}, QQ=${qqResults.size}, 合计=${allResults.size}")
            
            val sortedResults = allResults.sortedByDescending { song ->
                calculateMatchScore(song, lowerQuery)
            }.take(SEARCH_RESULT_LIMIT)
            
            Log.d("MusicVM", "排序后结果数: ${sortedResults.size}")
            sortedResults.take(5).forEach {
                Log.d("MusicVM", "搜索结果[$it.source]: ${it.name} - ${it.artist}")
            }
            
            searchResults.addAll(sortedResults)
            Log.d("MusicVM", "searchResults最终大小: ${searchResults.size}")
            
            if (saveHistory && !searchHistory.contains(query)) {
                searchHistory.add(0, query)
                saveSearchHistory()
            }
            
            isSearching.value = false
        }
    }

    
    fun clearSearchResults() {
        searchJob?.cancel()
        searchResults.clear()
        isSearching.value = false
    }

    /**
     * 外部音源取链：酷我直连，酷狗取不到（版权受限 status=2）就用酷我同曲兜底，
     * QQ 目前也只做兜底 —— 搜索结果保留原平台，播放落到能播的源上。
     */
    private suspend fun fetchAltSongUrl(song: Song): Song = try {
        val url = when (song.source) {
            SongSource.KUWO -> AltMusicSource.resolveKuwoUrl(song.name, song.artist)
            // 酷狗直链对多数曲目返回 status=2，先直接走酷我，能播就行，省一次空请求
            SongSource.KUGOU -> AltMusicSource.resolveKuwoUrl(song.name, song.artist)
                ?: AltMusicSource.resolveKugouUrl(song.id)
            else -> AltMusicSource.resolveKuwoUrl(song.name, song.artist)
        }
        if (url.isNullOrBlank()) {
            Log.e("MusicVM", "外部音源取链失败: ${song.name} / ${song.source}")
            song
        } else {
            Log.d("MusicVM", "外部音源取链成功: ${song.name} / ${song.source}")
            song.copy(url = url)
        }
    } catch (e: Exception) {
        Log.e("MusicVM", "外部音源取链异常: ${song.name}", e)
        song
    }

    private suspend fun fetchNeteaseSongUrl(song: Song): Song {
        // 酷我 / 酷狗 / QQ 这些外部音源：先看有没有现成地址，没有就现取
        if (song.source == SongSource.KUWO || song.source == SongSource.KUGOU || song.source == SongSource.QQ) {
            if (song.url.isNotBlank()) return song
            return fetchAltSongUrl(song)
        }
        if (song.source != SongSource.NETEASE) {
            if (song.url.isNotBlank()) return song
            return song
        }

        return try {
            val context = getApplication<Application>()
            
            // 优先检查本地缓存
            val cachedMp3Path = CacheManager.getCachedMp3Path(context, song)
            if (cachedMp3Path != null) {
                Log.d("MusicVM", "fetchNeteaseSongUrl: 使用缓存文件: ${song.name}")
                return song.copy(url = "file://$cachedMp3Path")
            }
            
            val qualityLevel = DownloadSettingsStore.getPlayQuality(context)
            Log.d("MusicVM", "fetchNeteaseSongUrl: 开始获取URL，songId=${song.id}, quality=$qualityLevel")
            val playbackInfo = NeteaseApiService.getSongUrl(song.id, qualityLevel)
            Log.d("MusicVM", "fetchNeteaseSongUrl: 获取结果，url=${playbackInfo.url ?: "null"}, isPreview=${playbackInfo.isPreview}")
            var url = playbackInfo.url
            
            val backupApiUrl = DownloadSettingsStore.getBackupAudioApiUrl(context)
            val needBackup = (url == null || playbackInfo.isPreview) && backupApiUrl.isNotBlank()
            
            if (needBackup) {
                Log.d("MusicVM", "fetchNeteaseSongUrl: 需要备用音源，url=${url != null}, isPreview=${playbackInfo.isPreview}: ${song.name}")
                val backupUrl = fetchBackupAudioUrl(song.id, backupApiUrl)
                if (backupUrl.isNotBlank()) {
                    Log.d("MusicVM", "fetchNeteaseSongUrl: 备用音源获取成功: ${song.name}")
                    return song.copy(url = backupUrl, isPreview = false)
                } else {
                    Log.d("MusicVM", "fetchNeteaseSongUrl: 备用音源获取失败: ${song.name}")
                }
            }
            
            if (url != null) {
                Log.d("MusicVM", "fetchNeteaseSongUrl: 成功获取URL: ${song.name}, isPreview=${playbackInfo.isPreview}")
                return song.copy(url = url, isPreview = playbackInfo.isPreview)
            } else {
                Log.e("MusicVM", "fetchNeteaseSongUrl: 获取URL失败，返回null: ${song.name}")
                song
            }
        } catch (e: Exception) {
            Log.e("MusicVM", "fetchNeteaseSongUrl: 获取网易云歌曲URL异常: ${song.id}", e)
            song
        }
    }


    // 最近一次歌词原始响应：原文、翻译、罗马音共用一次请求（与 MeloX 一次解析全部字段一致）
    private var lyricRawSongId: String = ""
    private var lyricRawResponse: String? = null

    private suspend fun lyricRawOnce(songId: String): String {
        val cached = lyricRawResponse
        if (cached != null && lyricRawSongId == songId) return cached
        val raw = NeteaseApiService.getLyricRaw(songId)
        lyricRawSongId = songId
        lyricRawResponse = raw
        return raw
    }

    /** 获取网易云歌词，返回 Pair(原词, 翻译词) */
    suspend fun fetchNeteaseLyric(song: Song): Pair<String?, String?> {
        if (song.source != SongSource.NETEASE) return null to null
        return try {
            val response = lyricRawOnce(song.id)
            val root = JSONObject(response)
            val yrc = root.optJSONObject("yrc")?.optString("lyric").orEmpty()
            val lrc = root.optJSONObject("lrc")?.optString("lyric").orEmpty()
            val preferred = yrc.ifBlank { lrc.ifBlank { null } }
            val translated = root.optJSONObject("ytlrc")?.optString("lyric")
                ?: root.optJSONObject("tlyric")?.optString("lyric")
                ?: ""
            preferred to translated.ifBlank { null }
        } catch (e: Exception) {
            Log.e("MusicVM", "获取网易云歌词失败: ${song.id}", e)
            null to null
        }
    }

    /** 获取网易云罗马音歌词（有逐字版优先用逐字版） */
    suspend fun fetchNeteaseRomaLyric(song: Song): String? {
        if (song.source != SongSource.NETEASE) return null
        return try {
            val response = lyricRawOnce(song.id)
            val root = JSONObject(response)
            val yRoma = root.optJSONObject("yromalrc")?.optString("lyric").orEmpty()
            val roma = root.optJSONObject("romalrc")?.optString("lyric").orEmpty()
            (yRoma.ifBlank { roma }).takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.e("MusicVM", "获取罗马音歌词失败: ${song.id}", e)
            null
        }
    }

    /** 获取歌词内容用于缓存（支持多种来源） */
    private suspend fun fetchLyricsForCache(song: Song): String? {
        return try {
            if (song.source == SongSource.NETEASE) {
                // 网易云歌曲，获取双语歌词
                val (neteaseLrc, neteaseTrans) = fetchNeteaseLyric(song)
                if (neteaseLrc != null && neteaseTrans != null) {
                    "$neteaseLrc\n[TRANSLATED]\n$neteaseTrans"
                } else {
                    neteaseLrc ?: ""
                }
            } else if (!song.lrc.isNullOrEmpty()) {
                // 其他来源，从网络获取歌词
                if (song.lrc.startsWith("http")) {
                    api.getLrcByUrl(song.lrc)
                } else {
                    api.getLrcById(id = song.id)
                }
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e("MusicVM", "获取歌词用于缓存失败: ${song.name}", e)
            null
        }
    }

    fun playNeteaseSong(song: Song, newQueue: List<Song>? = null) {
        Log.d("MusicVM", "playNeteaseSong 被调用: ${song.name}")
        viewModelScope.launch {
            try {
                val songWithUrl = fetchNeteaseSongUrl(song)
                if (songWithUrl.url.isBlank()) {
                    Log.e("MusicVM", "获取网易云歌曲URL失败，歌曲: ${song.name}")
                    toastMessage.value = "无法获取播放链接，请先登录网易云"
                    return@launch
                }
                // 若未传入新队列，将已获取 URL 的歌曲回写到当前队列
                if (newQueue == null) {
                    val idx = playQueue.indexOfFirst { isSameSong(it, songWithUrl) }
                    if (idx != -1) {
                        playQueue[idx] = songWithUrl
                    }
                }
                playSong(songWithUrl, newQueue)
            } catch (e: Exception) {
                Log.e("MusicVM", "播放网易云歌曲失败", e)
                toastMessage.value = "播放失败: ${e.message}"
            }
        }
    }
    
    
    
    fun playSong(song: Song, newQueue: List<Song>? = null) {
        Log.d("MusicVM", "playSong 被调用: ${song.name}, 来源队列大小=${newQueue?.size ?: "无"}")
        VibrationManager.mediumTap(getApplication())
        
        if (newQueue != null && newQueue.isNotEmpty()) {
            playQueue.clear()
            playQueue.addAll(newQueue)
            
            val index = newQueue.indexOfFirst { isSameSong(it, song) }
            currentQueueIndex.intValue = if (index != -1) index else 0
            
            if (index != -1) {
                playQueue[index] = song
            }
            val songToPlay = playQueue[currentQueueIndex.intValue]
            Log.d("MusicVM", "列表播放模式。队列大小=${playQueue.size}, 目标索引=$index, 即将播放: ${songToPlay.name}, url=${songToPlay.url}")
            
            startPlayingResolved(songToPlay, newQueue)
        } else {
            val isSongInQueue = playQueue.any { isSameSong(it, song) }
            
            if (playQueue.isEmpty() || !isSongInQueue) {
                // 队列为空 或 歌曲不在队列中 -> 创建新队列（单曲播放）
                playQueue.clear()
                playQueue.add(song)
                currentQueueIndex.intValue = 0
                Log.d("MusicVM", "单曲播放模式。创建新队列，播放: ${song.name}")
                
                startPlayingResolved(song, listOf(song))
            } else {
                // 歌曲已在队列中 -> 定位并播放
                val index = playQueue.indexOfFirst { isSameSong(it, song) }
                if (index != -1) {
                    currentQueueIndex.intValue = index
                    val songToPlay = playQueue[currentQueueIndex.intValue]
                    Log.d("MusicVM", "从现有队列中定位。索引=$index, 播放: ${songToPlay.name}")
                    
                    startPlayingResolved(songToPlay, playQueue)
                } else {
                    // 安全回退
                    Log.e("MusicVM", "错误：匹配逻辑不一致。将歌曲添加到队列末尾。")
                    playQueue.add(song)
                    currentQueueIndex.intValue = playQueue.size - 1
                    
                    startPlayingResolved(song, playQueue)
                }
            }
        }
        // 打印当前队列状态（debug）
        printQueueStatus()
    }

    fun playExternalAudio(uri: android.net.Uri) {
        Log.d("MusicVM", "playExternalAudio: $uri")
        Log.d("MusicVM", "URI scheme: ${uri.scheme}")
        Log.d("MusicVM", "URI path: ${uri.path}")
        
        val song = Song(
            id = "external_${System.currentTimeMillis()}",
            name = uri.lastPathSegment ?: "外部音频",
            artist = "未知歌手",
            url = uri.toString(),
            isLocal = true
        )
        Log.d("MusicVM", "创建外部歌曲: ${song.name}, isLocal=${song.isLocal}, url=${song.url}")
        playSong(song, listOf(song))
    }
    
    /**
     * 播放入口：酷我 / 酷狗 / QQ 的歌没有现成地址，先取链再交接给播放器，
     * 不然会拿着空 URL 去 prepare，界面就是 00:00 / 00:00 卡住。
     */
    private fun startPlayingResolved(song: Song, sourceList: List<Song>? = null) {
        val needResolve = song.url.isBlank() && !song.isLocal && !song.isBiliVideo &&
            (song.source == SongSource.KUWO || song.source == SongSource.KUGOU || song.source == SongSource.QQ)
        if (!needResolve) {
            startPlaying(song, sourceList)
            return
        }
        isPlaying.value = false
        viewModelScope.launch {
            val resolved = fetchAltSongUrl(song)
            if (resolved.url.isBlank()) {
                Log.e("MusicVM", "取链失败，放弃播放: ${song.name}")
                return@launch
            }
            // 队列里那条也顺手补上地址，后面切回来不用再求一次
            val idx = playQueue.indexOfFirst { isSameSong(it, song) }
            if (idx != -1) playQueue[idx] = resolved
            val list = sourceList?.map { if (isSameSong(it, song)) resolved else it }
            startPlaying(resolved, list)
        }
    }

    private fun startPlaying(song: Song, sourceList: List<Song>? = null) {
        Log.d("MusicVM", "startPlaying: ${song.name}, sourceList大小=${sourceList?.size ?: "无"}")
        
        // 请求音频焦点
        if (audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        ) {
            Log.e("MusicVM", "无法获取音频焦点，播放中止")
            return
        }
        
        // 更新当前歌曲和索引状态
        currentSong.value = song
        // 切歌立刻把封面交给桌面歌词：自动取色模式下字色跟着这首的封面走
        com.qian.jianyin.playback.DesktopLyricService.updateSongCover(song.pic)
        currentLrc.clear()
        currentTranslatedLrc.clear()
        currentLineIndex.intValue = 0
        currentPosition.longValue = 0L
        totalDuration.longValue = 0L

        // 专辑封面取色（仅当主题源为"专辑封面"时生效）
        if (song.pic.isNotBlank() && DownloadSettingsStore.themeSourceFlow.value == 2) {
            viewModelScope.launch {
                val color = ThemeColorUtil.extractFromUrl(getApplication(), song.pic)
                if (color != null) {
                    DownloadSettingsStore.setCoverColor(color)
                    DownloadSettingsStore.setSeedColor(getApplication(), color)
                }
            }
        }

        // 记录来源列表和索引
        if (sourceList != null) {
            currentPlayingList.clear()
            currentPlayingList.addAll(sourceList)
            val indexInSource = sourceList.indexOfFirst { isSameSong(it, song) }
            currentPlayingListIndex.intValue = if (indexInSource != -1) indexInSource else 0
            Log.d("MusicVM", "已记录来源列表，大小=${currentPlayingList.size}, 歌曲索引=${currentPlayingListIndex.intValue}")
        } else {
            val indexInQueue = playQueue.indexOfFirst { isSameSong(it, song) }
            currentPlayingListIndex.intValue = if (indexInQueue != -1) indexInQueue else 0
            currentPlayingList.clear()
            currentPlayingList.addAll(playQueue)
        }
        
        // 历史记录处理（按 song.id 去重，避免因 data class equals 含 url 导致重复）
        historyList.removeAll { isSameSong(it, song) }
        historyList.add(song)
        if (historyList.size > 50) {
            historyList.removeAt(0)
        }
        saveHistory()
        
        // 保存播放状态（用于恢复）
        updatePlaybackStateOnPlay()
        
        // 记录播放次数
        val statsManager = MusicStatsManager(getApplication())
        val songKey = song.id.ifBlank { song.url }
        statsManager.recordPlay(songKey)

        // 记录用户统计：今日播放数、常听时段
        val userStats = UserStatsManager(getApplication())
        userStats.recordPlayToday()
        userStats.recordPlayHour()

        // 自动缓存逻辑：播放超过3次且未下载过则自动下载
        checkAutoCache(song)

        //配置并准备播放器
        try {
            val context = getApplication<Application>()
            var localSongPath: String? = null
            var localCoverPath: String? = null
            
            if (song.isLocal) {
                // 本地歌曲，直接使用歌曲的url作为路径
                localSongPath = song.url
                Log.d("MusicVM", "本地歌曲，使用URL作为路径: $localSongPath")
            } else {
                // 网络歌曲，优先检查cache目录
                val cachedMp3Path = CacheManager.getCachedMp3Path(context, song)
                val cachedCoverPath = CacheManager.getCachedCoverPath(context, song)
                
                if (cachedMp3Path != null) {
                    // 使用cache目录中的缓存文件
                    localSongPath = cachedMp3Path
                    localCoverPath = cachedCoverPath
                    Log.d("MusicVM", "使用缓存文件播放: $localSongPath")
                }
            }
            
            val mediaMetadata = MediaMetadata.Builder()
                .setTitle(song.name)
                .setArtist(song.artist)
                .setArtworkUri(if (localCoverPath != null) {
                    if (localCoverPath.startsWith("content://") || localCoverPath.startsWith("file://")) {
                        Uri.parse(localCoverPath)
                    } else {
                        Uri.fromFile(File(localCoverPath))
                    }
                } else if (song.pic.isNotBlank()) {
                    if (song.pic.startsWith("content://") || song.pic.startsWith("file://")) {
                        Uri.parse(song.pic)
                    } else {
                        Uri.fromFile(File(song.pic))
                    }
                } else Uri.EMPTY)
                .build()
            
            // 处理播放音质
            var finalUrl = song.url
            
            // 处理B站视频
            if (song.isBiliVideo) {
                viewModelScope.launch(Dispatchers.IO) {
                    // 首先检查本地是否有下载的文件
                    if (localSongPath != null) {
                        // 使用本地文件播放
                        withContext(Dispatchers.Main) {
                            val mediaUri = if (localSongPath.startsWith("content://") || localSongPath.startsWith("file://")) {
                                Uri.parse(localSongPath)
                            } else {
                                Uri.fromFile(File(localSongPath))
                            }
                            val mediaItem = MediaItem.Builder()
                                .setUri(mediaUri)
                                .setMediaMetadata(mediaMetadata)
                                .build()

                            player.setMediaItem(mediaItem)
                            player.prepare()
                            player.play()
                            applyFadeIn()
                        }
                        
                        // 更新播放状态
                        withContext(Dispatchers.Main) {
                            isPlaying.value = true
                            // 更新媒体会话
                            mediaSessionManager.updateMetadata(
                                title = song.name,
                                artist = song.artist,
                                album = song.album.ifBlank { "专辑" },
                                duration = 0L, // 初始为0，播放器准备好后自动更新
                                artworkUrl = localCoverPath ?: song.pic
                            )
                            mediaSessionManager.updatePlaybackState(true, 0L)
                        }
                        
                        Log.d("MusicVM", "使用本地文件播放B站视频: ${song.name}")
                    } else {
                        // 从网络获取音频流
                        try {
                            val streamInfo = biliApi.getBestAudioStream(song.bvid, song.cid)
                            if (streamInfo != null && streamInfo.url.isNotEmpty()) {
                                finalUrl = streamInfo.url
                                // 重新创建mediaItem并播放 - 必须在主线程执行
                                withContext(Dispatchers.Main) {
                                    // Headers已通过BiliPlayerHelper添加
                                    val mediaItem = MediaItem.Builder()
                                        .setUri(Uri.parse(finalUrl))
                                        .setMediaMetadata(mediaMetadata)
                                        .build()

                                    player.setMediaItem(mediaItem)
                                    player.prepare()
                                    player.play()
                                    applyFadeIn()
                                }
                                
                                // 更新播放状态
                                withContext(Dispatchers.Main) {
                                    isPlaying.value = true
                                    // 更新媒体会话
                                    mediaSessionManager.updateMetadata(
                                        title = song.name,
                                        artist = song.artist,
                                        album = song.album.ifBlank { "专辑" },
                                        duration = 0L, // 初始为0，播放器准备好后自动更新
                                        artworkUrl = localCoverPath ?: song.pic
                                    )
                                    mediaSessionManager.updatePlaybackState(true, 0L)
                                }
                                
                                Log.d("MusicVM", "B站视频音频流获取成功: ${song.name}")
                                
                                // 自动缓存：播放超过3次才缓存
                                val statsManager = MusicStatsManager(getApplication())
                                val playCount = statsManager.getPlayCountMap()[song.id.ifBlank { song.url }] ?: 0
                                if (!CacheManager.isCached(getApplication(), song) && playCount > 3) {
                                    viewModelScope.launch(Dispatchers.IO) {
                                        try {
                                            Log.d("MusicVM", "开始自动缓存B站视频: ${song.name}, 播放次数: $playCount")
                                            CacheManager.cacheSong(
                                                getApplication(),
                                                song,
                                                mp3Url = finalUrl,
                                                coverUrl = song.pic,
                                                lrcContent = null
                                            )
                                            Log.d("MusicVM", "自动缓存B站视频完成: ${song.name}")
                                        } catch (e: Exception) {
                                            Log.e("MusicVM", "自动缓存B站视频失败: ${song.name}", e)
                                        }
                                    }
                                }
                            } else {
                                Log.e("MusicVM", "B站视频音频流获取失败")
                            }
                        } catch (e: Exception) {
                            Log.e("MusicVM", "获取B站音频流错误", e)
                        }
                    }
                }
            }
            
            if (!song.isBiliVideo) {
                Log.d("MusicVM", "非B站视频，准备播放: ${song.name}")
                // 网易云歌曲已在 fetchNeteaseSongUrl 中按音质获取URL，无需额外处理
                finalUrl = if (!song.isLocal && localSongPath == null && song.source != SongSource.NETEASE) {
                    val playQuality = DownloadSettingsStore.getPlayQuality(context)
                    val qualityBitrate = DownloadSettingsStore.netEaseQualityToBitrate(playQuality)
                    if (qualityBitrate != 320000) {
                        Log.d("MusicVM", "非本地文件，添加音质参数: $playQuality ($qualityBitrate)")
                        if (song.url.contains("?")) {
                            "${song.url}&br=$qualityBitrate"
                        } else {
                            "${song.url}?br=$qualityBitrate"
                        }
                    } else {
                        song.url
                    }
                } else {
                    song.url
                }
                
                Log.d("MusicVM", "最终播放URL: $finalUrl")
                Log.d("MusicVM", "localSongPath: $localSongPath")
                
                val mediaUri = if (localSongPath != null) {
                    if (localSongPath.startsWith("content://") || localSongPath.startsWith("file://")) {
                        Log.d("MusicVM", "使用URI解析: $localSongPath")
                        Uri.parse(localSongPath)
                    } else {
                        Log.d("MusicVM", "使用文件路径: $localSongPath")
                        Uri.fromFile(File(localSongPath))
                    }
                } else {
                    Log.d("MusicVM", "使用finalUrl: $finalUrl")
                    Uri.parse(finalUrl)
                }
                
                Log.d("MusicVM", "mediaUri: $mediaUri")
                
                try {
                    val mediaItem = MediaItem.Builder()
                        .setUri(mediaUri)
                        .setMediaMetadata(mediaMetadata)
                        .build()

                    Log.d("MusicVM", "设置媒体项并准备播放")
                    player.setMediaItem(mediaItem)
                    player.prepare()
                    player.play()
                    
                    isPlaying.value = true
                    applyFadeIn()
                    
                    Log.d("MusicVM", "播放成功启动: ${song.name}")
                } catch (e: Exception) {
                    Log.e("MusicVM", "播放失败: ${song.name}", e)
                }
                
                //更新媒体会话
                mediaSessionManager.updateMetadata(
                    title = song.name,
                    artist = song.artist,
                    album = song.album.ifBlank { "专辑" },
                    duration = 0L, // 初始为0，播放器准备好后自动更新
                    artworkUrl = localCoverPath ?: song.pic
                )
                mediaSessionManager.updatePlaybackState(true, 0L)
                
                Log.d("MusicVM", "播放器已开始准备: ${song.name}")
                
                // 自动缓存：播放超过3次才缓存
                val statsManager = MusicStatsManager(getApplication())
                val playCount = statsManager.getPlayCountMap()[song.id.ifBlank { song.url }] ?: 0
                if (!song.isLocal && localSongPath == null && !CacheManager.isCached(getApplication(), song) && playCount > 3) {
                    viewModelScope.launch(Dispatchers.IO) {
                        try {
                            Log.d("MusicVM", "开始自动缓存: ${song.name}, 播放次数: $playCount")
                            // 获取歌词内容（用于缓存）
                            val lrcContent = fetchLyricsForCache(song)
                            
                            CacheManager.cacheSong(
                                getApplication(),
                                song,
                                mp3Url = finalUrl,
                                coverUrl = song.pic,
                                lrcContent = lrcContent
                            )
                            Log.d("MusicVM", "自动缓存完成: ${song.name}")
                        } catch (e: Exception) {
                            Log.e("MusicVM", "自动缓存失败: ${song.name}", e)
                        }
                    }
                }
            }
            
        } catch (e: Exception) {
            Log.e("MusicVM", "播放初始化错误", e)
            audioManager.abandonAudioFocus(audioFocusChangeListener)
            isPlaying.value = false
        }

        // 异步加载歌词
        viewModelScope.launch {
            try {
                var lrcContent = ""
                var translatedLrcContent: String? = null
                
                if (song.isLocal) {
                    // 本地歌曲，优先使用自定义歌词
                    val customLyrics = SongCustomDataStore.getLyrics(getApplication(), song.url)
                    if (customLyrics.isNotEmpty()) {
                        lrcContent = customLyrics
                    } else {
                        val lyricSource = DownloadSettingsStore.getLyricSource(getApplication())
                        if (lyricSource == 0) {
                            // 优先使用扫描时已提取的内嵌歌词
                            if (!song.lrc.isNullOrEmpty()) {
                                lrcContent = song.lrc
                            } else {
                                val localMusicManager = LocalMusicManager(getApplication())
                                val lyrics = localMusicManager.extractLyrics(song.url)
                                if (!lyrics.isNullOrEmpty()) {
                                    lrcContent = lyrics
                                }
                            }
                        } else {
                            // 网络歌词
                            lrcContent = fetchNetworkLyrics(song.name, song.artist)
                        }
                    }
                } else {
                    // 网络歌曲，优先使用自定义歌词
                    val customLyrics = SongCustomDataStore.getLyrics(getApplication(), song.url)
                    if (customLyrics.isNotEmpty()) {
                        lrcContent = customLyrics
                    } else {
                        // 优先从cache目录读取缓存歌词
                        val (cachedLrc, cachedTrans) = CacheManager.readCachedLyricsBilingual(getApplication(), song)
                        if (cachedLrc != null) {
                            lrcContent = cachedLrc
                            translatedLrcContent = cachedTrans
                            Log.d("MusicVM", "使用缓存歌词: ${song.name}, 有翻译=${cachedTrans != null}")
                        } else if (song.source == SongSource.NETEASE) {
                            // 网易云歌曲，使用网易云歌词接口
                            val (neteaseLrc, neteaseTrans) = fetchNeteaseLyric(song)
                            lrcContent = neteaseLrc ?: ""
                            translatedLrcContent = neteaseTrans
                        } else {
                            // 从网络获取歌词
                            lrcContent = if (!song.lrc.isNullOrEmpty()) {
                                if (song.lrc.startsWith("http")) api.getLrcByUrl(song.lrc)
                                else api.getLrcById(id = song.id)
                            } else ""
                        }
                    }
                }
                
                currentLrc.clear()
                currentTranslatedLrc.clear()
                currentRomaLrc.clear()
                if (lrcContent.isNotEmpty()) {
                    currentLrc.addAll(LyricParser.parseAuto(lrcContent))
                } else {
                    currentLrc.add(LyricEntry(0, 5000, "暂无歌词"))
                }
                if (!translatedLrcContent.isNullOrBlank()) {
                    currentTranslatedLrc.addAll(LyricParser.parseAuto(translatedLrcContent))
                }
                // 罗马音：网易云歌曲单独取一次（同一份响应缓存复用）
                if (song.source == SongSource.NETEASE) {
                    fetchNeteaseRomaLyric(song)?.let { roma ->
                        currentRomaLrc.addAll(LyricParser.parseAuto(roma))
                        Log.d("MusicVM", "罗马音歌词加载完成: size=${currentRomaLrc.size}")
                    } ?: Log.d("MusicVM", "没有罗马音歌词: ${song.name}")
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "歌词加载异常(路径2)", e)
                currentLrc.clear()
                currentTranslatedLrc.clear()
                currentRomaLrc.clear()
                currentLrc.add(LyricEntry(0, 5000, "暂无歌词"))
            }
        }
        
        // 应用自定义封面
        viewModelScope.launch {
            val customCover = SongCustomDataStore.getCover(getApplication(), song.url)
            if (customCover.isNotEmpty()) {
                val updatedSong = song.copy(pic = customCover)
                currentSong.value = updatedSong
                // 更新播放队列中的歌曲（使用 isSameSong 作为匹配逻辑）
                val index = playQueue.indexOfFirst { isSameSong(it, song) }
                if (index != -1) {
                    playQueue[index] = updatedSong
                }
                // 更新当前播放列表中的歌曲
                val playingIndex = currentPlayingList.indexOfFirst { isSameSong(it, song) }
                if (playingIndex != -1) {
                    currentPlayingList[playingIndex] = updatedSong
                }
                // 更新历史记录中的歌曲
                val historyIndex = historyList.indexOfFirst { isSameSong(it, song) }
                if (historyIndex != -1) {
                    historyList[historyIndex] = updatedSong
                }
                // 更新媒体会话的封面
                mediaSessionManager.updateMetadata(
                    title = updatedSong.name,
                    artist = updatedSong.artist,
                    album = "未知专辑",
                    duration = totalDuration.longValue,
                    artworkUrl = customCover
                )
            }
        }
        
        checkIfCurrentSongIsFavorited()
    }
    
    fun nextSong() {
        // 捕获 playQueue 快照，防止并发修改导致 IndexOutOfBoundsException
        val queue = playQueue.toList()
        if (queue.isEmpty()) {
            Log.d("MusicVM", "队列为空，无法下一首")
            return
        }
        
        var index = currentQueueIndex.intValue
        if (index < 0 || index >= queue.size) {
            Log.w("MusicVM", "当前索引无效($index)，重置为0")
            index = 0
            currentQueueIndex.intValue = 0
        }
        
        val nextSong = when (playMode.value) {
            PlaybackMode.SINGLE -> {
                val safeIndex = index.coerceIn(0, queue.size - 1)
                Log.d("MusicVM", "单曲循环模式，继续播放: ${queue[safeIndex].name}")
                queue[safeIndex]
            }
            PlaybackMode.RANDOM, PlaybackMode.HEARTBEAT -> {
                if (queue.size == 1) {
                    queue.first()
                } else {
                    // 队列变化后重新初始化洗牌列表，避免 stale indices
                    if (shuffledIndices.isEmpty() || shuffledIndices.size != queue.size) {
                        initShuffledIndices()
                    }
                    
                    shuffleIndex = (shuffleIndex + 1) % shuffledIndices.size
                    val randomIndex = shuffledIndices[shuffleIndex].coerceIn(0, queue.size - 1)
                    currentQueueIndex.intValue = randomIndex
                    Log.d("MusicVM", "${if (playMode.value == PlaybackMode.HEARTBEAT) "心动" else "随机"}播放模式，洗牌到: ${queue[randomIndex].name}")
                    queue[randomIndex]
                }
            }
            PlaybackMode.SEQUENCE, PlaybackMode.CONTINUOUS -> {
                val nextIndex = ((index + 1) % queue.size).coerceIn(0, queue.size - 1)
                currentQueueIndex.intValue = nextIndex
                Log.d("MusicVM", "顺序播放模式，下一首索引: $nextIndex")
                queue[nextIndex]
            }
        }

        // 持续播放模式：当当前歌曲是歌单最后一首时，处理歌单切换
        if (playMode.value == PlaybackMode.CONTINUOUS && playlistQueue.isNotEmpty()) {
            val currentIndex = queue.indexOfFirst { isSameSong(it, currentSong.value ?: return@nextSong) }
            if (currentIndex == queue.size - 1) {
                // 当前歌曲是歌单最后一首，尝试切换到下一个歌单
                viewModelScope.launch {
                    handleContinuousModePlaylistSwitch()
                }
                // 如果切换成功，handleContinuousModePlaylistSwitch 已经调用了 startPlaying，直接返回
                return
            }
        }
        
        // 检查下一首是否是网易云歌曲且需要获取URL
        if (nextSong.source == SongSource.NETEASE) {
            Log.d("MusicVM", "nextSong: 网易云歌曲需要获取URL，歌曲: ${nextSong.name}")
            viewModelScope.launch {
                val songWithUrl = fetchNeteaseSongUrl(nextSong)
                if (songWithUrl.url.isBlank()) {
                    Log.e("MusicVM", "nextSong: 获取网易云歌曲URL失败，歌曲: ${nextSong.name}")
                    toastMessage.value = "无法获取播放链接，请先登录网易云"
                    return@launch
                }
                // 更新队列中的歌曲URL
                playQueue[currentQueueIndex.intValue] = songWithUrl
                applyFadeOut {
                    startPlaying(songWithUrl, playQueue)
                }
                Log.d("MusicVM", "下一首: ${songWithUrl.name}, 索引: $currentQueueIndex")
            }
        } else {
            applyFadeOut {
                startPlaying(nextSong, playQueue)
            }
            Log.d("MusicVM", "下一首: ${nextSong.name}, 索引: $currentQueueIndex")
        }
    }
    
    private suspend fun handleContinuousModePlaylistSwitch() {
        if (playlistQueue.isEmpty()) {
            Log.d("MusicVM", "持续播放模式：歌单队列为空，停止播放")
            isPlaying.value = false
            applyFadeOut { player.pause() }
            return
        }
        
        val nextPlaylistIndex = currentPlaylistIndex.intValue + 1
        if (nextPlaylistIndex >= playlistQueue.size) {
            Log.d("MusicVM", "持续播放模式：所有歌单已播放完毕，停止播放")
            isPlaying.value = false
            applyFadeOut { player.pause() }
            return
        }
        
        // 切换到下一个歌单
        val nextPlaylist = playlistQueue[nextPlaylistIndex]
        currentPlaylistIndex.intValue = nextPlaylistIndex
        playQueue.clear()
        playQueue.addAll(nextPlaylist.songs)
        currentQueueIndex.intValue = 0
        
        // 开始播放新歌单的第一首歌
        if (nextPlaylist.songs.isNotEmpty()) {
            val firstSong = nextPlaylist.songs[0]
            if (firstSong.source == SongSource.NETEASE) {
                val songWithUrl = fetchNeteaseSongUrl(firstSong)
                if (songWithUrl.url.isNotBlank()) {
                    playQueue[0] = songWithUrl
                    startPlaying(songWithUrl, playQueue)
                } else {
                    toastMessage.value = "无法获取播放链接，请先登录网易云"
                }
            } else {
                startPlaying(firstSong, nextPlaylist.songs)
            }
        }
        
        Log.d("MusicVM", "持续播放模式：切换到下一个歌单: ${nextPlaylist.name}")
    }

    // 设置歌词内容
    fun setLyrics(lrcContent: String) {
        viewModelScope.launch {
            currentLrc.clear()
            currentTranslatedLrc.clear()
            if (lrcContent.isNotEmpty()) {
                currentLrc.addAll(LyricParser.parseAuto(lrcContent))
            } else {
                currentLrc.add(LyricEntry(0, 5000, "暂无歌词"))
            }
        }
    }

    // 设置封面
    fun setCover(coverUri: String) {
        viewModelScope.launch {
            currentSong.value?.let {song ->
                val updatedSong = song.copy(pic = coverUri)
                currentSong.value = updatedSong
                // 更新播放队列中的歌曲（使用 url 作为唯一标识）
                val index = playQueue.indexOfFirst { it.url == song.url }
                if (index != -1) {
                    playQueue[index] = updatedSong
                }
                // 更新当前播放列表中的歌曲
                val playingIndex = currentPlayingList.indexOfFirst { it.url == song.url }
                if (playingIndex != -1) {
                    currentPlayingList[playingIndex] = updatedSong
                }
                // 更新历史记录中的歌曲
                val historyIndex = historyList.indexOfFirst { it.url == song.url }
                if (historyIndex != -1) {
                    historyList[historyIndex] = updatedSong
                }
                // 更新媒体会话的封面
                mediaSessionManager.updateMetadata(
                    title = updatedSong.name,
                    artist = updatedSong.artist,
                    album = "未知专辑",
                    duration = totalDuration.longValue,
                    artworkUrl = coverUri
                )
                // 触发歌单更新，通知 UI 刷新
                playlistUpdateTrigger.intValue++
            }
        }
    }

    fun previousSong() {
        // 捕获 playQueue 快照，防止并发修改导致 IndexOutOfBoundsException
        val queue = playQueue.toList()
        if (queue.isEmpty()) {
            Log.d("MusicVM", "队列为空，无法上一首")
            return
        }
        
        var index = currentQueueIndex.intValue
        if (index < 0 || index >= queue.size) {
            Log.w("MusicVM", "当前索引无效($index)，重置为最后一项")
            index = queue.size - 1
            currentQueueIndex.intValue = index
        }
        
        val prevSong = when (playMode.value) {
            PlaybackMode.SINGLE -> {
                // 单曲循环：播放同一首
                val safeIndex = index.coerceIn(0, queue.size - 1)
                Log.d("MusicVM", "单曲循环模式，继续播放: ${queue[safeIndex].name}")
                queue[safeIndex]
            }
            PlaybackMode.RANDOM, PlaybackMode.HEARTBEAT -> {
                if (queue.size == 1) {
                    queue.first()
                } else {
                    // 队列变化后重新初始化洗牌列表，避免 stale indices
                    if (shuffledIndices.isEmpty() || shuffledIndices.size != queue.size) {
                        initShuffledIndices()
                    }
                    
                    shuffleIndex = if (shuffleIndex <= 0) shuffledIndices.size - 1 else shuffleIndex - 1
                    val randomIndex = shuffledIndices[shuffleIndex].coerceIn(0, queue.size - 1)
                    currentQueueIndex.intValue = randomIndex
                    Log.d("MusicVM", "${if (playMode.value == PlaybackMode.HEARTBEAT) "心动" else "随机"}播放模式，洗牌到上一首: ${queue[randomIndex].name}")
                    queue[randomIndex]
                }
            }
            PlaybackMode.SEQUENCE, PlaybackMode.CONTINUOUS -> {
                // 顺序播放：计算上一首索引
                val prevIndex = if (index == 0) {
                    queue.size - 1  // 如果是第一首，跳转到最后一首
                } else {
                    (index - 1).coerceIn(0, queue.size - 1)
                }
                currentQueueIndex.intValue = prevIndex
                Log.d("MusicVM", "顺序播放模式，上一首索引: $prevIndex")
                queue[prevIndex]
            }
        }
        
        if (prevSong.source == SongSource.NETEASE) {
            Log.d("MusicVM", "previousSong: 网易云歌曲需要获取URL，歌曲: ${prevSong.name}")
            viewModelScope.launch {
                val songWithUrl = fetchNeteaseSongUrl(prevSong)
                if (songWithUrl.url.isBlank()) {
                    Log.e("MusicVM", "previousSong: 获取网易云歌曲URL失败，歌曲: ${prevSong.name}")
                    toastMessage.value = "无法获取播放链接，请先登录网易云"
                    return@launch
                }
                // 更新队列中的歌曲URL
                playQueue[currentQueueIndex.intValue] = songWithUrl
                applyFadeOut {
                    startPlaying(songWithUrl, playQueue)
                }
                Log.d("MusicVM", "上一首: ${songWithUrl.name}, 索引: $currentQueueIndex")
            }
        } else {
            applyFadeOut {
                startPlaying(prevSong, playQueue)
            }
            Log.d("MusicVM", "上一首: ${prevSong.name}, 索引: $currentQueueIndex")
        }
    }
    
    /**
     * 播放控制：切换播放/暂停状态。仅用于 UI 按钮。
     */
    fun togglePlay() {
        if (player.isPlaying) {
            // 淡出途中又点了一次：按用户的意图当作"继续播放"
            if (audioFader.isFadingOut) play() else pause()
        } else {
            play()
        }
    }

    /**
     * 开始播放（幂等）。
     *
     * 系统媒体控件走这个入口：它是明确的意图，不像 toggle 那样依赖
     * [player] 的瞬时状态，状态错位时也不会反向操作。
     */
    fun play() {
        userPaused = false

        if (player.isPlaying) {
            // 淡出还没走完：撤回暂停，从当前音量继续升回去
            if (audioFader.isFadingOut) {
                isPlaying.value = true
                mediaSessionManager.updatePlaybackState(true, player.currentPosition)
                AudioPlaybackService.acquireWakeLock(getApplication())
                AudioPlaybackService.notifyPlayState(true)
                resumeFadeIn()
            }
            return
        }

        if (player.mediaItemCount == 0) {
            // 播放器里没有内容时，回到当前歌曲重新起播
            currentSong.value?.let { playSong(it) }
            return
        }

        if (audioManager.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        ) {
            isPlaying.value = true
            player.play()
            mediaSessionManager.updatePlaybackState(true, player.currentPosition)

            AudioPlaybackService.acquireWakeLock(getApplication())
            AudioPlaybackService.notifyPlayState(true)

            applyFadeIn()
        } else {
            Log.w("MusicVM", "播放被拒绝：没有拿到音频焦点")
        }
    }

    /**
     * 暂停（幂等）。系统媒体控件走这个入口。
     */
    fun pause() {
        userPaused = true

        if (!player.isPlaying) {
            // 已经在淡出中就不再重复触发；已暂停则确保会话状态一致
            if (!audioFader.isFadingOut) {
                isPlaying.value = false
                mediaSessionManager.updatePlaybackState(false, player.currentPosition)
            }
            return
        }

        isPlaying.value = false
        mediaSessionManager.updatePlaybackState(false, player.currentPosition)

        AudioPlaybackService.releaseWakeLock(getApplication())
        AudioPlaybackService.notifyPlayState(false)

        applyFadeOut {
            player.pause()
            audioManager.abandonAudioFocus(audioFocusChangeListener)
        }
    }

    fun seekTo(pos: Long) {
        val newPosition = if (pos < 0) 0L else if (pos > totalDuration.longValue) totalDuration.longValue else pos
        player.seekTo(newPosition)
        currentPosition.longValue = newPosition
        // seek 是明确的位置跳变，强制推给会话，别让去重逻辑把它吞掉
        mediaSessionManager.updatePlaybackState(player.isPlaying, newPosition, force = true)
    }

    /** 淡入淡出配置；未启用返回 null。 */
    private fun fadeDurationOrNull(): Long? {
        val context = getApplication<Application>()
        if (!DownloadSettingsStore.isFadeEnabled(context)) return null
        return DownloadSettingsStore.getFadeDuration(context).coerceIn(100L, 3000L)
    }

    private fun currentFadeCurve(): FadeCurve =
        when (DownloadSettingsStore.getFadeCurve(getApplication())) {
            1 -> FadeCurve.Smooth
            2 -> FadeCurve.Linear
            else -> FadeCurve.EqualPower
        }

    /**
     * 从当前音量直接渐升，用于"淡出途中撤回暂停"这类不该再静音重来的场景。
     */
    private fun resumeFadeIn() {
        val duration = fadeDurationOrNull()
        if (duration == null) {
            audioFader.snapToBase()
        } else {
            audioFader.fadeIn(duration, currentFadeCurve())
        }
    }

    /**
     * 起播前准备淡入：先把音量压到 0；播放器真正出声后由
     * [startFadeInIfSilent] 按曲线渐升，避免解码慢时渐变提前跑完。
     */
    private fun applyFadeIn() {
        val duration = fadeDurationOrNull()
        if (duration == null) {
            // 关闭淡入淡出时把音量拉回基准，避免残留上一次淡出的 0
            audioFader.snapToBase()
            return
        }
        audioFader.snapToSilence()
        if (player.isPlaying) {
            audioFader.fadeIn(duration, currentFadeCurve())
        }
    }

    /**
     * 播放器开始出声时的兜底：只有还处于静音才起淡入。
     * 这样任何 play() 路径都能淡入，且不会把已开始的渐变时长重置。
     */
    private fun startFadeInIfSilent() {
        val duration = fadeDurationOrNull()
        if (duration == null) {
            if (!audioFader.isFading) audioFader.snapToBase()
            return
        }
        if (audioFader.isSilent) {
            audioFader.fadeIn(duration, currentFadeCurve())
        }
    }

    /**
     * 淡出后执行 [onComplete]（暂停、切歌等）。
     * 未启用淡入淡出时直接执行并把音量归位，不会把音量卡在 0。
     */
    private fun applyFadeOut(onComplete: () -> Unit) {
        val duration = fadeDurationOrNull()
        if (duration == null) {
            audioFader.snapToBase()
            onComplete()
            return
        }
        audioFader.fadeOut(duration, currentFadeCurve(), onComplete)
    }
    
    /**
     * 添加歌曲到播放队列末尾
     */
    fun addToQueue(song: Song) {
        if (!playQueue.any { it.id == song.id }) {
            playQueue.add(song)
            Log.d("MusicVM", "添加到队列: ${song.name}, 队列大小: ${playQueue.size}")
        } else {
            Log.d("MusicVM", "歌曲已在队列中: ${song.name}")
        }
    }
    
    /**
     * 添加歌曲到当前播放歌曲的下一首位置
     */
    fun addNextToQueue(song: Song) {
        Log.d("MusicVM", "addNextToQueue called: ${song.name}, id: ${song.id}, url: ${song.url}")
        if (playQueue.isEmpty()) {
            playQueue.add(song)
            currentQueueIndex.intValue = 0
            Log.d("MusicVM", "队列为空，添加歌曲作为第一首: ${song.name}")
            return
        }

        val insertIndex = (currentQueueIndex.intValue + 1).coerceIn(0, playQueue.size)
        val isDuplicate = playQueue.any { q ->
            (q.id.isNotBlank() && q.id == song.id) || (q.url.isNotBlank() && q.url == song.url)
        }
        if (!isDuplicate) {
            playQueue.add(insertIndex, song)
            Log.d("MusicVM", "添加到当前播放歌曲下一首: ${song.name}, 插入位置: $insertIndex, 队列大小: ${playQueue.size}")
        } else {
            Log.d("MusicVM", "歌曲已在队列中: ${song.name}")
        }
    }
    
    /**
     * 从播放队列移除指定歌曲
     * @param song 要移除的歌曲
     */
    fun removeFromQueue(song: Song) {
        val index = playQueue.indexOfFirst { isSameSong(it, song) }
        if (index == -1) {
            Log.d("MusicVM", "歌曲不在队列中: ${song.name}")
            return
        }
        
        // 如果移除的是当前播放的歌曲
        if (index == currentQueueIndex.intValue) {
            // 如果队列只剩一首歌，停止播放
            if (playQueue.size == 1) {
                playQueue.removeAt(index)
                currentQueueIndex.intValue = -1
                currentSong.value = null
                isPlaying.value = false
                applyFadeOut { player.pause() }
                mediaSessionManager.hideNotification()
                audioManager.abandonAudioFocus(audioFocusChangeListener)
                Log.d("MusicVM", "移除当前播放歌曲（最后一首），停止播放: ${song.name}")
            } else {
                // 播放下一首（移除前先记录下一首）
                val nextIndex = if (index < playQueue.size - 1) index else 0
                playQueue.removeAt(index)
                // 调整索引
                currentQueueIndex.intValue = if (index < playQueue.size) index else 0
                // 播放新的当前索引歌曲
                if (playQueue.isNotEmpty()) {
                    startPlaying(playQueue[currentQueueIndex.intValue], playQueue)
                }
                Log.d("MusicVM", "移除当前播放歌曲，自动播放下一首: ${song.name}")
            }
        } else {
            // 移除非当前播放歌曲
            playQueue.removeAt(index)
            // 如果移除的歌曲在当前播放歌曲之前，需要调整当前索引
            if (index < currentQueueIndex.intValue) {
                currentQueueIndex.intValue = currentQueueIndex.intValue - 1
            }
            Log.d("MusicVM", "从队列移除: ${song.name}, 新队列大小: ${playQueue.size}")
        }
        
        savePlaybackState()
    }
    
    /**
     * 移动队列中的歌曲
     * @param fromIndex 起始索引
     * @param toIndex 目标索引
     */
    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex < 0 || fromIndex >= playQueue.size || toIndex < 0 || toIndex >= playQueue.size) {
            Log.w("MusicVM", "队列索引无效: from=$fromIndex, to=$toIndex")
            return
        }
        
        val item = playQueue.removeAt(fromIndex)
        playQueue.add(toIndex, item)
        
        // 调整当前播放歌曲索引
        when {
            currentQueueIndex.intValue == fromIndex -> {
                currentQueueIndex.intValue = toIndex
            }
            fromIndex < currentQueueIndex.intValue && toIndex >= currentQueueIndex.intValue -> {
                currentQueueIndex.intValue = currentQueueIndex.intValue - 1
            }
            fromIndex > currentQueueIndex.intValue && toIndex <= currentQueueIndex.intValue -> {
                currentQueueIndex.intValue = currentQueueIndex.intValue + 1
            }
        }
        
        Log.d("MusicVM", "队列歌曲移动: from=$fromIndex, to=$toIndex, 当前播放索引: ${currentQueueIndex.intValue}")
        
        savePlaybackState()
    }

    fun moveQueueItems(fromIndices: List<Int>, toIndex: Int) {
        if (fromIndices.isEmpty()) return
        
        val sortedIndices = fromIndices.sorted()
        val minIndex = sortedIndices.first()
        val maxIndex = sortedIndices.last()
        val rangeSize = fromIndices.size
        
        if (toIndex < 0 || toIndex > playQueue.size - rangeSize) return
        
        // 构建新队列（先删后插），一次性替换避免逐个修改触发 Compose 并发闪退
        val newQueue = playQueue.toMutableList()
        for (i in sortedIndices.reversed()) {
            if (i < newQueue.size) newQueue.removeAt(i)
        }
        val songsToMove = sortedIndices.mapNotNull { idx -> playQueue.getOrNull(idx) }
        for ((i, song) in songsToMove.withIndex()) {
            val insertPos = (toIndex + i).coerceAtMost(newQueue.size)
            newQueue.add(insertPos, song)
        }

        playQueue.clear()
        playQueue.addAll(newQueue)

        val newIndices = (toIndex until toIndex + rangeSize).toSet()
        
        when {
            currentQueueIndex.intValue in fromIndices -> {
                val oldPos = fromIndices.indexOf(currentQueueIndex.intValue)
                currentQueueIndex.intValue = toIndex + oldPos
            }
            currentQueueIndex.intValue in minIndex..maxIndex -> {
                if (toIndex <= minIndex) {
                    currentQueueIndex.intValue = currentQueueIndex.intValue + rangeSize
                } else {
                    currentQueueIndex.intValue = currentQueueIndex.intValue - rangeSize
                }
            }
            minIndex < currentQueueIndex.intValue && toIndex >= currentQueueIndex.intValue -> {
                currentQueueIndex.intValue = currentQueueIndex.intValue - rangeSize
            }
            maxIndex > currentQueueIndex.intValue && toIndex <= currentQueueIndex.intValue -> {
                currentQueueIndex.intValue = currentQueueIndex.intValue + rangeSize
            }
        }
        
        Log.d("MusicVM", "批量移动: from=$sortedIndices, to=$toIndex, 新索引=$newIndices")
        
        savePlaybackState()
    }

    /**
     * 清空播放队列
     */
    fun clearQueue() {
        val previousSize = playQueue.size
        playQueue.clear()
        currentQueueIndex.intValue = -1
        currentSong.value = null
        
        if (player.isPlaying) {
            isPlaying.value = false
            applyFadeOut { player.pause() }
        }
        
        // 隐藏通知
        mediaSessionManager.hideNotification()
        audioManager.abandonAudioFocus(audioFocusChangeListener)
        Log.d("MusicVM", "队列已清空，之前大小: $previousSize")
        
        savePlaybackState()
    }
    
    /**
     * 添加歌单到歌单队列
     * @param playlist 歌单
     */
    fun addPlaylistToQueue(playlist: PlaylistQueueItem) {
        if (!playlistQueue.any { it.id == playlist.id }) {
            playlistQueue.add(playlist)
            Log.d("MusicVM", "添加歌单到队列: ${playlist.name}, 歌单队列大小: ${playlistQueue.size}")
        } else {
            Log.d("MusicVM", "歌单已在队列中: ${playlist.name}")
        }
    }
    
    /**
     * 从歌单队列移除指定歌单
     * @param playlistId 歌单ID
     */
    fun removePlaylistFromQueue(playlistId: String) {
        val index = playlistQueue.indexOfFirst { it.id == playlistId }
        if (index == -1) {
            Log.d("MusicVM", "歌单不在队列中: $playlistId")
            return
        }
        
        playlistQueue.removeAt(index)
        
        // 如果移除的是当前播放的歌单或之前的歌单，需要调整索引
        if (index <= currentPlaylistIndex.intValue) {
            currentPlaylistIndex.intValue = (currentPlaylistIndex.intValue - 1).coerceAtLeast(0)
        }
        
        Log.d("MusicVM", "从歌单队列移除: $playlistId, 新歌单队列大小: ${playlistQueue.size}")
    }
    
    /**
     * 清空歌单队列
     */
    fun clearPlaylistQueue() {
        playlistQueue.clear()
        currentPlaylistIndex.intValue = -1
        Log.d("MusicVM", "歌单队列已清空")
    }
    
    /**
     * 播放指定歌单
     * @param playlist 歌单
     */
    fun playPlaylist(playlist: PlaylistQueueItem) {
        val playlistIndex = playlistQueue.indexOfFirst { it.id == playlist.id }
        if (playlistIndex == -1) {
            // 歌单不在队列中，先添加
            addPlaylistToQueue(playlist)
            currentPlaylistIndex.intValue = playlistQueue.size - 1
        } else {
            currentPlaylistIndex.intValue = playlistIndex
        }
        
        playQueue.clear()
        playQueue.addAll(playlist.songs)
        currentQueueIndex.intValue = 0

        // 记录歌单播放次数
        PlaylistDataStore.incrementPlayCount(getApplication(), playlist.id)

        if (playlist.songs.isNotEmpty()) {
            startPlaying(playlist.songs[0], playlist.songs)
        }
        
        Log.d("MusicVM", "播放歌单: ${playlist.name}, 歌曲数: ${playlist.songs.size}")
    }
    
    /**
     * 重新排序歌单队列
     * @param fromIndex 起始索引
     * @param toIndex 目标索引
     */
    fun movePlaylistQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex < 0 || fromIndex >= playlistQueue.size || toIndex < 0 || toIndex >= playlistQueue.size) {
            Log.w("MusicVM", "歌单队列索引无效: from=$fromIndex, to=$toIndex")
            return
        }
        
        val item = playlistQueue.removeAt(fromIndex)
        playlistQueue.add(toIndex, item)
        
        // 调整当前播放歌单索引
        when {
            currentPlaylistIndex.intValue == fromIndex -> {
                currentPlaylistIndex.intValue = toIndex
            }
            fromIndex < currentPlaylistIndex.intValue && toIndex >= currentPlaylistIndex.intValue -> {
                currentPlaylistIndex.intValue = currentPlaylistIndex.intValue - 1
            }
            fromIndex > currentPlaylistIndex.intValue && toIndex <= currentPlaylistIndex.intValue -> {
                currentPlaylistIndex.intValue = currentPlaylistIndex.intValue + 1
            }
        }
        
        Log.d("MusicVM", "歌单队列重排序: from=$fromIndex, to=$toIndex, 当前播放歌单索引: ${currentPlaylistIndex.intValue}")
    }
    

    /**
     * 播放页可见时登记一个高频位置消费者。
     * 播放页里的进度条、时间文字这类真正需要细精度的地方靠它把快照压到 250ms；
     * 离开播放页必须配对调用 [detachPositionConsumer]，后台就只剩 1s 的歌词推进。
     */
    fun attachPositionConsumer() {
        foregroundPositionConsumers++
    }

    fun detachPositionConsumer() {
        if (foregroundPositionConsumers > 0) foregroundPositionConsumers--
    }

    /**
     * 播放进度 ticker。
     *
     * 旧实现每 50ms 干四件事：写全局 Compose state、推一次 MediaSession 播放状态、
     * 全表扫一遍歌词、无条件刷新桌面歌词。于是 MediaSessionService 每秒被 binder 打 19 次，
     * SystemUI 媒体面板跟着重建，通知被限流砍掉四分之三，厂商呼吸灯钩子每次都跑，
     * 后台放歌单主线程就能吃掉 10% 单核。
     *
     * 现在：位置快照前台 250ms / 后台 1s；歌词行二分查找且只在跨行时动 state；
     * MediaSession 的位置交给 setState(position, speed) 让系统自己外推，不再逐 tick 推送。
     * 行内逐字动画由 AppleMusicActiveLine 用 withFrameNanos 自行插值，不依赖快照频率。
     */
    private fun startProgressUpdater() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            var lastLine = -1
            var lastSongId = currentSong.value?.id
            while (isActive && isPlaying.value) {
                val position = player.currentPosition
                currentPosition.longValue = position

                // 切歌后必须重新判定歌词行，否则开头那句会因为索引相同被跳过
                val songId = currentSong.value?.id
                if (songId != lastSongId) {
                    lastLine = -1
                    lastSongId = songId
                    // 切歌：把新封面交给桌面歌词，自动取色模式下据此过渡歌词字色
                    com.qian.jianyin.playback.DesktopLyricService.updateSongCover(currentSong.value?.pic)
                }

                val line = lyricIndexFor(position)
                if (line != lastLine) {
                    lastLine = line
                    if (line >= 0) {
                        currentLineIndex.intValue = line
                        com.qian.jianyin.playback.DesktopLyricService.updateLyric(currentLrc, line, true)
                    }
                }

                delay(
                    if (foregroundPositionConsumers > 0) POSITION_TICK_FOREGROUND_MS
                    else POSITION_TICK_BACKGROUND_MS
                )
            }
        }
    }

    /** 当前时间落在第几行歌词；歌词表按 startTimeMs 升序，二分即可，避免每 tick 全表扫。 */
    private fun lyricIndexFor(positionMs: Long): Int {
        val lyrics = currentLrc
        if (lyrics.isEmpty()) return -1
        var low = 0
        var high = lyrics.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lyrics[mid].startTimeMs <= positionMs) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    private fun saveHistory() {
        prefs.edit().putString("play_history", gson.toJson(historyList.toList())).apply()
    }

    fun saveSearchHistory() {
        prefs.edit().putString("search_history", gson.toJson(searchHistory.toList())).apply()
    }

    private fun loadDataFromPrefs() {
        val pJson = prefs.getString("play_history", null)
        if (!pJson.isNullOrEmpty()) {
            val list: List<Song> = gson.fromJson(pJson, object : TypeToken<List<Song>>() {}.type)
            historyList.addAll(list.map { Song.normalize(it) })
        }
        val sJson = prefs.getString("search_history", null)
        if (!sJson.isNullOrEmpty()) {
            val list: List<String> = gson.fromJson(sJson, object : TypeToken<List<String>>() {}.type)
            searchHistory.addAll(list)
        }
    }
    
    /**
     * 打印队列状态（debug）
     */
    private fun printQueueStatus() {
        Log.d("MusicVM", "=== 播放队列状态 ===")
        Log.d("MusicVM", "队列大小: ${playQueue.size}")
        Log.d("MusicVM", "当前索引: $currentQueueIndex")
        playQueue.forEachIndexed { index, song ->
            val isCurrent = index == currentQueueIndex.intValue
            Log.d("MusicVM", "${index + 1}. ${song.name} - ${song.artist} ${if (isCurrent) "[当前]" else ""}")
        }
        Log.d("MusicVM", "当前歌曲: ${currentSong.value?.name ?: "无"}")
        Log.d("MusicVM", "播放模式: ${playMode.value}")
        Log.d("MusicVM", "==================")
    }

    // ========== 播放状态保存与恢复 ==========

    /**
     * 保存播放状态
     * 在播放歌曲时调用，记录当前播放队列状态
     */
    private fun savePlaybackState() {
        val context = getApplication<Application>()
        
        // 仅在开启"离开后保留列表"时保存
        if (!DownloadSettingsStore.isKeepPlaylistOnExitEnabled(context)) {
            return
        }
        
        if (playQueue.isNotEmpty()) {
            val state = PlaybackState(
                songs = playQueue.toList(),
                currentIndex = currentQueueIndex.intValue,
                isPlaying = player.isPlaying
            )
            PlaybackStateStore.savePlaybackState(context, state)
            Log.d("MusicVM", "播放状态已保存: ${playQueue.size}首歌曲, 当前索引: ${currentQueueIndex.intValue}, 播放状态: ${player.isPlaying}")
        }
    }

    /**
     * 在启动时恢复播放状态
     */
    private fun restorePlaybackStateOnStartup() {
        val context = getApplication<Application>()
        
        // 仅在开启"离开后保留列表"时恢复
        if (!DownloadSettingsStore.isKeepPlaylistOnExitEnabled(context)) {
            Log.d("MusicVM", "未开启离开后保留列表，跳过状态恢复")
            return
        }
        
        val savedState = PlaybackStateStore.loadPlaybackState(context)
        if (savedState != null && savedState.songs.isNotEmpty()) {
            Log.d("MusicVM", "恢复播放状态: ${savedState.songs.size}首歌曲, 当前索引: ${savedState.currentIndex}")
            
            // 恢复播放队列（需要对反序列化后的歌曲进行normalize）
            playQueue.clear()
            playQueue.addAll(savedState.songs.map { Song.normalize(it) })
            
            // 恢复当前播放索引
            val validIndex = savedState.currentIndex.coerceIn(0, playQueue.size - 1)
            currentQueueIndex.intValue = validIndex
            
            // 恢复当前歌曲状态
            val currentSongData = playQueue.getOrNull(validIndex)
            if (currentSongData != null) {
                currentSong.value = currentSongData
                
                // 检查是否需要自动播放
                val autoPlay = DownloadSettingsStore.isAutoPlayOnStartEnabled(context)
                
                viewModelScope.launch {
                    var songToPlay = currentSongData

                    // 本地歌曲：检查文件是否仍然存在
                    if (songToPlay.isLocal && !java.io.File(songToPlay.url).exists()) {
                        Log.w("MusicVM", "恢复播放：本地文件不存在，跳过: ${songToPlay.url}")
                        currentSong.value = null
                        return@launch
                    }

                    // 网易云在线歌曲：需要先获取新的播放URL（保存的URL已过期）
                    if (songToPlay.source == SongSource.NETEASE) {
                        Log.d("MusicVM", "恢复播放：网易云歌曲，需要获取新的播放URL")
                        songToPlay = fetchNeteaseSongUrl(songToPlay)
                        playQueue[validIndex] = songToPlay
                        currentSong.value = songToPlay
                    }
                    
                    if (autoPlay) {
                        Log.d("MusicVM", "开启了启动时播放，开始播放")
                        startPlaying(songToPlay, playQueue)
                    } else {
                        Log.d("MusicVM", "未开启启动时播放，恢复状态但不播放（暂停状态）")
                        restorePlaybackStateWithoutPlaying(songToPlay, playQueue)
                    }
                }
            }
        } else {
            Log.d("MusicVM", "没有保存的播放状态")
        }
    }
    
    /**
     * 恢复播放状态但不播放（暂停状态），但加载好歌曲数据（歌词、封面等）
     */
    private fun restorePlaybackStateWithoutPlaying(song: Song, sourceList: List<Song>) {
        Log.d("MusicVM", "恢复状态但不播放，加载歌曲数据: ${song.name}")
        
        // 清空歌词和状态
        currentLrc.clear()
        currentLineIndex.intValue = 0
        currentPosition.longValue = 0L
        totalDuration.longValue = 0L
        
        // 记录来源列表和索引
        if (sourceList.isNotEmpty()) {
            currentPlayingList.clear()
            currentPlayingList.addAll(sourceList)
            val indexInSource = sourceList.indexOfFirst { isSameSong(it, song) }
            currentPlayingListIndex.intValue = if (indexInSource != -1) indexInSource else 0
            Log.d("MusicVM", "已记录来源列表，大小=${currentPlayingList.size}, 歌曲索引=${currentPlayingListIndex.intValue}")
        }
        
        // 设置为暂停状态
        isPlaying.value = false
        
        val context = getApplication<Application>()
        
        // 配置播放器（但不播放）
        try {
            var localSongPath: String? = null
            var localCoverPath: String? = null
            
            if (song.isLocal) {
                localSongPath = song.url
                Log.d("MusicVM", "本地歌曲，使用URL作为路径: $localSongPath")
            } else {
                localSongPath = CacheManager.getCachedMp3Path(context, song)
                localCoverPath = CacheManager.getCachedCoverPath(context, song)
                Log.d("MusicVM", "网络歌曲，本地路径: $localSongPath")
            }
            
            val mediaMetadata = MediaMetadata.Builder()
                .setTitle(song.name)
                .setArtist(song.artist)
                .setArtworkUri(if (localCoverPath != null) {
                    if (localCoverPath.startsWith("content://") || localCoverPath.startsWith("file://")) {
                        Uri.parse(localCoverPath)
                    } else {
                        Uri.fromFile(File(localCoverPath))
                    }
                } else Uri.parse(song.pic))
                .build()
            
            var finalUrl = song.url
            
            if (song.isBiliVideo) {
                viewModelScope.launch(Dispatchers.IO) {
                    var localPath = localSongPath
                    if (localPath == null) {
                        // 从网络获取音频流
                        try {
                            val streamInfo = biliApi.getBestAudioStream(song.bvid, song.cid)
                            if (streamInfo != null && streamInfo.url.isNotEmpty()) {
                                finalUrl = streamInfo.url
                            }
                        } catch (e: Exception) {
                            Log.e("MusicVM", "获取B站音频流失败", e)
                        }
                    }
                    
                    val mediaUri = if (localPath != null) {
                        if (localPath.startsWith("content://") || localPath.startsWith("file://")) {
                            Uri.parse(localPath)
                        } else {
                            Uri.fromFile(File(localPath))
                        }
                    } else {
                        Uri.parse(finalUrl)
                    }
                    
                    // 播放器操作必须在主线程执行
                    withContext(Dispatchers.Main) {
                        try {
                            val mediaItem = MediaItem.Builder()
                                .setUri(mediaUri)
                                .setMediaMetadata(mediaMetadata)
                                .build()
                            
                            player.setMediaItem(mediaItem)
                            player.prepare()
                            
                            Log.d("MusicVM", "播放器已准备好（暂停状态）: ${song.name}")
                        } catch (e: Exception) {
                            Log.e("MusicVM", "播放器准备失败: ${song.name}", e)
                        }
                        
                        mediaSessionManager.updateMetadata(
                            title = song.name,
                            artist = song.artist,
                            album = song.album.ifBlank { "专辑" },
                            duration = 0L,
                            artworkUrl = localCoverPath ?: song.pic
                        )
                        mediaSessionManager.updatePlaybackState(false, 0L)
                    }
                }
            } else {
                val mediaUri = if (localSongPath != null) {
                    if (localSongPath.startsWith("content://") || localSongPath.startsWith("file://")) {
                        Uri.parse(localSongPath)
                    } else {
                        Uri.fromFile(File(localSongPath))
                    }
                } else {
                    Uri.parse(finalUrl)
                }
                
                try {
                    val mediaItem = MediaItem.Builder()
                        .setUri(mediaUri)
                        .setMediaMetadata(mediaMetadata)
                        .build()
                    
                    player.setMediaItem(mediaItem)
                    player.prepare()
                    
                    Log.d("MusicVM", "播放器已准备好（暂停状态）: ${song.name}")
                } catch (e: Exception) {
                    Log.e("MusicVM", "播放器准备失败: ${song.name}", e)
                }
                
                mediaSessionManager.updateMetadata(
                    title = song.name,
                    artist = song.artist,
                    album = song.album.ifBlank { "专辑" },
                    duration = 0L,
                    artworkUrl = localCoverPath ?: song.pic
                )
                mediaSessionManager.updatePlaybackState(false, 0L)
            }
            
        } catch (e: Exception) {
            Log.e("MusicVM", "恢复状态初始化错误", e)
        }
        
        // 异步加载歌词
        viewModelScope.launch {
            try {
                var lrcContent = ""
                var translatedLrcContent: String? = null
                
                if (song.isLocal) {
                    val customLyrics = SongCustomDataStore.getLyrics(context, song.url)
                    if (customLyrics.isNotEmpty()) {
                        lrcContent = customLyrics
                    } else {
                        val lyricSource = DownloadSettingsStore.getLyricSource(context)
                        if (lyricSource == 0) {
                            // 优先使用扫描时已提取的内嵌歌词
                            if (!song.lrc.isNullOrEmpty()) {
                                lrcContent = song.lrc
                            } else {
                                val localMusicManager = LocalMusicManager(context)
                                val lyrics = localMusicManager.extractLyrics(song.url)
                                if (!lyrics.isNullOrEmpty()) {
                                    lrcContent = lyrics
                                }
                            }
                        } else {
                            lrcContent = fetchNetworkLyrics(song.name, song.artist)
                        }
                    }
                } else {
                    val customLyrics = SongCustomDataStore.getLyrics(context, song.url)
                    if (customLyrics.isNotEmpty()) {
                        lrcContent = customLyrics
                    } else {
                        // 优先从cache目录读取缓存歌词
                        val (cachedLrc, cachedTrans) = CacheManager.readCachedLyricsBilingual(context, song)
                        if (cachedLrc != null) {
                            lrcContent = cachedLrc
                            translatedLrcContent = cachedTrans
                            Log.d("MusicVM", "使用缓存歌词: ${song.name}, 有翻译=${cachedTrans != null}")
                        } else if (song.source == SongSource.NETEASE) {
                            val (neteaseLrc, neteaseTrans) = fetchNeteaseLyric(song)
                            lrcContent = neteaseLrc ?: ""
                            translatedLrcContent = neteaseTrans
                        } else {
                            // 从网络获取歌词
                            lrcContent = if (!song.lrc.isNullOrEmpty()) {
                                if (song.lrc.startsWith("http")) api.getLrcByUrl(song.lrc)
                                else api.getLrcById(id = song.id)
                            } else ""
                            Log.d("MusicVM", "非网易云歌曲歌词加载完成: ${song.name}, 内容长度=${lrcContent.length}")
                        }
                    }
                }
                
                currentLrc.clear()
                currentTranslatedLrc.clear()
                if (lrcContent.isNotEmpty()) {
                    currentLrc.addAll(LyricParser.parseAuto(lrcContent))
                    Log.d("MusicVM", "歌词加载完成: currentLrc.size=${currentLrc.size}, lrcContent长度=${lrcContent.length}")
                } else {
                    currentLrc.add(LyricEntry(0, 5000, "暂无歌词"))
                    Log.d("MusicVM", "歌词为空，使用暂无歌词占位")
                }
                if (!translatedLrcContent.isNullOrBlank()) {
                    currentTranslatedLrc.addAll(LyricParser.parseAuto(translatedLrcContent))
                    Log.d("MusicVM", "翻译歌词加载完成: size=${currentTranslatedLrc.size}")
                }
                // 罗马音：单独一条请求，有就展示在翻译下方
                if (song.source == SongSource.NETEASE) {
                    fetchNeteaseRomaLyric(song)?.let { roma ->
                        currentRomaLrc.addAll(LyricParser.parseAuto(roma))
                        Log.d("MusicVM", "罗马音歌词加载完成: size=${currentRomaLrc.size}")
                    }
                }
            } catch (e: Exception) {
                currentLrc.clear()
                currentTranslatedLrc.clear()
                currentLrc.add(LyricEntry(0, 5000, "暂无歌词"))
                Log.e("MusicVM", "歌词加载异常", e)
            }
        }
        
        // 应用自定义封面
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (!song.isLocal) {
                    val customCover = SongCustomDataStore.getCover(context, song.url)
                    if (customCover.isNotEmpty()) {
                        // 更新当前歌曲的封面
                        val updatedSong = song.copy(pic = customCover)
                        currentSong.value = updatedSong
                        // 更新播放队列中的歌曲
                        val index = playQueue.indexOfFirst { isSameSong(it, song) }
                        if (index != -1) {
                            playQueue[index] = updatedSong
                        }
                        Log.d("MusicVM", "应用自定义封面")
                    }
                }
            } catch (e: Exception) {
                Log.e("MusicVM", "加载封面失败", e)
            }
        }
    }

    /**
     * 清除保存的播放状态
     */
    fun clearSavedPlaybackState() {
        val context = getApplication<Application>()
        PlaybackStateStore.clearPlaybackState(context)
        Log.d("MusicVM", "已清除保存的播放状态")
    }

    /**
     * 更新播放状态保存（在播放新歌曲时自动调用）
     */
    fun updatePlaybackStateOnPlay() {
        savePlaybackState()
    }

    override fun onCleared() {
        super.onCleared()
        
        // 注销蓝牙断开监听
        try {
            bluetoothDisconnectReceiver?.let {
                getApplication<Application>().unregisterReceiver(it)
                Log.d("MusicVM", "蓝牙断开监听已注销")
            }
        } catch (e: Exception) {
            Log.e("MusicVM", "注销蓝牙断开监听失败", e)
        }
        
        audioManager.abandonAudioFocus(audioFocusChangeListener)
        // 控制回调节点由 Activity 的 DisposableEffect 用代号解除，
        // 这里不要再清，否则会把新 Activity 刚挂上的回调一起清掉
        player.release()
    }
    
    // ========== 分p视频播放相关方法 ==========
    
    /**
     * 播放歌曲或显示分p选择对话框
     * 如果歌曲是B站分p视频，在sourceList中查找兄弟分p并显示选择对话框
     * @return true 如果显示了分p选择对话框（调用方应直接返回，不再执行播放）
     */
    fun playOrShowMultiPageSelection(song: Song, sourceList: List<Song>): Boolean {
        if (!song.isPartOfMultiPage) return false
        
        // 从来源列表中查找同一视频的所有分p
        val siblingPages = sourceList.filter { 
            it.parentBvid == song.parentBvid 
        }.sortedBy { it.pageIndex }
        
        if (siblingPages.size > 1) {
            showMultiPageSelection(song, siblingPages)
            return true
        }
        return false
    }
    
    /**
     * 显示分p选择对话框
     * @param song 触发选择的歌曲
     * @param pages 分p列表
     */
    fun showMultiPageSelection(song: Song, pages: List<Song>) {
        multiPageSelectionState.value = MultiPageSelectionState(
            show = true,
            song = song,
            pages = pages
        )
        Log.d("MusicVM", "显示分p选择对话框，共${pages.size}个分p")
    }
    
    /**
     * 关闭分p选择对话框
     */
    fun dismissMultiPageSelection() {
        multiPageSelectionState.value = MultiPageSelectionState()
        Log.d("MusicVM", "关闭分p选择对话框")
    }
    
    /**
     * 播放选中的分p
     * @param pageSong 选中的分p歌曲
     */
    fun playSelectedPage(pageSong: Song) {
        dismissMultiPageSelection()
        playSong(pageSong, multiPageSelectionState.value.pages)
        Log.d("MusicVM", "播放选中的分p: ${pageSong.name}")
    }
    
    /**
     * 检查当前播放的是否是分p视频的最后一p
     * @return true 如果是最后一p
     */
    fun isLastPageOfMultiPageVideo(): Boolean {
        val current = currentSong.value ?: return false
        if (!current.isPartOfMultiPage) return false
        return current.pageIndex >= current.pageCount
    }
    
    /**
     * 获取当前分p在队列中的下一个分p（同一视频的）
     * @return 下一个分p的歌曲，如果没有则返回null
     */
    fun getNextPageInQueue(): Song? {
        val current = currentSong.value ?: return null
        if (!current.isPartOfMultiPage || current.pageIndex >= current.pageCount) {
            return null
        }
        
        // 在播放队列中查找同一视频的下一个分p
        val nextIndex = currentQueueIndex.intValue + 1
        if (nextIndex < playQueue.size) {
            val nextSong = playQueue[nextIndex]
            if (nextSong.parentBvid == current.parentBvid && 
                nextSong.pageIndex == current.pageIndex + 1) {
                return nextSong
            }
        }
        return null
    }
    
    /**
     * 检查是否需要显示分p选择对话框
     * @param song 要播放的歌曲
     * @return true 如果需要显示选择对话框
     */
    fun needShowMultiPageSelection(song: Song): Boolean {
        // 如果是分p视频的第一p（或者不是从分p列表播放的），需要显示选择对话框
        return song.isPartOfMultiPage && song.pageIndex == 1
    }

    /**
     * 从播放队列中获取同一视频的所有分p
     * @param song 参考歌曲
     * @return 同一视频的所有分p歌曲列表
     */
    fun getMultiPageSongs(song: Song): List<Song> {
        if (!song.isPartOfMultiPage) {
            return listOf(song)
        }
        
        // 从播放队列中筛选同一视频的所有分p
        return playQueue.filter { 
            it.parentBvid == song.parentBvid 
        }.sortedBy { it.pageIndex }
    }
    
    /**
     * 获取当前播放进度信息（用于显示分p进度）
     * @return Pair(当前分p索引, 总分p数)
     */
    fun getCurrentPageProgress(): Pair<Int, Int> {
        val current = currentSong.value ?: return Pair(0, 0)
        if (!current.isPartOfMultiPage) {
            return Pair(1, 1)
        }
        return Pair(current.pageIndex, current.pageCount)
    }

    // ========== 歌词相关方法 ==========
    
    /**
     * 从网络获取歌词
     * @param songName 歌曲名字
     * @param artistName 歌手名字
     * @return 歌词内容，如果获取失败则返回空字符串
     */
    private suspend fun fetchNetworkLyrics(songName: String, artistName: String): String {
        try {
            // 搜索歌曲
            val searchResults = api.searchSongs(keyword = songName)
            if (searchResults.isEmpty()) {
                return ""
            }
            
            // 尝试匹配歌手名字
            var targetSong: Song? = null
            if (artistName.isNotEmpty() && artistName != "未知歌手") {
                targetSong = searchResults.find { 
                    it.artist.contains(artistName) || artistName.contains(it.artist)
                }
            }
            
            // 如果没有找到匹配的歌手，使用第一个结果
            if (targetSong == null) {
                targetSong = searchResults.first()
            }
            
            // 获取歌词
            return if (!targetSong.lrc.isNullOrEmpty()) {
                if (targetSong.lrc.startsWith("http")) {
                    api.getLrcByUrl(targetSong.lrc)
                } else {
                    api.getLrcById(id = targetSong.id)
                }
            } else {
                ""
            }
        } catch (e: Exception) {
            Log.e("MusicVM", "获取网络歌词失败", e)
            return ""
        }
    }

    /**
     * 检查是否需要自动缓存歌曲
     * 播放次数超过3次且未下载过则自动下载
     */
    private fun checkAutoCache(song: Song) {
        val context = getApplication<Application>()
        
        // 检查自动缓存是否启用
        if (!DownloadSettingsStore.isAutoCacheEnabled(context)) {
            return
        }
        
        // 本地歌曲不需要缓存
        if (song.isLocal) {
            return
        }
        
        // 检查是否已经缓存
        if (CacheManager.isCached(context, song)) {
            return
        }
        
        // 检查播放次数（使用MusicStatsManager复用现有逻辑）
        val statsManager = MusicStatsManager(context)
        val playCount = statsManager.getPlayCountMap()[song.id.ifBlank { song.url }] ?: 0
        
        Log.d("MusicVM", "自动缓存检查 - 歌曲: ${song.name}, 播放次数: $playCount")
        
        // 播放次数超过3次则自动缓存
        if (playCount > 3) {
            Log.d("MusicVM", "自动缓存触发 - 歌曲: ${song.name}, 开始缓存")
            
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    val result = CacheManager.cacheSong(context, song)
                    if (result.isSuccess) {
                        Log.d("MusicVM", "自动缓存成功 - ${song.name}: ${result.getOrThrow()}")
                    } else {
                        Log.e("MusicVM", "自动缓存失败 - ${song.name}: ${result.exceptionOrNull()?.message}")
                    }
                } catch (e: Exception) {
                    Log.e("MusicVM", "自动缓存异常 - ${song.name}", e)
                }
            }
        }
    }
    
    companion object {

        /**
         * 静态方法：获取历史记录
         * @param context 上下文
         * @return 历史播放歌曲列表
         */
        fun getHistoryList(context: Context): List<Song> {
            val prefs = context.getSharedPreferences("music_prefs", Context.MODE_PRIVATE)
            val gson = Gson()
            val json = prefs.getString("play_history", null) ?: return emptyList()
            return try {
                val list = gson.fromJson(json, object : TypeToken<List<Song>>() {}.type) as List<Song>
                list.map { Song.normalize(it) }
            } catch (e: Exception) {
                emptyList()
            }
        }
        
        /**
         * 静态方法：保存历史记录
         * @param context 上下文
         * @param history 历史播放歌曲列表
         */
        fun saveHistoryList(context: Context, history: List<Song>) {
            val prefs = context.getSharedPreferences("music_prefs", Context.MODE_PRIVATE)
            val gson = Gson()
            prefs.edit().putString("play_history", gson.toJson(history)).apply()
        }
    }
}
