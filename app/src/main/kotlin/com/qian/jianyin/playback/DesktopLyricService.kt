package com.qian.jianyin.playback

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import com.qian.jianyin.LyricEntry
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.Point
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.Dimension
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.palette.graphics.Palette
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import coil.Coil
import coil.request.ImageRequest
import com.qian.jianyin.ui.JianYinTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DesktopLyricService : Service() {

    private class ServiceLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateRegistryController = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry
        fun dispatchEvent(event: Lifecycle.Event) { lifecycleRegistry.handleLifecycleEvent(event) }
        fun performRestore(savedState: Bundle?) { savedStateRegistryController.performRestore(savedState) }
    }

    companion object {
        private const val TAG = "DesktopLyricService"
        
        private var currentLyrics = mutableListOf<LyricEntry>()
        private var currentLineIndex = 0
        private var isPlaying = false
        
        private var instance: DesktopLyricService? = null
        
        private var pendingUpdate = false

        /** 上一次真正铺进去的歌词指纹，用来吃掉重复调用。 */
        private var lastLyricKey: String? = null

        /** 服务还没起来时先把封面记着，起来后补一次取色 */
        private var pendingCoverUrl: String? = null

        fun updateLyric(lyrics: List<LyricEntry>, lineIndex: Int, playing: Boolean = true) {
            // ViewModel 现在只在跨行时才调进来，这里再按指纹兜一层：
            // 同一首歌同一行的重复调用不该重新 clear + addAll 整个歌词表。
            val key = buildString {
                append(lyrics.size)
                append('|')
                append(lyrics.firstOrNull()?.startTimeMs)
                append('|')
                append(lyrics.lastOrNull()?.startTimeMs)
                append('|')
                append(lyrics.firstOrNull()?.text?.hashCode())
                append('|')
                append(lineIndex)
                append('|')
                append(playing)
            }
            if (key == lastLyricKey) return
            lastLyricKey = key

            currentLyrics.clear()
            currentLyrics.addAll(lyrics)
            currentLineIndex = lineIndex
            isPlaying = playing
            pendingUpdate = true

            if (instance != null) {
                instance?.updateLyricView()
                pendingUpdate = false
            } else {
                Log.w(TAG, "updateLyric: instance is null, lyrics saved for later update")
            }
        }

        /** 停止后重新开始时要让下一次 updateLyric 生效。 */
        fun resetLyricCache() {
            lastLyricKey = null
        }

        fun updatePlayingState(playing: Boolean) {
            Log.d(TAG, "updatePlayingState: playing=$playing")
            isPlaying = playing
        }

        fun isRunning(): Boolean {
            val running = instance != null
            Log.d(TAG, "isRunning: $running")
            return running
        }

        fun updateFontSize(size: Float) {
            instance?.let {
                it.currentFontSize = size
                it.lyricTextView.textSize = size
                it.nextLyricTextView?.textSize = size
            }
        }

        fun updateTextColor(@ColorInt color: Int) {
            instance?.let {
                it.currentTextColor = color
                it.lyricTextView.setTextColor(color)
                it.nextLyricTextView?.setTextColor(color)
            }
        }

        /** 切歌时把封面交给服务：自动取色模式下用它算歌词字色 */
        fun updateSongCover(coverUrl: String?) {
            pendingCoverUrl = coverUrl
            instance?.applyCover(coverUrl)
        }

        /** 自动跟随封面取色开关 */
        fun updateAutoColor(enabled: Boolean) {
            instance?.setAutoColor(enabled)
        }

        fun updateLockState(locked: Boolean) {
            instance?.let {
                it.isLocked = locked
            }
        }
    }

    private lateinit var windowManager: WindowManager
    private lateinit var layoutParams: WindowManager.LayoutParams
    private lateinit var rootLayout: FrameLayout
    private lateinit var lyricLayout: LinearLayout
    private lateinit var lyricTextView: TextView
    
    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isDragging = false
    private var screenWidth = 0
    private var screenHeight = 0
    
    private var displayedLyric = ""

    /** 上一轮真正显示在屏幕上的那行，动画被打断时用来补位，避免闪回旧行 */
    private var lastShownLyric = ""

    private var isLocked = false
    private var currentFontSize = 20f
    @ColorInt private var currentTextColor = Color.WHITE

    /** 自动取色：默认开，跟着当前歌曲封面走 */
    private var autoColor = true
    private var coverUrl: String? = null

    /** 已经取过色的封面，同一张不重复算 */
    private var paletteSourceUrl: String? = null
    private var colorAnimator: ValueAnimator? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 承接下一行的视图：和主视图交叉淡入，换行不硬切 */
    private var nextLyricTextView: TextView? = null
    
    private var lastTapTime = 0L
    private val DOUBLE_TAP_THRESHOLD = 300

    private var settingsComposeView: ComposeView? = null
    private var settingsLifecycleOwner: ServiceLifecycleOwner? = null

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate: DesktopLyricService created")
        instance = this
        
        loadSettings()
        
        try {
            windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            Log.d(TAG, "onCreate: WindowManager obtained successfully")
            
            createLyricWindow()
            Log.d(TAG, "onCreate: Lyric window created")
            
            if (pendingUpdate) {
                Log.d(TAG, "onCreate: Found pending lyric update, applying now")
                updateLyricView()
                pendingUpdate = false
            } else {
                updateLyricView()
            }
            Log.d(TAG, "onCreate: Lyric view updated")
        } catch (e: Exception) {
            Log.e(TAG, "onCreate: Error creating service", e)
        }
    }

    private fun loadSettings() {
        val settings = DesktopLyricSettings.getSettings(this)
        currentFontSize = settings.fontSize
        currentTextColor = settings.textColor
        autoColor = settings.autoColor
        isLocked = settings.enabled
        Log.d(TAG, "loadSettings: fontSize=$currentFontSize, textColor=${Integer.toHexString(currentTextColor)}, isLocked=$isLocked, positionX=${settings.positionX}, positionY=${settings.positionY}")
    }

    @SuppressLint("InflateParams")
    private fun createLyricWindow() {
        Log.d(TAG, "createLyricWindow: Starting to create lyric window")
        
        try {
            val windowSize = Point()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getSize(windowSize)
            screenWidth = windowSize.x
            screenHeight = windowSize.y
            Log.d(TAG, "createLyricWindow: Screen size - width=$screenWidth, height=$screenHeight")
            
            val savedSettings = DesktopLyricSettings.getSettings(this)
            
            layoutParams = WindowManager.LayoutParams().apply {
                type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Log.d(TAG, "createLyricWindow: Using TYPE_APPLICATION_OVERLAY (API 26+)")
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    Log.d(TAG, "createLyricWindow: Using TYPE_PHONE (API < 26)")
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                
                flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                Log.d(TAG, "createLyricWindow: Flags set - NOT_FOCUSABLE, LAYOUT_IN_SCREEN, LAYOUT_NO_LIMITS")
                
                format = PixelFormat.TRANSLUCENT
                Log.d(TAG, "createLyricWindow: Format set to TRANSLUCENT")
                
                width = (resources.displayMetrics.widthPixels * 0.96).toInt()
                height = WindowManager.LayoutParams.WRAP_CONTENT
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
                val halfW = width / 2
                x = savedSettings.positionX.coerceIn(-halfW, halfW)
                y = savedSettings.positionY.coerceAtLeast(0)
                Log.d(TAG, "createLyricWindow: Position - x=$x, y=$y (loaded from settings)")
                
                alpha = 1f
            }
            
            val lifecycleOwner = ServiceLifecycleOwner()
            lifecycleOwner.performRestore(null)
            lifecycleOwner.dispatchEvent(Lifecycle.Event.ON_CREATE)
            settingsLifecycleOwner = lifecycleOwner
            
            rootLayout = FrameLayout(this).apply {
                setViewTreeLifecycleOwner(lifecycleOwner)
                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            }
            
            lifecycleOwner.dispatchEvent(Lifecycle.Event.ON_START)
            lifecycleOwner.dispatchEvent(Lifecycle.Event.ON_RESUME)
            
            lyricLayout = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dpToPx(32), dpToPx(16), dpToPx(32), dpToPx(16))

                // 两个等大的文本视图叠在一起：换行时旧的往上淡出、新的从下淡入，中间不留空白
                val lyricBox = FrameLayout(context)
                lyricTextView = TextView(context).apply {
                    textSize = currentFontSize
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                lyricTextView.setTextColor(currentTextColor)
                nextLyricTextView = TextView(context).apply {
                    textSize = currentFontSize
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(currentTextColor)
                    alpha = 0f
                    translationY = dip(6f)
                }
                val lyricParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
                lyricBox.addView(lyricTextView, lyricParams)
                lyricBox.addView(
                    nextLyricTextView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT
                    )
                )
                addView(
                    lyricBox,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )
                Log.d(TAG, "createLyricWindow: lyricTextView created with color=${Integer.toHexString(currentTextColor)}")
            }
            rootLayout.addView(lyricLayout)
            Log.d(TAG, "createLyricWindow: All TextViews created with fontSize=$currentFontSize")
            Log.d(TAG, "createLyricWindow: Layout created")
            
            rootLayout.setOnTouchListener { _, event ->
                handleTouchEvent(event)
            }
            
            windowManager.addView(rootLayout, layoutParams)
            Log.d(TAG, "createLyricWindow: Window added to WindowManager successfully")

            // 服务起来时若已经知道是哪首歌，立刻按封面取一次色
            applyCover(pendingCoverUrl ?: coverUrl)
            
        } catch (e: SecurityException) {
            Log.e(TAG, "createLyricWindow: SecurityException - Missing SYSTEM_ALERT_WINDOW permission", e)
        } catch (e: Exception) {
            Log.e(TAG, "createLyricWindow: Error creating lyric window", e)
        }
    }

    private fun dpToPx(dp: Int): Int {
        val density = resources.displayMetrics.density
        return (dp * density).toInt()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun handleTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_OUTSIDE) {
            if (settingsComposeView != null) {
                hideSettings()
                return true
            }
            return false
        }

        if (settingsComposeView != null) {
            val popupLocation = IntArray(2)
            settingsComposeView?.getLocationOnScreen(popupLocation)
            val popupW = settingsComposeView?.width ?: 0
            val popupH = settingsComposeView?.height ?: 0
            val inPopup = event.rawX >= popupLocation[0] && event.rawX <= popupLocation[0] + popupW &&
                    event.rawY >= popupLocation[1] && event.rawY <= popupLocation[1] + popupH
            if (inPopup) {
                return false
            }
        }

        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (!isLocked) {
                    initialX = layoutParams.x
                    initialY = layoutParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                }
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!isLocked) {
                    val deltaX = (event.rawX - initialTouchX).toInt()
                    val deltaY = (event.rawY - initialTouchY).toInt()
                    
                    if (Math.abs(deltaX) > 10 || Math.abs(deltaY) > 10) {
                        isDragging = true
                        val newX = initialX + deltaX
                        val newY = initialY + deltaY
                        val halfW = layoutParams.width / 2
                        val viewH = rootLayout.height
                        layoutParams.x = newX.coerceIn(-halfW, halfW)
                        layoutParams.y = newY.coerceIn(0, (screenHeight - viewH).coerceAtLeast(0))
                        windowManager.updateViewLayout(rootLayout, layoutParams)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    isDragging = false
                    DesktopLyricSettings.savePosition(this, layoutParams.x, layoutParams.y)
                    return true
                }
                
                if (settingsComposeView != null) {
                    hideSettings()
                    return true
                }
                
                val currentTime = System.currentTimeMillis()
                if (currentTime - lastTapTime < DOUBLE_TAP_THRESHOLD) {
                    Log.d(TAG, "Double tap detected, showing settings")
                    showSettings()
                    lastTapTime = 0
                    return true
                }
                lastTapTime = currentTime
                return false
            }
        }
        return false
    }

    private fun showSettings() {
        if (settingsComposeView != null) {
            hideSettings()
            return
        }
        
        try {
            layoutParams.flags = layoutParams.flags or
                    (WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
            windowManager.updateViewLayout(rootLayout, layoutParams)

            val composeView = ComposeView(this)
            
            composeView.setContent {
                JianYinTheme {
                    LyricSettingsPopupContent(
                        onDismiss = { hideSettings() }
                    )
                }
            }
            
            val composeParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dpToPx(8)
            }
            composeView.layoutParams = composeParams
            
            lyricLayout.addView(composeView)
            settingsComposeView = composeView
            
            Log.d(TAG, "showSettings: Settings popup shown")
        } catch (e: Exception) {
            Log.e(TAG, "showSettings: Error showing settings popup", e)
        }
    }

    private fun hideSettings() {
        settingsComposeView?.let {
            try {
                lyricLayout.removeView(it)
            } catch (e: Exception) {
                Log.e(TAG, "hideSettings: Error removing popup", e)
            }
        }
        settingsComposeView = null

        try {
            layoutParams.flags = layoutParams.flags and
                    (WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH).inv()
            windowManager.updateViewLayout(rootLayout, layoutParams)
        } catch (e: Exception) {
            Log.e(TAG, "hideSettings: Error updating flags", e)
        }
    }

    @Composable
    private fun LyricSettingsPopupContent(onDismiss: () -> Unit) {
        val context = LocalContext.current
        val settings = remember { DesktopLyricSettings.getSettings(context) }

        var fontSize by remember { mutableStateOf(settings.fontSize) }
        var textColor by remember { mutableStateOf(settings.textColor) }
        var locked by remember { mutableStateOf(settings.enabled) }
        var autoColorState by remember { mutableStateOf(settings.autoColor) }

        val colorScheme = MaterialTheme.colorScheme

        val presetColors = remember {
            listOf(
                Color.WHITE,
                Color.parseColor("#E0E0E0"),
                Color.RED,
                Color.parseColor("#FF5722"),
                Color.parseColor("#FF9800"),
                Color.YELLOW,
                Color.GREEN,
                Color.parseColor("#4CAF50"),
                Color.BLUE,
                Color.parseColor("#2196F3"),
                Color.parseColor("#9C27B0"),
                Color.parseColor("#E91E63"),
                Color.parseColor("#FFD700"),
                Color.parseColor("#FF69B4"),
                Color.parseColor("#00BCD4")
            )
        }

        Surface(
            shape = RoundedCornerShape(28.dp),
            color = colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                Text(
                    text = "歌词设置",
                    style = MaterialTheme.typography.titleMedium,
                    color = colorScheme.primary
                )

                Spacer(Modifier.height(16.dp))

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(presetColors) { color ->
                        val selected = textColor == color
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(androidx.compose.ui.graphics.Color(color))
                                .then(
                                    if (selected) Modifier.border(
                                        1.dp,
                                        colorScheme.onSurface,
                                        CircleShape
                                    ) else Modifier
                                )
                                .clickable {
                                    textColor = color
                                    // 手动选了颜色就退出自动取色
                                    autoColorState = false
                                    DesktopLyricService.updateAutoColor(false)
                                    DesktopLyricService.updateTextColor(color)
                                    DesktopLyricSettings.saveSettings(context,
                                        DesktopLyricSettings(
                                            fontSize = fontSize,
                                            textColor = color,
                                            highlightColor = (0x80 shl 24) or ((color shr 16) and 0xFF shl 16) or ((color shr 8) and 0xFF shl 8) or (color and 0xFF),
                                            positionX = settings.positionX,
                                            positionY = settings.positionY,
                                            enabled = locked,
                                            autoColor = autoColorState
                                        )
                                    )
                                }
                        )
                    }
                    item {
                        val accentColorInt = Color.argb(
                            (colorScheme.primary.alpha * 255).toInt(),
                            (colorScheme.primary.red * 255).toInt(),
                            (colorScheme.primary.green * 255).toInt(),
                            (colorScheme.primary.blue * 255).toInt()
                        )
                        val selected = textColor == accentColorInt
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(colorScheme.primary)
                                .then(
                                    if (selected) Modifier.border(
                                        1.dp,
                                        colorScheme.onSurface,
                                        CircleShape
                                    ) else Modifier
                                )
                                .clickable {
                                    textColor = accentColorInt
                                    autoColorState = false
                                    DesktopLyricService.updateAutoColor(false)
                                    DesktopLyricService.updateTextColor(accentColorInt)
                                    DesktopLyricSettings.saveSettings(context,
                                        DesktopLyricSettings(
                                            fontSize = fontSize,
                                            textColor = accentColorInt,
                                            highlightColor = (0x80 shl 24) or ((accentColorInt shr 16) and 0xFF shl 16) or ((accentColorInt shr 8) and 0xFF shl 8) or (accentColorInt and 0xFF),
                                            positionX = settings.positionX,
                                            positionY = settings.positionY,
                                            enabled = locked,
                                            autoColor = autoColorState
                                        )
                                    )
                                }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "自动跟随封面取色",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurface
                        )
                        Text(
                            text = "切歌时歌词字色跟着封面主色过渡",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoColorState,
                        onCheckedChange = {
                            autoColorState = it
                            DesktopLyricService.updateAutoColor(it)
                            DesktopLyricSettings.saveSettings(context,
                                DesktopLyricSettings(
                                    fontSize = fontSize,
                                    textColor = textColor,
                                    highlightColor = (0x80 shl 24) or ((textColor shr 16) and 0xFF shl 16) or ((textColor shr 8) and 0xFF shl 8) or (textColor and 0xFF),
                                    positionX = settings.positionX,
                                    positionY = settings.positionY,
                                    enabled = locked,
                                    autoColor = it
                                )
                            )
                        }
                    )
                }

                Spacer(Modifier.height(16.dp))

                Text(
                    text = "字号: ${fontSize.toInt()}sp",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colorScheme.onSurface
                )

                Spacer(Modifier.height(4.dp))

                Slider(
                    value = fontSize,
                    onValueChange = {
                        fontSize = it
                        DesktopLyricService.updateFontSize(it)
                    },
                    onValueChangeFinished = {
                        DesktopLyricSettings.saveSettings(context,
                            DesktopLyricSettings(
                                fontSize = fontSize,
                                textColor = textColor,
                                highlightColor = (0x80 shl 24) or ((textColor shr 16) and 0xFF shl 16) or ((textColor shr 8) and 0xFF shl 8) or (textColor and 0xFF),
                                positionX = settings.positionX,
                                positionY = settings.positionY,
                                enabled = locked,
                                autoColor = autoColorState
                            )
                        )
                    },
                    valueRange = 12f..42f,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "锁定位置",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = locked,
                        onCheckedChange = {
                            locked = it
                            DesktopLyricService.updateLockState(it)
                            DesktopLyricSettings.saveSettings(context,
                                DesktopLyricSettings(
                                    fontSize = fontSize,
                                    textColor = textColor,
                                    highlightColor = (0x80 shl 24) or ((textColor shr 16) and 0xFF shl 16) or ((textColor shr 8) and 0xFF shl 8) or (textColor and 0xFF),
                                    positionX = settings.positionX,
                                    positionY = settings.positionY,
                                    enabled = locked,
                                    autoColor = autoColorState
                                )
                            )
                        }
                    )
                }
            }
        }
    }

    private fun dip(value: Float): Float = value * resources.displayMetrics.density

    /** 系统关掉动画时直接换字，别做过渡 */
    private fun transitionsEnabled(): Boolean = try {
        android.provider.Settings.Global.getFloat(
            contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) > 0f
    } catch (e: Exception) {
        true
    }

    /**
     * 换行：旧行往上淡出，新行从下淡入。
     *
     * 两个 TextView 是叠在同一个 FrameLayout 里的，新行淡入到位后把文本落到主视图、
     * 隐藏的那个复位待用，所以整个过程文字都不缺席，也不会闪。
     */
    private fun showLyricWithTransition(newText: String) {
        val base = lyricTextView
        val incoming = nextLyricTextView
        displayedLyric = newText

        base.animate().cancel()
        incoming?.animate()?.cancel()

        if (incoming == null || !transitionsEnabled()) {
            base.text = newText
            base.alpha = 1f
            base.translationY = 0f
            incoming?.alpha = 0f
            incoming?.translationY = dip(6f)
            lastShownLyric = newText
            return
        }

        // 上一轮被打断时主视图可能停在半透明：先补上它当时显示的那行再起动画，避免闪回上上行
        base.text = lastShownLyric
        base.alpha = 1f
        base.translationY = 0f
        lastShownLyric = newText

        incoming.text = newText
        incoming.setTextColor(currentTextColor)
        incoming.alpha = 0f
        incoming.translationY = dip(6f)

        base.animate()
            .alpha(0f)
            .translationY(-dip(6f))
            .setDuration(130L)
            .start()
        incoming.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(210L)
            .setStartDelay(80L)
            .withEndAction {
                base.text = newText
                base.setTextColor(currentTextColor)
                base.alpha = 1f
                base.translationY = 0f
                incoming.alpha = 0f
                incoming.translationY = dip(6f)
            }
            .start()
    }

    /** 歌词字色统一走这里改，带颜色过渡 */
    private fun animateTextColor(@ColorInt target: Int) {
        if (currentTextColor == target) return
        colorAnimator?.cancel()
        val from = currentTextColor
        currentTextColor = target
        if (!transitionsEnabled()) {
            lyricTextView.setTextColor(target)
            nextLyricTextView?.setTextColor(target)
            return
        }
        colorAnimator = ValueAnimator.ofObject(ArgbEvaluator(), from, target).apply {
            duration = 460L
            addUpdateListener {
                val color = it.animatedValue as Int
                lyricTextView.setTextColor(color)
                nextLyricTextView?.setTextColor(color)
            }
            start()
        }
    }

    /**
     * 切歌换封面：自动取色模式下按新封面重算歌词字色，颜色自己过渡过去。
     * 手动选了颜色的情况下不动，用户的选择优先。
     */
    internal fun applyCover(url: String?) {
        coverUrl = url
        if (!autoColor) return
        if (url.isNullOrBlank()) return
        if (url == paletteSourceUrl) return
        paletteSourceUrl = url
        scope.launch {
            val color = extractAccentColor(url) ?: return@launch
            // 取色期间可能又切歌了，晚到的结果丢掉
            if (coverUrl != url || !autoColor) return@launch
            animateTextColor(color)
        }
    }

    /** 开关自动取色：打开就按当前封面立刻取一次 */
    internal fun setAutoColor(enabled: Boolean) {
        autoColor = enabled
        if (enabled) {
            paletteSourceUrl = null
            applyCover(coverUrl ?: pendingCoverUrl)
        }
    }

    /** 用 Coil 取封面缩略图，Palette 抽主色，再挑成能在任意壁纸上读的歌词字色 */
    private suspend fun extractAccentColor(url: String): Int? = withContext(Dispatchers.IO) {
        runCatching {
            val request = ImageRequest.Builder(this@DesktopLyricService)
                .data(url)
                .size(96)
                .allowHardware(false)
                .build()
            val result = Coil.imageLoader(this@DesktopLyricService).execute(request)
            val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
            val palette = Palette.from(bitmap)
                .clearFilters()
                .maximumColorCount(24)
                .generate()
            pickLyricColor(palette)
        }.getOrNull()
    }

    private fun pickLyricColor(palette: Palette): Int? {
        val swatch = palette.vibrantSwatch
            ?: palette.lightVibrantSwatch
            ?: palette.dominantSwatch
            ?: palette.mutedSwatch
            ?: palette.lightMutedSwatch
        val rgb = swatch?.rgb ?: return null
        return readableLyricColor(rgb)
    }

    /**
     * 封面主色往往太暗或太灰，直接拿来当字会看不清。
     * 保留色相、把饱和度托到 0.30 以上、亮度抬到 0.72 左右，得到的颜色既有封面的味道，又能在深/浅壁纸上读。
     */
    private fun readableLyricColor(@ColorInt rgb: Int): Int {
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        val rawLightness = (max + min) / 2f
        val rawSaturation = if (delta == 0f) {
            0f
        } else {
            delta / (1f - kotlin.math.abs(2f * rawLightness - 1f)).coerceAtLeast(0.0001f)
        }
        val hue = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        // 尽量保留封面主色本来的明度与饱和度，只做“能看清”的下限裁剪，不往浅里洗
        val saturation = rawSaturation.coerceAtLeast(0.28f)
        val lightness = rawLightness.coerceIn(0.50f, 0.78f)
        return hslToArgb(hue, saturation, lightness)
    }

    private fun hslToArgb(hue: Float, saturation: Float, lightness: Float): Int {
        val chroma = (1f - kotlin.math.abs(2f * lightness - 1f)) * saturation
        val hp = (((hue % 360f) + 360f) % 360f) / 60f
        val second = chroma * (1f - kotlin.math.abs(hp % 2f - 1f))
        val (r1, g1, b1) = when (hp.toInt()) {
            0 -> Triple(chroma, second, 0f)
            1 -> Triple(second, chroma, 0f)
            2 -> Triple(0f, chroma, second)
            3 -> Triple(0f, second, chroma)
            4 -> Triple(second, 0f, chroma)
            else -> Triple(chroma, 0f, second)
        }
        val m = lightness - chroma / 2f
        fun channel(value: Float) = ((value + m).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return Color.argb(255, channel(r1), channel(g1), channel(b1))
    }

    private fun updateLyricView() {
        Log.d(TAG, "updateLyricView: currentLineIndex=$currentLineIndex, lyrics.size=${currentLyrics.size}")

        // 颜色动画进行中就别把它按到终点，等动画自己走完
        if (colorAnimator?.isRunning != true) {
            lyricTextView.setTextColor(currentTextColor)
        }
        lyricTextView.textSize = currentFontSize

        if (currentLyrics.isEmpty()) {
            Log.d(TAG, "updateLyricView: No lyrics to display")
            if (displayedLyric.isNotEmpty()) {
                displayedLyric = ""
                showLyricWithTransition("")
            }
            return
        }

        val currentLine = if (currentLineIndex >= 0 && currentLineIndex < currentLyrics.size) {
            currentLyrics[currentLineIndex]
        } else {
            Log.w(TAG, "updateLyricView: Invalid line index $currentLineIndex")
            return
        }

        if (currentLine.text == displayedLyric) {
            Log.d(TAG, "updateLyricView: Same lyric, skipping update")
            return
        }

        Log.d(TAG, "updateLyricView: Displaying lyric: '${currentLine.text}'")

        showLyricWithTransition(currentLine.text)
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy: DesktopLyricService destroying")
        instance = null
        
        hideSettings()
        
        settingsLifecycleOwner?.dispatchEvent(Lifecycle.Event.ON_PAUSE)
        settingsLifecycleOwner?.dispatchEvent(Lifecycle.Event.ON_STOP)
        settingsLifecycleOwner?.dispatchEvent(Lifecycle.Event.ON_DESTROY)
        settingsLifecycleOwner = null

        colorAnimator?.cancel()
        colorAnimator = null
        lyricTextView.animate().cancel()
        nextLyricTextView?.animate()?.cancel()
        scope.cancel()
        
        try {
            windowManager.removeView(rootLayout)
            Log.d(TAG, "onDestroy: Window removed successfully")
        } catch (e: Exception) {
            Log.e(TAG, "onDestroy: Error removing window", e)
        }
        
        super.onDestroy()
        Log.d(TAG, "onDestroy: DesktopLyricService destroyed")
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}

data class DesktopLyricSettings(
    @Dimension(unit = Dimension.SP) val fontSize: Float = 20f,
    @ColorInt val textColor: Int = Color.WHITE,
    @ColorInt val highlightColor: Int = 0x80FFFFFF.toInt(),
    val positionX: Int = 0,
    val positionY: Int = 200,
    val enabled: Boolean = false,
    /** 歌词字色默认跟着封面自动取色，手动选过颜色才关掉 */
    val autoColor: Boolean = true
) {
    companion object {
        private const val PREFS_NAME = "desktop_lyric_settings"
        private const val KEY_FONT_SIZE = "font_size"
        private const val KEY_TEXT_COLOR = "text_color"
        private const val KEY_HIGHLIGHT_COLOR = "highlight_color"
        private const val KEY_POSITION_X = "position_x"
        private const val KEY_POSITION_Y = "position_y"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_AUTO_COLOR = "auto_color"
        private const val KEY_SETTINGS_EXIST = "settings_exist"
        
        fun hasSettings(context: Context): Boolean {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getBoolean(KEY_SETTINGS_EXIST, false)
        }
        
        private fun safeGetInt(prefs: SharedPreferences, key: String, default: Int): Int {
            return try {
                prefs.getInt(key, default)
            } catch (e: ClassCastException) {
                try {
                    prefs.getString(key, null)?.toIntOrNull() ?: default
                } catch (e2: ClassCastException) {
                    default
                }
            }
        }

        fun getSettings(context: Context): DesktopLyricSettings {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return DesktopLyricSettings(
                fontSize = prefs.getFloat(KEY_FONT_SIZE, 20f),
                textColor = safeGetInt(prefs, KEY_TEXT_COLOR, Color.WHITE),
                highlightColor = safeGetInt(prefs, KEY_HIGHLIGHT_COLOR, 0x80FFFFFF.toInt()),
                positionX = prefs.getInt(KEY_POSITION_X, 0),
                positionY = prefs.getInt(KEY_POSITION_Y, 200),
                enabled = prefs.getBoolean(KEY_ENABLED, false),
                autoColor = prefs.getBoolean(KEY_AUTO_COLOR, true)
            )
        }
        
        fun saveSettings(context: Context, settings: DesktopLyricSettings) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val success = prefs.edit()
                .putFloat(KEY_FONT_SIZE, settings.fontSize)
                .putInt(KEY_TEXT_COLOR, settings.textColor)
                .putInt(KEY_HIGHLIGHT_COLOR, settings.highlightColor)
                .putInt(KEY_POSITION_X, settings.positionX)
                .putInt(KEY_POSITION_Y, settings.positionY)
                .putBoolean(KEY_ENABLED, settings.enabled)
                .putBoolean(KEY_AUTO_COLOR, settings.autoColor)
                .putBoolean(KEY_SETTINGS_EXIST, true)
                .commit()
            Log.d("DesktopLyricSettings", "saveSettings: success=$success, fontSize=${settings.fontSize}, textColor=${Integer.toHexString(settings.textColor)}, enabled=${settings.enabled}")
        }
        
        fun savePosition(context: Context, x: Int, y: Int) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putInt(KEY_POSITION_X, x)
                .putInt(KEY_POSITION_Y, y)
                .putBoolean(KEY_SETTINGS_EXIST, true)
                .apply()
        }
        
        fun setEnabled(context: Context, enabled: Boolean) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putBoolean(KEY_ENABLED, enabled)
                .putBoolean(KEY_SETTINGS_EXIST, true)
                .apply()
        }
    }
}
