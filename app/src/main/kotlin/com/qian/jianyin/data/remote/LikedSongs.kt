package com.qian.jianyin.data.remote

import android.content.Context
import android.util.Log
import com.qian.jianyin.Song
import com.qian.jianyin.SongSource
import com.qian.jianyin.WebAccount
import com.qian.jianyin.WebAccountStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 用账号 Cookie 去拉各平台「我喜欢的」。
 *
 * 只有 QQ 有能直接调通的网页接口：我喜欢 = 歌单 id 201，
 * 带上 qm_keyst / uin 这类 Cookie 就能出歌单内容（不带登录态会返回空）。
 * 酷狗的收藏接口要 token + dfid 签名，酷我要 csrf 令牌，这两家先不做。
 */
object LikedSongs {

    private const val TAG = "LikedSongs"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /** Cookie 里挑出 uin，QQ 音乐用的是 qqmusic_uin / uin / p_uin 三种写法 */
    private fun cookieUin(cookie: String): String {
        val map = cookie.split(";").mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i).trim() to part.substring(i + 1).trim()
        }.toMap()
        for (key in listOf("qqmusic_uin", "uin", "p_uin", "wxuin")) {
            val raw = map[key]?.removePrefix("o")?.removePrefix("0")?.trim().orEmpty()
            if (raw.isNotBlank() && raw != "0") return raw
        }
        return ""
    }

    data class LikedResult(val songs: List<Song>, val note: String = "")

    /** 把 Cookie 补齐成 QQ 接口认的样子：缺 qqmusic_key 就用 qm_keyst 顶上 */
    private fun enrichCookie(cookie: String, uin: String): String {
        val map = LinkedHashMap<String, String>()
        cookie.split(";").forEach { part ->
            val i = part.indexOf('=')
            if (i > 0) map[part.substring(0, i).trim()] = part.substring(i + 1).trim()
        }
        val key = map["qm_keyst"] ?: map["qqmusic_key"]
        if (!key.isNullOrBlank()) {
            if (map["qm_keyst"].isNullOrBlank()) map["qm_keyst"] = key
            if (map["qqmusic_key"].isNullOrBlank()) map["qqmusic_key"] = key
        }
        if (uin.isNotBlank()) {
            if (map["uin"].isNullOrBlank()) map["uin"] = "o0$uin"
            if (map["qqmusic_uin"].isNullOrBlank()) map["qqmusic_uin"] = uin
        }
        return map.entries.joinToString("; ") { it.key + "=" + it.value }
    }

    /** 登录态是否还活着：一次请求既拿歌，也顺便验证 Cookie */
    suspend fun qqLiked(context: Context, limit: Int = 200): LikedResult = withContext(Dispatchers.IO) {
        val cookie = WebAccountStore.cookie(context, WebAccount.QQ)
        if (cookie.isBlank()) return@withContext LikedResult(emptyList(), "还没有登录")
        val uin = cookieUin(cookie)
        if (uin.isBlank()) return@withContext LikedResult(emptyList(), "Cookie 里找不到 uin")

        val url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_playlist_cp.fcg" +
            "?id=201&format=json&newsong=0&uin=$uin&platform=yqq&hostUin=0&needNewCode=0"
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Referer", "https://y.qq.com/")
                .header("Cookie", enrichCookie(cookie, uin))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@withContext LikedResult(emptyList(), "接口返回空，HTTP ${resp.code}")
                val root = JSONObject(body)
                val loginCheck = root.optString("login_check")
                val code = root.optInt("code")
                val cd = root.optJSONObject("data")
                    ?.optJSONArray("cdlist")?.optJSONObject(0)
                if (cd == null) {
                    return@withContext LikedResult(
                        emptyList(),
                        "登录态没被认可（code=$code, login=$loginCheck），重扫一次"
                    )
                }
                val list = cd.optJSONArray("songlist") ?: return@withContext LikedResult(
                    emptyList(),
                    "歌单是空的（code=$code, login=$loginCheck）"
                )
                val songs = buildList {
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
                        val albumMid = o.optString("albummid")
                        add(
                            Song(
                                id = "qq_" + o.optString("songmid"),
                                name = name,
                                artist = artist,
                                album = o.optString("albumname"),
                                url = "",
                                pic = if (albumMid.isBlank()) "" else
                                    "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg",
                                source = SongSource.QQ
                            )
                        )
                    }
                }
                LikedResult(songs, if (songs.isEmpty()) "歌单 201 是空的" else "")
            }
        } catch (e: Exception) {
            Log.e(TAG, "QQ 我喜欢的读取失败", e)
            LikedResult(emptyList(), "请求失败：" + (e.message ?: e.javaClass.simpleName))
        }
    }
}