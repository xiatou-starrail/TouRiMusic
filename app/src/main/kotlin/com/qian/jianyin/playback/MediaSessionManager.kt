package com.qian.jianyin

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import com.qian.jianyin.playback.AudioPlaybackService

/**
 * 媒体会话管理器（委托层）
 *
 * 实际的 MediaSession 和通知管理已移至 AudioPlaybackService。
 * 此类保留原有 API，委托给 AudioPlaybackService，保证 MusicViewModel 无需大幅修改。
 *
 * @property context 应用上下文
 */
class MediaSessionManager private constructor(context: Context) {

    companion object {
        @Volatile
        private var instance: MediaSessionManager? = null

        fun getInstance(context: Context): MediaSessionManager {
            return instance ?: synchronized(this) {
                instance ?: MediaSessionManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext: Context = context.applicationContext
    private var isInitialized = false

    /**
     * 媒体控制回调接口
     * 用于接收媒体控制命令并传递给 ViewModel 处理。
     */
    interface MediaControlCallback {
        fun onPlay()
        fun onPause()
        fun onNext()
        fun onPrevious()
        fun onStop()
        fun onSeekTo(position: Long)
    }

    /**
     * 当前生效的控制回调。
     *
     * 赋值的同时推给正在运行的 AudioPlaybackService：Activity 重建后
     * 新 ViewModel 的回调必须立刻生效，否则系统控件会一直打到旧的、已销毁的实例上。
     */
    var controlCallback: MediaControlCallback? = null
        set(value) {
            field = value
            AudioPlaybackService.applyControlCallback(value)
        }

    /** 回调代号，用于 Activity 退出时只解除自己挂上的那个回调。 */
    private var callbackToken = 0L

    /**
     * 挂上控制回调并返回代号。旧的 Activity 销毁时不至于把新 Activity 的回调清掉。
     */
    @Synchronized
    fun attachControlCallback(callback: MediaControlCallback): Long {
        callbackToken += 1
        controlCallback = callback
        return callbackToken
    }

    @Synchronized
    fun detachControlCallback(token: Long) {
        if (token != callbackToken) return
        controlCallback = null
    }

    /**
     * 初始化：启动 AudioPlaybackService 并设置回调。
     * AudioPlaybackService 会在 onCreate 中创建 MediaSession 和通知渠道。
     */
    fun initialize() {
        if (isInitialized) {
            Log.d("MediaSession", "媒体会话已初始化，跳过重复初始化")
            // 服务可能已被系统重建，重新把当前回调推过去
            AudioPlaybackService.applyControlCallback(controlCallback)
            return
        }

        Log.d("MediaSession", "启动 AudioPlaybackService")
        try {
            val intent = Intent(appContext, AudioPlaybackService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                appContext.startForegroundService(intent)
            } else {
                appContext.startService(intent)
            }

            // 将 controlCallback 传递给 AudioPlaybackService
            AudioPlaybackService.applyControlCallback(controlCallback)
            isInitialized = true
        } catch (e: Exception) {
            Log.e("MediaSession", "启动 AudioPlaybackService 失败", e)
        }
    }

    /** 委托给 AudioPlaybackService。force 用于 seek 这类必须让系统立刻对齐的位置跳变。 */
    fun updatePlaybackState(isPlaying: Boolean, position: Long = 0L, force: Boolean = false) {
        AudioPlaybackService.updatePlaybackState(appContext, isPlaying, position, force)
    }

    /** 委托给 AudioPlaybackService */
    fun updateMetadata(
        title: String,
        artist: String,
        album: String? = null,
        duration: Long = 0L,
        artworkUrl: String? = null
    ) {
        AudioPlaybackService.updateMetadata(appContext, title, artist, album, duration, artworkUrl)
    }

    /** 委托给 AudioPlaybackService */
    fun showNotification(artworkBitmap: android.graphics.Bitmap? = null) {
        AudioPlaybackService.notifyPlayState(isPlaying = true)
    }

    /** 委托给 AudioPlaybackService */
    fun hideNotification() {
        // 通知由 AudioPlaybackService 管理，停止播放时会自动处理
    }

    /**
     * 获取媒体会话实例（委托到 AudioPlaybackService）
     */
    fun getMediaSession(): MediaSessionCompat? {
        return AudioPlaybackService.getMediaSession(appContext)
    }

    /**
     * 释放资源
     */
    fun release() {
        controlCallback = null
    }
}

/**
 * AudioPlaybackService 扩展：设置 controlCallback
 * 将回调写入静态持有者，新服务在 onCreate 时读取；
 * 如果服务已在运行，直接设置到实例上。
 */
fun AudioPlaybackService.Companion.setControlCallback(context: Context, callback: MediaSessionManager.MediaControlCallback?) {
    AudioPlaybackService.pendingControlCallback = callback
}

/**
 * AudioPlaybackService 扩展：获取 MediaSession
 */
fun AudioPlaybackService.Companion.getMediaSession(context: Context): MediaSessionCompat? {
    return null // 由 AudioPlaybackService 内部管理，不暴露给外部
}
