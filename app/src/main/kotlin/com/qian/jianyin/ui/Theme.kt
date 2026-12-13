package com.qian.jianyin.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.materialkolor.rememberDynamicColorScheme
import com.qian.jianyin.DownloadSettingsStore

// ── 默认内置配色 ──

// 蔚蓝档案 · 砂狼白子：天蓝光环 + 银灰长发 + 深蓝灰制服
private val BuiltInDark = darkColorScheme(
    primary = Color(0xFF8FCDEF),
    onPrimary = Color(0xFF04263A),
    primaryContainer = Color(0xFF12496B),
    onPrimaryContainer = Color(0xFFCDE9FB),
    secondary = Color(0xFFA9BCCD),
    onSecondary = Color(0xFF152430),
    secondaryContainer = Color(0xFF263644),
    onSecondaryContainer = Color(0xFFD3E3F0),
    tertiary = Color(0xFF6FE3EF),
    onTertiary = Color(0xFF00363B),
    tertiaryContainer = Color(0xFF0E4C52),
    onTertiaryContainer = Color(0xFFCFF7FA),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF3B0000),
    background = Color(0xFF0C141C),
    onBackground = Color(0xFFE2EDF5),
    surface = Color(0xFF121D27),
    onSurface = Color(0xFFE2EDF5),
    surfaceVariant = Color(0xFF1D2B38),
    onSurfaceVariant = Color(0xFFB9C9D7),
    outline = Color(0xFF7E92A3),
    outlineVariant = Color(0xFF2F3F4E)
)

private val BuiltInLight = lightColorScheme(
    primary = Color(0xFF1477C6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDE7FA),
    onPrimaryContainer = Color(0xFF00243D),
    secondary = Color(0xFF4C6579),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE8F2),
    onSecondaryContainer = Color(0xFF0A1E2B),
    tertiary = Color(0xFF12A9BC),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCBF3F8),
    onTertiaryContainer = Color(0xFF00343A),
    error = Color(0xFFE5484D),
    onError = Color(0xFFFFFFFF),
    background = Color(0xFFF2F9FE),
    onBackground = Color(0xFF0F1B26),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F1B26),
    surfaceVariant = Color(0xFFE1EEF8),
    onSurfaceVariant = Color(0xFF41525F),
    outline = Color(0xFF7A8D9C),
    outlineVariant = Color(0xFFC6D8E6)
)

// ── 主题入口 ──

@Composable
fun JianYinTheme(content: @Composable () -> Unit) {
    val darkModeSetting by DownloadSettingsStore.darkModeFlow.collectAsState()
    val themeSource by DownloadSettingsStore.themeSourceFlow.collectAsState()
    val seedColorLong by DownloadSettingsStore.seedColorFlow.collectAsState()
    val coverColorLong by DownloadSettingsStore.coverColorFlow.collectAsState()

    val darkTheme = when (darkModeSetting) {
        0 -> isSystemInDarkTheme()
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }

    val context = LocalContext.current

    // 装上这版后先把主题来源拉回「内置配色」，不然老用户里选过壁纸取色/封面的，
    // 白子这套颜色根本不会生效（一次性迁移，之后自己改过就不再覆盖）
    LaunchedEffect(Unit) {
        val sp = context.getSharedPreferences("download_settings", android.content.Context.MODE_PRIVATE)
        if (!sp.getBoolean("theme_shiroko_v1", false)) {
            sp.edit().putBoolean("theme_shiroko_v1", true).putInt("theme_source", 0).apply()
            DownloadSettingsStore.initThemeSource(context)
        }
    }

    val monet = themeSource == 4 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    // 计算目标种子色
    val targetSeed = when {
        themeSource == 2 -> {
            if (coverColorLong != 0L) ThemeColorUtil.seedLongToColor(coverColorLong)
            else if (seedColorLong != 0L) ThemeColorUtil.seedLongToColor(seedColorLong)
            else null
        }
        (themeSource == 1 || themeSource == 3) && seedColorLong != 0L -> ThemeColorUtil.seedLongToColor(seedColorLong)
        else -> null
    }

    // 平滑动画过渡种子色（歌曲切换时颜色渐变）
    val animatedSeed by animateColorAsState(
        targetValue = targetSeed ?: if (darkTheme) BuiltInDark.primary else BuiltInLight.primary,
        animationSpec = tween(durationMillis = 600)
    )

    // materialkolor 生成标准 Material You 配色方案
    val colorScheme = if (monet) {
        // 系统取色（Monet）：直接读系统壁纸生成的动态配色，Android 12 起支持
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (targetSeed != null) {
        rememberDynamicColorScheme(seedColor = animatedSeed, isDark = darkTheme)
    } else {
        if (darkTheme) BuiltInDark else BuiltInLight
    }

    MaterialTheme(colorScheme = colorScheme, content = content)
}
