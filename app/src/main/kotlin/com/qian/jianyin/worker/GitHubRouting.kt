package com.qian.jianyin

import android.content.Context
import android.util.Log
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * GitHub 访问源
 *
 * 国内直连 api.github.com 经常超时，这里按实测延迟在直连与几个公共加速源之间自动选择。
 * 加速形式参考 MeloX：镜像前缀 + 原始 GitHub 地址，例如
 * https://ghfast.top/https://api.github.com/repos/owner/repo/releases
 */
enum class GitHubSource(val label: String) {
    Direct("GitHub 直连"),
    GhFast("GhFast"),
    GhProxy("GhProxy"),
    GhProxyOrg("GhProxy.org");

    val prefix: String
        get() = when (this) {
            Direct -> ""
            GhFast -> "https://ghfast.top/"
            GhProxy -> "https://ghproxy.net/"
            GhProxyOrg -> "https://gh-proxy.org/"
        }
}

/** 一次成功请求：实际使用的源与响应体 */
data class GitHubResponse(val source: GitHubSource, val body: String)

/**
 * GitHub 路由与请求入口
 *
 * - 自动模式：并发探测所有源，取延迟最低者，结果缓存 [BENCHMARK_TTL_MS]
 * - 请求失败时按排名继续回退到下一个源
 */
class GitHubRouting private constructor(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 按优先级返回可用源：上次测速的优胜者在前，其余按枚举顺序兜底
     */
    suspend fun candidates(forceBenchmark: Boolean = false): List<GitHubSource> =
        BENCHMARK_MUTEX.withLock {
            val timestamp = System.currentTimeMillis()
            val checkedAt = prefs.getLong(KEY_CHECKED_AT, 0L)
            val cached = cachedSource()
            if (!forceBenchmark && cached != null && timestamp - checkedAt in 0 until BENCHMARK_TTL_MS) {
                return@withLock listOf(cached) + GitHubSource.entries.filterNot { it == cached }
            }

            val ranked = coroutineScope {
                GitHubSource.entries
                    .map { source -> async(Dispatchers.IO) { benchmark(source) } }
                    .awaitAll()
                    .filterNotNull()
                    .sortedBy { it.second }
            }

            ranked.firstOrNull()?.let { (source, latency) ->
                prefs.edit()
                    .putString(KEY_SOURCE, source.name)
                    .putLong(KEY_LATENCY, latency)
                    .putLong(KEY_CHECKED_AT, timestamp)
                    .apply()
            }

            ranked.map { it.first } +
                GitHubSource.entries.filterNot { source -> ranked.any { it.first == source } }
        }

    /**
     * 请求 GitHub 接口，自动选源并在失败时回退
     * @return 成功响应，全部源不可用时返回 null
     */
    suspend fun fetch(
        url: String,
        accept: String = "application/vnd.github+json",
        forceBenchmark: Boolean = false
    ): GitHubResponse? = withContext(Dispatchers.IO) {
        for (source in candidates(forceBenchmark)) {
            try {
                val request = Request.Builder()
                    .url(routedUrl(source, url))
                    .header("Accept", accept)
                    .header("User-Agent", USER_AGENT)
                    .build()
                CLIENT.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "${source.label} HTTP ${response.code}: $url")
                        return@use
                    }
                    val body = response.body?.string()
                    if (!body.isNullOrBlank()) return@withContext GitHubResponse(source, body)
                }
            } catch (e: Exception) {
                Log.w(TAG, "${source.label} 请求失败: ${e.message}")
            }
        }
        null
    }

    /**
     * 把 GitHub 原始地址套到指定源上
     */
    fun routedUrl(source: GitHubSource, originalUrl: String): String {
        if (source == GitHubSource.Direct) return originalUrl
        if (!isProxyable(originalUrl)) return originalUrl
        return source.prefix + originalUrl
    }

    private fun cachedSource(): GitHubSource? {
        val name = prefs.getString(KEY_SOURCE, null) ?: return null
        return GitHubSource.entries.firstOrNull { it.name == name }
    }

    private fun isProxyable(url: String): Boolean = runCatching {
        val parsed = url.toHttpUrl()
        parsed.isHttps && parsed.host in ALLOWED_HOSTS
    }.getOrDefault(false)

    private fun benchmark(source: GitHubSource): Pair<GitHubSource, Long>? {
        val client = CLIENT.newBuilder()
            .connectTimeout(BENCHMARK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(BENCHMARK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(BENCHMARK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(routedUrl(source, PROBE_URL))
            .header("Accept", "application/vnd.github+json")
            .header("Range", "bytes=0-2047")
            .header("User-Agent", USER_AGENT)
            .build()

        val startedAt = System.nanoTime()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                // 镜像的 404/报错页内容很短或以 404 开头
                if (body.isBlank() || body.startsWith("404")) return null
                source to TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
            }
        }.getOrNull()
    }

    companion object {
        private const val TAG = "GitHubRouting"

        /* 已与上游「简音」解绑：这里填我们自己的仓库，建好后把 UPDATES_ENABLED 改 true 即可 */
        const val OWNER = "xiatou"
        const val REPO = "tourimusic"
        const val UPDATES_ENABLED = false

        val REPO_PAGE_URL = "https://github.com/$OWNER/$REPO"
        val RELEASES_API_URL = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=100"
        val OWNER_API_URL = "https://api.github.com/users/$OWNER"
        val CONTRIBUTORS_API_URL = "https://api.github.com/repos/$OWNER/$REPO/contributors?per_page=50"
        // 探针用 raw 上的 README：公共加速源普遍支持 raw，api.github.com 则未必
        private val PROBE_URL = "https://raw.githubusercontent.com/$OWNER/$REPO/master/README.md"

        private const val USER_AGENT = "JianYin-Android"
        private const val PREFS_NAME = "github_routing"
        private const val KEY_SOURCE = "auto_source"
        private const val KEY_LATENCY = "auto_latency_ms"
        private const val KEY_CHECKED_AT = "auto_checked_at_ms"
        private const val BENCHMARK_TTL_MS = 6L * 60L * 60L * 1000L
        private const val BENCHMARK_TIMEOUT_SECONDS = 6L

        private val ALLOWED_HOSTS = setOf(
            "api.github.com",
            "github.com",
            "raw.githubusercontent.com"
        )

        private val BENCHMARK_MUTEX = Mutex()

        private val CLIENT = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        @Volatile
        private var instance: GitHubRouting? = null

        fun get(context: Context): GitHubRouting =
            instance ?: synchronized(this) {
                instance ?: GitHubRouting(context.applicationContext).also { instance = it }
            }
    }
}
