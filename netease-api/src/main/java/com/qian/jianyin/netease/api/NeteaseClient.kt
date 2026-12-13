package com.qian.jianyin.netease.api

import com.qian.jianyin.netease.CryptoMode
import com.qian.jianyin.netease.JsonUtil.jsonQuote
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.brotli.dec.BrotliInputStream
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.io.ByteArrayOutputStream

fun InputStream.readBytesCompat(bufferSize: Int = 8 * 1024): ByteArray {
    ByteArrayOutputStream().use { out ->
        val buf = ByteArray(bufferSize)
        while (true) {
            val n = this.read(buf)
            if (n == -1) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}

class NeteaseClient {
    private companion object {
        /** 账号 cookie 里没有 deviceId 时使用的稳定伪设备号，避免每次请求换设备被风控 */
        const val SYNTHETIC_DEVICE_ID = "86D5D1A0C3F94B27"
    }

    private val okHttpClient: OkHttpClient
    private val cookieStore: MutableMap<String, MutableList<Cookie>> = mutableMapOf()
    private val cookieLock = Any()

    @Volatile
    private var persistedCookies: Map<String, String> = emptyMap()

    @Volatile
    private var cachedUserId: Long = 0L

    init {
        okHttpClient = OkHttpClient.Builder()
            .cookieJar(object : CookieJar {
                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                    val host = url.host
                    synchronized(cookieLock) {
                        val list = cookieStore.getOrPut(host) { mutableListOf() }
                        list.removeAll { c -> cookies.any { it.name == c.name } }
                        list.addAll(cookies)
                    }
                }

                override fun loadForRequest(url: HttpUrl): List<Cookie> {
                    return synchronized(cookieLock) {
                        cookieStore[url.host]?.toList() ?: emptyList()
                    }
                }
            })
            .build()
    }

    fun evictConnections() {
        okHttpClient.connectionPool.evictAll()
    }

    fun hasLogin(): Boolean = !persistedCookies["MUSIC_U"].isNullOrBlank()

    fun setPersistedCookies(cookies: Map<String, String>) {
        val m = cookies.toMutableMap()
        m.putIfAbsent("os", "pc")
        m.putIfAbsent("appver", "8.10.35")
        persistedCookies = m.toMap()

        seedCookieJarFromPersisted("music.163.com")
        seedCookieJarFromPersisted("interface.music.163.com")
    }

    private fun seedCookieJarFromPersisted(host: String) {
        val snapshot = persistedCookies
        synchronized(cookieLock) {
            val list = cookieStore.getOrPut(host) { mutableListOf() }
            snapshot.forEach { (name, value) ->
                val c = Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(host)
                    .path("/")
                    .build()
                list.removeAll { it.name == name }
                list.add(c)
            }
        }
    }

    fun getCookies(): Map<String, String> {
        return synchronized(cookieLock) {
            val result = LinkedHashMap<String, String>()
            cookieStore.values.forEach { list -> list.forEach { cookie -> result[cookie.name] = cookie.value } }
            result
        }
    }

    fun logout() {
        synchronized(cookieLock) {
            cookieStore.clear()
        }
        persistedCookies = emptyMap()
        cachedUserId = 0L
    }

    private fun getCsrfCookie(): String? = synchronized(cookieLock) {
        cookieStore.values
            .asSequence()
            .flatMap { it.asSequence() }
            .firstOrNull { it.name == "__csrf" }
            ?.value
    }

    private fun buildPersistedCookieHeader(): String? {
        val map = persistedCookies.toMutableMap()
        map.putIfAbsent("os", "pc")
        map.putIfAbsent("appver", "8.10.35")
        if (map.isEmpty()) return null
        return map.entries.joinToString("; ") { (k, v) -> "$k=$v" }
    }

    @Throws(IOException::class)
    fun ensureWeapiSession() {
        request(
            url = "https://music.163.com/",
            params = emptyMap(),
            mode = CryptoMode.API,
            method = "GET",
            usePersistedCookies = true
        )
    }

    @Throws(IOException::class)
    fun request(
        url: String,
        params: Map<String, Any>,
        mode: CryptoMode = CryptoMode.WEAPI,
        method: String = "POST",
        usePersistedCookies: Boolean = true,
        userAgent: String? = null
    ): String {
        val requestUrl = url.toHttpUrl()

        val bodyParams: Map<String, String> = when (mode) {
            CryptoMode.WEAPI -> com.qian.jianyin.netease.NeteaseCrypto.weApiEncrypt(params)
            CryptoMode.EAPI  -> com.qian.jianyin.netease.NeteaseCrypto.eApiEncrypt(requestUrl.encodedPath, params)
            CryptoMode.LINUX -> com.qian.jianyin.netease.NeteaseCrypto.linuxApiEncrypt(params)
            CryptoMode.API   -> params.mapValues { it.value.toString() }
        }

        var reqUrl = requestUrl
        val builder = Request.Builder()
            .header("Accept", "*/*")
            .header("Accept-Language", "zh-CN,zh-Hans;q=0.9")
            .header("Connection", "keep-alive")
            .header("Referer", "https://music.163.com")
            .header("Host", requestUrl.host)
            .header(
                "User-Agent",
                userAgent ?: "Mozilla/5.0 (Linux; Android 10; NeriPlayer) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
            )

        if (usePersistedCookies) {
            buildPersistedCookieHeader()?.let { builder.header("Cookie", it) }
        }

        if (mode == CryptoMode.WEAPI) {
            val csrf = if (usePersistedCookies) {
                persistedCookies["__csrf"] ?: getCsrfCookie() ?: ""
            } else {
                getCsrfCookie() ?: ""
            }
            reqUrl = requestUrl.newBuilder()
                .setQueryParameter("csrf_token", csrf)
                .build()
        }

        builder.url(reqUrl)

        when (method.uppercase(Locale.getDefault())) {
            "POST" -> {
                val formBodyBuilder = FormBody.Builder(StandardCharsets.UTF_8)
                bodyParams.forEach { (k, v) -> formBodyBuilder.add(k, v) }
                builder.post(formBodyBuilder.build())
            }
            "GET" -> {
                val urlBuilder = reqUrl.newBuilder()
                bodyParams.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
                builder.url(urlBuilder.build())
            }
            else -> throw IllegalArgumentException("不支持的请求方法: $method")
        }

        return execute(builder.build())
    }

    @Throws(IOException::class)
    private fun execute(request: Request): String {
        okHttpClient.newCall(request).execute().use { resp ->
            val responseBody = resp.body ?: throw IOException("Empty response body")
            val encoding = resp.header("Content-Encoding")?.lowercase(Locale.getDefault())
            val bytes = when (encoding) {
                "br"   -> BrotliInputStream(responseBody.byteStream()).use { it.readBytesCompat() }
                "gzip" -> GZIPInputStream(responseBody.byteStream()).use { it.readBytesCompat() }
                else   -> responseBody.bytes()
            }
            if (!resp.isSuccessful) {
                val msg = String(bytes, StandardCharsets.UTF_8)
                throw IOException("HTTP ${resp.code}: $msg")
            }
            return String(bytes, StandardCharsets.UTF_8)
        }
    }

    @Throws(IOException::class)
    fun callWeApi(path: String, params: Map<String, Any>, usePersistedCookies: Boolean = true): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "https://music.163.com/weapi$p"
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies)
    }

    @Throws(IOException::class)
    fun callEApi(path: String, params: Map<String, Any>, usePersistedCookies: Boolean = true): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "https://interface.music.163.com/eapi$p"
        // eapi 要求在载荷里带 header 与 e_r，字段与 MeloX 的匿名分支一致
        val now = System.currentTimeMillis()
        val loggedIn = usePersistedCookies && persistedCookies["MUSIC_U"]?.isNotBlank() == true
        val eapiHeader = linkedMapOf<String, Any>(
            "osver" to (persistedCookies["osver"] ?: "18.0"),
            "deviceId" to (persistedCookies["deviceId"] ?: "0"),
            "os" to (persistedCookies["os"] ?: "ios"),
            "appver" to (persistedCookies["appver"] ?: "9.0.90"),
            "versioncode" to (persistedCookies["versioncode"] ?: "140"),
            "buildver" to (persistedCookies["buildver"] ?: (now / 1000L).toString()),
            "resolution" to (persistedCookies["resolution"] ?: "1170x2532"),
            "__csrf" to (persistedCookies["__csrf"] ?: ""),
            "channel" to (persistedCookies["channel"] ?: "distribution"),
            "requestId" to "${now}_0000"
        )
        if (loggedIn) {
            persistedCookies["MUSIC_U"]?.let { eapiHeader["MUSIC_U"] = it }
        }
        val body = LinkedHashMap<String, Any>(params)
        body["header"] = eapiHeader
        body["e_r"] = false
        val ua = if (loggedIn) {
            "NeteaseMusic 9.0.90/5038 (iPhone; iOS 16.2; zh_CN)"
        } else {
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148"
        }
        return request(url, body, CryptoMode.EAPI, "POST", loggedIn, ua)
    }

    @Throws(IOException::class)
    fun callLinuxApi(path: String, params: Map<String, Any>, usePersistedCookies: Boolean = true): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "https://music.163.com/api$p"
        return request(url, params, CryptoMode.LINUX, "POST", usePersistedCookies)
    }

    @Throws(IOException::class)
    fun loginByPhone(phone: String, password: String, countryCode: Int = 86, remember: Boolean = true): String {
        val params = mutableMapOf<String, Any>(
            "phone" to phone,
            "countrycode" to countryCode,
            "remember" to remember.toString(),
            "password" to com.qian.jianyin.netease.NeteaseCrypto.md5Hex(password),
            "type" to "1"
        )
        return callEApi("/w/login/cellphone", params, usePersistedCookies = false)
    }

    @Throws(IOException::class)
    fun searchSongs(
        keyword: String,
        limit: Int = 30,
        offset: Int = 0,
        type: Int = 1,
        usePersistedCookies: Boolean = true
    ): String {
        val url = "https://music.163.com/weapi/cloudsearch/get/web"
        val params = mutableMapOf<String, Any>(
            "s" to keyword,
            "type" to type.toString(),
            "limit" to limit.toString(),
            "offset" to offset.toString(),
            "total" to "true"
        )
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies)
    }

    @Throws(IOException::class)
    fun getSongUrl(songId: Long, bitrate: Int = 320000): String {
        fun call(usePersistedCookies: Boolean): String {
            val url = "https://music.163.com/weapi/song/enhance/player/url"
            val params = mutableMapOf<String, Any>(
                "ids" to "[$songId]",
                "br" to bitrate.toString()
            )
            return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = usePersistedCookies)
        }

        // 总是尝试使用 cookies（与 NeriPlayer 一致）
        var resp = call(usePersistedCookies = true)
        return try {
            val code = JSONObject(resp).optInt("code", -1)
            if (code == 301 && hasLogin()) {
                try { ensureWeapiSession() } catch (_: Exception) {}
                resp = call(usePersistedCookies = true)
            }
            resp
        } catch (_: Exception) {
            resp
        }
    }

    fun getSongDownloadUrl(songId: Long, level: String = "lossless"): String {
        fun call(usePersistedCookies: Boolean): String {
            val params = mutableMapOf<String, Any>(
                "ids" to "[$songId]",
                "level" to level,
                "encodeType" to "flac",
            )
            return callEApi(
                "/song/enhance/player/url/v1",
                params,
                usePersistedCookies = usePersistedCookies
            )
        }

        val preferPersistedCookies = hasLogin()
        var resp = call(usePersistedCookies = preferPersistedCookies)
        return try {
            val code = JSONObject(resp).optInt("code", -1)
            if (code == 301 && hasLogin()) {
                try { ensureWeapiSession() } catch (_: Exception) {}
                resp = call(usePersistedCookies = true)
            }
            resp
        } catch (_: Exception) {
            resp
        }
    }

    /**
     * 歌单里增删歌曲（eapi `/api/v1/playlist/manipulate/tracks`，与 MeloX 同一接口）。
     *
     * `op=add` 添加，`op=del` 删除；`trackIds` 是 JSON 数组字符串（不是逗号分隔）。
     * 结果码藏在 body.code 里，外层 HTTP 200 不代表写入成功，由调用方判定。
     */
    @Throws(IOException::class)
    fun manipulatePlaylistTracks(playlistId: Long, songIds: List<Long>, op: String): String {
        require(playlistId > 0L) { "Invalid playlistId: $playlistId" }
        require(songIds.isNotEmpty()) { "songIds must not be empty" }
        require(op == "add" || op == "del") { "Invalid op: $op" }
        val trackIds = songIds.joinToString(separator = ",", prefix = "[", postfix = "]")
        val params = mapOf(
            "op" to op,
            "pid" to playlistId.toString(),
            "trackIds" to trackIds,
            "imme" to "true"
        )
        return callEApi("/api/v1/playlist/manipulate/tracks", params, usePersistedCookies = true)
    }

    /**
     * 「我喜欢的音乐」的全部歌曲 id（eapi `/api/song/like/get`，按 uid 取）。
     *
     * 这是账号收藏关系的权威来源：playlist/detail 里的「我喜欢的音乐」在部分情况下
     * 缺歌或与 like 关系不同步，而 like/get 只返回当前 uid 自己的收藏。
     * 单次返回整表；若服务端日后分页，按 hasMore + checkPoint 前进才继续。
     */
    @Throws(IOException::class)
    fun getLikedSongIds(userId: Long): List<Long> {
        if (userId <= 0L) throw IOException("Invalid userId: $userId")
        val ids = LinkedHashSet<Long>()
        var checkPoint: String? = null
        var page = 0
        while (true) {
            val params = mutableMapOf<String, Any>("uid" to userId.toString())
            checkPoint?.let { params["checkPoint"] = it }
            val raw = callEApi("/api/song/like/get", params, usePersistedCookies = true)
            val root = JSONObject(raw)
            val arr = root.optJSONArray("ids")
                ?: throw IOException("like/get rejected (code ${root.optInt("code", -1)})")
            for (i in 0 until arr.length()) {
                val id = arr.optLong(i, 0L)
                if (id > 0L) ids.add(id)
            }
            page++
            val hasMore = root.optInt("hasMore", -1) == 1 || root.optBoolean("hasMore", false)
            val next = root.optString("checkPoint").takeIf { it.isNotBlank() }
            if (!hasMore || next == null || next == checkPoint || page >= 200) break
            checkPoint = next
        }
        return ids.toList()
    }

    @Throws(IOException::class)
    fun getSongDetail(ids: List<Long>): String {
        require(ids.isNotEmpty()) { "ids must not be empty" }
        val url = "https://music.163.com/weapi/v3/song/detail"
        val idsParam = ids.joinToString(",")
        val detailParam = ids.joinToString(
            separator = ",",
            prefix = "[",
            postfix = "]"
        ) { id -> """{"id":$id}""" }
        val params = mapOf(
            "c" to detailParam,
            "ids" to "[$idsParam]"
        )
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = true)
    }

    @Throws(IOException::class)
    fun getUserPlaylists(userId: Long, offset: Int = 0, limit: Int = 30): String {
        val url = "https://music.163.com/weapi/user/playlist"
        val params = mutableMapOf<String, Any>(
            "uid" to userId.toString(),
            "offset" to offset.toString(),
            "limit" to limit.toString(),
            "includeVideo" to "true"
        )
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = true)
    }

    @Throws(IOException::class)
    fun getPlaylistDetail(playlistId: Long, n: Int = 100000, s: Int = 8): String {
        val url = "https://music.163.com/api/v6/playlist/detail"
        val params = mutableMapOf<String, Any>(
            "id" to playlistId.toString(),
            "n" to n.toString(),
            "s" to s.toString()
        )
        return request(url, params, CryptoMode.API, "POST", usePersistedCookies = true)
    }

    /**
     * 带登录会话头的 eapi 请求。
     *
     * 网易云对每日推荐这类个性化接口的风控要求与普通 eapi 不同：
     * 1. 请求体里必须带 `header` 与 `e_r` 字段；
     * 2. Cookie 使用 URL 编码后的 header 键值对，而不是普通 cookie 串。
     * 普通 callEApi 只加密业务参数，服务端会按 -460 拒绝。
     */
    @Throws(IOException::class)
    fun callEApiWithSessionHeader(path: String, params: Map<String, Any>): String {
        val p = if (path.startsWith("/")) path else "/$path"
        val url = "https://interface.music.163.com/eapi$p"
        val timestampMillis = System.currentTimeMillis()
        val header = buildEapiSessionHeader(timestampMillis)
        val payload = LinkedHashMap<String, Any>(params)
        payload["header"] = header
        payload["e_r"] = false
        val body = com.qian.jianyin.netease.NeteaseCrypto.eApiEncrypt("/eapi$p", payload)
        val request = Request.Builder()
            .url(url)
            .header("Accept", "*/*")
            .header("Accept-Language", "zh-CN,zh-Hans;q=0.9")
            .header("Cookie", encodeEapiCookieHeader(header))
            .header("User-Agent", "NeteaseMusic 9.0.90/5038 (iPhone; iOS 16.2; zh_CN)")
            .post(FormBody.Builder(StandardCharsets.UTF_8).add("params", body["params"] ?: "").build())
            .build()
        return execute(request)
    }

    private fun buildEapiSessionHeader(timestampMillis: Long): Map<String, Any> {
        val cookies = persistedCookies
        val header = linkedMapOf<String, Any>(
            "osver" to (cookies["osver"] ?: "16.2"),
            "deviceId" to (cookies["deviceId"] ?: SYNTHETIC_DEVICE_ID),
            "os" to (cookies["os"] ?: "iPhone OS"),
            "appver" to (cookies["appver"] ?: "9.0.90"),
            "versioncode" to (cookies["versioncode"] ?: "140"),
            "mobilename" to (cookies["mobilename"] ?: ""),
            "buildver" to (cookies["buildver"] ?: (timestampMillis / 1000L).toString()),
            "resolution" to (cookies["resolution"] ?: "1170x2532"),
            "__csrf" to (cookies["__csrf"] ?: ""),
            "channel" to (cookies["channel"] ?: "distribution"),
            "requestId" to "${timestampMillis}_${java.util.concurrent.ThreadLocalRandom.current().nextInt(1000, 10000)}"
        )
        cookies["MUSIC_U"]?.takeIf { it.isNotBlank() }?.let { header["MUSIC_U"] = it }
        return header
    }

    private fun encodeEapiCookieHeader(header: Map<String, Any>): String =
        header.keys.sorted().joinToString("; ") { key ->
            "${encodeUriComponent(key)}=${encodeUriComponent(header[key]?.toString().orEmpty())}"
        }

    private fun encodeUriComponent(value: String): String =
        java.net.URLEncoder.encode(value, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
            .replace("%21", "!")
            .replace("%27", "'")
            .replace("%28", "(")
            .replace("%29", ")")
            .replace("%7E", "~")

    /**
     * 个人每日推荐。主路径为 eapi `/api/v3/discovery/recommend/songs`（与 MeloX 一致），
     * 返回空列表时回退到老接口 `/weapi/v1/discovery/recommend/songs`。
     */
    @Throws(IOException::class)
    fun getDailyRecommendSongs(limit: Int = 30): String {
        val params = linkedMapOf<String, Any>(
            "offset" to 0,
            "total" to true,
            "limit" to limit.coerceIn(1, 300)
        )
        val eapiBody = runCatching { callEApiWithSessionHeader("/v3/discovery/recommend/songs", params) }
        eapiBody.getOrNull()?.takeIf { hasDailyRecommendPayload(it) }?.let { return it }

        val weapiBody = runCatching { callWeApi("/v1/discovery/recommend/songs", params) }
        weapiBody.getOrNull()?.takeIf { hasDailyRecommendPayload(it) }?.let { return it }

        eapiBody.getOrNull()?.let { return it }
        weapiBody.getOrNull()?.let { return it }
        val cause = eapiBody.exceptionOrNull() ?: weapiBody.exceptionOrNull()
        throw if (cause is IOException) cause else IOException(cause?.message ?: "每日推荐请求失败", cause)
    }

    private fun hasDailyRecommendPayload(raw: String): Boolean = try {
        val root = JSONObject(raw)
        val data = root.optJSONObject("data")
        val count = (data?.optJSONArray("dailySongs")?.length() ?: 0) +
            (root.optJSONArray("recommend")?.length() ?: 0)
        count > 0
    } catch (_: Exception) {
        false
    }

    @Throws(IOException::class)
    fun getLyricNew(songId: Long): String {
        val params = mutableMapOf<String, Any>(
            "id" to songId.toString(),
            "cp" to "false",
            "lv" to 0,
            "tv" to 0,
            "rv" to 0,
            "yv" to 0,
            "ytv" to 0,
            "yrv" to 0,
        )

        fun call(): String = this.callEApi("/song/lyric/v1", params, usePersistedCookies = true)

        var resp = call()
        try {
            val code = JSONObject(resp).optInt("code", 200)
            if (code == 301 && this.hasLogin()) {
                try { this.ensureWeapiSession() } catch (_: Exception) {}
                resp = call()
            }
        } catch (_: Exception) { }
        return resp
    }

    @Throws(IOException::class)
    fun getRecommendedPlaylists(limit: Int = 30, usePersistedCookies: Boolean = true): String {
        val url = "https://music.163.com/weapi/personalized/playlist"
        val params = mapOf("limit" to limit.toString())
        return request(url, params, CryptoMode.WEAPI, "POST", usePersistedCookies = usePersistedCookies)
    }

    /**
     * 发现页·分类歌单：`/api/playlist/list`，`cat` 是中文分类名，`order` 用 hot（最热）。
     *
     * 注意路径写的是 eapi 上的一段（[callEApi] 自己补 `/eapi`，加密时再换回 `/api`）：
     * 这里传 `/api/playlist/list` 会拼成 `/eapi/api/playlist/list`，签名里的 uri 也跟着多一层，
     * 服务端认不到就会回空数组 —— 发现页除了「推荐歌单」全是空白的坑就在这。
     */
    @Throws(IOException::class)
    fun getCategoryPlaylists(
        cat: String,
        limit: Int = 60,
        offset: Int = 0,
        order: String = "hot"
    ): String = callEApi(
        "/playlist/list",
        mapOf(
            "cat" to cat,
            "order" to order,
            "offset" to offset,
            "limit" to limit,
            "total" to true
        )
    )

    /** 发现页·排行榜：`/api/toplist`，每个榜单本身就是一份歌单 */
    @Throws(IOException::class)
    fun getToplists(): String = callEApi("/toplist", emptyMap())

    /** 发现页·精品歌单：`/api/playlist/highquality/list`，按最新收藏时间倒序 */
    @Throws(IOException::class)
    fun getHighQualityPlaylists(limit: Int = 60, cat: String = "全部"): String = callEApi(
        "/playlist/highquality/list",
        mapOf(
            "cat" to cat,
            "limit" to limit,
            "lasttime" to 0,
            "total" to true
        )
    )

    @Throws(IOException::class)
    fun getCurrentUserId(): Long {
        cachedUserId.takeIf { it > 0L }?.let { return it }
        val raw = getCurrentUserAccount()
        val root = JSONObject(raw)
        if (root.optInt("code", -1) != 200) {
            throw IllegalStateException("获取用户信息失败: $raw")
        }
        val profile = root.optJSONObject("profile")
        val userId = profile?.optLong("userId")
            ?: throw IllegalStateException("未找到 userId: $raw")
        cachedUserId = userId
        return userId
    }

    /** 首页 block：雷达歌单等个性化区块都在这里下发（eapi，需登录） */
    @Throws(IOException::class)
    fun getHomepageBlock(refresh: Boolean = false): String =
        callEApiWithSessionHeader("/homepage/block/page", mapOf("refresh" to refresh))

    /**
     * 在账号歌单里找「私人雷达」。
     *
     * 网易云的私人雷达不是一个独立接口，而是每天更新的一份系统歌单，
     * 只在登录账号的歌单列表里出现（MeloX 同样按名称匹配）。分页拉取直到找到为止。
     */
    @Throws(IOException::class)
    fun findRadarPlaylistId(userId: Long, pageSize: Int = 100, maxPages: Int = 10): Long? {
        var offset = 0
        repeat(maxPages) {
            val raw = getUserPlaylists(userId, offset, pageSize)
            val list = JSONObject(raw).optJSONArray("playlist") ?: return null
            for (i in 0 until list.length()) {
                val playlist = list.optJSONObject(i) ?: continue
                if (playlist.optString("name", "").contains("雷达")) {
                    val id = playlist.optLong("id", 0L)
                    if (id > 0L) return id
                }
            }
            if (list.length() < pageSize) return null
            offset += pageSize
        }
        return null
    }

    @Throws(IOException::class)
    fun getCurrentUserAccount(): String {
        return callWeApi("/w/nuser/account/get", emptyMap(), usePersistedCookies = true)
    }

    @Throws(IOException::class)
    fun getLikedPlaylistId(userId: Long): String {
        val uid = if (userId == 0L) getCurrentUserId() else userId
        val raw = getUserPlaylists(uid, 0, 1000)
        return try {
            val root = JSONObject(raw)
            val list = root.optJSONArray("playlist") ?: org.json.JSONArray()
            var likedId: Long? = null
            for (i in 0 until list.length()) {
                val pl = list.optJSONObject(i) ?: continue
                val specialType = pl.optInt("specialType", 0)
                val name = pl.optString("name", "")
                val creatorId = pl.optJSONObject("creator")?.optLong("userId") ?: -1L
                if (creatorId == uid && (specialType == 5 || name.contains("我喜欢的音乐"))) {
                    likedId = pl.optLong("id")
                    break
                }
            }
            if (likedId != null) {
                """{ "code": 200, "playlistId": $likedId }"""
            } else {
                """{ "code": 404, "msg": "liked playlist not found" }"""
            }
        } catch (e: Exception) {
            """{ "code": 500, "msg": ${jsonQuote(e.message ?: "parse error")} }"""
        }
    }

    /**
     * 喜欢 / 取消喜欢一首歌。
     *
     * 走 eapi `/api/radio/like`（MeloX 的登录态分支就是这条，参数 alg=itembased / trackId / like / time）。
     * 原来那版 weapi `/song/like` 现在经常返回 code=200 但云端喜欢列表根本不动，
     * 界面上看着同步成功、实际没同步 —— 和播放器里点红心后云端毫无变化是同一个症状。
     *
     * 请求体里的 header / e_r 由 [callEApi] 按 MeloX 的字段补好，
     * 加密时那个 `/eapi` 会自动换回 `/api` 参与 digest，所以这里传 eapi 之后的路径。
     */
    @Throws(IOException::class)
    fun likeSong(songId: Long, like: Boolean = true, time: Long? = null): String {
        val params = mutableMapOf<String, Any>(
            "alg" to "itembased",
            "trackId" to songId.toString(),
            "like" to like,
            "time" to (time ?: 3L).toString()
        )
        return callEApi("/radio/like", params, usePersistedCookies = true)
    }
}