package com.qian.jianyin

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 版本更新数据类
 * @property versionCode 版本代码
 * @property versionName 版本名称
 * @property updateLog 更新日志
 * @property downloadUrl 下载链接
 */
data class VersionUpdate(
    val versionCode: Int,
    val versionName: String,
    val updateLog: String,
    val downloadUrl: String
)

/**
 * 版本检查管理器
 *
 * 更新检测走 GitHub Releases（含加速源路由）：
 * https://api.github.com/repos/qianqianhhh3/jianyin/releases
 * 取版本号最大的非草稿 Release，优先使用其中 .apk 资产，没有则回退到发布页。
 */
class VersionChecker(private val context: Context) {
    private val routing = GitHubRouting.get(context)

    /**
     * 获取当前应用版本信息
     * @return 当前版本代码和版本名称
     */
    fun getCurrentVersion(): Pair<Int, String> {
        return try {
            val packageInfo = context.packageManager.getPackageInfo(
                context.packageName,
                0
            )
            Pair(packageInfo.versionCode, packageInfo.versionName ?: "0.0.0")
        } catch (e: PackageManager.NameNotFoundException) {
            Log.e("VersionChecker", "获取当前版本信息失败", e)
            Pair(0, "0.0.0")
        }
    }

    /**
     * 检查版本更新
     * @param forceBenchmark 忽略缓存的加速源结果，重新测速
     * @return 版本更新信息，如果没有更新或检查失败则返回 null
     */
    suspend fun checkForUpdates(forceBenchmark: Boolean = false): VersionUpdate? {
        // 更新源还没配置：直接返回 null，界面提示「已是最新」，不再请求上游
        if (!GitHubRouting.UPDATES_ENABLED) return null
        return withContext(Dispatchers.IO) {
            try {
                val response = routing.fetch(
                    GitHubRouting.RELEASES_API_URL,
                    forceBenchmark = forceBenchmark
                ) ?: return@withContext null

                val release = pickLatestRelease(response.body) ?: return@withContext null

                val (_, currentVersionName) = getCurrentVersion()
                if (compareVersionName(release.versionName, currentVersionName) <= 0) {
                    return@withContext null
                }

                val targetUrl = release.apkUrl ?: release.pageUrl
                VersionUpdate(
                    versionCode = release.versionCode,
                    versionName = release.versionName,
                    updateLog = release.notes.ifBlank { "更新内容详见 GitHub 发布页" },
                    downloadUrl = routing.routedUrl(response.source, targetUrl)
                )
            } catch (e: Exception) {
                Log.e("VersionChecker", "检查版本更新失败", e)
                null
            }
        }
    }

    /**
     * 从 releases JSON 中挑出版本号最大的正式版本
     */
    private fun pickLatestRelease(body: String): GitHubRelease? {
        val array = runCatching { JsonParser.parseString(body) }
            .getOrNull()
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
            ?: return null

        var latest: GitHubRelease? = null
        for (element in array) {
            val obj = element.asObjectOrNull() ?: continue
            if (obj.bool("draft")) continue

            val versionName = normalizedVersion(obj.string("tag_name")) ?: continue
            val pageUrl = obj.string("html_url")
            if (!pageUrl.startsWith("https://github.com/")) continue

            val apkUrl = obj.get("assets")
                ?.takeIf { it.isJsonArray }
                ?.asJsonArray
                ?.asSequence()
                ?.mapNotNull { it.asObjectOrNull() }
                ?.firstOrNull { it.string("name").endsWith(".apk", ignoreCase = true) }
                ?.string("browser_download_url")
                ?.takeIf { it.startsWith("https://github.com/") }

            val release = GitHubRelease(
                versionName = versionName,
                versionCode = versionCodeOf(versionName),
                notes = obj.string("body").trim(),
                pageUrl = pageUrl,
                apkUrl = apkUrl
            )
            if (latest == null || compareVersionName(release.versionName, latest.versionName) > 0) {
                latest = release
            }
        }
        return latest
    }

    /**
     * 统一 tag 形式：去掉 v / jianyin- 前缀，只保留数字点串
     */
    private fun normalizedVersion(tag: String): String? {
        val cleaned = tag.trim()
            .removePrefix("v")
            .removePrefix("V")
            .removePrefix("jianyin-")
            .removePrefix("JianYin-")
        return cleaned.takeIf { VERSION_PATTERN.matches(it) }
    }

    private fun versionCodeOf(versionName: String): Int {
        val parts = versionName.split(".").mapNotNull { it.toIntOrNull() }
        return parts.take(3).fold(0) { acc, part -> acc * 100 + part.coerceAtMost(99) }
    }

    /**
     * 比较两个版本名称
     * @return 正数表示 version1 > version2，负数表示 version1 < version2，0表示相等
     */
    private fun compareVersionName(version1: String, version2: String): Int {
        val v1Parts = version1.split(".").mapNotNull { it.toIntOrNull() }
        val v2Parts = version2.split(".").mapNotNull { it.toIntOrNull() }

        val maxLen = maxOf(v1Parts.size, v2Parts.size)

        for (i in 0 until maxLen) {
            val v1 = v1Parts.getOrElse(i) { 0 }
            val v2 = v2Parts.getOrElse(i) { 0 }

            if (v1 != v2) {
                return v1 - v2
            }
        }

        return 0
    }

    private data class GitHubRelease(
        val versionName: String,
        val versionCode: Int,
        val notes: String,
        val pageUrl: String,
        val apkUrl: String?
    )

    private fun JsonElement.asObjectOrNull(): JsonObject? =
        if (isJsonObject) asJsonObject else null

    private fun JsonObject.string(name: String): String {
        val element = get(name) ?: return ""
        return if (element.isJsonPrimitive) element.asString else ""
    }

    private fun JsonObject.bool(name: String): Boolean {
        val element = get(name) ?: return false
        return element.isJsonPrimitive &&
            element.asJsonPrimitive.isBoolean &&
            element.asBoolean
    }

    private companion object {
        val VERSION_PATTERN = Regex("^\\d+(\\.\\d+)*$")
    }
}
