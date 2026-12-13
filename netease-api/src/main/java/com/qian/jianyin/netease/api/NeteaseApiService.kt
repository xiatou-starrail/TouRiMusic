package com.qian.jianyin.netease.api

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import com.qian.jianyin.netease.NeteaseAlbumDetail
import com.qian.jianyin.netease.NeteaseAlbumSummary
import com.qian.jianyin.netease.NeteaseArtistDetail
import com.qian.jianyin.netease.NeteasePlaylistResult
import com.qian.jianyin.netease.NeteaseSongSearchResult
import com.qian.jianyin.netease.auth.validateAndSanitizeNeteaseCookies
import com.qian.jianyin.netease.data.auth.NeteaseCookieRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

object NeteaseApiService {
    private val client = NeteaseClient()
    private var cookieRepository: NeteaseCookieRepository? = null
    private var appContext: Context? = null
    private var pendingPhoneAuth: PendingPhoneAuth? = null

    private data class PendingPhoneAuth(
        val phone: String,
        val countryCode: String,
        val client: NeteasePhoneAuthClient,
        val createdAt: Long
    )

    fun init(context: Context) {
        appContext = context.applicationContext
        cookieRepository = NeteaseCookieRepository(appContext!!)
        // 初始化时加载保存的 cookies
        cookieRepository?.getCookiesOnce()?.takeIf { it.isNotEmpty() }?.let {
            client.setPersistedCookies(it)
        }
    }

    val isLoggedIn: Boolean
        get() = client.hasLogin()

    fun setCookies(cookies: Map<String, String>): Boolean {
        val sanitized = validateAndSanitizeNeteaseCookies(cookies).sanitizedCookies
        val ok = cookieRepository?.saveCookies(sanitized) ?: false
        if (ok) {
            client.setPersistedCookies(sanitized)
        } else {
            android.util.Log.w("NeteaseApi", "setCookies: 验证失败，未保存")
        }
        return ok
    }

    /**
     * 把浏览器里复制的 Cookie 头解析成键值表。
     * 兼容 `Cookie:` 前缀、换行分隔、值两端的引号。
     */
    fun parseCookieHeader(rawCookie: String): Map<String, String> {
        val normalized = rawCookie.trim()
            .removePrefix("Cookie:")
            .removePrefix("cookie:")
            .replace('\r', '\n')
        return normalized
            .split(';', '\n')
            .mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) return@mapNotNull null
                val key = part.substring(0, index).trim()
                val value = part.substring(index + 1).trim().removeSurrounding("\"")
                if (key.isBlank() || value.isBlank()) null else key to value
            }
            .toMap()
    }

    /**
     * 用临时客户端请求网易云账号接口，确认 MUSIC_U 仍然有效。
     * 只在保存前调用；不会污染当前登录态。
     */
    fun validateCookies(cookies: Map<String, String>): Boolean {
        val sanitized = validateAndSanitizeNeteaseCookies(cookies).sanitizedCookies
        if (sanitized["MUSIC_U"].isNullOrBlank()) return false
        return runCatching {
            val probe = NeteaseClient()
            probe.setPersistedCookies(sanitized)
            val root = JSONObject(probe.getCurrentUserAccount())
            val profile = root.optJSONObject("profile")
            root.optInt("code", -1) == 200 && (profile?.optLong("userId", 0L) ?: 0L) > 0L
        }.getOrElse { error ->
            android.util.Log.w("NeteaseApi", "Cookie 验证失败: ${error.message}")
            false
        }
    }

    /** 手动 Cookie 登录：先联网校验，再写入加密存储。 */
    suspend fun loginByCookie(rawCookie: String): Boolean = withContext(Dispatchers.IO) {
        val cookies = parseCookieHeader(rawCookie)
        if (!validateCookies(cookies)) return@withContext false
        setCookies(cookies)
    }

    /** 发送短信验证码；成功返回 null，失败返回可展示的错误文案。 */
    suspend fun sendLoginCode(phone: String, countryCode: String = "86"): String? =
        withContext(Dispatchers.IO) {
            val authClient = NeteasePhoneAuthClient()
            runCatching { authClient.sendCode(phone, countryCode) }.fold(
                onSuccess = {
                    pendingPhoneAuth = PendingPhoneAuth(
                        phone = phone,
                        countryCode = countryCode,
                        client = authClient,
                        createdAt = System.currentTimeMillis()
                    )
                    null
                },
                onFailure = { error ->
                    android.util.Log.w("NeteaseApi", "发送验证码失败: ${error.message}")
                    error.message ?: "验证码发送失败"
                }
            )
        }

    /** 手机号 + 短信验证码登录。验证码有效期按 10 分钟复用发送时的会话。 */
    suspend fun loginByPhoneCode(
        phone: String,
        code: String,
        countryCode: String = "86"
    ): Boolean = withContext(Dispatchers.IO) {
        val pending = pendingPhoneAuth
        val authClient = pending
            ?.takeIf {
                it.phone == phone &&
                    it.countryCode == countryCode &&
                    System.currentTimeMillis() - it.createdAt <= 10 * 60 * 1000L
            }
            ?.client
            ?: NeteasePhoneAuthClient()
        val cookies = runCatching { authClient.login(phone, code, countryCode) }
            .getOrElse { error ->
                android.util.Log.w("NeteaseApi", "验证码登录失败: ${error.message}")
                return@withContext false
            }
        if (!validateCookies(cookies)) return@withContext false
        val ok = setCookies(cookies)
        if (ok) pendingPhoneAuth = null
        ok
    }

    fun getCookies(): Map<String, String> {
        return cookieRepository?.getCookiesOnce() ?: client.getCookies()
    }

    fun logout() {
        client.logout()
        cookieRepository?.clear()
    }

    suspend fun searchSongs(keyword: String, limit: Int = 30, offset: Int = 0): List<NeteaseSongSearchResult> = withContext(Dispatchers.IO) {
        val response = client.searchSongs(keyword, limit, offset, usePersistedCookies = isLoggedIn)
        parseSearchResult(response)
    }

    private fun parseSearchResult(response: String): List<NeteaseSongSearchResult> {
        val songs = mutableListOf<NeteaseSongSearchResult>()
        try {
            val root = JSONObject(response)
            val result = root.optJSONObject("result") ?: return songs
            val songList = result.optJSONArray("songs") ?: return songs

            for (i in 0 until songList.length()) {
                val songJson = songList.optJSONObject(i) ?: continue
                val id = songJson.optString("id", "")
                val name = songJson.optString("name", "未知歌曲").cleanNullText().ifBlank { "未知歌曲" }

                val artistsArray = songJson.optJSONArray("ar")
                val artist = parseArtists(artistsArray).joinToString("/")
                val artistId = artistsArray?.optJSONObject(0)?.optString("id", "").orEmpty()

                val album = songJson.optJSONObject("al")
                val albumName = (album?.optString("name", "") ?: "").cleanNullText()
                val albumId = album?.optString("id", "") ?: ""
                val picUrl = (album?.optString("picUrl", "") ?: "").cleanNullText()

                val durationMs = songJson.optLong("dt", 0)

                songs.add(NeteaseSongSearchResult(
                    id = id,
                    name = name,
                    artist = artist,
                    artistId = artistId,
                    album = albumName,
                    albumId = albumId,
                    duration = durationMs,
                    picUrl = picUrl
                ))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return songs
    }

    /**
     * 网易云的简介偶尔是 JSON 字符串（形如 {"id":..,"text":"..."}），
     * 直接展示会露出花括号和字段名，这里取正文
     */
    private fun cleanDescription(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        // 空值、"null" 字面量都视为没有简介
        if (text.isEmpty() || text.equals("null", ignoreCase = true)) return null
        if (text.startsWith("{")) {
            val parsed = runCatching {
                val obj = JSONObject(text)
                obj.optString("text").ifBlank { obj.optString("content") }.ifBlank { obj.optString("description") }
            }.getOrNull()
            // 是 JSON 但没有正文：宁可留空，也不要把字段名摊在界面上
            return parsed?.trim()?.takeIf { it.isNotBlank() }
        }
        if (text.startsWith("\"")) {
            runCatching {
                val quoted = JSONArray("[$text]").optString(0)
                if (quoted.isNotBlank()) return quoted.trim()
            }
        }
        return text
    }

    /**
     * 取文本字段：网易云同一字段有时给字符串，有时给对象（对象里通常有 name）
     */
    private fun pickText(value: Any?, vararg keys: String = arrayOf("name", "text")): String = when (value) {
        is String -> value.cleanNullText()
        is JSONObject -> keys.firstNotNullOfOrNull { key ->
            value.optString(key, "").cleanNullText().takeIf { it.isNotBlank() }
        }.orEmpty()
        else -> ""
    }

    /** 网易云把 JSON null 读成字面量 "null"，这类值按空串处理 */
    private fun String.cleanNullText(): String =
        if (equals("null", ignoreCase = true)) "" else this

    private fun parseArtists(artistsArray: JSONArray?): List<String> {
        if (artistsArray == null) return emptyList()
        val artists = mutableListOf<String>()
        for (i in 0 until artistsArray.length()) {
            val artist = artistsArray.optJSONObject(i)
            artist?.optString("name")?.cleanNullText()?.takeIf { it.isNotBlank() }?.let { artists.add(it) }
        }
        return artists
    }

    suspend fun getSongDetail(songId: String): NeteaseSongSearchResult? = withContext(Dispatchers.IO) {
        try {
            val response = client.getSongDetail(listOf(songId.toLong()))
            parseSongDetail(response, songId)
        } catch (e: Exception) {
            android.util.Log.e("NeteaseApi", "artistDetail failed: ${e.message}", e)
            null
        }
    }

    private fun parseSongDetail(response: String, songId: String): NeteaseSongSearchResult? {
        try {
            val root = JSONObject(response)
            val songs = root.optJSONArray("songs") ?: return null
            if (songs.length() == 0) return null

            val songJson = songs.optJSONObject(0) ?: return null
            val id = songJson.optString("id", songId)
            val name = songJson.optString("name", "未知歌曲").cleanNullText().ifBlank { "未知歌曲" }

            val artistsArray = songJson.optJSONArray("ar")
            val artist = parseArtists(artistsArray).joinToString("/")
            val artistId = artistsArray?.optJSONObject(0)?.optString("id", "").orEmpty()

            // song/detail 返回的是 al，不是 album；两种键都认，否则专辑 id 会丢
            val album = songJson.optJSONObject("al") ?: songJson.optJSONObject("album")
            val albumName = (album?.optString("name", "") ?: "").cleanNullText()
            val albumId = album?.optString("id", "") ?: ""
            val picUrl = album?.optString("picUrl", "") ?: album?.optString("blurPicUrl", "") ?: ""

            val durationMs = songJson.optLong("dt", 0)

            return NeteaseSongSearchResult(
                id = id,
                name = name,
                artist = artist,
                artistId = artistId,
                album = albumName,
                albumId = albumId,
                duration = durationMs,
                picUrl = picUrl
            )
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }

    // 音质降级链：从高到低
    private val QUALITY_FALLBACK_ORDER = listOf(
        "jymaster", "sky", "jyeffect", "hires", "lossless", "exhigh", "standard"
    )

    /**
     * 获取播放 URL，自动从首选音质向下降级尝试。
     * @param qualityLevel 首选音质，如 "exhigh"、"lossless" 等
     */
    suspend fun getSongUrl(songId: String, qualityLevel: String = "exhigh"): PlaybackUrlInfo = withContext(Dispatchers.IO) {
        val candidates = buildQualityCandidates(qualityLevel)
        for ((index, quality) in candidates.withIndex()) {
            try {
                android.util.Log.d("NeteaseApi", "getSongUrl: songId=$songId, trying quality=$quality")
                val response = client.getSongDownloadUrl(songId.toLong(), quality)
                val playbackInfo = parsePlaybackUrlInfo(response)
                if (playbackInfo.url != null) {
                    if (index > 0) {
                        android.util.Log.w("NeteaseApi", "getSongUrl: 音质降级 $qualityLevel -> $quality")
                    }
                    return@withContext playbackInfo
                }
                // 需要登录，不重试
                if (isRequiresLogin(response)) break
            } catch (e: Exception) {
                android.util.Log.e("NeteaseApi", "getSongUrl: quality=$quality 请求异常", e)
            }
        }
        android.util.Log.e("NeteaseApi", "getSongUrl: 所有音质均不可用")
        PlaybackUrlInfo(null)
    }

    data class DownloadUrlInfo(
        val url: String,
        val type: String
    )

    data class PlaybackUrlInfo(
        val url: String?,
        val isPreview: Boolean = false
    )

    suspend fun getSongDownloadUrl(songId: String, level: String = "lossless"): DownloadUrlInfo? = withContext(Dispatchers.IO) {
        try {
            android.util.Log.d("NeteaseApi", "getSongDownloadUrl: songId=$songId, level=$level")
            val response = client.getSongDownloadUrl(songId.toLong(), level)
            android.util.Log.d("NeteaseApi", "getSongDownloadUrl: 响应长度=${response.length}")
            parseDownloadUrl(response)
        } catch (e: Exception) {
            android.util.Log.e("NeteaseApi", "getSongDownloadUrl: 请求异常", e)
            e.printStackTrace()
            null
        }
    }

    private fun buildQualityCandidates(preferredQuality: String): List<String> {
        val normalized = preferredQuality.trim().lowercase().ifBlank { "exhigh" }
        val idx = QUALITY_FALLBACK_ORDER.indexOf(normalized)
        return if (idx >= 0) {
            QUALITY_FALLBACK_ORDER.drop(idx)
        } else {
            listOf(normalized, "exhigh", "standard").distinct()
        }
    }

    /** 从播放响应中提取 URL，处理 JSONObject.NULL 等情况 */
    private fun parsePlaybackUrl(rawResponse: String): String? {
        return parsePlaybackUrlInfo(rawResponse).url
    }

    /** 从播放响应中提取 URL 和试听标记，参考 NeriPlayer 实现 */
    private fun parsePlaybackUrlInfo(rawResponse: String): PlaybackUrlInfo {
        return try {
            val root = JSONObject(rawResponse)
            when (root.optInt("code", -1)) {
                200 -> {
                    val data = extractDataObject(root) ?: return PlaybackUrlInfo(null)
                    val url = optCleanString(data, "url") ?: return PlaybackUrlInfo(null)
                    val isPreview = isPreviewClip(data)
                    android.util.Log.d("NeteaseApi", "parsePlaybackUrlInfo: url=$url, isPreview=$isPreview")
                    PlaybackUrlInfo(url, isPreview)
                }
                else -> PlaybackUrlInfo(null)
            }
        } catch (e: Exception) {
            android.util.Log.e("NeteaseApi", "parsePlaybackUrlInfo: 解析异常", e)
            PlaybackUrlInfo(null)
        }
    }

    /** 判断是否为试听片段 */
    private fun isPreviewClip(data: JSONObject): Boolean {
        val freeTrialInfo = data.opt("freeTrialInfo")
        return freeTrialInfo != null && freeTrialInfo != JSONObject.NULL
    }

    private fun isRequiresLogin(rawResponse: String): Boolean {
        return try {
            JSONObject(rawResponse).optInt("code", -1) == 301
        } catch (_: Exception) {
            false
        }
    }

    private fun extractDataObject(root: JSONObject): JSONObject? {
        return when (val data = root.opt("data")) {
            is JSONObject -> data
            is JSONArray -> data.optJSONObject(0)
            else -> null
        }
    }

    private fun optCleanString(obj: JSONObject, key: String): String? {
        return when (val raw = obj.opt(key)) {
            null, JSONObject.NULL -> null
            is String -> raw.trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            else -> raw.toString().trim().takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        }
    }

    private fun parseDownloadUrl(response: String): DownloadUrlInfo? {
        try {
            val root = JSONObject(response)
            if (root.optInt("code", -1) != 200) return null
            val data = extractDataObject(root) ?: return null
            val url = optCleanString(data, "url") ?: return null
            val type = optCleanString(data, "type") ?: "mp3"
            return DownloadUrlInfo(url = url, type = type)
        } catch (e: Exception) {
            android.util.Log.e("NeteaseApi", "parseDownloadUrl: 解析异常", e)
            return null
        }
    }

    suspend fun getLyric(songId: String): String? = withContext(Dispatchers.IO) {
        try {
            val response = client.getLyricNew(songId.toLong())
            parseLyric(response)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** 返回原始 JSON 响应，供调用方自行提取 yrc/lrc/ytlrc */
    suspend fun getLyricRaw(songId: String): String = withContext(Dispatchers.IO) {
        client.getLyricNew(songId.toLong())
    }

    private val legacyLrcTimestampRegex = Regex("""\[(\d{1,2}):(\d{2}):(\d{2,3})]""")

    private fun normalizeLegacyLrcTimestamps(content: String): String {
        if (content.isEmpty()) return content
        return legacyLrcTimestampRegex.replace(content) { match ->
            val minutes = match.groupValues[1].padStart(2, '0')
            val seconds = match.groupValues[2]
            val fraction = match.groupValues[3]
            "[$minutes:$seconds.$fraction]"
        }
    }

    private fun parseLyric(response: String): String? {
        try {
            val root = JSONObject(response)
            val yrc = root.optJSONObject("yrc")?.optString("lyric")
            if (!yrc.isNullOrBlank()) return yrc
            val lrc = root.optJSONObject("lrc")?.optString("lyric")
            return if (!lrc.isNullOrBlank()) normalizeLegacyLrcTimestamps(lrc) else null
        } catch (e: Exception) {
            e.printStackTrace()
            return null
        }
    }

    /**
     * 专辑详情：走 MeloX 同一条 eapi 路径（/eapi/v1/album/{id}）
     * @param albumId 专辑 id
     * @return 专辑元数据与曲目，失败返回 null
     */
    /**
     * 歌曲的全部歌手（id + 名字）
     * 用于「前往歌手」在多歌手歌曲上提供选择
     * @param songId 歌曲 id
     */
    suspend fun getSongArtists(songId: String): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        if (songId.isBlank()) return@withContext emptyList()
        try {
            val raw = client.getSongDetail(listOf(songId.toLong()))
            val songs = JSONObject(raw).optJSONArray("songs") ?: return@withContext emptyList()
            val song = songs.optJSONObject(0) ?: return@withContext emptyList()
            val artists = song.optJSONArray("ar") ?: song.optJSONArray("artists") ?: return@withContext emptyList()
            buildList {
                for (i in 0 until artists.length()) {
                    val item = artists.optJSONObject(i) ?: continue
                    val id = item.optString("id", "")
                    val name = item.optString("name", "")
                    if (id.isNotBlank() && name.isNotBlank()) add(id to name)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("NeteaseApi", "songArtists failed: ${e.message}", e)
            emptyList()
        }
    }

    suspend fun getAlbumDetail(albumId: String): NeteaseAlbumDetail? = withContext(Dispatchers.IO) {
        if (albumId.isBlank()) return@withContext null
        try {
            val response = client.callEApi("/v1/album/$albumId", emptyMap(), usePersistedCookies = isLoggedIn)
            android.util.Log.d("NeteaseApi", "albumDetail id=$albumId raw: ${response.take(200)}")
            val root = JSONObject(response)
            if (root.optInt("code", 200) !in 200..299) return@withContext null
            val album = root.optJSONObject("album") ?: return@withContext null
            val songsArr = root.optJSONArray("songs")
            val songs = buildList {
                if (songsArr != null) {
                    for (i in 0 until songsArr.length()) {
                        songsArr.optJSONObject(i)?.let { parseSongFromJson(it) }?.let { add(it) }
                    }
                }
            }
            val artistObj = album.optJSONArray("artists")?.optJSONObject(0) ?: album.optJSONObject("artist")
            val artistRaw = album.opt("artist")
            NeteaseAlbumDetail(
                id = album.optString("id", albumId),
                name = pickText(album.opt("name")),
                picUrl = pickText(album.opt("picUrl")).ifBlank { pickText(album.opt("blurPicUrl")) },
                artist = pickText(artistRaw).ifBlank { pickText(artistObj) },
                artistId = pickText(artistRaw, "id").ifBlank { pickText(artistObj, "id") },
                description = cleanDescription(album.optString("description", ""))
                    ?: cleanDescription(album.optString("briefDesc", "")),
                publishTime = album.optLong("publishTime", 0L),
                songs = songs,
                company = album.optString("company", ""),
                type = album.optString("type", "")
            )
        } catch (e: Exception) {
            android.util.Log.e("NeteaseApi", "albumDetail failed: ${e.message}", e)
            null
        }
    }

    /**
     * 歌手详情：走 MeloX 同一条 eapi 路径（/eapi/v1/artist/{id}）
     * @param artistId 歌手 id
     * @return 歌手元数据与热门歌曲，失败返回 null
     */
    suspend fun getArtistDetail(artistId: String): NeteaseArtistDetail? = withContext(Dispatchers.IO) {
        if (artistId.isBlank()) return@withContext null
        try {
            val response = client.callEApi("/v1/artist/$artistId", emptyMap(), usePersistedCookies = isLoggedIn)
            android.util.Log.d("NeteaseApi", "artistDetail id=$artistId raw: ${response.take(200)}")
            val root = JSONObject(response)
            if (root.optInt("code", 200) !in 200..299) return@withContext null
            val artist = root.optJSONObject("artist") ?: return@withContext null
            val hotArr = root.optJSONArray("hotSongs")
            val hotSongs = buildList {
                if (hotArr != null) {
                    for (i in 0 until hotArr.length()) {
                        hotArr.optJSONObject(i)?.let { parseSongFromJson(it) }?.let { add(it) }
                    }
                }
            }
            val aliasArray = artist.optJSONArray("alias")
            val alias = if (aliasArray != null && aliasArray.length() > 0) {
                buildList { for (i in 0 until aliasArray.length()) aliasArray.optString(i).takeIf { it.isNotBlank() }?.let { add(it) } }
                    .joinToString(" / ")
                    .takeIf { it.isNotBlank() }
            } else null
            // 作品列表单独一条请求（与 MeloX 的 /api/artist/albums/{id} 一致）
            val albums = runCatching {
                val albumsRaw = client.callEApi(
                    "/artist/albums/$artistId",
                    mapOf("limit" to 100, "offset" to 0, "total" to true),
                    usePersistedCookies = isLoggedIn
                )
                val albumsJson = JSONObject(albumsRaw).optJSONArray("hotAlbums") ?: JSONArray()
                buildList {
                    for (i in 0 until albumsJson.length()) {
                        val item = albumsJson.optJSONObject(i) ?: continue
                        val albumItemId = item.optString("id", "")
                        if (albumItemId.isBlank()) continue
                        val albumArtists = item.optJSONArray("artists") ?: item.optJSONArray("ar")
                        val albumArtist = buildList {
                            if (albumArtists != null) {
                                for (k in 0 until albumArtists.length()) {
                                    albumArtists.optJSONObject(k)?.optString("name", "")
                                        ?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }
                            }
                        }.joinToString(" / ").ifBlank {
                            item.optJSONObject("artist")?.optString("name", "").orEmpty()
                        }
                        add(
                            NeteaseAlbumSummary(
                                id = albumItemId,
                                name = item.optString("name", "").ifBlank { "未命名专辑" },
                                picUrl = item.optString("picUrl", "")
                                    .ifBlank { item.optString("blurPicUrl", "") },
                                artist = albumArtist,
                                type = item.optString("type", ""),
                                publishTime = item.optLong("publishTime", 0L)
                            )
                        )
                    }
                }
            }.getOrElse {
                android.util.Log.e("NeteaseApi", "artistAlbums failed: ${it.message}", it)
                emptyList()
            }
            NeteaseArtistDetail(
                id = artist.optString("id", artistId),
                name = artist.optString("name", ""),
                picUrl = artist.optString("picUrl", "").ifBlank { artist.optString("img1v1Url", "") },
                alias = alias,
                description = cleanDescription(artist.optString("briefDesc", ""))
                    ?: cleanDescription(artist.optString("description", "")),
                musicSize = artist.optInt("musicSize", 0),
                albumSize = artist.optInt("albumSize", albums.size),
                hotSongs = hotSongs,
                albums = albums
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun getPlaylistDetail(playlistId: String): List<NeteaseSongSearchResult> = withContext(Dispatchers.IO) {
        try {
            val response = client.getPlaylistDetail(playlistId.toLong())
            val root = JSONObject(response)
            val code = root.optInt("code", -1)
            if (code != 200) return@withContext emptyList()

            val playlist = root.optJSONObject("playlist") ?: return@withContext emptyList()

            // 1. 优先从 playlist.tracks 解析（已含封面、歌手等完整信息）
            val trackMap = mutableMapOf<Long, NeteaseSongSearchResult>()
            val tracksArr = playlist.optJSONArray("tracks")
            if (tracksArr != null) {
                for (i in 0 until tracksArr.length()) {
                    val t = tracksArr.optJSONObject(i) ?: continue
                    parseSongFromJson(t)?.let { trackMap[it.id.toLong()] = it }
                }
            }

            // 2. 获取完整 trackIds 列表（保持歌单曲序）
            val trackIds = mutableListOf<Long>()
            val trackIdsArr = playlist.optJSONArray("trackIds")
            if (trackIdsArr != null) {
                for (i in 0 until trackIdsArr.length()) {
                    val id = trackIdsArr.optJSONObject(i)?.optLong("id", 0L) ?: 0L
                    if (id != 0L) trackIds.add(id)
                }
            }
            if (trackIds.isEmpty()) return@withContext emptyList()

            // 3. 补缺：tracks 中缺失的 ID，分批通过 getSongDetail 获取（每批 300）
            val missingIds = trackIds.filterNot { trackMap.containsKey(it) }
            if (missingIds.isNotEmpty()) {
                missingIds.chunked(100).forEach { batch ->
                    try {
                        val detailResp = client.getSongDetail(batch)
                        parseSongDetailArray(detailResp)?.forEach { song ->
                            trackMap[song.id.toLong()] = song
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }

            // 4. 按 trackIds 原始顺序输出
            trackIds.mapNotNull { trackMap[it] }
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    /**
     * 当前账号「我喜欢的音乐」的全部歌曲。
     *
     * 与 MeloX 同一条路径：先 `/api/song/like/get` 取收藏 id（账号自己的收藏关系），
     * 再用 song/detail 批量补详情。song/detail 单批超过 100 首会被服务端静默截断，
     * 所以按 100 分批（不是 300）。
     *
     * @param userId 当前登录账号 uid，传 0 时取当前账号
     * @param fallbackPlaylistId like/get 拿不到 id 时回读该歌单详情兜底
     */
    suspend fun getLikedSongs(
        userId: Long = 0L,
        fallbackPlaylistId: String? = null
    ): List<NeteaseSongSearchResult> = withContext(Dispatchers.IO) {
        val uid = if (userId > 0L) userId else getCurrentUserId()
        if (uid <= 0L) return@withContext emptyList()

        val ids = try {
            client.getLikedSongIds(uid)
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
        if (ids.isEmpty()) {
            // like 关系取不到（或账号收藏为空）时回读歌单本体
            return@withContext fallbackPlaylistId?.let { getPlaylistDetail(it) } ?: emptyList()
        }

        // 每批 100（服务端单批上限），最多 3 批同时等待：请求总数不变，只是把串行的
        // 网络等待重叠起来，避免几千首收藏要等几十个来回。
        val limited = Semaphore(3)
        val batches = ids.chunked(100)
        val results = coroutineScope {
            batches.map { batch ->
                async {
                    limited.withPermit {
                        runCatching {
                            parseSongDetailArray(client.getSongDetail(batch)) ?: emptyList()
                        }.getOrDefault(emptyList())
                    }
                }
            }.awaitAll()
        }
        val byId = LinkedHashMap<Long, NeteaseSongSearchResult>()
        results.forEach { list -> list.forEach { song -> byId[song.id.toLong()] = song } }
        ids.mapNotNull { byId[it] }
    }

    /**
     * 个人每日推荐（与 MeloX 一致：eapi `/api/v3/discovery/recommend/songs`）。
     * 需要网易云登录态，未登录直接抛错，由调用方决定是否展示登录引导。
     */
    suspend fun getDailyRecommendSongs(limit: Int = 30): List<NeteaseSongSearchResult> = withContext(Dispatchers.IO) {
        if (!isLoggedIn) throw IOException("请先登录网易云账号")
        val response = client.getDailyRecommendSongs(limit)
        parseDailyRecommend(response, limit)
    }

    private fun parseDailyRecommend(response: String, limit: Int): List<NeteaseSongSearchResult> {
        val songs = mutableListOf<NeteaseSongSearchResult>()
        try {
            val root = JSONObject(response)
            val code = root.optInt("code", -1)
            if (code != 200) {
                val message = root.optString("message")
                    .ifBlank { root.optString("msg") }
                    .ifBlank { "网易云返回错误码 $code" }
                throw IOException(message)
            }
            val data = root.optJSONObject("data")
            val array = data?.optJSONArray("dailySongs")
                ?: root.optJSONArray("recommend")
                ?: root.optJSONArray("songs")
                ?: JSONArray()

            for (i in 0 until array.length()) {
                val songJson = array.optJSONObject(i) ?: continue
                parseSongFromJson(songJson)?.let { songs.add(it) }
                if (songs.size >= limit) break
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("NeteaseApi", "parseDailyRecommend: 解析异常", e)
        }
        if (songs.isEmpty()) throw IOException("网易云没有返回每日推荐歌曲")
        return songs
    }

    /**
     * 雷达歌单（时光雷达 / 新歌雷达 / 私人雷达…）。
     *
     * 网易云把这一组雷达作为首页的一个 block 下发（与 MeloX 的
     * `radarPlaylists` 同源：blockCode = HOMEPAGE_BLOCK_MGC_PLAYLIST 或标题含「雷达」）。
     * 拿不到 block 时退回推荐歌单里按名称筛选。返回的是歌单，点进去再看歌曲。
     */
    suspend fun getRadarPlaylists(limit: Int = 10): List<NeteasePlaylistResult> = withContext(Dispatchers.IO) {
        if (!isLoggedIn) throw IOException("请先登录网易云账号")

        val fromBlock = runCatching { parseRadarPlaylists(client.getHomepageBlock()) }
            .getOrDefault(emptyList())
        if (fromBlock.isNotEmpty()) return@withContext fromBlock.take(limit)

        val fallback = getRecommendedPlaylists(RADAR_PLAYLIST_SCAN).filter { it.name.contains("雷达") }
        if (fallback.isEmpty()) throw IOException("当前账号没有可用的雷达歌单")
        fallback.take(limit)
    }

    private fun parseRadarPlaylists(raw: String): List<NeteasePlaylistResult> {
        val root = JSONObject(raw)
        val blocks = root.optJSONObject("data")?.optJSONArray("blocks") ?: return emptyList()
        val result = mutableListOf<NeteasePlaylistResult>()
        for (i in 0 until blocks.length()) {
            val block = blocks.optJSONObject(i) ?: continue
            val code = block.optString("blockCode").uppercase()
            val title = blockTitle(block)
            val isRadarBlock = code == "HOMEPAGE_BLOCK_MGC_PLAYLIST" || title.contains("雷达")
            if (!isRadarBlock) continue

            for (resource in blockResources(block)) {
                val type = resource.optString("resourceType").lowercase()
                if (type != "list" && type != "playlist") continue
                val id = resourceIdOf(resource) ?: continue
                val ui = resource.optJSONObject("uiElement")
                val name = ui?.optJSONObject("mainTitle")?.optString("title").orEmpty()
                if (name.isBlank()) continue
                result.add(
                    NeteasePlaylistResult(
                        id = id.toString(),
                        name = name,
                        picUrl = ui?.optJSONObject("image")?.optString("imageUrl").orEmpty(),
                        trackCount = resource.optJSONObject("resourceExtInfo")?.optInt("trackCount", 0) ?: 0,
                        creatorNickname = ui?.optJSONObject("subTitle")?.optString("title")
                    )
                )
            }
            if (result.isNotEmpty()) break
        }
        return result.distinctBy { it.id }
    }

    private fun blockResources(block: JSONObject): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        block.optJSONArray("resources")?.let { direct ->
            for (i in 0 until direct.length()) direct.optJSONObject(i)?.let(out::add)
        }
        block.optJSONArray("creatives")?.let { creatives ->
            for (c in 0 until creatives.length()) {
                val list = creatives.optJSONObject(c)?.optJSONArray("resources") ?: continue
                for (i in 0 until list.length()) list.optJSONObject(i)?.let(out::add)
            }
        }
        return out
    }

    private fun blockTitle(block: JSONObject): String {
        val ui = block.optJSONObject("uiElement")
        val direct = ui?.optJSONObject("subTitle")?.optString("title").orEmpty()
            .ifBlank { ui?.optJSONObject("mainTitle")?.optString("title").orEmpty() }
        if (direct.isNotBlank()) return direct.filterNot(Char::isWhitespace)
        val creatives = block.optJSONArray("creatives") ?: return ""
        for (i in 0 until creatives.length()) {
            val title = creatives.optJSONObject(i)
                ?.optJSONObject("uiElement")
                ?.optJSONObject("mainTitle")
                ?.optString("title")
                .orEmpty()
            if (title.isNotBlank()) return title.filterNot(Char::isWhitespace)
        }
        return ""
    }

    private fun resourceIdOf(resource: JSONObject): Long? = when (val raw = resource.opt("resourceId")) {
        is Number -> raw.toLong().takeIf { it > 0L }
        is String -> raw.toLongOrNull()?.takeIf { it > 0L }
        else -> null
    }

    /**
     * 私人雷达（单份歌单）。雷达区块拿不到时，可作为兜底的单歌单读取入口。
     */
    suspend fun getPrivateRadarSongs(limit: Int = 30): List<NeteaseSongSearchResult> = withContext(Dispatchers.IO) {
        if (!isLoggedIn) throw IOException("请先登录网易云账号")

        val radar = getRadarPlaylists(1).firstOrNull()
        val radarId = radar?.id
            ?: client.findRadarPlaylistId(client.getCurrentUserId())?.toString()
            ?: throw IOException("当前账号没有可用的私人雷达")

        getPlaylistDetail(radarId).take(limit)
    }

    private const val RADAR_PLAYLIST_SCAN = 60

    /** 从单个歌曲 JSON 解析 NeteaseSongSearchResult */
    private fun parseSongFromJson(t: JSONObject): NeteaseSongSearchResult? {
        val id = t.optString("id", "")
        val name = t.optString("name", "").cleanNullText()
        if (id.isBlank() || name.isBlank()) return null

        val artistsArray = t.optJSONArray("ar") ?: t.optJSONArray("artists")
        val artist = parseArtists(artistsArray).joinToString("/")
        val artistId = artistsArray?.optJSONObject(0)?.optString("id", "").orEmpty()
        val album = t.optJSONObject("al") ?: t.optJSONObject("album")
        val albumName = (album?.optString("name", "") ?: "").cleanNullText()
        val albumId = album?.optString("id", "") ?: ""
        val picUrl = (album?.optString("picUrl", "") ?: "").cleanNullText()
        val durationMs = t.optLong("dt", 0)

        return NeteaseSongSearchResult(
            id = id,
            name = name,
            artist = artist,
            artistId = artistId,
            album = albumName,
            albumId = albumId,
            duration = durationMs,
            picUrl = picUrl
        )
    }

    /** 从 getSongDetail 响应解析歌曲列表 */
    private fun parseSongDetailArray(raw: String): List<NeteaseSongSearchResult>? {
        return try {
            val root = JSONObject(raw)
            val code = root.optInt("code", -1)
            if (code != 200) return null
            val songs = root.optJSONArray("songs") ?: return null
            val out = mutableListOf<NeteaseSongSearchResult>()
            for (i in 0 until songs.length()) {
                val t = songs.optJSONObject(i) ?: continue
                parseSongFromJson(t)?.let { out.add(it) }
            }
            out
        } catch (e: Exception) {
            null
        }
    }

    suspend fun getRecommendedPlaylists(limit: Int = 30): List<NeteasePlaylistResult> = withContext(Dispatchers.IO) {
        val playlists = mutableListOf<NeteasePlaylistResult>()
        try {
            val response = client.getRecommendedPlaylists(limit)
            val root = JSONObject(response)
            val result = root.optJSONArray("result") ?: return@withContext playlists

            for (i in 0 until result.length()) {
                val pl = result.optJSONObject(i) ?: continue
                playlists.add(NeteasePlaylistResult(
                    id = pl.optString("id", ""),
                    name = pl.optString("name", ""),
                    picUrl = pl.optString("picUrl", ""),
                    trackCount = pl.optInt("trackCount", 0),
                    creatorNickname = pl.optJSONObject("creator")?.optString("nickname", null)
                ))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return@withContext playlists
    }

    /**
     * 发现页的分类歌单（与 MeloX 的 `explorePlaylists` 同一份路由）。
     *
     * 四种走法：
     * - `推荐歌单`：`/weapi/personalized/playlist`，登录过就带个性化，没登录是公共热门；
     * - `排行榜`：`/eapi/api/toplist`，每个榜单本身是一份歌单，点进去看歌曲；
     * - `精品歌单`：`/eapi/api/playlist/highquality/list`，按收藏时间倒序；
     * - 其余（华语 / 欧美 / 流行 …）：`/eapi/api/playlist/list`，`cat` 原样传中文，`order=hot`。
     *
     * @param category 分类名，中文原样传给网易云
     * @param limit 一次要多少张；发现页是网格，60 张够滚两屏
     */
    suspend fun getExplorePlaylists(category: String, limit: Int = 60): List<NeteasePlaylistResult> =
        withContext(Dispatchers.IO) {
            val raw: String = when (category) {
                "推荐歌单" -> client.getRecommendedPlaylists(limit, usePersistedCookies = isLoggedIn)
                "排行榜" -> client.getToplists()
                "精品歌单" -> client.getHighQualityPlaylists(limit)
                else -> client.getCategoryPlaylists(category, limit)
            }
            parseDiscoverPlaylists(raw, category)
        }

    /** 发现页三种返回结构：个性化是 `result`，排行榜是 `list`，其余是 `playlists` */
    private fun parseDiscoverPlaylists(raw: String, category: String): List<NeteasePlaylistResult> {
        val root = JSONObject(raw)
        val array = when (category) {
            "推荐歌单" -> root.optJSONArray("result")
            "排行榜" -> root.optJSONArray("list")
            else -> root.optJSONArray("playlists")
        } ?: return emptyList()

        val out = mutableListOf<NeteasePlaylistResult>()
        for (i in 0 until array.length()) {
            val pl = array.optJSONObject(i) ?: continue
            val id = pl.optString("id", "").ifBlank { pl.optString("playlistId", "") }
            val name = pl.optString("name", "").cleanNullText()
            if (id.isBlank() || name.isBlank()) continue
            out.add(
                NeteasePlaylistResult(
                    id = id,
                    name = name,
                    // 排行榜下发的封面字段叫 coverImgUrl，其余两种都是 picUrl
                    picUrl = pl.optString("picUrl", "")
                        .ifBlank { pl.optString("coverImgUrl", "") }
                        .cleanNullText(),
                    trackCount = pl.optInt("trackCount", 0),
                    creatorNickname = (pl.optJSONObject("creator")
                        ?.optString("nickname")
                        ?: pl.optJSONObject("creator")?.optString("userName"))?.cleanNullText(),
                    creatorId = pl.optJSONObject("creator")?.optLong("userId", -1L) ?: -1L,
                    playCount = pl.optLong("playCount", 0L),
                    description = (pl.optString("copywriter", "").ifBlank {
                        pl.optString("description", "")
                    }).cleanNullText(),
                    updateFrequency = pl.optString("updateFrequency", "").cleanNullText()
                )
            )
        }
        return out.distinctBy { it.id }
    }

    /** 把歌曲加入网易云歌单（仅自己的歌单可写） */    suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>): Boolean =
        withContext(Dispatchers.IO) { mutatePlaylistTracks(playlistId, songIds, "add") }

    /** 从网易云歌单移除歌曲（仅自己的歌单可写） */
    suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>): Boolean =
        withContext(Dispatchers.IO) { mutatePlaylistTracks(playlistId, songIds, "del") }

    private fun mutatePlaylistTracks(playlistId: Long, songIds: List<Long>, op: String): Boolean {
        if (playlistId <= 0L || songIds.isEmpty() || !isLoggedIn) return false
        return try {
            val raw = client.manipulatePlaylistTracks(playlistId, songIds, op)
            val code = JSONObject(raw).optInt("code", -1)
            if (code != 200) {
                android.util.Log.w("NeteaseApi", "playlist $op 失败 code=$code raw=$raw")
            }
            code == 200
        } catch (e: Exception) {
            android.util.Log.e("NeteaseApi", "playlist $op 异常", e)
            false
        }
    }

    /** 设置歌曲的红心（收藏）状态 */
    suspend fun setSongLiked(songId: Long, liked: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (songId <= 0L || !isLoggedIn) return@withContext false
        try {
            val raw = client.likeSong(songId, liked)
            val code = JSONObject(raw).optInt("code", -1)
            if (code != 200) {
                android.util.Log.w("NeteaseApi", "song/like 失败 code=$code raw=$raw")
            }
            code == 200
        } catch (e: Exception) {
            android.util.Log.e("NeteaseApi", "song/like 异常", e)
            false
        }
    }

    suspend fun getCurrentUserId(): Long = withContext(Dispatchers.IO) {
        client.getCurrentUserId()
    }

    suspend fun getUserPlaylists(userId: Long): List<NeteasePlaylistResult> = withContext(Dispatchers.IO) {
        val playlists = mutableListOf<NeteasePlaylistResult>()
        try {
            // 账号歌单列表里既有自己的歌单，也有收藏的别人歌单，必须分页拉全：
            // 只取第一页会漏掉排在后面的收藏歌单，进而影响 specialType 判定。
            val pageSize = 100
            var offset = 0
            while (true) {
                val response = client.getUserPlaylists(userId, offset, pageSize)
                val root = JSONObject(response)
                val list = root.optJSONArray("playlist") ?: break

                for (i in 0 until list.length()) {
                    val pl = list.optJSONObject(i) ?: continue
                    val creator = pl.optJSONObject("creator")
                    playlists.add(NeteasePlaylistResult(
                        id = pl.optString("id", ""),
                        name = pl.optString("name", ""),
                        picUrl = pl.optString("coverImgUrl", ""),
                        trackCount = pl.optInt("trackCount", 0),
                        creatorNickname = creator?.optString("nickname", null),
                        specialType = pl.optInt("specialType", 0),
                        creatorId = creator?.optLong("userId", -1L) ?: -1L
                    ))
                }
                if (list.length() < pageSize) break
                offset += pageSize
                if (offset > 4000) break
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return@withContext playlists
    }
}
