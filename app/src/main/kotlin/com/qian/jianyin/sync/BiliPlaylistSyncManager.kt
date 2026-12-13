package com.qian.jianyin

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import com.qian.jianyin.bili.BiliApi
import com.qian.jianyin.bili.BiliClient

/** 展开分 p 时的并发上限：每个视频一次 getVideoInfo，串行拉几百个太慢，开太多会被限流 */
private const val BiliExpandConcurrency = 6

object BiliPlaylistSyncManager {
    private val gson = Gson()

    suspend fun getUserPlaylists(context: Context): List<UserSyncedPlaylist>? = withContext(Dispatchers.IO) {
        try {
            val biliApi = BiliApi.getInstance(context)
            val folders = biliApi.getUserFavFolders()

            // 全量同步（含歌曲）走和进歌单同一条 缓存 + 并发 的路径
            val playlists = folders.map { folder ->
                UserSyncedPlaylist(
                    id = "bili_${folder.id}",
                    name = folder.name,
                    coverPic = resolveFolderCover(biliApi, folder),
                    songs = fetchPlaylistItems(context, folder.id).orEmpty()
                )
            }
            playlists
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** 只拉收藏夹元数据（不含歌曲），歌曲在进入歌单时刷新 */
    suspend fun getUserPlaylistMetas(context: Context): List<UserSyncedPlaylist>? = withContext(Dispatchers.IO) {
        try {
            val biliApi = BiliApi.getInstance(context)
            biliApi.getUserFavFolders().map { folder ->
                UserSyncedPlaylist(
                    id = "bili_${folder.id}",
                    name = folder.name,
                    coverPic = resolveFolderCover(biliApi, folder),
                    songs = emptyList()
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * 收藏夹封面。
     * `folder/created/list-all` 返回的 cover 常常是空串（尤其默认收藏夹），
     * 这时回落到 `folder/info`，再不行就取收藏夹首个视频的封面。
     */
    private suspend fun resolveFolderCover(
        biliApi: BiliApi,
        folder: BiliClient.FavFolder
    ): String {
        if (folder.cover.isNotBlank()) return folder.cover
        val infoCover = try {
            biliApi.getFavFolderInfo(folder.id).cover
        } catch (e: Exception) {
            ""
        }
        if (infoCover.isNotBlank()) return infoCover
        return try {
            biliApi.getFavFolderItems(folder.id).firstOrNull()?.pic.orEmpty()
        } catch (e: Exception) {
            ""
        }
    }

    /**
     * 一个收藏夹的歌曲（分 p 视频会展开）。
     *
     * 慢的地方本来有两处：分页串行、以及**每个视频单独请求一次 getVideoInfo 展开分 p**。
     * 现在分页并发在 [BiliApi.getFavFolderItems] 里做，分 p 展开也并发、并且按 bvid 缓存
     * （分 p 几乎不变，所以第二次之后只剩「收藏夹分页」这点网络活）。
     *
     * 注意这里**不做「命中缓存就直接返回」**：页面本身会先把上次的歌曲铺上去秒开，
     * 网络这层必须在后台真拉一次 —— 否则刚在 B 站收藏的新视频要等缓存过期才出现。
     * 缓存只用来在网络失败时兜底。
     */
    suspend fun fetchPlaylistItems(
        context: Context,
        mediaId: Long,
        @Suppress("UNUSED_PARAMETER") forceRefresh: Boolean = false
    ): List<Song>? = withContext(Dispatchers.IO) {
        try {
            val biliApi = BiliApi.getInstance(context)
            val items = biliApi.getFavFolderItems(mediaId)
            // 分 p 信息按 bvid 长期缓存：一个视频的分 p 几乎不会变，
            // 缓存住之后重新进收藏夹只剩「收藏夹分页」这点网络活
            val pagesCache = ConcurrentHashMap(loadPagesCache(context))
            // 展开分 p：每个视频一次请求，串行的话 200 个视频要等好几十秒
            val permits = Semaphore(BiliExpandConcurrency)
            val expandedSongs = coroutineScope {
                items
                    .map { item ->
                        async {
                            permits.withPermit {
                                expandMultiPageVideo(biliApi, item, pagesCache)
                            }
                        }
                    }
                    .awaitAll()
                    .flatten()
            }
            savePagesCache(context, pagesCache)
            writeCache(context, mediaId, expandedSongs)
            Log.d("BiliPlaylistSync", "收藏夹 $mediaId 拉取完成：${expandedSongs.size} 首")
            expandedSongs
        } catch (e: Exception) {
            e.printStackTrace()
            // 网络挂了就先拿缓存顶一下，别让页面空着
            readCache(context, mediaId, ignoreExpiry = true)
        }
    }

    // ===== 收藏夹歌曲缓存（按收藏夹一个 json，带时间戳） =====

    private const val CACHE_TTL_MS = 10 * 60 * 1000L

    private fun cacheFile(context: Context, mediaId: Long): File =
        File(File(context.filesDir, "bili_fav_cache").apply { mkdirs() }, "$mediaId.json")

    private fun readCache(
        context: Context,
        mediaId: Long,
        ignoreExpiry: Boolean = false
    ): List<Song>? {
        return try {
            val file = cacheFile(context, mediaId)
            if (!file.exists()) return null
            val root = JSONObject(file.readText())
            val savedAt = root.optLong("ts", 0L)
            if (!ignoreExpiry && System.currentTimeMillis() - savedAt > CACHE_TTL_MS) return null
            val arr = root.optJSONArray("songs") ?: return null
            val songs = gson.fromJson<List<Song>>(
                arr.toString(),
                object : TypeToken<List<Song>>() {}.type
            )
            songs.takeIf { it.isNotEmpty() }
        } catch (e: Exception) {
            null
        }
    }

    private fun writeCache(context: Context, mediaId: Long, songs: List<Song>) {
        try {
            val root = JSONObject()
                .put("ts", System.currentTimeMillis())
                .put("songs", JSONArray(gson.toJson(songs)))
            cacheFile(context, mediaId).writeText(root.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    /** 手动同步时把缓存清掉，保证拉的是最新的 */
    fun clearCache(context: Context) {
        runCatching {
            File(context.filesDir, "bili_fav_cache").listFiles()?.forEach { it.delete() }
        }
    }

    // ===== 视频分 p 缓存：bvid -> pages，长期有效（分 p 基本不会变） =====

    private fun loadPagesCache(context: Context): Map<String, List<BiliClient.VideoPage>> =
        runCatching {
            val file = File(context.filesDir, "bili_video_pages.json")
            if (!file.exists()) return@runCatching emptyMap()
            val type = object : TypeToken<Map<String, List<BiliClient.VideoPage>>>() {}.type
            gson.fromJson<Map<String, List<BiliClient.VideoPage>>>(file.readText(), type)
                ?: emptyMap()
        }.getOrDefault(emptyMap())

    private fun savePagesCache(
        context: Context,
        cache: Map<String, List<BiliClient.VideoPage>>
    ) {
        runCatching {
            File(context.filesDir, "bili_video_pages.json").writeText(gson.toJson(cache))
        }
    }
    
    /**
     * 展开分p视频
     * 如果视频是分p视频，为每个分p创建单独的Song对象
     */
    private suspend fun expandMultiPageVideo(
        biliApi: BiliApi,
        item: BiliClient.FavResourceItem,
        pagesCache: MutableMap<String, List<BiliClient.VideoPage>>
    ): List<Song> {
        return try {
            // 分 p 列表缓存过就直接用：不再为每首歌单独发一次请求
            val cachedPages = pagesCache[item.bvid]
            val videoInfo = if (cachedPages == null) biliApi.getVideoInfo(item.bvid) else null
            val pages = cachedPages ?: videoInfo?.pages.orEmpty()
            if (cachedPages == null && pages.isNotEmpty()) {
                pagesCache[item.bvid] = pages
            }
            val cover = videoInfo?.pic ?: item.pic

            if (pages.size > 1) {
                // 分p视频，为每个分p创建单独的Song
                pages.map { page ->
                    Song(
                        id = "${item.bvid}_${page.cid}",
                        name = "${item.title} - ${page.part}",
                        artist = item.owner,
                        url = "",
                        pic = cover,
                        isBiliVideo = true,
                        bvid = item.bvid,
                        cid = page.cid,
                        isPartOfMultiPage = true,
                        pageIndex = page.page,
                        pageCount = pages.size,
                        pageName = page.part,
                        parentBvid = item.bvid
                    )
                }
            } else {
                // 非分p视频，保持原样
                listOf(Song(
                    id = item.bvid,
                    name = item.title,
                    artist = item.owner,
                    url = "",
                    pic = item.pic,
                    isBiliVideo = true,
                    bvid = item.bvid,
                    cid = item.cid,
                    isPartOfMultiPage = false,
                    pageIndex = 1,
                    pageCount = 1,
                    parentBvid = item.bvid
                ))
            }
        } catch (e: Exception) {
            // 获取视频信息失败，返回原始item
            android.util.Log.e("BiliPlaylistSync", "获取视频信息失败: ${item.bvid}, 错误: ${e.message}")
            e.printStackTrace()
            listOf(Song(
                id = item.bvid,
                name = item.title,
                artist = item.owner,
                url = "",
                pic = item.pic,
                isBiliVideo = true,
                bvid = item.bvid,
                cid = item.cid,
                parentBvid = item.bvid
            ))
        }
    }

    suspend fun validateAndGetLoginStatus(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val biliApi = BiliApi.getInstance(context)
            val isValid = biliApi.validateLoginSession()
            isValid == true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}