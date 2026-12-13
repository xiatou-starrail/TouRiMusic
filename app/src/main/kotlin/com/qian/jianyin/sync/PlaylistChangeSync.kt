package com.qian.jianyin.sync

import android.content.Context
import android.util.Log
import com.qian.jianyin.PlaylistDataStore
import com.qian.jianyin.PlaylistMutationListener
import com.qian.jianyin.Song
import com.qian.jianyin.SongSource
import com.qian.jianyin.bili.BiliApi
import com.qian.jianyin.netease.api.NeteaseApiService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 歌单内部的加歌/删歌同步到账号（网易云歌单、B 站收藏夹、本地收藏的红心）。
 *
 * 时机：只在**进入歌单**时统一推送（[flush]），加删的当下只写本地队列，
 * 应用启动时不做任何网络动作。连续操作会合并成批量请求。
 *
 * 分派规则：
 * - 「我喜欢的音乐」→ 网易云 `/api/song/like`
 * - `bili_<folderId>` → B 站 `x/v3/fav/resource/deal`（add_media_ids / del_media_ids）
 * - 纯数字歌单 id → 网易云 `/api/v1/playlist/manipulate/tracks`
 * - 本地/自建歌单 → 没有云端对端，跳过
 */
object PlaylistChangeSync : PlaylistMutationListener {

    private const val TAG = "PlaylistChangeSync"

    private var appContext: Context? = null
    private val mutex = Mutex()

    /** 注册监听：只把变更写进本地队列，不发请求 */
    fun install(context: Context) {
        appContext = context.applicationContext
        PlaylistDataStore.mutationListener = this
    }

    override fun onSongAdded(playlistId: String, song: Song) {
        enqueue(playlistId, song, added = true)
    }

    override fun onSongRemoved(playlistId: String, song: Song) {
        enqueue(playlistId, song, added = false)
    }

    private fun enqueue(playlistId: String, song: Song, added: Boolean) {
        val context = appContext ?: return
        val key = songKey(song) ?: return
        LocalPlaylistMutationQueue.enqueue(context, playlistId, key, added)
    }

    /** 这个歌单还有没有没推上去的本地增删（有的话同步时不要拿云端数据盖掉本地） */
    fun hasPending(context: Context, playlistId: String): Boolean =
        LocalPlaylistMutationQueue.peek(context, playlistId).isNotEmpty()

    /**
     * 点红心 / 取消红心时立刻把这一首推给网易云（不等下次进歌单的批量 flush）。
     *
     * 成功就把这首歌的待推记录从队列里清掉，免得下次进「我喜欢的」再重复推一次；
     * 失败就留着，交给 [flush] 下次进歌单时补。
     *
     * @return true = 云端已经接受这次变更（或者是本地歌、没登录，本来就没有云端对端）
     */
    suspend fun pushLikeNow(context: Context, song: Song, liked: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val key = songKey(song)?.toLongOrNull()?.takeIf { it > 0L } ?: return@withContext true
            if (!NeteaseApiService.isLoggedIn) return@withContext true

            val ok = NeteaseApiService.setSongLiked(key, liked)
            if (ok) {
                val favoritesId = PlaylistDataStore.FAVORITES_PLAYLIST_ID
                val done = LocalPlaylistMutationQueue.peek(context, favoritesId)
                    .filter { it.songKey == key.toString() }
                LocalPlaylistMutationQueue.consume(context, favoritesId, done)
            }
            Log.i(TAG, "like now id=$key liked=$liked ok=$ok")
            ok
        }

    /**
     * 把该歌单积攒的增删一次性推给账号。
     *
     * @return true 表示没有待推送数据或全部推送成功（可以安全用云端数据刷新本地）；
     *         false 表示还有没推上去的变更（此时不要刷新，否则本地增删会被云端数据盖掉）
     */
    suspend fun flush(context: Context, playlistId: String): Boolean = withContext(Dispatchers.IO) {
        val entries = LocalPlaylistMutationQueue.peek(context, playlistId)
        if (entries.isEmpty()) return@withContext true

        // 歌单已经不在了（被删/被同步覆盖）：这批变更没有归属，直接丢弃
        if (!PlaylistDataStore.isFavoritesPlaylist(playlistId) &&
            PlaylistDataStore.getPlaylistById(context, playlistId) == null
        ) {
            LocalPlaylistMutationQueue.consume(context, playlistId, entries)
            return@withContext true
        }

        mutex.withLock {
            // 同一首歌按时间取最后一次状态，避免 add/del 互相覆盖
            val finalState = LinkedHashMap<String, Boolean>()
            entries.sortedBy { it.ts }.forEach { entry ->
                val key = entry.songKey ?: return@forEach
                finalState[key] = entry.added
            }

            when {
                PlaylistDataStore.isFavoritesPlaylist(playlistId) ->
                    flushLikes(context, playlistId, entries, finalState)

                playlistId.startsWith("bili_") ->
                    flushBiliFolder(context, playlistId, entries, finalState)

                else ->
                    flushNeteasePlaylist(context, playlistId, entries, finalState)
            }
        }
    }

    private suspend fun flushLikes(
        context: Context,
        playlistId: String,
        entries: List<LocalPlaylistMutationQueue.Entry>,
        finalState: Map<String, Boolean>
    ): Boolean {
        if (!NeteaseApiService.isLoggedIn) return false
        var ok = true
        val done = mutableListOf<LocalPlaylistMutationQueue.Entry>()
        finalState.forEach { (key, liked) ->
            val songId = key.toLongOrNull()
            if (songId == null || songId <= 0L) {
                // 不是网易云歌曲（B 站视频等），本地红心没有云端对端
                entries.filter { it.songKey == key }.forEach { done.add(it) }
                return@forEach
            }
            val success = NeteaseApiService.setSongLiked(songId, liked)
            if (success) {
                entries.filter { it.songKey == key }.forEach { done.add(it) }
            } else {
                ok = false
            }
            Log.i(TAG, "like id=$songId liked=$liked ok=$success")
        }
        LocalPlaylistMutationQueue.consume(context, playlistId, done)
        return ok
    }

    private suspend fun flushBiliFolder(
        context: Context,
        playlistId: String,
        entries: List<LocalPlaylistMutationQueue.Entry>,
        finalState: Map<String, Boolean>
    ): Boolean {
        val folderId = playlistId.removePrefix("bili_").toLongOrNull() ?: return true
        if (folderId <= 0L) return true

        val api = BiliApi.getInstance(context)
        // 没有 bili_jct 就是没登录，push 一定失败，直接留着队列等下次
        if (api.getCookies()["bili_jct"].isNullOrBlank()) return false
        var ok = true
        val done = mutableListOf<LocalPlaylistMutationQueue.Entry>()
        finalState.forEach { (bvid, added) ->
            if (bvid.isBlank()) return@forEach
            val success = if (added) {
                api.addVideoToFavFolder(bvid, folderId)
            } else {
                api.removeVideoFromFavFolder(bvid, folderId)
            }
            if (success) {
                entries.filter { it.songKey == bvid }.forEach { done.add(it) }
            } else {
                ok = false
            }
            Log.i(TAG, "bili fav folder=$folderId bvid=$bvid added=$added ok=$success")
        }
        LocalPlaylistMutationQueue.consume(context, playlistId, done)
        return ok
    }

    private suspend fun flushNeteasePlaylist(
        context: Context,
        playlistId: String,
        entries: List<LocalPlaylistMutationQueue.Entry>,
        finalState: Map<String, Boolean>
    ): Boolean {
        val cloudPlaylistId = playlistId.toLongOrNull() ?: return true
        if (cloudPlaylistId <= 0L) return true
        if (!NeteaseApiService.isLoggedIn) return false

        val addIds = finalState.filterValues { it }.keys.mapNotNull { it.toLongOrNull() }
        val delIds = finalState.filterValues { !it }.keys.mapNotNull { it.toLongOrNull() }
        val done = mutableListOf<LocalPlaylistMutationQueue.Entry>()
        var ok = true

        if (addIds.isNotEmpty()) {
            val success = NeteaseApiService.addSongsToPlaylist(cloudPlaylistId, addIds)
            if (success) {
                entries.filter { it.songKey?.toLongOrNull() in addIds }.forEach { done.add(it) }
            } else {
                ok = false
            }
            Log.i(TAG, "playlist add pid=$cloudPlaylistId count=${addIds.size} ok=$success")
        }
        if (delIds.isNotEmpty()) {
            val success = NeteaseApiService.removeSongsFromPlaylist(cloudPlaylistId, delIds)
            if (success) {
                entries.filter { it.songKey?.toLongOrNull() in delIds }.forEach { done.add(it) }
            } else {
                ok = false
            }
            Log.i(TAG, "playlist del pid=$cloudPlaylistId count=${delIds.size} ok=$success")
        }
        LocalPlaylistMutationQueue.consume(context, playlistId, done)
        return ok
    }

    /**
     * 同步用的歌曲标识：B 站用 bvid（收藏夹按视频粒度），网易云用数字歌曲 id。
     * 本地文件既没有 bvid 也没有数字 id，返回 null 表示不同步。
     */
    private fun songKey(song: Song): String? = when {
        song.bvid.isNotBlank() -> song.bvid
        song.source == SongSource.BILI -> song.id.substringBefore('_').takeIf { it.startsWith("BV") }
        song.source == SongSource.NETEASE -> song.id.toLongOrNull()
            ?.takeIf { it > 0L }?.toString()
        song.id.toLongOrNull()?.let { it > 0L } == true -> song.id
        else -> null
    }
}
