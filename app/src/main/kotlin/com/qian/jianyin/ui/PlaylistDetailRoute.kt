package com.qian.jianyin

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ui.feice.mochi.navigation.MochiNavigator

/**
 * 歌单详情的路由（主页和资料库共用）。
 *
 * 状态、取歌、多选、下载、加歌单全部照主页原来那一套搬过来，页面本身还是主页那个
 * [PlaylistDetailPage]；推入 / 返回交给外层的 [ui.feice.mochi.navigation.MochiNavHost]，
 * 所以资料库点歌单和主页点歌单的层级、动画是同一份，不会各走一套。
 *
 * @param nav 外层 MochiNavHost 的导航器
 */
@Stable
internal class PlaylistDetailHost(
    private val vm: MusicViewModel,
    private val context: Context,
    private val scope: CoroutineScope,
    private val nav: MochiNavigator
) {
    var name by mutableStateOf("")
        private set

    val songs = mutableStateListOf<Song>()

    var isLoading by mutableStateOf(false)
        private set

    /**
     * 推荐页 / 发现页点进来的歌单：只认网易云的 id。
     *
     * 和 [open] 的区别是不落本地歌单表 —— 别人的歌单不该出现在「资料库」里，
     * 所以不走 [refreshPlaylistSongs]（那个会把歌单写进 [PlaylistDataStore]），
     * 直接按 id 拉一遍歌曲铺上去，刷新也只重拉这一份。
     */
    private var remoteId by mutableStateOf<String?>(null)

    var isSelectionMode by mutableStateOf(false)
        private set

    var selectedSongs by mutableStateOf<Set<Int>>(emptySet())
        private set

    private var showAddDialog by mutableStateOf(false)
    private var showCreateDialog by mutableStateOf(false)
    private var createName by mutableStateOf("")

    /**
     * 账号歌单：先把本地存下的歌铺上去，进页再按来源拉一次最新歌曲。
     *
     * 来源分三种，拉取走的是 [refreshPlaylistSongs] 那一套（原来进歌单就用它）：
     * - 网易云 `id` 是纯数字 → 走网易云接口；
     * - B 站 `bili_<folderId>` → 走收藏夹接口，并展开分 p，元数据阶段本地是空歌曲，
     *   不按网易云去拉，否则会拉空、看着像「没有歌曲」；
     * - 本地 / 自建歌单 → 直接扫文件夹，不联网。
     */
    fun open(playlist: UserSyncedPlaylist) {
        remoteId = null
        name = playlist.name
        songs.clear()
        songs.addAll(playlist.songs)
        nav.push(AppRoutes.playlist(playlist.id))
        // 先把本地那批铺上去（秒开，不遮骨架），再后台真拉一次：
        // 刚在云端加的歌就是靠这一步出现的，不用退出重进
        scope.launch {
            isLoading = true
            val refreshed = refreshPlaylistSongs(context, playlist)
            if (refreshed != null) {
                songs.clear()
                songs.addAll(refreshed.songs)
            }
            isLoading = false
        }
    }

    /** 只在本地的歌单（我喜欢的）：歌就在盘上，不联网 */
    fun openLocal(id: String, playlistName: String, localSongs: List<Song>) {
        remoteId = null
        name = playlistName
        songs.clear()
        songs.addAll(localSongs)
        isLoading = false
        nav.push(AppRoutes.playlist(id))
    }

    /**
     * 发现页 / 推荐页的歌单：按 id 现拉一次，先进页面看骨架，拉到就铺上。
     *
     * @param playlistName 卡片上的歌单名，拉歌期间顶栏就先用它
     */
    fun openRemote(id: String, playlistName: String) {
        remoteId = id
        name = playlistName
        songs.clear()
        isLoading = true
        isSelectionMode = false
        selectedSongs = emptySet()
        nav.push(AppRoutes.playlist(id))
        scope.launch {
            val fetched = PlaylistSyncManager.fetchPlaylist(id, context)
            if (fetched != null) {
                songs.clear()
                songs.addAll(fetched)
            }
            isLoading = false
        }
    }

    /**
     * 渲染这一页。层级由外层 MochiNavHost 负责，这里只排内容。
     * @param bottomInset 底栏高度
     * @param onLocateActionChange 把「定位到正在播放」交给外层迷你播放器
     */
    @Composable
    fun Content(
        bottomInset: Dp,
        onLocateActionChange: ((() -> Unit)?) -> Unit = {}
    ) {
        val currentPlayingIndex = vm.currentSong.value?.let { current ->
            songs.indexOfFirst { song ->
                (song.id.isNotBlank() && song.id == current.id) ||
                    (song.url.isNotBlank() && song.url == current.url)
            }.takeIf { it >= 0 }
        }

        PlaylistDetailPage(
            playlistName = name,
            songs = songs,
            isLoading = isLoading,
            isSelectionMode = isSelectionMode,
            selectedSongs = selectedSongs,
            showAddToPlaylistDialog = showAddDialog,
            showCreatePlaylistDialog = showCreateDialog,
            createPlaylistName = createName,
            bottomInset = bottomInset,
            currentPlayingIndex = currentPlayingIndex,
            currentSong = vm.currentSong.value,
            onBack = {
                when {
                    isSelectionMode -> {
                        isSelectionMode = false
                        selectedSongs = emptySet()
                    }

                    else -> nav.pop()
                }
            },
            onPlayAll = {
                if (songs.isNotEmpty()) {
                    vm.playNeteaseSong(songs[0], songs.toList())
                }
            },
            onSongClick = { song, _ ->
                // 编辑态下点行是勾选，由行的 onToggle 处理，这里只管播放
                if (!isSelectionMode) {
                    if (song.source == SongSource.NETEASE) {
                        vm.playNeteaseSong(song, songs.toList())
                    } else {
                        vm.playSong(song, songs.toList())
                    }
                }
            },
            onSelectionChange = { selection -> selectedSongs = selection },
            onSongLongClick = { index ->
                if (!isSelectionMode) {
                    isSelectionMode = true
                    // index < 0 表示从顶栏「选择」进来：只进多选，不预选任何一首
                    selectedSongs = if (index >= 0) setOf(index) else emptySet()
                }
            },
            onAddToPlaylist = { showAddDialog = true },
            onSelectAll = {
                selectedSongs = if (selectedSongs.size >= songs.size) {
                    emptySet()
                } else {
                    songs.indices.toSet()
                }
            },
            onLocateActionChange = onLocateActionChange,
            onDownload = {
                val toDownload = selectedSongs.mapNotNull { songs.getOrNull(it) }
                if (toDownload.isNotEmpty()) {
                    val customUri = if (DownloadSettingsStore.isUsingCustomPath(context)) {
                        DownloadSettingsStore.getCustomUri(context)
                    } else null
                    if (PermissionManager.ensureDownloadStorage(context, customUri)) {
                        scope.launch {
                            DownloadStateManager.startDownload(toDownload.size)
                            DownloadManager.downloadSongs(
                                context = context,
                                songs = toDownload,
                                customUri = customUri,
                                progressCallback = { index, total, songName, progress ->
                                    DownloadStateManager.updateCurrentSong(index, songName)
                                    DownloadStateManager.updateProgress(progress)
                                }
                            ).onSuccess { results ->
                                val successCount = results.count { it.startsWith("下载完成") }
                                Toast.makeText(
                                    context,
                                    "下载完成：成功 $successCount 首",
                                    Toast.LENGTH_LONG
                                ).show()
                                DownloadStateManager.downloadComplete()
                                isSelectionMode = false
                                selectedSongs = emptySet()
                            }.onFailure { e ->
                                if (DownloadStateManager.isCancelled) {
                                    DownloadStateManager.downloadCancelled()
                                } else {
                                    Toast.makeText(
                                        context,
                                        "下载失败：${e.message}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    DownloadStateManager.downloadFailed(e.message ?: "未知错误")
                                }
                            }
                        }
                    }
                }
            },
            onCreatePlaylistName = { createName = it },
            onConfirmCreatePlaylist = {
                if (createName.isNotBlank()) {
                    val newPlaylist = PlaylistDataStore.createPlaylist(context, createName.trim())
                    val toAdd = selectedSongs.mapNotNull { songs.getOrNull(it) }
                    toAdd.forEach { song ->
                        PlaylistDataStore.addSongToPlaylist(context, newPlaylist.id, song)
                    }
                    showCreateDialog = false
                    isSelectionMode = false
                    selectedSongs = emptySet()
                    Toast.makeText(
                        context,
                        "已创建歌单并添加 ${toAdd.size} 首歌曲",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onDismissAddDialog = { showAddDialog = false },
            onDismissCreateDialog = {
                showCreateDialog = false
                createName = ""
            },
            onDismissCreateDialogCancel = {
                showCreateDialog = false
                createName = ""
            }
        )
    }
}

/** 记住一个歌单详情路由，作用域跟着调用页走 */
@Composable
internal fun rememberPlaylistDetailHost(
    vm: MusicViewModel,
    scope: CoroutineScope,
    nav: MochiNavigator
): PlaylistDetailHost {
    val context = LocalContext.current
    return androidx.compose.runtime.remember(vm, scope, nav, context) {
        PlaylistDetailHost(vm, context, scope, nav)
    }
}
