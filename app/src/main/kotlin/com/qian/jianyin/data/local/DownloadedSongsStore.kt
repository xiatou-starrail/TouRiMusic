package com.qian.jianyin

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import com.google.gson.Gson
import java.io.File
import java.security.MessageDigest

/**
 * 已下载歌曲索引。
 *
 * 下载完成时把文件的 SHA-256、大小和修改时间一起记下来。列表判断时先比文件元数据，
 * 只有元数据变了才重新读完整文件算哈希；既避免同名文件误亮徽章，也不会滚动时反复
 * 把每首几 MB 的音频从头读一遍。
 */
object DownloadedSongsStore {
    private const val PREFS_NAME = "downloaded_songs"
    private const val TAG = "DownloadedSongsStore"

    private val gson = Gson()

    private data class Entry(
        val uri: String,
        val sha256: String,
        val size: Long,
        val modified: Long
    )

    private data class FileStats(val size: Long, val modified: Long)

    private data class Fingerprint(
        val sha256: String,
        val size: Long,
        val modified: Long
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 歌曲的稳定标识；优先用平台 id，避免歌名 / 歌手改名后索引串位。 */
    fun songKey(song: Song): String = when {
        song.source == SongSource.NETEASE && song.id.isNotBlank() -> "netease:${song.id}"
        song.isBiliVideo || song.bvid.isNotBlank() ->
            "bili:${song.bvid.ifBlank { song.id }}:${song.cid}"
        song.id.isNotBlank() -> "${song.source.name.lowercase()}:${song.id}"
        else -> "${song.source.name.lowercase()}:${song.url}"
    }

    /** 下载完成后调用，记录当前文件内容的 SHA-256。 */
    fun recordDownloaded(context: Context, song: Song, uri: Uri): Boolean {
        val fingerprint = fingerprint(context, uri) ?: return false
        val entry = Entry(
            uri = uri.toString(),
            sha256 = fingerprint.sha256,
            size = fingerprint.size,
            modified = fingerprint.modified
        )
        prefs(context).edit()
            .putString(songKey(song), gson.toJson(entry))
            .apply()
        return true
    }

    /** 文件存在且内容与下载时记录的哈希一致，才认为这首歌已下载。 */
    fun isDownloaded(context: Context, song: Song, uri: Uri?): Boolean {
        if (uri == null) return false
        val key = songKey(song)
        val stored = prefs(context).getString(key, null)?.let {
            runCatching { gson.fromJson(it, Entry::class.java) }.getOrNull()
        }
        val stats = fileStats(context, uri) ?: return false

        // 快路径：路径、大小、修改时间都没变，说明下载后没被替换或改动过。
        if (stored != null &&
            stored.sha256.isNotBlank() &&
            stored.uri == uri.toString() &&
            stored.size == stats.size &&
            stored.modified == stats.modified
        ) {
            return true
        }

        val fingerprint = fingerprint(context, uri, stats) ?: return false
        if (stored == null) {
            // 老版本下载没有索引：第一次发现时补建，后续就按哈希校验。
            recordFingerprint(context, key, uri, fingerprint)
            return true
        }
        if (fingerprint.sha256 == stored.sha256) {
            recordFingerprint(context, key, uri, fingerprint)
            return true
        }

        Log.w(TAG, "文件哈希不匹配，移除已下载标记: ${song.name} - ${song.artist}")
        prefs(context).edit().remove(key).apply()
        return false
    }

    private fun recordFingerprint(context: Context, key: String, uri: Uri, fp: Fingerprint) {
        val entry = Entry(uri.toString(), fp.sha256, fp.size, fp.modified)
        prefs(context).edit().putString(key, gson.toJson(entry)).apply()
    }

    private fun fingerprint(
        context: Context,
        uri: Uri,
        knownStats: FileStats? = null
    ): Fingerprint? {
        val stats = knownStats ?: fileStats(context, uri) ?: return null
        val digest = MessageDigest.getInstance("SHA-256")
        val input = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            ?: return null
        input.use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        val hex = digest.digest().joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return Fingerprint(hex, stats.size, stats.modified)
    }

    private fun fileStats(context: Context, uri: Uri): FileStats? {
        if (uri.scheme == "file") {
            val file = uri.path?.let(::File) ?: return null
            if (!file.isFile) return null
            return FileStats(file.length(), file.lastModified())
        }

        var size = -1L
        var modified = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                    if (modifiedIndex >= 0 && !cursor.isNull(modifiedIndex)) modified = cursor.getLong(modifiedIndex)
                }
            }
        }
        if (size < 0) return null
        return FileStats(size, modified)
    }
}
