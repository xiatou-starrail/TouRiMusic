package com.qian.jianyin

import android.content.Context
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * GitHub 上的一个人（开发者或贡献者）
 */
data class GitHubPerson(
    val login: String,
    val name: String,
    val bio: String,
    val avatarUrl: String,
    val profileUrl: String,
    val contributions: Int = 0
)

/** 关于页展示的人员信息 */
data class GitHubPeople(
    val developers: List<GitHubPerson>,
    val contributors: List<GitHubPerson>
)

/**
 * 从 GitHub 拉取开发者与贡献者
 *
 * - 开发者：仓库 owner（/users/{owner}）
 * - 贡献者：/repos/{owner}/{repo}/contributors（排除 owner 与机器人）
 * 请求统一走 [GitHubRouting]，自动选择可用加速源。
 */
class GitHubPeopleLoader(private val context: Context) {
    private val routing = GitHubRouting.get(context)

    /**
     * @return 拉取结果，两个接口都失败时返回 null（调用方继续用内置数据）
     */
    suspend fun load(): GitHubPeople? {
        val cached = cachedPeople()
        if (cached != null) return cached

        val owner = loadOwner()
        val contributors = loadContributors()
        if (owner == null && contributors.isEmpty()) return null

        val people = GitHubPeople(
            developers = listOfNotNull(owner),
            contributors = contributors.filterNot { person ->
                person.login.equals(owner?.login, ignoreCase = true)
            }
        )
        cachePeople(people)
        return people
    }

    private fun cachedPeople(): GitHubPeople? {
        val value = cached
        if (value == null) return null
        return value.takeIf { System.currentTimeMillis() - cachedAt in 0 until CACHE_TTL_MS }
    }

    private fun cachePeople(people: GitHubPeople) {
        cached = people
        cachedAt = System.currentTimeMillis()
    }

    private suspend fun loadOwner(): GitHubPerson? {
        val body = routing.fetch(GitHubRouting.OWNER_API_URL)?.body ?: return null
        val obj = parseObject(body) ?: return null
        val login = obj.string("login").ifBlank { GitHubRouting.OWNER }
        return buildPerson(obj, login)
    }

    private suspend fun loadContributors(): List<GitHubPerson> {
        val body = routing.fetch(GitHubRouting.CONTRIBUTORS_API_URL)?.body ?: return emptyList()
        val array = runCatching { JsonParser.parseString(body) }
            .getOrNull()
            ?.takeIf { it.isJsonArray }
            ?.asJsonArray
            ?: return emptyList()

        return array.mapNotNull { element ->
            val obj = element.objectOrNull() ?: return@mapNotNull null
            if (obj.string("type").equals("Bot", ignoreCase = true)) return@mapNotNull null
            val login = obj.string("login")
            if (login.isBlank()) return@mapNotNull null
            buildPerson(obj, login)
        }
    }

    private fun buildPerson(obj: JsonObject, login: String): GitHubPerson {
        val avatar = obj.string("avatar_url")
        return GitHubPerson(
            login = login,
            name = obj.string("name").ifBlank { login },
            // 卡片是单行展示，简介里的换行折成空格
            bio = obj.string("bio").replace(WHITESPACE, " ").trim(),
            avatarUrl = avatar,
            profileUrl = obj.string("html_url").ifBlank { "https://github.com/$login" },
            contributions = obj.int("contributions")
        )
    }

    private fun parseObject(body: String): JsonObject? =
        runCatching { JsonParser.parseString(body) }
            .getOrNull()
            ?.takeIf { it.isJsonObject }
            ?.asJsonObject

    private fun JsonElement.objectOrNull(): JsonObject? =
        if (isJsonObject) asJsonObject else null

    private fun JsonObject.string(name: String): String {
        val element = get(name) ?: return ""
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isString) {
            element.asString
        } else {
            ""
        }
    }

    private fun JsonObject.int(name: String): Int {
        val element = get(name) ?: return 0
        return if (element.isJsonPrimitive && element.asJsonPrimitive.isNumber) {
            runCatching { element.asInt }.getOrDefault(0)
        } else {
            0
        }
    }

    private companion object {
        private val WHITESPACE = Regex("\\s+")
        private const val CACHE_TTL_MS = 10L * 60L * 1000L

        @Volatile
        private var cached: GitHubPeople? = null

        @Volatile
        private var cachedAt: Long = 0L
    }
}
