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

    /** 登录态是否还活着：一次请求既拿歌，也顺便验证 Cookie */
    suspend fun qqLiked(context: Context, limit: Int = 200): List<Song> = withContext(Dispatchers.IO) {
        val cookie = WebAccountStore.cookie(context, WebAccount.QQ)
        if (cookie.isBlank()) return@withContext emptyList()
        val uin = cookieUin(cookie)
        if (uin.isBlank()) return@withContext emptyList()

        val url = "https://c.y.qq.com/v8/fcg-bin/fcg_v8_playlist_cp.fcg" +
            "?id=201&format=json&newsong=0&uin=$uin&platform=yqq&hostUin=0&needNewCode=0"
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Referer", "https://y.qq.com/")
                .header("Cookie", cookie)
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@withContext emptyList()
                val cd = JSONObject(body).optJSONObject("data")
                    ?.optJSONArray("cdlist")?.optJSONObject(0)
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
            }
        } catch (e: Exception) {
            Log.e(TAG, "QQ 我喜欢的读取失败", e)
            emptyList()
        }
    }
}