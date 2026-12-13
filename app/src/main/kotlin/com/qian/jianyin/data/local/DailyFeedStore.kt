package com.qian.jianyin

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.qian.jianyin.netease.NeteaseSongSearchResult
import java.time.LocalDate
import java.time.LocalTime

/**
 * 每天生成一份的推荐内容缓存（个人日推 / 私人雷达）。
 *
 * 网易云的日推和雷达都是一天只生成一份，按内容日缓存可以避免切页、重启、重复刷新时的
 * 多余请求，也让「今天已经拿到的内容」在离线时仍可播放。
 */
object DailyFeedStore {
    const val FEED_DAILY = "daily_recommend"
    const val FEED_RADAR = "private_radar"

    /**
     * 网易云每日推荐在早上切换，凌晨拉到的仍是前一天内容。
     * 日切前统一记到前一天，避免把旧内容存成“今天”的缓存后一整天都不再刷新。
     */
    private const val CONTENT_ROLLOVER_HOUR = 7

    // 旧版本按日历日缓存，凌晨可能已经把昨天的内容存成了今天的。换一份存储，让旧缓存自然失效。
    private const val PREFS_NAME = "daily_feed_prefs_v2"

    private val gson = Gson()

    data class CachedFeed(
        val date: String,
        val songs: List<NeteaseSongSearchResult>
    )

    /** 当前内容日：7 点前仍算前一天。 */
    fun contentDay(): String {
        val now = LocalDate.now()
        val day = if (LocalTime.now().hour < CONTENT_ROLLOVER_HOUR) now.minusDays(1) else now
        return day.toString()
    }

    private fun dateKey(feed: String) = "${feed}_date"
    private fun songsKey(feed: String) = "${feed}_songs"

    /** 读取缓存，非当前内容日或解析失败时返回 null */
    fun load(context: Context, feed: String): CachedFeed? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val date = prefs.getString(dateKey(feed), null)?.takeIf { it.isNotBlank() } ?: return null
        if (date != contentDay()) return null
        val json = prefs.getString(songsKey(feed), null)?.takeIf { it.isNotBlank() } ?: return null
        return try {
            val type = object : TypeToken<List<NeteaseSongSearchResult>>() {}.type
            val songs: List<NeteaseSongSearchResult> = gson.fromJson(json, type) ?: return null
            if (songs.isEmpty()) null else CachedFeed(date, songs)
        } catch (_: Exception) {
            null
        }
    }

    fun save(context: Context, feed: String, date: String, songs: List<NeteaseSongSearchResult>) {
        if (songs.isEmpty()) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(dateKey(feed), date)
            .putString(songsKey(feed), gson.toJson(songs))
            .apply()
    }

    fun clear(context: Context, feed: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(dateKey(feed))
            .remove(songsKey(feed))
            .apply()
    }
}
