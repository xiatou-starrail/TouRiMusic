package com.qian.jianyin.data.remote

import android.util.Log
import com.qian.jianyin.Song
import com.qian.jianyin.SongSource
import com.qian.jianyin.netease.NeteasePlaylistResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 网易云 / B站以外的第三方音源：酷我（波点音乐同源）、酷狗。
 *
 * 两家的检索接口都是公开的网页接口，取直链则各有限制：
 * - 酷我：借 xingzhige 的聚合接口拿直链，能直接播。
 * - 酷狗：trackercdn 对多数曲目返回 status=2（版权限制），取不到就回退到酷我兜底。
 */
object AltMusicSource {

    private const val TAG = "AltSource"
    private const val KUWO_API = "https://api.xingzhige.com/API/Kuwo_BD_new/"
    private const val KUGOU_SEARCH = "http://mobilecdn.kugou.com/api/v3/search/song"
    private const val KUGOU_TRACK = "http://trackercdn.kugou.com/i/v2/"
    private const val KUGOU_RANK = "http://mobilecdn.kugou.com/api/v3/rank"
    private const val QQ_SEARCH = "https://c.y.qq.com/soso/fcgi-bin/search_for_qq_cp"
    private const val QQ_TOPLIST = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg"
    private const val QQ_REFERER = "https://y.qq.com/"
    private const val UA_DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36"
    private const val UA_MOBILE = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"
    private const val UA_KUGOU = "KuGou2012-9020-ExpandInterface"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private fun enc(text: String): String = URLEncoder.encode(text, "UTF-8")

    private fun httpGet(url: String, ua: String, referer: String? = null): String? = try {
        val builder = Request.Builder().url(url).header("User-Agent", ua)
        if (referer != null) builder.header("Referer", referer)
        val req = builder.build()
        client.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    } catch (e: Exception) {
        Log.e(TAG, "请求失败 $url", e)
        null
    }

    /** QQ 的歌单接口是 GBK，直接按 UTF-8 读会乱码 */
    private fun httpGetGbk(url: String, ua: String, referer: String? = null): String? = try {
        val builder = Request.Builder().url(url).header("User-Agent", ua)
        if (referer != null) builder.header("Referer", referer)
        client.newCall(builder.build()).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.bytes()?.toString(charset("GBK")) else null
        }
    } catch (e: Exception) {
        Log.e(TAG, "请求失败(GBK) $url", e)
        null
    }

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    // ---------------- 酷我 / 波点 ----------------

    /** 酷我搜索，n=0 走列表模式 */
    suspend fun searchKuwo(keyword: String, limit: Int = 30): List<Song> = withContext(Dispatchers.IO) {
        val body = httpGet("$KUWO_API?name=${enc(keyword)}&n=0&page=1&pagesize=$limit", UA_MOBILE)
            ?: return@withContext emptyList()
        try {
            val root = JSONObject(body)
            if (root.optInt("code", -1) != 0) return@withContext emptyList()
            val arr = root.optJSONArray("data") ?: return@withContext emptyList()
            buildList {
                val seen = HashSet<String>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("songname").ifBlank { continue }
                    val singer = cleanArtist(o.optString("name"))
                    if (!seen.add("$name|$singer")) continue
                    add(
                        Song(
                            id = "kw_" + o.optString("id"),
                            name = cleanTitle(name),
                            artist = singer,
                            album = cleanAlbum(o.optString("album")),
                            url = "",
                            pic = o.optString("cover").takeIf { it.startsWith("http") }
                                ?.replace("http://", "https://").orEmpty(),
                            source = SongSource.KUWO
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "酷我搜索解析失败", e)
            emptyList()
        }
    }

    /**
     * 酷我取直链：先按「歌名 + 歌手」取 8 条候选挑最像的，再按序号要这一条的地址。
     * 直接拿第一条经常串到同名不同曲（例如搜「爱你 en」会给「怎么说我不爱你」）。
     */
    suspend fun resolveKuwoUrl(name: String, artist: String): String? = withContext(Dispatchers.IO) {
        val keyword = enc(listOf(name, artist).filter { it.isNotBlank() && it != "未知歌手" }.joinToString(" "))
        val listBody = httpGet("$KUWO_API?name=$keyword&n=0&page=1&pagesize=8", UA_MOBILE)
            ?: return@withContext null
        val index = try {
            val arr = JSONObject(listBody).optJSONArray("data") ?: return@withContext null
            var best = -1
            var bestScore = Int.MIN_VALUE
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val rawName = o.optString("songname")
                val rawSinger = cleanArtist(o.optString("name"))
                var score = 0
                if (sameSong(rawName, name)) score += 4
                else if (rawName.contains(name) || name.contains(rawName)) score += 2
                if (rawSinger == artist) score += 2
                else if (rawSinger.contains(artist) || artist.contains(rawSinger)) score += 1
                if (score > bestScore) {
                    bestScore = score
                    best = i
                }
            }
            if (best < 0) -1 else best + 1
        } catch (e: Exception) {
            Log.e(TAG, "酷我候选解析失败", e)
            -1
        }
        if (index <= 0) return@withContext null

        val body = httpGet("$KUWO_API?name=$keyword&n=$index&page=1&pagesize=8", UA_MOBILE)
            ?: return@withContext null
        try {
            val data = JSONObject(body).optJSONObject("data") ?: return@withContext null
            val raw = data.optJSONObject("raw")
            val url = raw?.optString("audioHttpsUrl").orEmpty()
                .ifBlank { raw?.optString("audioUrl").orEmpty() }
                .ifBlank { data.optString("src") }
            url.ifBlank { null }
        } catch (e: Exception) {
            Log.e(TAG, "酷我直链解析失败", e)
            null
        }
    }

    /** 去掉空格和括号里的附加信息再比，降低「爱你 (Live)」这类误判 */
    private fun sameSong(a: String, b: String): Boolean {
        fun norm(x: String) = x.substringBefore("(").substringBefore("（")
            .replace(" ", "").lowercase()
        return norm(a) == norm(b)
    }

    // ---------------- QQ 音乐 ----------------

    /** QQ 音乐检索：走官方 c.y.qq.com 搜索页接口，中文环境可直连 */
    suspend fun searchQq(keyword: String, limit: Int = 40): List<Song> = withContext(Dispatchers.IO) {
        val url = "$QQ_SEARCH?w=${enc(keyword)}&format=json&n=$limit&p=1"
        val body = httpGet(url, UA_DESKTOP, QQ_REFERER) ?: return@withContext emptyList()
        try {
            val root = JSONObject(body)
            val list = root.optJSONObject("data")?.optJSONObject("song")?.optJSONArray("list")
                ?: return@withContext emptyList()
            buildList {
                val seen = HashSet<String>()
                for (i in 0 until list.length()) {
                    val o = list.optJSONObject(i) ?: continue
                    val name = o.optString("songname").ifBlank { continue }
                    val artist = cleanArtist(o.optJSONArray("singer")?.optJSONObject(0)?.optString("name"))
                    if (!seen.add("$name|$artist")) continue
                    add(
                        Song(
                            id = "qq_" + o.optString("songmid"),
                            name = name,
                            artist = artist,
                            album = cleanAlbum(o.optString("albumname")),
                            url = "",
                            pic = qqCover(o.optString("albummid")),
                            source = SongSource.QQ
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "QQ 搜索解析失败", e)
            emptyList()
        }
    }

    /** QQ 封面按专辑 mid 拼，尺寸 300 够用 */
    private fun qqCover(albumMid: String): String =
        if (albumMid.isBlank()) "" else "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"

    /** 首页「推荐源」用这几张榜：热歌/新歌/飙升/流行指数/抖音热歌/说唱/欧美/港台 */
    private val QQ_TOP_IDS = listOf(26, 27, 62, 4, 60, 58, 3, 6)

    /** 拉这几张榜的名字和封面（每张取一首当封面），并发跑 */
    suspend fun qqToplists(): List<NeteasePlaylistResult> = withContext(Dispatchers.IO) {
        coroutineScope {
            val jobs = QQ_TOP_IDS.map { id ->
                async(Dispatchers.IO) { qqTopCard(id) }
            }
            jobs.mapNotNull { runCatching { it.await() }.getOrNull() }
        }
    }

    /** 单张榜的卡片信息；拉不到就返回 null，整组并发不会因为一张挂掉 */
    private fun qqTopCard(id: Int): NeteasePlaylistResult? {
        val url = "$QQ_TOPLIST?topid=$id&page=detail&type=top&song_begin=0&song_num=1&format=json"
        val body = httpGet(url, UA_DESKTOP, QQ_REFERER) ?: return null
        return try {
            val root = JSONObject(body)
            val name = root.optJSONObject("topinfo")?.optString("ListName").orEmpty()
            if (name.isBlank()) return null
            val first = root.optJSONArray("songlist")?.optJSONObject(0)?.optJSONObject("data")
            NeteasePlaylistResult(
                id = "qqtop_$id",
                name = name,
                picUrl = qqCover(first?.optString("albummid").orEmpty()),
                trackCount = root.optInt("total_song_num", 0),
                creatorNickname = "QQ 音乐",
                description = root.optString("update_time").takeIf { it.isNotBlank() }
            )
        } catch (e: Exception) {
            Log.e(TAG, "QQ 榜单 $id 解析失败", e)
            null
        }
    }

    /** 某张 QQ 榜单的歌曲 */
    suspend fun qqToplistSongs(topId: String, limit: Int = 100): List<Song> = withContext(Dispatchers.IO) {
        val url = "$QQ_TOPLIST?topid=$topId&page=detail&type=top&song_begin=0&song_num=$limit&format=json"
        val body = httpGet(url, UA_DESKTOP, QQ_REFERER) ?: return@withContext emptyList()
        try {
            val list = JSONObject(body).optJSONArray("songlist") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until list.length()) {
                    val d = list.optJSONObject(i)?.optJSONObject("data") ?: continue
                    val name = d.optString("songname").ifBlank { continue }
                    add(
                        Song(
                            id = "qq_" + d.optString("songmid"),
                            name = name,
                            artist = cleanArtist(d.optJSONArray("singer")?.optJSONObject(0)?.optString("name")),
                            album = cleanAlbum(d.optString("albumname")),
                            url = "",
                            pic = qqCover(d.optString("albummid")),
                            source = SongSource.QQ
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "QQ 榜单歌曲解析失败", e)
            emptyList()
        }
    }



    /** QQ 歌单分类（名称 -> categoryId），用来铺首页的分类芯片 */
    suspend fun qqCategories(): Map<String, String> = withContext(Dispatchers.IO) {
        val body = httpGet("https://c.y.qq.com/splcloud/fcgi-bin/fcg_get_diss_tag_conf.fcg?format=json&picmid=1", UA_DESKTOP, QQ_REFERER)
            ?: return@withContext emptyMap()
        try {
            val cats = JSONObject(body).optJSONObject("data")?.optJSONArray("categories")
                ?: return@withContext emptyMap()
            val out = LinkedHashMap<String, String>()
            out["推荐"] = "10000000"
            for (i in 0 until cats.length()) {
                val items = cats.optJSONObject(i)?.optJSONArray("items") ?: continue
                for (j in 0 until items.length()) {
                    val o = items.optJSONObject(j) ?: continue
                    val name = o.optString("categoryName")
                    val id = o.optString("categoryId")
                    if (name.isBlank() || id.isBlank() || name == "全部") continue
                    out.putIfAbsent(name, id)
                    if (out.size >= 15) break
                }
                if (out.size >= 15) break
            }
            out
        } catch (e: Exception) {
            Log.e(TAG, "QQ 分类解析失败", e)
            emptyMap()
        }
    }

    /** QQ 某个分类下的热门歌单 */
    suspend fun qqPlaylists(categoryId: String, limit: Int = 30): List<NeteasePlaylistResult> = withContext(Dispatchers.IO) {
        val id = categoryId.ifBlank { "10000000" }
        val url = "https://c.y.qq.com/splcloud/fcgi-bin/fcg_get_diss_by_tag.fcg?categoryId=$id&sortId=3&sin=0&ein=$limit&format=json"
        val body = httpGetGbk(url, UA_DESKTOP, QQ_REFERER) ?: return@withContext emptyList()
        try {
            val list = JSONObject(body).optJSONObject("data")?.optJSONArray("list")
                ?: return@withContext emptyList()
            buildList {
                for (i in 0 until list.length()) {
                    val o = list.optJSONObject(i) ?: continue
                    val dissId = o.optString("dissid")
                    val name = o.optString("dissname")
                    if (dissId.isBlank() || name.isBlank()) continue
                    add(
                        NeteasePlaylistResult(
                            id = "qqdiss_$dissId",
                            name = name,
                            picUrl = o.optString("imgurl").replace("http://", "https://"),
                            trackCount = 0,
                            creatorNickname = o.optJSONObject("creator")?.optString("name") ?: "QQ 音乐",
                            playCount = o.optLong("listennum", 0L),
                            description = o.optString("introduction").ifBlank { null }
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "QQ 歌单解析失败", e)
            emptyList()
        }
    }

    /** QQ 歌单里的歌；点卡片时现取，取到就整单进队列 */
    suspend fun qqPlaylistSongs(dissId: String, limit: Int = 120): List<Song> = withContext(Dispatchers.IO) {
        val url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_playlist_cp.fcg?id=$dissId&format=json&newsong=0"
        val body = httpGet(url, UA_DESKTOP, QQ_REFERER) ?: return@withContext emptyList()
        try {
            val cd = JSONObject(body).optJSONObject("data")?.optJSONArray("cdlist")?.optJSONObject(0)
                ?: return@withContext emptyList()
            val list = cd.optJSONArray("songlist") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until minOf(list.length(), limit)) {
                    val o = list.optJSONObject(i) ?: continue
                    val name = o.optString("songname").ifBlank { continue }
                    val singers = o.optJSONArray("singer")
                    val artist = buildString {
                        if (singers != null) for (k in 0 until singers.length()) {
                            if (k > 0) append("/")
                            append(singers.optJSONObject(k)?.optString("name").orEmpty())
                        }
                    }.ifBlank { "未知歌手" }
                    add(
                        Song(
                            id = "qq_" + o.optString("songmid"),
                            name = name,
                            artist = artist,
                            album = o.optString("albumname"),
                            url = "",
                            pic = qqCover(o.optString("albummid")),
                            source = SongSource.QQ
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "QQ 歌单歌曲解析失败", e)
            emptyList()
        }
    }

    // ---------------- 酷狗榜单（首页「推荐源」用） ----------------

    /** 酷狗人气榜清单；id 加 kgrank_ 前缀，点开时按前缀认得出来 */
    suspend fun kugouRanks(limit: Int = 25): List<NeteasePlaylistResult> = withContext(Dispatchers.IO) {
        val url = "$KUGOU_RANK/list?withsong=0&plat=0&page=1&pagesize=$limit"
        val body = httpGet(url, UA_MOBILE) ?: return@withContext emptyList()
        try {
            val info = JSONObject(body).optJSONObject("data")?.optJSONArray("info")
                ?: return@withContext emptyList()
            buildList {
                for (i in 0 until info.length()) {
                    val o = info.optJSONObject(i) ?: continue
                    val rankId = o.optString("rankid")
                    val name = o.optString("rankname").ifBlank { continue }
                    val cover = listOf("img_9", "album_img_9", "banner_9")
                        .map { o.optString(it) }
                        .firstOrNull { it.isNotBlank() }
                        .orEmpty()
                        .replace("{size}", "400")
                    add(
                        NeteasePlaylistResult(
                            id = "kgrank_$rankId",
                            name = name,
                            picUrl = cover,
                            trackCount = 0,
                            creatorNickname = "酷狗音乐",
                            playCount = o.optLong("play_times", 0L),
                            description = o.optString("intro").replace("\r\n", " ").trim().ifBlank { null },
                            updateFrequency = o.optString("update_frequency").ifBlank { null }
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "酷狗榜单解析失败", e)
            emptyList()
        }
    }

    /** 某个酷狗榜单的歌曲 */
    suspend fun kugouRankSongs(rankId: String, limit: Int = 100): List<Song> = withContext(Dispatchers.IO) {
        val url = "$KUGOU_RANK/song?rankid=$rankId&page=1&pagesize=$limit&version=9108"
        val body = httpGet(url, UA_MOBILE) ?: return@withContext emptyList()
        try {
            val info = JSONObject(body).optJSONObject("data")?.optJSONArray("info")
                ?: return@withContext emptyList()
            buildList {
                for (i in 0 until info.length()) {
                    val o = info.optJSONObject(i) ?: continue
                    val hash = o.optString("hash")
                    val name = o.optString("songname").ifBlank { continue }
                    val singer = o.optJSONArray("authors")?.optJSONObject(0)?.optString("author_name")
                        ?: o.optString("filename").substringBefore(" - ").ifBlank { "未知歌手" }
                    add(
                        Song(
                            id = "kg_${hash}_${o.optString("album_id")}",
                            name = cleanTitle(name),
                            artist = cleanArtist(singer),
                            album = "",
                            url = "",
                            pic = kgCover(o.optString("album_id")),
                            source = SongSource.KUGOU
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "酷狗榜单歌曲解析失败", e)
            emptyList()
        }
    }

    // ---------------- 酷狗 ----------------

    /** 酷狗封面就按专辑号拼，240 这一档够列表用 */
    private fun kgCover(albumId: String): String =
        if (albumId.isBlank()) "" else "https://imge.kugou.com/stdmusic/240/$albumId.jpg"

    /** 酷狗搜索；id 记为 kg_哈希_专辑号，取链时用得上 */
    suspend fun searchKugou(keyword: String, limit: Int = 30): List<Song> = withContext(Dispatchers.IO) {
        val url = "$KUGOU_SEARCH?format=json&keyword=${enc(keyword)}&page=1&pagesize=$limit&showtype=1"
        val body = httpGet(url, UA_MOBILE) ?: return@withContext emptyList()
        try {
            val root = JSONObject(body)
            val info = root.optJSONObject("data")?.optJSONArray("info") ?: return@withContext emptyList()
            buildList {
                val seen = HashSet<String>()
                for (i in 0 until info.length()) {
                    val o = info.optJSONObject(i) ?: continue
                    val hash = o.optString("hash")
                    val name = o.optString("songname").ifBlank { continue }
                    val singer = cleanArtist(o.optString("singername"))
                    if (!seen.add("${cleanTitle(name)}|$singer")) continue
                    add(
                        Song(
                            id = "kg_${hash}_${o.optString("album_id")}",
                            name = cleanTitle(name),
                            artist = singer,
                            album = cleanAlbum(o.optString("album_name")),
                            url = "",
                            pic = kgCover(o.optString("album_id")),
                            source = SongSource.KUGOU
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "酷狗搜索解析失败", e)
            emptyList()
        }
    }

    /** 酷狗取直链；id 形如 kg_哈希_专辑号 */
    suspend fun resolveKugouUrl(songId: String): String? = withContext(Dispatchers.IO) {
        val parts = songId.removePrefix("kg_").split("_")
        val hash = parts.firstOrNull().orEmpty()
        if (hash.isBlank()) return@withContext null
        val albumId = parts.getOrNull(1).orEmpty()
        val key = md5(hash + "kgcloudv2")
        val url = "$KUGOU_TRACK?cmd=25&key=$key&hash=$hash&br=hq&appid=1005&pid=2&behavior=play&album_id=$albumId"
        val body = httpGet(url, UA_KUGOU) ?: return@withContext null
        try {
            val root = JSONObject(body)
            if (root.optInt("status", -1) != 1) {
                Log.d(TAG, "酷狗直链不可用 status=${root.optInt("status")}")
                return@withContext null
            }
            root.optJSONArray("url")?.optString(0)?.ifBlank { null }
        } catch (e: Exception) {
            Log.e(TAG, "酷狗直链解析失败", e)
            null
        }
    }


    /** 接口会把缺失字段写成字符串 "null"，别让它跑到界面上 */
    private fun cleanArtist(raw: String?): String {
        val v = raw?.trim().orEmpty()
        return if (v.isEmpty() || v.equals("null", true) || v == "未知") "未知歌手" else v
    }

    private fun cleanAlbum(raw: String?): String {
        val v = raw?.trim().orEmpty()
        return if (v.equals("null", true)) "" else v
    }

    /** 只去掉网易云/酷狗常见的「(Live)」「- 周杰伦」这类尾巴，别把歌名改坏 */
    private fun cleanTitle(raw: String): String {
        var name = raw.trim()
        if (name.contains(" - ")) name = name.substringBefore(" - ").trim()
        return name.ifBlank { raw }
    }
}