package com.qian.jianyin.netease.api

import org.json.JSONObject
import java.io.IOException

/**
 * 网易云手机号验证码登录。
 *
 * 发送验证码和登录必须复用同一个 [NeteaseClient]：短信接口下发的临时 Cookie
 * 要跟着登录请求一起带回去，否则会被风控当成新设备。
 */
class NeteasePhoneAuthClient {
    private val client = NeteaseClient()

    @Throws(IOException::class)
    fun sendCode(phone: String, countryCode: String = "86") {
        val raw = client.callEApi(
            path = "/sms/captcha/sent",
            params = mapOf(
                "cellphone" to phone,
                "ctcode" to countryCode
            ),
            usePersistedCookies = false
        )
        ensureSuccess(JSONObject(raw))
    }

    @Throws(IOException::class)
    fun login(phone: String, code: String, countryCode: String = "86"): Map<String, String> {
        val raw = client.callEApi(
            path = "/w/login/cellphone",
            params = mapOf(
                "phone" to phone,
                "countrycode" to countryCode,
                "remember" to "true",
                "type" to "1",
                "captcha" to code
            ),
            usePersistedCookies = false
        )
        val root = JSONObject(raw)
        ensureSuccess(root)

        val cookies = linkedMapOf<String, String>()
        client.getCookies().forEach { (key, value) -> cookies[key] = value }
        parseCookieString(root.optString("cookie")).forEach { (key, value) -> cookies[key] = value }
        if (cookies["MUSIC_U"].isNullOrBlank()) {
            throw IOException("登录响应没有返回有效会话，请改用网页登录")
        }
        return cookies
    }

    private fun ensureSuccess(root: JSONObject) {
        val code = root.optInt("code", -1)
        if (code in 200..299) return
        val message = root.optString("message").ifBlank { root.optString("msg") }
        val challenge = root.optJSONObject("data")
            ?.optString("redirectUrl").orEmpty().isNotBlank() ||
            root.optJSONObject("data")?.optString("checkToken").orEmpty().isNotBlank() ||
            code in setOf(702, 8810, 8820, 8830, 8860) ||
            code in 10001..10004
        throw IOException(
            if (challenge) {
                "网易云要求额外安全验证，请改用网页登录或扫码登录"
            } else {
                message.ifBlank { "网易云请求失败（$code）" }
            }
        )
    }

    private fun parseCookieString(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val ignored = setOf("path", "domain", "max-age", "expires", "samesite", "secure", "httponly")
        return raw.split(';')
            .mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) return@mapNotNull null
                val key = part.substring(0, index).trim()
                val value = part.substring(index + 1).trim()
                if (key.isBlank() || value.isBlank() || key.lowercase() in ignored) null else key to value
            }
            .toMap()
    }
}
