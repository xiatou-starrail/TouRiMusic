package com.qian.jianyin

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.qian.jianyin.netease.NeteasePlaylistResult
import com.qian.jianyin.netease.NeteaseSongSearchResult
import com.qian.jianyin.netease.api.NeteaseApiService

data class HomePlaylist(
    val name: String,
    val playlistId: String,
    val subTitle: String,
    val isRank: Boolean = false
)

data class HomeSectionState<T>(
    val items: List<T> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
)

/**
 * 个人每日推荐状态。
 * 与热歌榜等公共区块不同，日推依赖账号登录，未登录时要给用户登录引导而不是随便塞公共歌单。
 */
data class DailyRecommendState(
    val songs: List<NeteaseSongSearchResult> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val loggedIn: Boolean = false,
    val date: String = "",
    val fromCache: Boolean = false
)

data class HomeUiState(
    val recommendedPlaylists: HomeSectionState<NeteasePlaylistResult> = HomeSectionState(),
    val radar: HomeSectionState<NeteasePlaylistResult> = HomeSectionState(),
    val dailyRecommend: DailyRecommendState = DailyRecommendState()
)

class HomeScreenViewModel(application: Application) : AndroidViewModel(application) {

    val topLists = listOf(
        HomePlaylist("热歌榜", "3778678", "官方TOP排行榜，每日更新", true),
        HomePlaylist("飙升榜", "19723756", "热度上升最快的100首单曲", true),
        HomePlaylist("新歌榜", "3779629", "一月内发行的新歌官方TOP", true)
    )

    val coverMap = mutableStateMapOf<String, String?>()

    var uiState by mutableStateOf(HomeUiState(
        recommendedPlaylists = HomeSectionState(loading = true),
        radar = HomeSectionState(loading = true),
        dailyRecommend = DailyRecommendState(loading = true)
    ))
        private set

    val refreshTrigger = mutableIntStateOf(0)
    private val dailyLoadMutex = Mutex()

    init {
        loadAll(forceDailyRecommend = false)
    }

    /** 用户主动刷新：日推也强制重新向网易云要一份 */
    fun refresh() {
        refreshTrigger.intValue++
        loadAll(forceDailyRecommend = true)
    }

    private fun loadAll(forceDailyRecommend: Boolean) {
        viewModelScope.launch {
            loadDailyRecommend(forceDailyRecommend)
            loadRadar()
            loadRecommendedPlaylists()
            fetchTopListCovers()
        }
    }

    private suspend fun loadRecommendedPlaylists() {
        uiState = uiState.copy(
            recommendedPlaylists = uiState.recommendedPlaylists.copy(loading = true, error = null)
        )
        try {
            val items = withContext(Dispatchers.IO) {
                NeteaseApiService.getRecommendedPlaylists(20)
            }
            uiState = uiState.copy(
                recommendedPlaylists = HomeSectionState(items = items)
            )
            // 预加载封面
            items.forEach { pl ->
                if (!coverMap.containsKey(pl.id)) {
                    coverMap[pl.id] = pl.picUrl
                }
            }
        } catch (e: Exception) {
            uiState = uiState.copy(
                recommendedPlaylists = uiState.recommendedPlaylists.copy(
                    loading = false,
                    error = e.message
                )
            )
        }
    }

    /**
     * 个人每日推荐。
     *
     * - 未登录：不请求接口，只给一行登录提示；
     * - 已登录：优先读当天缓存，只有主动刷新或跨天才重新拉取；
     * - 请求失败：有当天缓存就继续用缓存，没有才把错误抛到 UI。
     */
    private suspend fun loadDailyRecommend(forceRefresh: Boolean) {
        dailyLoadMutex.withLock { loadDailyRecommendLocked(forceRefresh) }
    }

    private suspend fun loadDailyRecommendLocked(forceRefresh: Boolean) {
        val context = getApplication<Application>()
        if (!NeteaseApiService.isLoggedIn) {
            uiState = uiState.copy(
                dailyRecommend = DailyRecommendState(
                    loggedIn = false,
                    error = "登录网易云后可获取你的每日推荐"
                )
            )
            return
        }

        if (!forceRefresh) {
            DailyFeedStore.load(context, DailyFeedStore.FEED_DAILY)?.let { cached ->
                uiState = uiState.copy(
                    dailyRecommend = DailyRecommendState(
                        songs = cached.songs,
                        loggedIn = true,
                        date = cached.date,
                        fromCache = true
                    )
                )
                return
            }
        }

        uiState = uiState.copy(
            dailyRecommend = uiState.dailyRecommend.copy(
                loading = true,
                error = null,
                loggedIn = true
            )
        )

        try {
            val songs = withContext(Dispatchers.IO) {
                NeteaseApiService.getDailyRecommendSongs(DAILY_RECOMMEND_LIMIT)
            }
            val date = DailyFeedStore.contentDay()
            DailyFeedStore.save(context, DailyFeedStore.FEED_DAILY, date, songs)
            uiState = uiState.copy(
                dailyRecommend = DailyRecommendState(
                    songs = songs,
                    loggedIn = true,
                    date = date
                )
            )
        } catch (e: Exception) {
            android.util.Log.e("HomeVM", "加载每日推荐失败", e)
            val cached = DailyFeedStore.load(context, DailyFeedStore.FEED_DAILY)
            uiState = uiState.copy(
                dailyRecommend = DailyRecommendState(
                    songs = cached?.songs ?: emptyList(),
                    loggedIn = true,
                    date = cached?.date ?: "",
                    fromCache = cached != null,
                    error = if (cached == null) (e.message ?: "每日推荐加载失败") else null
                )
            )
        }
    }

    /**
     * 雷达歌单（时光雷达 / 新歌雷达 / 私人雷达…）。
     *
     * 与 MeloX 的 `radarPlaylists` 同源：首页 block 里的一组雷达歌单。
     * 首页只负责展示歌单卡片，点进去再拉歌单详情。
     */
    private suspend fun loadRadar() {
        if (!NeteaseApiService.isLoggedIn) {
            uiState = uiState.copy(
                radar = HomeSectionState(loading = false, error = "登录网易云后可获取雷达歌单")
            )
            return
        }

        uiState = uiState.copy(
            radar = uiState.radar.copy(loading = true, error = null)
        )
        try {
            val playlists = withContext(Dispatchers.IO) {
                NeteaseApiService.getRadarPlaylists(RADAR_LIMIT)
            }
            uiState = uiState.copy(radar = HomeSectionState(items = playlists))
        } catch (e: Exception) {
            android.util.Log.e("HomeVM", "加载雷达歌单失败", e)
            uiState = uiState.copy(
                radar = HomeSectionState(error = e.message ?: "雷达歌单加载失败")
            )
        }
    }

    companion object {
        /** 与网易云客户端一致，一次取满一整份日推 */
        const val DAILY_RECOMMEND_LIMIT = 30

        /** 雷达歌单一次最多取几个 */
        const val RADAR_LIMIT = 10
    }

    private suspend fun fetchTopListCovers() {
        topLists.forEach { rank ->
            if (coverMap[rank.playlistId] == null) {
                try {
                    val songs = withContext(Dispatchers.IO) {
                        PlaylistSyncManager.fetchPlaylist(rank.playlistId)
                    }
                    if (!songs.isNullOrEmpty()) {
                        coverMap[rank.playlistId] = songs[0].pic
                    }
                } catch (_: Exception) {}
            }
        }
    }
}
