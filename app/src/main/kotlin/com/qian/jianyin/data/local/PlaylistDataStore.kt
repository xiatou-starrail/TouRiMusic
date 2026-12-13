package com.qian.jianyin

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File

/**
 * 用户同步歌单数据类
 * 用于存储用户同步的歌单信息
 * @property id 歌单ID
 * @property name 歌单名称
 * @property coverPic 歌单封面图片地址
 * @property songs 歌单中的歌曲列表
 * @property isLocalPlaylist 是否为用户本地创建的歌单
 */
data class UserSyncedPlaylist(
    val id: String,
    val name: String,
    val coverPic: String,
    val songs: List<Song>,
    val isLocalPlaylist: Boolean = false,
    val sortOrder: Int = 0
)

/**
 * 歌单增删事件的监听器，用于把本地变更同步回账号（网易云）
 */
interface PlaylistMutationListener {
    fun onSongAdded(playlistId: String, song: Song)
    fun onSongRemoved(playlistId: String, song: Song)
}

/**
 * 歌单数据存储类
 * 负责歌单数据的本地存储和管理
 */
object PlaylistDataStore {
    private const val KEY = "user_synced_playlists"
    private const val PREFS_NAME = "playlists"
    private const val PLAYLISTS_DIR = "playlists"
    private const val KEY_PLAYLIST_PLAY_COUNTS = "playlist_play_counts"   // 歌单播放次数(id->次数)
    private const val KEY_PLAYLIST_SORT_BY_PLAYS = "playlist_sort_by_plays" // 是否按播放次数排序歌单
    private val gson = Gson()

    // 收藏歌单的特殊ID和名称
    const val FAVORITES_PLAYLIST_ID = "jianyin_favorites_playlist"
    private const val FAVORITES_PLAYLIST_NAME = "我喜欢的音乐"

    /** 增删监听，注册后所有歌单的加歌/删歌都会回调（用于同步到网易云账号） */
    @Volatile
    var mutationListener: PlaylistMutationListener? = null

    /**
     * 歌单结构 / 内容的版本号：加歌、删歌、收藏、改名、排序、删歌单、清空、同步落盘……
     * 任何一次写入都会 +1。界面把它当刷新触发：不用每个操作自己记得去重读一遍歌单，
     * 也不会漏掉别的页面（播放器红心、搜索页加歌单）改出来的数据。
     */
    var revision by mutableIntStateOf(0)
        private set

    /** 播放次数与「按播放次数排序」的版本号：只影响排序和最近最爱，不动歌单缓存 */
    var playStatsRevision by mutableIntStateOf(0)
        private set

    // getAll 是热路径：详情页、加歌单弹窗、收藏判断、统计都会调，而它每次都要解析整份
    // SharedPreferences JSON + 扫一遍 local 歌单目录 + 逐首 normalize。这里缓存一份，
    // 任何写入由 invalidate() 作废；调用方拿到的列表只读，不会被就地改。
    @Volatile
    private var cachedAll: List<UserSyncedPlaylist>? = null

    @Volatile
    private var cachedPlayCounts: Map<String, Long>? = null

    /** 歌单有变：作废缓存，并让所有订阅 [revision] 的界面刷新 */
    fun invalidate() {
        cachedAll = null
        revision++
    }

    /** 播放统计有变：作废计数缓存，并让订阅 [playStatsRevision] 的界面重排 */
    fun invalidatePlayStats() {
        cachedPlayCounts = null
        playStatsRevision++
    }

    /** 是否为「我喜欢的音乐」歌单 */
    fun isFavoritesPlaylist(playlistId: String): Boolean = playlistId == FAVORITES_PLAYLIST_ID

    private fun getPlaylistsDir(context: Context): File {
        val dir = File(context.filesDir, PLAYLISTS_DIR)
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun getPlaylistFile(context: Context, playlistId: String): File {
        return File(getPlaylistsDir(context), "${playlistId}.json")
    }

    @Synchronized
    fun save(context: Context, playlist: UserSyncedPlaylist) {
        val list = getAll(context).toMutableList()
        // 同步时构造的歌单不带排序号，别把用户手动排过的顺序冲成 0（全部 0 时列表会回到服务端顺序）
        val existingOrder = list.firstOrNull { it.id == playlist.id }?.sortOrder ?: 0
        val toSave = if (playlist.sortOrder == 0) playlist.copy(sortOrder = existingOrder) else playlist
        list.removeAll { it.id == playlist.id }
        list.add(0, toSave)
        saveToPrefs(context, list)
        if (toSave.isLocalPlaylist) {
            savePlaylistToFile(context, toSave)
        }
        invalidate()
    }

    @Synchronized
    fun update(context: Context, updatedPlaylist: UserSyncedPlaylist) {
        val list = getAll(context).toMutableList()
        val index = list.indexOfFirst { it.id == updatedPlaylist.id }
        if (index != -1) {
            list[index] = updatedPlaylist
            saveToPrefs(context, list)
            if (updatedPlaylist.isLocalPlaylist) {
                savePlaylistToFile(context, updatedPlaylist)
            }
            invalidate()
        }
    }

    @Synchronized
    fun delete(context: Context, playlistId: String) {
        val list = getAll(context).toMutableList()
        list.removeAll { it.id == playlistId }
        saveToPrefs(context, list)
        if (playlistId.startsWith("local_")) {
            val file = getPlaylistFile(context, playlistId)
            if (file.exists()) {
                file.delete()
            }
        }
        invalidate()
    }

    fun createPlaylist(context: Context, name: String): UserSyncedPlaylist {
        val newPlaylist = UserSyncedPlaylist(
            id = "local_${System.currentTimeMillis()}",
            name = name,
            coverPic = "",
            songs = emptyList(),
            isLocalPlaylist = true
        )
        save(context, newPlaylist)
        return newPlaylist
    }

    fun getAll(context: Context): List<UserSyncedPlaylist> {
        cachedAll?.let { return it }
        val loaded = readAll(context)
        cachedAll = loaded
        return loaded
    }

    private fun readAll(context: Context): List<UserSyncedPlaylist> {
        val prefsPlaylists = getPlaylistsFromPrefs(context)
        val localPlaylists = getLocalPlaylists(context)
        return (prefsPlaylists + localPlaylists).map { it.copy(songs = it.songs.map { s -> Song.normalize(s) }) }
            .sortedBy { it.sortOrder }
    }

    private fun getPlaylistsFromPrefs(context: Context): List<UserSyncedPlaylist> {
        val json = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<UserSyncedPlaylist>>() {}.type
            val list = gson.fromJson<List<UserSyncedPlaylist>>(json, type)
            list.filter { !it.isLocalPlaylist }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun getLocalPlaylists(context: Context): List<UserSyncedPlaylist> {
        val dir = getPlaylistsDir(context)
        if (!dir.exists()) return emptyList()

        val playlists = mutableListOf<UserSyncedPlaylist>()
        dir.listFiles()?.filter { it.extension == "json" }?.forEach { file ->
            try {
                val json = file.readText()
                val playlist = gson.fromJson(json, UserSyncedPlaylist::class.java)
                playlists.add(playlist)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return playlists.sortedByDescending { it.id }
    }

    private fun savePlaylistToFile(context: Context, playlist: UserSyncedPlaylist) {
        try {
            val file = getPlaylistFile(context, playlist.id)
            val json = gson.toJson(playlist)
            file.writeText(json)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun getPlaylistById(context: Context, playlistId: String): UserSyncedPlaylist? {
        return getAll(context).find { it.id == playlistId }
    }

    fun getFavoritesPlaylist(context: Context): UserSyncedPlaylist {
        val allPlaylists = getAll(context)
        val favorites = allPlaylists.find { it.id == FAVORITES_PLAYLIST_ID }

        return favorites ?: UserSyncedPlaylist(
            id = FAVORITES_PLAYLIST_ID,
            name = FAVORITES_PLAYLIST_NAME,
            coverPic = "",
            songs = emptyList()
        ).also {
            save(context, it)
        }
    }

    fun isSongInFavorites(context: Context, song: Song): Boolean {
        val favorites = getFavoritesPlaylist(context)
        return favorites.songs.any { sameSong(it, song) }
    }

    /**
     * 把账号同步来的收藏歌曲并入「我喜欢的音乐」
     * 已存在的歌曲保持原位，新歌按来源顺序插到列表最前面
     * @return 实际新增的歌曲数量
     */
    fun mergeIntoSyncFavorites(context: Context, songs: List<Song>): Int {
        if (songs.isEmpty()) return 0

        val favorites = getFavoritesPlaylist(context)
        val current = favorites.songs.toMutableList()

        val known = HashSet<String>(current.size * 2 + 8)
        current.forEach { song ->
            if (song.id.isNotBlank()) known.add("id:${song.id}")
            if (song.url.isNotBlank()) known.add("url:${song.url}")
        }

        var added = 0
        // 倒序遍历 + 头插，保证合并后新歌顺序与来源一致（最新的在最上面）
        songs.asReversed().forEach { raw ->
            val song = if (raw.source == SongSource.NETEASE) {
                raw.copy(source = Song.detectSource(raw))
            } else {
                raw
            }
            val idKey = if (song.id.isNotBlank()) "id:${song.id}" else null
            val urlKey = if (song.url.isNotBlank()) "url:${song.url}" else null

            if ((idKey != null && known.contains(idKey)) || (urlKey != null && known.contains(urlKey))) {
                return@forEach
            }

            current.add(0, song)
            idKey?.let { known.add(it) }
            urlKey?.let { known.add(it) }
            added++
        }

        if (added > 0) {
            update(
                context,
                favorites.copy(
                    songs = current,
                    coverPic = if (current.isNotEmpty()) current[0].pic else favorites.coverPic
                )
            )
        }
        return added
    }

    /** 同一首歌：id 或 url 任一相同即视为重复 */
    private fun sameSong(a: Song, b: Song): Boolean =
        (a.id.isNotBlank() && a.id == b.id) ||
        (a.url.isNotBlank() && a.url == b.url)

    /**
     * 用云端「我喜欢的」整份重建本地收藏（手动同步用）。
     *
     * [mergeIntoSyncFavorites] 是往最前面插新歌，已有歌原地不动，所以同步几次之后顺序
     * 跟云端对不上；手动同步要的是「和云端一模一样」，那就按云端顺序直接重排。
     * 没有云端对端的歌（B 站视频、本地文件）按原顺序接在后面，不会被抹掉。
     */
    fun replaceFavorites(context: Context, cloudSongs: List<Song>): UserSyncedPlaylist {
        val favorites = getFavoritesPlaylist(context)
        val localOnly = favorites.songs.filter { song ->
            song.source != SongSource.NETEASE || (song.id.toLongOrNull() ?: 0L) <= 0L
        }
        val rebuilt = cloudSongs + localOnly
        val updated = favorites.copy(
            songs = rebuilt,
            coverPic = rebuilt.firstOrNull()?.pic ?: favorites.coverPic
        )
        update(context, updated)
        return updated
    }

    fun addToFavorites(context: Context, song: Song): Boolean {
        return addSongToPlaylist(context, FAVORITES_PLAYLIST_ID, song)
    }

    fun removeFromFavorites(context: Context, song: Song): Boolean {
        return removeSongFromPlaylist(context, FAVORITES_PLAYLIST_ID, song)
    }

    fun safeDelete(context: Context, playlistId: String) {
        if (playlistId.startsWith("local_")) {
            val file = getPlaylistFile(context, playlistId)
            if (file.exists()) {
                file.delete()
            }
        }
        delete(context, playlistId)
    }

    fun safeUpdate(context: Context, playlist: UserSyncedPlaylist): Boolean {
        return try {
            update(context, playlist)
            true
        } catch (e: Exception) {
            false
        }
    }

    @Synchronized
    fun removeSongFromPlaylist(context: Context, playlistId: String, song: Song): Boolean {
        val playlist = getPlaylistById(context, playlistId) ?: return false
        val currentSongs = playlist.songs.toMutableList()

        val removed = currentSongs.removeAll {
            (it.id.isNotBlank() && it.id == song.id) ||
            (it.url.isNotBlank() && it.url == song.url)
        }

        if (removed) {
            val updatedPlaylist = playlist.copy(
                songs = currentSongs,
                coverPic = if (currentSongs.isNotEmpty()) currentSongs[0].pic else ""
            )
            update(context, updatedPlaylist)
            mutationListener?.onSongRemoved(playlistId, song)
        }
        return removed
    }

    @Synchronized
    fun addSongToPlaylist(context: Context, playlistId: String, song: Song): Boolean {
        val playlist = getPlaylistById(context, playlistId) ?: return false
        val currentSongs = playlist.songs.toMutableList()

        val exists = currentSongs.any {
            (it.id.isNotBlank() && it.id == song.id) ||
            (it.url.isNotBlank() && it.url == song.url)
        }

        if (exists) {
            return false
        }

        val songWithSource = if (song.source == SongSource.NETEASE) {
            song.copy(source = Song.detectSource(song))
        } else {
            song
        }

        currentSongs.add(0, songWithSource)
        val updatedPlaylist = playlist.copy(
            songs = currentSongs,
            coverPic = if (currentSongs.isNotEmpty()) currentSongs[0].pic else ""
        )
        update(context, updatedPlaylist)
        mutationListener?.onSongAdded(playlistId, songWithSource)
        return true
    }

    private fun saveToPrefs(context: Context, list: List<UserSyncedPlaylist>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, gson.toJson(list.filter { !it.isLocalPlaylist }))
            .apply()
    }

    fun clearAll(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        val dir = getPlaylistsDir(context)
        dir.listFiles()?.forEach { it.delete() }
        invalidate()
    }

    @Synchronized
    fun savePlaylistsOrder(context: Context, playlists: List<UserSyncedPlaylist>) {
        val allPlaylists = getAll(context).toMutableList()
        val updatedLists = allPlaylists.map { existing ->
            val newIndex = playlists.indexOfFirst { it.id == existing.id }
            if (newIndex != -1) {
                existing.copy(sortOrder = newIndex)
            } else {
                existing
            }
        }
        // Save all playlists with updated sortOrder
        updatedLists.forEach { playlist ->
            if (playlist.isLocalPlaylist) {
                savePlaylistToFile(context, playlist)
            }
        }
        // Save non-local playlists to prefs
        val nonLocalPlaylists = updatedLists.filter { !it.isLocalPlaylist }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, gson.toJson(nonLocalPlaylists))
            .apply()
        invalidate()
    }

    // ========== 歌单播放次数 ==========

    /**
     * 获取所有歌单的播放次数映射表
     * @return 歌单ID到播放次数的映射
     */
    fun getPlayCounts(context: Context): Map<String, Long> {
        cachedPlayCounts?.let { return it }
        val json = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PLAYLIST_PLAY_COUNTS, null) ?: return emptyMap()
        val parsed = try {
            val type = object : TypeToken<Map<String, Long>>() {}.type
            gson.fromJson<Map<String, Long>>(json, type) ?: emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
        cachedPlayCounts = parsed
        return parsed
    }

    /**
     * 获取指定歌单的播放次数
     */
    fun getPlayCount(context: Context, playlistId: String): Long {
        return getPlayCounts(context)[playlistId] ?: 0L
    }

    /**
     * 歌单被播放一次，播放次数 +1
     */
    fun incrementPlayCount(context: Context, playlistId: String) {
        val counts = getPlayCounts(context).toMutableMap()
        counts[playlistId] = (counts[playlistId] ?: 0L) + 1
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PLAYLIST_PLAY_COUNTS, gson.toJson(counts))
            .apply()
        // 歌单结构没变，只是排序依据变了：不动 cachedAll，只让按次数排序的地方重排
        cachedPlayCounts = counts
        invalidatePlayStats()
    }

    // ========== 歌单排序模式 ==========

    /**
     * 是否按播放次数对歌单排序
     */
    fun isPlaylistSortedByPlays(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PLAYLIST_SORT_BY_PLAYS, false)
    }

    /**
     * 设置是否按播放次数对歌单排序
     */
    fun setPlaylistSortedByPlays(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PLAYLIST_SORT_BY_PLAYS, value)
            .apply()
        invalidatePlayStats()
    }
}