package com.qian.jianyin

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.runtime.CompositionLocalProvider
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.theme.LocalMochiSymbolWeight
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.defaultTextStyles
import com.qian.jianyin.ui.shapes.Md3ShapePaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * app 的 Material 配色 → mochi 配色。
 * 角色一一对应，mochi 页面和 app 其他界面同色，不按种子色另生成。
 */
internal fun ColorScheme.toMochiScheme(isDark: Boolean): MochiColorScheme = MochiColorScheme(
    isDark = isDark,
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    inversePrimary = inversePrimary,
    secondary = secondary,
    onSecondary = onSecondary,
    secondaryContainer = secondaryContainer,
    onSecondaryContainer = onSecondaryContainer,
    tertiary = tertiary,
    onTertiary = onTertiary,
    tertiaryContainer = tertiaryContainer,
    onTertiaryContainer = onTertiaryContainer,
    background = background,
    onBackground = onBackground,
    surface = surface,
    onSurface = onSurface,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariant,
    surfaceTint = surfaceTint,
    inverseSurface = inverseSurface,
    inverseOnSurface = inverseOnSurface,
    error = error,
    onError = onError,
    errorContainer = errorContainer,
    onErrorContainer = onErrorContainer,
    outline = outline,
    outlineVariant = outlineVariant,
    scrim = scrim,
    shadow = Color.Black,
    surfaceBright = surfaceBright,
    surfaceDim = surfaceDim,
    surfaceContainerLowest = surfaceContainerLowest,
    surfaceContainerLow = surfaceContainerLow,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = surfaceContainerHighest
)

/** 当前 app 主题对应的 mochi 配色，明暗切换时重新映射 */
@Composable
internal fun rememberMochiScheme(): MochiColorScheme {
    val appColors = MaterialTheme.colorScheme
    val isDark = appColors.background.luminance() < 0.5f
    return remember(appColors, isDark) { appColors.toMochiScheme(isDark) }
}

/** 歌曲 / 专辑封面：G2 圆角 + 加载淡入；下载完成的歌在右下角挂十二瓣贝塞尔徽章。 */
@Composable
internal fun MochiCover(
    url: String,
    size: Dp,
    corner: Dp = size * 0.2237f,
    modifier: Modifier = Modifier,
    downloaded: Boolean = false
) {
    val context = LocalContext.current
    Box(
        modifier
            .size(size)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(MochiRoundedRectangle(corner))
                .background(MochiTheme.colorScheme.surfaceContainerHigh)
        ) {
            if (url.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(url).crossfade(180).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        if (downloaded) {
            val badgeSize = (size * 0.34f).coerceIn(14.dp, 18.dp)
            DownloadedSongBadge(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = -(badgeSize * 0.12f), y = -(badgeSize * 0.12f))
                    .size(badgeSize)
            )
        }
    }
}

/**
 * 列表里的歌曲封面：按下载索引 + SHA-256 检查是否已下载，不碰播放器的大封面。
 * 下载完成时 [DownloadStateManager.downloadedVersion] 自增，所有可见行会重新检查一次。
 */
@Composable
internal fun MochiSongCover(
    song: Song,
    size: Dp,
    corner: Dp = size * 0.2237f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val refresh = DownloadStateManager.downloadedVersion
    var downloaded by remember(song.id, song.url, song.name, song.artist, refresh) {
        mutableStateOf(false)
    }

    LaunchedEffect(song.id, song.url, song.name, song.artist, refresh) {
        downloaded = if (song.isLocal) {
            false
        } else {
            withContext(Dispatchers.IO) {
                val uri = DownloadManager.getLocalSongUri(context, song)
                DownloadedSongsStore.isDownloaded(context, song, uri)
            }
        }
    }

    MochiCover(
        url = song.pic,
        size = size,
        corner = corner,
        modifier = modifier,
        downloaded = downloaded
    )
}

/** 十二瓣饼干形徽章：路径直接取项目已有的 MD3 贝塞尔数据。 */
@Composable
private fun DownloadedSongBadge(modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    Canvas(modifier) {
        val outline = cookie12Path(size.width, size.height)
        drawPath(outline, color = scheme.primary)
        drawPath(
            outline,
            color = scheme.onPrimary.copy(alpha = 0.42f),
            style = Stroke(width = 0.8.dp.toPx())
        )

        val glyph = Path().apply {
            moveTo(size.width * 0.30f, size.height * 0.52f)
            lineTo(size.width * 0.44f, size.height * 0.66f)
            lineTo(size.width * 0.71f, size.height * 0.35f)
        }
        drawPath(
            glyph,
            color = scheme.onPrimary,
            style = Stroke(
                width = size.minDimension * 0.11f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )
    }
}

private fun cookie12Path(width: Float, height: Float): Path {
    val cubics = Md3ShapePaths.Cookie12Sided
    return Path().apply {
        moveTo(cubics[0] * width, cubics[1] * height)
        var index = 0
        while (index < cubics.size) {
            cubicTo(
                cubics[index + 2] * width,
                cubics[index + 3] * height,
                cubics[index + 4] * width,
                cubics[index + 5] * height,
                cubics[index + 6] * width,
                cubics[index + 7] * height
            )
            index += 8
        }
        close()
    }
}

/** 正在播放的跳动条：三根竖条按不同时长伸缩，播放中才有动画 */
@Composable
internal fun PlayingBars(color: Color) {
    val transition = rememberInfiniteTransition(label = "playingBars")
    val bars = (0..2).map { index ->
        transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 620 - index * 120,
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar$index"
        )
    }
    Row(
        modifier = Modifier
            .width(16.dp)
            .height(16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.5.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        bars.forEach { fraction ->
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight(fraction.value)
                    .clip(MochiRoundedRectangle(1.5.dp))
                    .background(color)
            )
        }
    }
}

/** 发布时间只取年份 */
internal fun albumYearLabel(timeMs: Long): String {
    val calendar = java.util.Calendar.getInstance().apply { timeInMillis = timeMs }
    return "${calendar.get(java.util.Calendar.YEAR)} 年"
}

/** 发布时间转日期 */
internal fun albumDateLabel(timeMs: Long): String {
    val calendar = java.util.Calendar.getInstance().apply { timeInMillis = timeMs }
    return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(calendar.time)
}

/** 过滤字面量 null 与空白 */
internal fun String?.cleanText(): String? =
    this?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

/** 歌曲副标题：专辑 + 歌手，缺哪个都不留空分隔符 */
internal fun trackSubtitle(album: String, artist: String): String? =
    listOf(album, artist)
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        .joinToString(" · ")
        .takeIf { it.isNotEmpty() }

/** 字号换算：列表行里放行进数字用 */
internal val TrackNumberSize = 15.sp

/**
 * 全 app 统一的 mochi 主题入口。
 *
 * 和直接写 [MochiTheme] 的区别：
 * - 顶栏的滚动边缘毛玻璃默认就开着、而且比库默认的 22dp 厚一档（34dp），
 *   所有用了 [ui.feice.mochi.navigation.MochiTitleBar] 的页面都自带这层模糊，不用每页再配；
 * - 字体、系统栏外观、配色（跟随 app 主题）都在这里一次定死，页面里不再各写一套。
 */
@Composable
internal fun AppMochiTheme(
    colors: MochiColorScheme = animateMochiColorScheme(rememberMochiScheme()),
    content: @Composable () -> Unit
) {
    MochiTheme(
        colors = colors,
        textStyles = defaultTextStyles(),
        systemBarAppearance = false,
        materials = remember {
            MochiMaterials(
                scrollEdge = MochiScrollEdge(blur = 34.dp, fill = 0.86f, fillDark = 0.8f)
            )
        },
        content = content
    )
}

/**
 * 大图头：首页每日推荐那个 hero 的静态版（歌单详情用它）。
 *
 * 正方形封面铺满宽度，上下两沿慢慢化进页面底色；左下角歌名、歌手压混合字
 * （白字以 Difference 与封面逐像素相减，深底变亮、亮底变深，任何封面上都有反差），
 * 下面是播放胶囊 —— 正在播放时胶囊里换成律动条，不是干巴巴一个三角形。
 */
@Composable
internal fun HeroHeader(
    imageUrl: String,
    title: String,
    subtitle: String? = null,
    badge: String? = null,
    playText: String = "播放",
    playing: Boolean = false,
    onPlay: () -> Unit
) {
    val context = LocalContext.current
    val background = MochiDefaults.groupedBackground()
    val side = LocalConfiguration.current.screenWidthDp.dp

    Box(
        Modifier
            .fillMaxWidth()
            .height(side)
            // 混合字要和封面画在同一层里，先把这一块单独合成
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(imageUrl).crossfade(220).build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // 上下两沿都化进底色，过渡拉得很慢
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to background,
                        0.06f to background.copy(alpha = 0.86f),
                        0.12f to background.copy(alpha = 0.6f),
                        0.19f to background.copy(alpha = 0.34f),
                        0.26f to background.copy(alpha = 0.14f),
                        0.34f to Color.Transparent,
                        0.58f to Color.Transparent,
                        0.68f to background.copy(alpha = 0.18f),
                        0.78f to background.copy(alpha = 0.48f),
                        0.88f to background.copy(alpha = 0.8f),
                        0.95f to background.copy(alpha = 0.96f),
                        1f to background
                    )
                )
        )

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 24.dp)
        ) {
            HeroBlendText(
                text = title,
                style = MochiTheme.textStyles.displaySmall.copy(fontWeight = FontWeight.Bold)
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                HeroBlendText(
                    text = subtitle,
                    style = MochiTheme.textStyles.titleMedium,
                    alpha = 0.82f
                )
            }
            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HeroPill(text = playText, playing = playing, onClick = onPlay)
                if (!badge.isNullOrBlank()) {
                    HeroBlendText(
                        text = badge,
                        style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                        alpha = 0.72f
                    )
                }
            }
        }
    }
}

/** 混合字：白字以 Difference 与底下已经画好的封面混合；父容器要 Offscreen 合成 */
@Composable
private fun HeroBlendText(
    text: String,
    style: TextStyle,
    alpha: Float = 1f,
    maxLines: Int = 1
) {
    val paint = remember { Paint() }
    Text(
        text = text,
        style = style,
        color = Color.White.copy(alpha = alpha.coerceIn(0f, 1f)),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.drawWithContent {
            paint.blendMode = BlendMode.Difference
            paint.alpha = 1f
            drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
            drawContent()
            drawContext.canvas.restore()
        }
    )
}

/** 主播放胶囊：primaryContainer 底、ExtraBold 字；播放中换成律动条，按下有弹性形变 */
@Composable
private fun HeroPill(text: String, playing: Boolean, onClick: () -> Unit) {
    val scheme = MochiTheme.colorScheme
    Row(
        Modifier
            .height(56.dp)
            .clip(MochiRoundedRectangle(28.dp))
            .background(scheme.primaryContainer)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (playing) {
            PlayingBars(color = scheme.onPrimaryContainer)
        }
        Text(
            text = text,
            style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = scheme.onPrimaryContainer
        )
    }
}

/**
 * mochi 图标（mochi-icons 的 Ionicons 线框图标）。
 *
 * 设置页、资料库这类目录页的图标统一走它，不再混用 Material Icons：
 * 同一个尺寸、同一套描边、颜色跟随所在的列表行（[ui.feice.mochi.list.MochiListRow] 的强调色）。
 *
 * @param name Ionicons 名，带 `-outline` 后缀
 */
@Composable
internal fun MochiIcon(
    name: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = ui.feice.mochi.theme.MochiTheme.colorScheme.primary,
    size: Dp = 22.dp,
    style: MochiIconStyle = MochiIconStyle.Outline,
    /** 描边加粗一档：播放器底部这类放在深色底上的大图标用得上 */
    bold: Boolean = false
) {
    val weight = if (bold) FontWeight.SemiBold else LocalMochiSymbolWeight.current
    CompositionLocalProvider(LocalMochiSymbolWeight provides weight) {
        ui.feice.mochi.icons.MochiIonicon(
            name = name,
            modifier = modifier,
            style = style,
            tint = tint,
            size = size,
            contentDescription = contentDescription
        )
    }
}

/**
 * 白子壁纸底：图片 + 与主题同色的竖向渐变遮罩，保证列表文字照样能读。
 * 首页、资料库、搜索页共用这一个，换主题时遮罩跟着走。
 */
@Composable
internal fun ShirokoBackdrop(
    modifier: Modifier = Modifier,
    base: Color = MochiDefaults.groupedBackground(),
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    val dark = base.luminance() < 0.5f
    androidx.compose.foundation.layout.Box(modifier.fillMaxSize().background(base)) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(R.drawable.bg_shiroko),
            contentDescription = null,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            alpha = if (dark) 0.30f else 0.16f,
            modifier = Modifier.fillMaxSize()
        )
        androidx.compose.foundation.layout.Box(
            Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            base.copy(alpha = 0.32f),
                            base.copy(alpha = 0.58f),
                            base.copy(alpha = 0.95f)
                        )
                    )
                )
        )
        content()
    }
}
