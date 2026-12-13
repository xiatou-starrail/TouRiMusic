package com.qian.jianyin.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import android.util.LruCache
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat as MediaNotificationCompat
import androidx.media.session.MediaButtonReceiver
import com.qian.jianyin.MainActivity
import com.qian.jianyin.MediaSessionManager
import kotlinx.coroutines.*
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 统一音频播放服务
 *
 * 一个服务统一管理：
 * - MediaSession（媒体会话，处理蓝牙/线控/系统通知栏控制）
 * - 前台通知（既是保活通知也是媒体控制通知，只有 ONE 通知）
 * - WakeLock（CPU 唤醒锁）
 * - Audio Becoming Noisy（耳机拔出自动暂停）
 *
 * 参考 NeriPlayer 的 AudioPlayerService 架构，避免多通知抢音频焦点的问题。
 */
class AudioPlaybackService : Service() {

    companion object {
        private const val TAG = "AudioPlaybackSvc"
        private const val CHANNEL_ID = "jianyin_playback_channel"
        private const val NOTIFICATION_ID = 101

        /**
         * 通知大图标的最大边长。超过这个尺寸的封面一律采样解码：
         * 全尺寸 ARGB 像素走 native heap，一张 1080px 的图就是 4.6MB，
         * 攒一晚上就成了 VmSwap 里的那 598MB。
         * 另外 320px×4B = 400KB，塞进 MediaMetadata 走 binder 也不会顶到
         * 1MB 的 parcel 上限，SystemUI 那边不用再截断重排。
         */
        private const val MAX_ARTWORK_EDGE = 320

        /** 单张封面允许读入内存的上限，超过直接放弃，别把几十兆塞进 java heap。 */
        private const val MAX_ARTWORK_BYTES = 8 * 1024 * 1024

        /** 封面缓存总量上限（512px 采样后约 1MB/张）。 */
        private const val ARTWORK_CACHE_BYTES = 6 * 1024 * 1024

        /**
         * 播放中位置允许的系统外推误差。
         * 系统按 setState 的 speed 自己算当前位置，所以只有真跳了（seek、切歌、
         * 缓冲卡了一下）才值得重推一次；稳态下这个阈值让会话几乎不再被写。
         */
        private const val SESSION_POSITION_RESYNC_MS = 1000L

        // Intent Actions（通知按钮点击后发回 Service 的 action）
        const val ACTION_PLAY = "com.qian.jianyin.action.PLAY"
        const val ACTION_PAUSE = "com.qian.jianyin.action.PAUSE"
        const val ACTION_NEXT = "com.qian.jianyin.action.NEXT"
        const val ACTION_PREV = "com.qian.jianyin.action.PREVIOUS"
        const val ACTION_STOP = "com.qian.jianyin.action.STOP"
        const val ACTION_SEEK_TO = "com.qian.jianyin.action.SEEK_TO"

        @Volatile
        private var instance: AudioPlaybackService? = null

        /** 静态回调持有者，用于 ViewModel 设置回调后服务读取 */
        @Volatile
        var pendingControlCallback: MediaSessionManager.MediaControlCallback? = null

        // ---------- 供外部（ViewModel）调用的静态方法 ----------

        fun updatePlaybackState(
            context: Context,
            isPlaying: Boolean,
            position: Long = 0L,
            force: Boolean = false
        ) {
            instance?.apply {
                // 延迟绑定：如果回调还没设置（在 MainActivity 启动了服务但 ViewModel 还没初始化），现在绑定
                if (controlCallback == null) {
                    pendingControlCallback?.let {
                        controlCallback = it
                        pendingControlCallback = null
                    }
                }
                updatePlaybackStateInternal(isPlaying, position, force)
            }
        }

        /** 播放速度变化时同步进会话，位置外推才准。服务没起来时先存着，onCreate 再取。 */
        fun updatePlaybackSpeed(speed: Float) {
            val clamped = speed.coerceIn(0.25f, 4.0f)
            pendingPlaybackSpeed = clamped
            instance?.playbackSpeed = clamped
        }

        @Volatile
        private var pendingPlaybackSpeed: Float = 1.0f

        fun updateMetadata(
            context: Context,
            title: String,
            artist: String,
            album: String? = null,
            duration: Long = 0L,
            artworkUrl: String? = null
        ) {
            instance?.updateMetadataInternal(title, artist, album, duration, artworkUrl)
        }

        fun acquireWakeLock(context: Context) {
            instance?.acquireWakeLockInternal()
        }

        fun releaseWakeLock(context: Context) {
            instance?.releaseWakeLockInternal()
        }

        fun notifyPlayState(isPlaying: Boolean) {
            instance?.updateNotification()
        }
        /**
         * 把控制回调写到正在运行的服务实例上。
         *
         * 只写静态 pending 的话，Activity 重建后新回调永远进不了已启动的服务，
         * 系统控件就会一直打到已经销毁的旧 ViewModel。
         */
        fun applyControlCallback(callback: MediaSessionManager.MediaControlCallback?) {
            pendingControlCallback = callback
            instance?.controlCallback = callback
        }
    }

    // --- 核心组件 ---
    private lateinit var mediaSession: MediaSessionCompat
    private val notificationManager: NotificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    // --- WakeLock ---
    private var wakeLock: PowerManager.WakeLock? = null

    // --- 状态 ---
    private var isPlaying = false
    private var latestPosition: Long = 0L
    private var currentMetadata: MediaMetadataCompat? = null
    private var currentArtworkBitmap: Bitmap? = null
    private var currentArtworkUrl: String? = null

    /** 当前播放速度，写进 PlaybackState 让系统自己外推位置。 */
    @Volatile
    private var playbackSpeed: Float = 1.0f

    /**
     * 封面位图缓存。
     *
     * 原先是无界 mutableMap：一晚上几十上百首歌的封面全尺寸 ARGB 全留着，
     * 像素在 native heap，之后谁也不碰，被压进 zram 也收不回来 ——
     * 这就是 Native Heap alloc 654MB / VmSwap 598MB 的主要来源。
     * 现在按字节限 6MB，换图时主动 recycle。
     */
    private val artworkCache = object : LruCache<String, Bitmap>(ARTWORK_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount

        override fun entryRemoved(evicted: Boolean, key: String, oldValue: Bitmap, newValue: Bitmap?) {
            // 还在显示的那张不能回收，等 swapArtwork 换下来再处理
            if (oldValue !== newValue && oldValue !== currentArtworkBitmap) {
                oldValue.recycle()
            }
        }
    }

    // --- 上一帧推给系统的会话状态，用于丢掉重复推送 ---
    private var pushedState: Int = PlaybackStateCompat.STATE_NONE
    private var pushedPosition: Long = -1L
    private var pushedAt: Long = 0L

    // --- 通知内容签名，内容没变就不 notify ---
    private var notifiedSignature: String? = null

    // --- 元数据签名，内容没变就不 setMetadata ---
    private var metadataSignature: String? = null

    // --- 协程 ---
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // --- 耳机拔出广播 ---
    private lateinit var becomingNoisyReceiver: BroadcastReceiver

    // --- 回调（通知 ViewModel） ---
    var controlCallback: MediaSessionManager.MediaControlCallback? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        playbackSpeed = pendingPlaybackSpeed
        Log.d(TAG, "onCreate, speed=$playbackSpeed")

        // 从静态持有者读取回调（由 MediaSessionManager.initialize() 设置）
        pendingControlCallback?.let {
            controlCallback = it
            pendingControlCallback = null
        }

        createNotificationChannel()

        // 创建 MediaSessionCompat
        mediaSession = MediaSessionCompat(this, "JianyinMusicSession").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                        MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            setCallback(mediaSessionCallback)
            isActive = true
        }

        // 立即进入前台（bootstrap 通知）
        startForegroundImmediately(buildBootstrapNotification())

        // 注册耳机拔出广播
        becomingNoisyReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && isPlaying) {
                    Log.d(TAG, "耳机拔出，暂停播放")
                    controlCallback?.onPause()
                }
            }
        }
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(becomingNoisyReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(becomingNoisyReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand action=${intent?.action} flags=$flags startId=$startId")

        // 处理媒体按钮（来自 MediaButtonReceiver）
        if (intent != null) {
            MediaButtonReceiver.handleIntent(mediaSession, intent)
        }

        when (intent?.action) {
            ACTION_PLAY -> {
                controlCallback?.onPlay()
                updatePlaybackStateInternal(true, latestPosition)
            }
            ACTION_PAUSE -> {
                controlCallback?.onPause()
                updatePlaybackStateInternal(false, latestPosition)
            }
            ACTION_NEXT -> {
                controlCallback?.onNext()
            }
            ACTION_PREV -> {
                controlCallback?.onPrevious()
            }
            ACTION_STOP -> {
                controlCallback?.onStop()
                hideNotification()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SEEK_TO -> {
                val pos = intent.getLongExtra("position", 0L)
                controlCallback?.onSeekTo(pos)
            }
            null -> {
                // 被系统杀死后由 START_STICKY 重建，无 Intent
                Log.d(TAG, "Sticky restart, no intent")
            }
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.d(TAG, "onTaskRemoved — 保持播放")
        if (isPlaying) {
            // 播放中不做任何事，保持服务运行
        }
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy")
        instance = null
        unregisterReceiver(becomingNoisyReceiver)
        serviceScope.cancel()
        releaseWakeLockInternal()
        mediaSession.isActive = false
        mediaSession.release()
        super.onDestroy()
    }

    // ========== MediaSession Callback ==========

    private val mediaSessionCallback = object : MediaSessionCompat.Callback() {
        override fun onPlay() {
            Log.d(TAG, "MediaSession: onPlay")
            controlCallback?.onPlay()
            updatePlaybackStateInternal(true, latestPosition)
        }

        override fun onPause() {
            Log.d(TAG, "MediaSession: onPause")
            controlCallback?.onPause()
            updatePlaybackStateInternal(false, latestPosition)
        }

        override fun onStop() {
            Log.d(TAG, "MediaSession: onStop")
            controlCallback?.onStop()
            hideNotification()
        }

        override fun onSkipToNext() {
            Log.d(TAG, "MediaSession: onSkipToNext")
            controlCallback?.onNext()
        }

        override fun onSkipToPrevious() {
            Log.d(TAG, "MediaSession: onSkipToPrevious")
            controlCallback?.onPrevious()
        }

        override fun onSeekTo(pos: Long) {
            Log.d(TAG, "MediaSession: onSeekTo $pos")
            controlCallback?.onSeekTo(pos)
        }

        override fun onMediaButtonEvent(mediaButtonEvent: Intent?): Boolean {
            if (mediaButtonEvent == null) return false
            val keyEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mediaButtonEvent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                mediaButtonEvent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
            if (keyEvent != null && keyEvent.action == KeyEvent.ACTION_DOWN) {
                when (keyEvent.keyCode) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (isPlaying) controlCallback?.onPause() else controlCallback?.onPlay()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        controlCallback?.onPlay()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        controlCallback?.onPause()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        controlCallback?.onNext()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        controlCallback?.onPrevious()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_STOP -> {
                        controlCallback?.onStop()
                        return true
                    }
                }
            }
            return super.onMediaButtonEvent(mediaButtonEvent)
        }
    }

    // ========== 播放状态 / 元数据 更新 ==========

    fun updatePlaybackStateInternal(isPlaying: Boolean, position: Long = 0L, force: Boolean = false) {
        this.isPlaying = isPlaying
        this.latestPosition = position

        val state = if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED

        // 播放中系统会按 speed 自己外推位置，同状态下只有位置真的跳了才需要重推。
        // 每 50ms 无条件重推的代价是：MediaSessionService 每秒被 binder 打 19 次、
        // SystemUI 媒体面板跟着重建、NotificationManager 被限流砍到 6 次/秒、
        // 厂商呼吸灯钩子每次都跑 —— 后台放歌光这条链路就吃掉大半主线程 CPU。
        val extrapolated = if (pushedState == PlaybackStateCompat.STATE_PLAYING) {
            pushedPosition + ((SystemClock.elapsedRealtime() - pushedAt) * playbackSpeed).toLong()
        } else {
            pushedPosition
        }
        val drift = position - extrapolated
        val needsPush = force || state != pushedState ||
                drift > SESSION_POSITION_RESYNC_MS ||
                -drift > SESSION_POSITION_RESYNC_MS

        if (!needsPush) return

        pushedState = state
        pushedPosition = position
        pushedAt = SystemClock.elapsedRealtime()

        val stateBuilder = PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SEEK_TO
            )
            .setState(state, position, if (isPlaying) playbackSpeed else 0f)

        mediaSession.setPlaybackState(stateBuilder.build())
        updateNotification()
    }

    fun updateMetadataInternal(
        title: String,
        artist: String,
        album: String? = null,
        duration: Long = 0L,
        artworkUrl: String? = null
    ) {
        // 同样的元数据不重复 setMetadata。
        // ExoPlayer 每次重新进 READY 都会触发一次，而 setMetadata 要带着封面过 binder，
        // 反复推会让 SystemUI 的媒体面板反复重建。
        val signature = "$title|$artist|${album ?: ""}|$duration|${artworkUrl ?: ""}"
        if (signature == metadataSignature) return
        metadataSignature = signature

        val metadataBuilder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, album ?: "未知专辑")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)

        currentArtworkBitmap?.let {
            metadataBuilder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it)
        }

        currentMetadata = metadataBuilder.build()
        mediaSession.setMetadata(currentMetadata)

        // 异步加载封面
        if (artworkUrl != null && artworkUrl != currentArtworkUrl) {
            currentArtworkUrl = artworkUrl
            loadArtworkAsync(artworkUrl)
        } else {
            updateNotification()
        }
    }

    private fun loadArtworkAsync(artworkUrl: String) {
        artworkCache.get(artworkUrl)?.let {
            applyArtwork(it)
            updateNotification()
            return
        }

        serviceScope.launch(Dispatchers.IO) {
            try {
                val bitmap = decodeArtwork(artworkUrl)
                if (bitmap == null) {
                    withContext(Dispatchers.Main) { updateNotification() }
                    return@launch
                }
                if (artworkUrl == currentArtworkUrl) {
                    artworkCache.put(artworkUrl, bitmap)
                    withContext(Dispatchers.Main) {
                        applyArtwork(bitmap)
                        updateNotification()
                    }
                } else {
                    // 解码期间已经切歌了，这张没人要，立刻把像素还给系统
                    bitmap.recycle()
                }
            } catch (e: Exception) {
                Log.e(TAG, "加载封面失败", e)
                withContext(Dispatchers.Main) {
                    updateNotification()
                }
            }
        }
    }

    /**
     * 换封面：先把会话里的 metadata 换成新图，再把旧图的像素还回去。
     *
     * 顺序不能反：旧图在被 recycle 之前一直挂在 currentMetadata 上，
     * 先 recycle 再 setMetadata 的话，SystemUI 那边 seq 到的就是一张已回收的位图。
     */
    private fun applyArtwork(bitmap: Bitmap) {
        val previous = currentArtworkBitmap
        currentArtworkBitmap = bitmap
        updateMetadataArtworkInternal(bitmap)

        if (previous != null && previous !== bitmap && !artworkCache.snapshot().containsValue(previous)) {
            try {
                previous.recycle()
            } catch (e: Exception) {
                Log.w(TAG, "回收旧封面失败: ${e.message}")
            }
        }
    }

    private fun updateMetadataArtworkInternal(bitmap: Bitmap) {
        currentMetadata?.let { metadata ->
            val updated = MediaMetadataCompat.Builder(metadata)
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bitmap)
                .build()
            currentMetadata = updated
            mediaSession.setMetadata(updated)
        }
    }

    /** 封面统一入口：先把整张图读进内存（有大小上限），再按 [MAX_ARTWORK_EDGE] 采样解码。 */
    private fun decodeArtwork(source: String): Bitmap? {
        val bytes = readArtworkBytes(source) ?: return null
        return if (source.lowercase().endsWith(".gif")) {
            decodeGifFirstFrame(bytes)
        } else {
            decodeSampledBitmap(bytes)
        }
    }

    private fun readArtworkBytes(source: String): ByteArray? {
        return try {
            when {
                source.startsWith("http") -> {
                    val connection = URL(source).openConnection() as HttpURLConnection
                    connection.doInput = true
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 15_000
                    connection.connect()
                    connection.inputStream.use { it.readArtworkBytes() }
                }
                source.startsWith("content://") ->
                    contentResolver.openInputStream(Uri.parse(source))?.use { it.readArtworkBytes() }
                else -> {
                    val file = File(source)
                    if (file.exists()) file.inputStream().use { it.readArtworkBytes() } else null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "读取封面流失败: $source", e)
            null
        }
    }

    /** 有上限地读完整个流；超过 [MAX_ARTWORK_BYTES] 直接放弃，别把几十兆塞进 java heap。 */
    private fun InputStream.readArtworkBytes(): ByteArray? {
        val buffer = java.io.ByteArrayOutputStream(64 * 1024)
        val chunk = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = read(chunk)
            if (read < 0) break
            total += read
            if (total > MAX_ARTWORK_BYTES) return null
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }

    private fun decodeSampledBitmap(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** 二分找采样率：结果长边落在 [MAX_ARTWORK_EDGE, 2 * MAX_ARTWORK_EDGE) 之内。 */
    private fun sampleSizeFor(width: Int, height: Int): Int {
        var sample = 1
        var longest = maxOf(width, height)
        while (longest / 2 >= MAX_ARTWORK_EDGE) {
            longest /= 2
            sample *= 2
        }
        return sample
    }

    private fun decodeGifFirstFrame(bytes: ByteArray): Bitmap? {
        return try {
            val movie = android.graphics.Movie.decodeByteArray(bytes, 0, bytes.size)
            if (movie == null || movie.width() <= 0 || movie.height() <= 0) {
                null
            } else {
                // 按目标尺寸建画布再缩放绘制，不按原始尺寸开 ARGB 画布
                val scale = (MAX_ARTWORK_EDGE.toFloat() / maxOf(movie.width(), movie.height()))
                    .coerceAtMost(1f)
                val width = (movie.width() * scale).toInt().coerceAtLeast(1)
                val height = (movie.height() * scale).toInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bitmap)
                canvas.scale(width / movie.width().toFloat(), height / movie.height().toFloat())
                movie.draw(canvas, 0f, 0f)
                bitmap
            }
        } catch (e: Exception) {
            null
        }
    }

    // ========== 通知 ==========

    /**
     * 内容签名：播放状态 + 标题 + 歌手 + 封面实例。
     * 只要这四样没变，就完全不碰 NotificationManager —— 原来每 50ms notify 一次，
     * 被系统限流砍到 6 次/秒，日志一路 Shedding notify (update)，累计四万多次。
     */
    private fun notificationSignature(): String = buildString {
        append(isPlaying)
        append('|')
        append(currentMetadata?.getString(MediaMetadataCompat.METADATA_KEY_TITLE))
        append('|')
        append(currentMetadata?.getString(MediaMetadataCompat.METADATA_KEY_ARTIST))
        append('|')
        append(System.identityHashCode(currentArtworkBitmap))
    }

    fun updateNotification(force: Boolean = false) {
        val signature = notificationSignature()
        if (!force && signature == notifiedSignature) return
        notifiedSignature = signature
        notificationManager.notify(NOTIFICATION_ID, buildNotification())
    }

    fun hideNotification() {
        notifiedSignature = null
        notificationManager.cancel(NOTIFICATION_ID)
    }

    private fun buildBootstrapNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("TouRiMusic")
            .setContentText("准备播放...")
            .setContentIntent(contentIntent)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun buildNotification(): Notification {
        val contentIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = currentMetadata?.getString(MediaMetadataCompat.METADATA_KEY_TITLE) ?: "TouRiMusic"
        val artist = currentMetadata?.getString(MediaMetadataCompat.METADATA_KEY_ARTIST) ?: ""
        val duration = currentMetadata?.getLong(MediaMetadataCompat.METADATA_KEY_DURATION) ?: 0L
        val artwork = currentArtworkBitmap ?: currentMetadata?.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(artist.ifEmpty { "未在播放" })
            .setLargeIcon(artwork)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setStyle(
                MediaNotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )

        // 进度条：只在暂停时写死。
        // 播放中写死的进度会在两次 notify 之间卡住不动，而 MediaStyle 本来就按
        // PlaybackState 的 position + speed 自己外推，交给系统画才是对的。
        if (duration > 0 && !isPlaying) {
            val pos = latestPosition.coerceIn(0L, duration)
            builder.setProgress(duration.toInt(), pos.toInt(), false)

            val formatTime = { ms: Long ->
                val totalSeconds = ms / 1000
                val minutes = totalSeconds / 60
                val seconds = totalSeconds % 60
                String.format("%d:%02d", minutes, seconds)
            }
            builder.setSubText("${formatTime(pos)} / ${formatTime(duration)}")
        }

        // 控制按钮
        val prevAction = NotificationCompat.Action(
            android.R.drawable.ic_media_previous, "上一首",
            buildServicePendingIntent(ACTION_PREV, 1)
        )
        val playPauseAction = NotificationCompat.Action(
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            if (isPlaying) "暂停" else "播放",
            buildServicePendingIntent(if (isPlaying) ACTION_PAUSE else ACTION_PLAY, 2)
        )
        val nextAction = NotificationCompat.Action(
            android.R.drawable.ic_media_next, "下一首",
            buildServicePendingIntent(ACTION_NEXT, 3)
        )

        builder.addAction(prevAction)
        builder.addAction(playPauseAction)
        builder.addAction(nextAction)

        // 删除时停止（滑动关闭通知）
        builder.setDeleteIntent(buildServicePendingIntent(ACTION_STOP, 5))

        return builder.build()
    }

    /**
     * 构建指向本 Service 的 PendingIntent（通知按钮点击后通过 onStartCommand 处理）
     */
    private fun buildServicePendingIntent(action: String, requestCode: Int): PendingIntent {
        return PendingIntent.getService(
            this,
            requestCode,
            Intent(this, AudioPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    // ========== 通知渠道 ==========

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TouRiMusic播放控制",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "音乐播放控制通知"
                setShowBadge(false)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    // ========== 前台服务 ==========

    private fun startForegroundImmediately(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            Log.d(TAG, "startForeground success")
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
        }
    }

    // ========== WakeLock ==========

    internal fun acquireWakeLockInternal() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "jianyin:playback_wakelock"
                ).apply {
                    setReferenceCounted(false)
                }
            }
            wakeLock?.let { wl ->
                if (!wl.isHeld) {
                    wl.acquire(10 * 60 * 1000L) // 10分钟超时，足够覆盖正常播放场景
                    Log.d(TAG, "WakeLock acquired")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to acquire WakeLock", e)
        }
    }

    internal fun releaseWakeLockInternal() {
        try {
            wakeLock?.let { wl ->
                if (wl.isHeld) {
                    wl.release()
                    Log.d(TAG, "WakeLock released")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to release WakeLock", e)
        }
    }
}
