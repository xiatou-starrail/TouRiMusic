package com.qian.jianyin.sync

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/**
 * 本地待同步的歌单增删记录。
 *
 * 操作先落这里（纯本地写，不发网络），进入歌单时由
 * [NeteasePlaylistMutationSync.flush] 一次性推给网易云账号。
 * 这样连续删几十首只会在下次进歌单时合并成批量请求。
 */
object LocalPlaylistMutationQueue {

    /**
     * @property songKey 网易云歌曲 id 或 B 站 bvid；为空表示无效记录
     */
    data class Entry(
        val songKey: String? = null,
        val added: Boolean = false,
        val ts: Long = 0L
    )

    private const val PREFS = "playlist_sync_queue"
    private const val KEY_PENDING = "pending"
    private val gson = Gson()

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun enqueue(context: Context, playlistId: String, songKey: String, added: Boolean) {
        if (playlistId.isBlank() || songKey.isBlank()) return
        val all = readAll(context).toMutableMap()
        val list = (all[playlistId] ?: emptyList()).toMutableList()
        list.add(Entry(songKey, added, System.currentTimeMillis()))
        all[playlistId] = list
        writeAll(context, all)
    }

    @Synchronized
    fun peek(context: Context, playlistId: String): List<Entry> =
        readAll(context)[playlistId]?.filter { !it.songKey.isNullOrBlank() }?.toList() ?: emptyList()

    @Synchronized
    fun consume(context: Context, playlistId: String, consumed: List<Entry>) {
        if (consumed.isEmpty()) return
        val all = readAll(context).toMutableMap()
        val list = all[playlistId]?.toMutableList() ?: return
        list.removeAll { it in consumed }
        if (list.isEmpty()) all.remove(playlistId) else all[playlistId] = list
        writeAll(context, all)
    }

    /** 是否还有没推给账号的变更 */
    fun hasPending(context: Context, playlistId: String): Boolean =
        peek(context, playlistId).isNotEmpty()

    private fun readAll(context: Context): Map<String, List<Entry>> {
        val json = prefs(context).getString(KEY_PENDING, null) ?: return emptyMap()
        return try {
            val type = object : TypeToken<Map<String, List<Entry>>>() {}.type
            gson.fromJson<Map<String, List<Entry>>>(json, type) ?: emptyMap()
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun writeAll(context: Context, all: Map<String, List<Entry>>) {
        prefs(context).edit().putString(KEY_PENDING, gson.toJson(all)).apply()
    }
}
