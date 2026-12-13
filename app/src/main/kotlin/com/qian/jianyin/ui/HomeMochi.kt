package com.qian.jianyin

import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import com.qian.jianyin.netease.NeteasePlaylistResult
import com.qian.jianyin.netease.NeteaseSongSearchResult
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiSkeleton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.mochiBlurReveal
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.effect.mask.mochiScrollEdgeBlur
import ui.feice.mochi.effect.mask.mochiScrollFadeMask
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.defaultTextStyles

private val PagePadding = 16.dp

/** 区块之间的呼吸间距 */
private val SectionGap = 30.dp

/** 折叠前的大标题与顶栏下沿的距离（demo 里大标题也在这个位置） */
private val LargeTitleTopGap = 12.dp

/**
 * 大标题的折叠进度：大标题还完整露着时 0，滚过半高后平滑升到 1，滚出屏幕后固定 1。
 * 与 demo 目录页的 catalogTitleProgress 同一条曲线：栏里的小标题在 0.5 -> 1 之间淡入，大标题同步模糊淡出
 */
private fun largeTitleProgress(scrollOffset: Int, titleHeight: Int, pastTitle: Boolean): Float {
    if (pastTitle) return 1f
    if (titleHeight <= 0) return 0f
    val p = (scrollOffset.toFloat() / titleHeight * 2f - 1f).coerceIn(0f, 1f)
    return p * p * (3f - 2f * p)
}

/**
 * 首页（mochi 版）
 *
 * 标题照 demo 的大标题页铺：
 * - 折叠前「TouRiMusic」是正文最上面的大标题，压在纯底色上（不叠封面），下面才是头图；
 * - 往上滚，大标题模糊淡出，顶栏里的 17sp 小标题同时淡入并上升 6dp，栏底色和滚动边缘模糊一起显现。
 *
 * 头图照 Rhythm 的实现来：
 * - 高度 = 屏幕宽度（正方形）；
 * - 内容是横向轮播：每日推荐的前几首，每 5 秒自动翻页、900ms 平滑滚动，手指拖动时暂停；
 * - 只在底部化进页面底色，上沿留给封面自己；
 * - 歌名、歌手、「每日推荐」用混合字（Difference）：白字与封面逐像素混合，深底变亮、亮底变暗，
 *   压在任意封面上都读得出来，不用给图压一层黑或白雾；Play 胶囊仍是实底；
 * - 顶栏是 mochi 的 [MochiTitleBar]＋[MochiBarIconButton]。
 *
 * 区块只有「今日推荐」和「雷达歌单」两块，卡片一律长方形，两端渐隐；个性化推荐单独做页。
 *
 * @param bottomInset 底栏高度
 * @param onOpenPlaylist 点歌单进详情页
 */
@Composable
internal fun HomeBaseMochi(
    vm: MusicViewModel,
    homeVm: HomeScreenViewModel,
    bottomInset: Dp,
    onOpenPlaylist: (id: String, name: String) -> Unit,
    onOpenStats: () -> Unit = {}
) {
    val scheme = rememberMochiScheme()
    AppMochiTheme(colors = animateMochiColorScheme(scheme)) {
        // 这一页顶部是浅底色：状态栏图标跟着主题明暗走，深色系统配浅色主题时别留一排看不见的白图标
        val view = LocalView.current
        val darkScheme = MochiTheme.colorScheme.isDark
        DisposableEffect(view, darkScheme) {
            val window = (view.context as? Activity)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            val previous = controller?.isAppearanceLightStatusBars
            controller?.isAppearanceLightStatusBars = !darkScheme
            onDispose {
                if (previous != null) controller.isAppearanceLightStatusBars = previous
            }
        }

        val state = homeVm.uiState
        // 用会保存的滚动状态：冷启动从顶部开始，从别的页回来还停在原来的位置，
        // 头图不会因为状态被重建而凭空跳走
        val listState = rememberLazyListState()
        val background = MochiDefaults.groupedBackground()
        val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        // 顶栏下沿到屏幕顶的距离：大标题从这条线往下 12dp 起排，滚动边缘模糊也按这条线裁
        val barBottom = statusBar + MochiTitleBarDefaults.Height
        // 大标题折叠进度：绘制阶段读滚动状态，滚动时零重组
        val titleProgress = remember(listState) {
            {
                val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
                largeTitleProgress(
                    scrollOffset = listState.firstVisibleItemScrollOffset,
                    titleHeight = info?.size ?: 0,
                    pastTitle = listState.firstVisibleItemIndex > 0
                )
            }
        }
        // 大标题正在退场 = 栏里小标题正在进场，两者共用一条曲线
        val largeTitleReveal = remember(titleProgress) { { 1f - titleProgress() } }
        // 栏底色、滚动边缘模糊：内容滚进栏下 16dp 内渐显，停在顶部时完全透明，不盖第一行
        val edgeProgress = MochiScrollEdgeDefaults.progress(listState)
        // 顶栏按钮是玻璃时才需要这份录制；纯色主题下是 null，不额外录一层
        val backdrop = rememberMochiBarBackdrop(background)

        Box(Modifier.fillMaxSize().background(background)) {
            // 白子壁纸做底，上盖一层同色渐变，保证列表文字还是能读
            val isDark = background.luminance() < 0.5f
            Image(
                painter = painterResource(R.drawable.bg_shiroko),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (isDark) 0.34f else 0.18f,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                background.copy(alpha = 0.30f),
                                background.copy(alpha = 0.55f),
                                background.copy(alpha = 0.94f)
                            )
                        )
                    )
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .mochiBackdropSource(backdrop)
                    // 顶栏下面的滚动边缘模糊（demo 的顶栏就靠这条）
                    .mochiScrollEdgeBlur(barBottom, alpha = edgeProgress),
                contentPadding = PaddingValues(
                    top = barBottom + LargeTitleTopGap,
                    bottom = bottomInset + 24.dp
                )
            ) {
                // 折叠前的大标题：压在纯底色上，不进封面
                item(key = "title") {
                    Column(Modifier.padding(start = PagePadding, end = PagePadding, bottom = 12.dp)) {
                        Text(
                            text = "TouRiMusic",
                            style = MochiTheme.textStyles.largeTitle,
                            color = MochiTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.mochiBlurReveal(largeTitleReveal)
                        )
                    }
                }

                item(key = "hero") {
                    val daily = state.dailyRecommend
                    when {
                        daily.loading -> HeroSkeleton()
                        daily.error != null -> HeroFallback(daily.error ?: "加载失败")
                        daily.songs.isEmpty() -> HeroFallback(
                            if (daily.loggedIn) "今天还没有推荐" else "登录网易云后显示每日推荐"
                        )
                        else -> {
                            val queue = remember(daily.songs) { daily.songs.map { it.toSong() } }
                            DailyHero(
                                songs = daily.songs,
                                onPlaySong = { song -> vm.playNeteaseSong(song.toSong(), queue) }
                            )
                        }
                    }
                }

                // 最近播放：Rhythm 那种紧凑横条卡（封面 + 歌名 + 歌手）
                val history = vm.historyList
                if (history.isNotEmpty()) {
                    item(key = "history_header") {
                        SectionHeader(
                            title = "最近播放",
                            subtitle = "接着上次听",
                            modifier = Modifier.padding(start = PagePadding, end = PagePadding, top = SectionGap),
                            trailing = "${history.size} 首"
                        )
                        Spacer(Modifier.height(14.dp))
                    }
                    item(key = "history_rail") {
                        HistoryRail(
                            songs = history.takeLast(10).reversed(),
                            onPlay = { song -> vm.playSong(song, history.toList()) }
                        )
                    }
                }

                item(key = "radar_header") {
                    SectionHeader(
                        title = "雷达歌单",
                        subtitle = "每天更新的私人雷达",
                        modifier = Modifier.padding(start = PagePadding, end = PagePadding, top = SectionGap),
                        trailing = state.radar.items.size.takeIf { it > 0 }?.let { "$it 个" }
                    )
                    Spacer(Modifier.height(14.dp))
                }
                item(key = "radar_body") {
                    val radar = state.radar
                    when {
                        radar.loading -> Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(horizontal = PagePadding)
                        ) {
                            repeat(2) { RectSkeleton() }
                        }
                        radar.error != null -> SectionMessage(radar.error ?: "加载失败")
                        radar.items.isEmpty() -> SectionMessage("暂无雷达歌单")
                        else -> PlaylistRail(radar.items, onOpenPlaylist)
                    }
                }
                // 听歌统计：本地统计，环形进度 + 连续天数 / 曲库
                item(key = "stats_header") {
                    SectionHeader(
                        title = "听歌统计",
                        subtitle = "来自本机的播放记录",
                        modifier = Modifier.padding(start = PagePadding, end = PagePadding, top = SectionGap)
                    )
                    Spacer(Modifier.height(14.dp))
                }
                item(key = "stats_body") {
                    ListeningStatsCard(modifier = Modifier.padding(horizontal = PagePadding), onClick = onOpenStats)
                }

            }

            // 顶栏：mochi 的标题栏与栏内图标按钮。大标题在正文最上面，滚过半高时栏里的小标题淡入并上升 6dp；
            // 栏底色和滚动边缘模糊只跟滚动距离（16dp 内渐显），停在顶部时不盖住大标题
            MochiTitleBar(
                title = "TouRiMusic",
                titleProgress = titleProgress,
                backgroundProgress = edgeProgress,
                background = background,
                backdrop = backdrop,
                actions = {
                    MochiBarIconButton(onClick = { homeVm.refresh() }) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "刷新推荐",
                            tint = MochiTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            )
        }
    }
}

/** 头图：正方形、横向轮播、只有底部化进底色、左下角压混合字与 Play */
@Composable
private fun DailyHero(
    songs: List<NeteaseSongSearchResult>,
    onPlaySong: (NeteaseSongSearchResult) -> Unit
) {
    val context = LocalContext.current
    val background = MochiDefaults.groupedBackground()
    val side = LocalConfiguration.current.screenWidthDp.dp
    val pages = remember(songs) { songs.take(5) }
    val pagerState = rememberPagerState { pages.size }

    // 自动轮播：手指正在拖就跳过这一轮，不打断
    LaunchedEffect(pages) {
        if (pages.size <= 1) return@LaunchedEffect
        while (true) {
            delay(5000)
            if (!pagerState.isScrollInProgress) {
                pagerState.animateScrollToPage((pagerState.currentPage + 1) % pages.size)
            }
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .height(side)
            // 混合字要和封面画在同一层里，先把这一块单独合成
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            val song = pages[page]
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(song.picUrl)
                    .crossfade(240)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 上下两沿都化进页面底色，而且放得很慢：
        // - 上沿让底色实实压住封面顶边一点点，再一路缓到 30% 才透，大标题和封面之间是连着的；
        // - 下沿从 60% 就开始收到透明，歌名、Play 胶囊压在中间这段上，滚到区块标题时自然收口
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

        val current = pages[pagerState.currentPage.coerceIn(0, pages.lastIndex)]
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 24.dp)
        ) {
            BlendText(
                text = current.name,
                style = MochiTheme.textStyles.displaySmall.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(Modifier.height(4.dp))
            BlendText(
                text = current.artist,
                style = MochiTheme.textStyles.titleMedium,
                alpha = 0.82f
            )
            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayPill(text = "播放") { onPlaySong(current) }
                BlendText(
                    text = "每日推荐",
                    style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                    alpha = 0.72f
                )
            }
        }
    }
}

/**
 * 混合字：白字以 [BlendMode.Difference] 和底下已经画好的封面逐像素相减，深底上变亮、亮底上变深，
 * 压在任意封面上都有反差，不用给图垫黑或白雾。
 *
 * 父容器必须是 Offscreen 合成（见 [DailyHero] 的 graphicsLayer），混合才只作用在这块封面上。
 *
 * @param alpha 混合强度：1 是满对比，往下调接近封面原色
 */
@Composable
private fun BlendText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis
) {
    val paint = remember { Paint() }
    Text(
        text = text,
        style = style,
        color = Color.White.copy(alpha = alpha.coerceIn(0f, 1f)),
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier.drawWithContent {
            paint.blendMode = BlendMode.Difference
            paint.alpha = 1f
            drawContext.canvas.saveLayer(Rect(0f, 0f, size.width, size.height), paint)
            drawContent()
            drawContext.canvas.restore()
        }
    )
}

/** 主播放胶囊：primaryContainer 底、ExtraBold 字，高度 56dp */
@Composable
private fun PlayPill(text: String, onClick: () -> Unit) {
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
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = scheme.onPrimaryContainer
        )
    }
}

/** 区块标题：粗标题 + 一行灰说明，右侧动作 */
@Composable
private fun SectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    actions: (@Composable () -> Unit)? = null
) {
    val scheme = MochiTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant
                )
            }
        }
        when {
            actions != null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
            trailing != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = trailing,
                    style = MochiTheme.textStyles.footnote,
                    color = scheme.onSurfaceVariant
                )
                Icon(
                    Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** 歌单横架 */
@Composable
private fun PlaylistRail(
    playlists: List<NeteasePlaylistResult>,
    onOpen: (id: String, name: String) -> Unit
) {
    val railState = rememberLazyListState()
    LazyRow(
        state = railState,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = PagePadding),
        modifier = Modifier.mochiScrollFadeMask(railState, extent = 16.dp, vertical = false)
    ) {
        items(playlists, key = { it.id }) { playlist ->
            Column(
                Modifier
                    .width(220.dp)
                    .mochiPressDeform()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onOpen(playlist.id, playlist.name) }
            ) {
                RectCover(url = playlist.picUrl, modifier = Modifier.fillMaxWidth().height(124.dp))
                Spacer(Modifier.height(8.dp))
                Text(
                    text = playlist.name,
                    style = MochiTheme.textStyles.subhead,
                    color = MochiTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = playlist.trackCount.takeIf { it > 0 }?.let { "$it 首" }
                        ?: playlist.creatorNickname.orEmpty(),
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 长方形封面 */
@Composable
private fun RectCover(url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Box(
        modifier
            .clip(MochiRoundedRectangle(22.dp))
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
}

@Composable
private fun SectionMessage(message: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePadding, vertical = 18.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = message,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun HeroSkeleton() {
    val side = LocalConfiguration.current.screenWidthDp.dp
    MochiSkeleton(loading = true) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(side)
        )
    }
}

@Composable
private fun HeroFallback(message: String) {
    val side = LocalConfiguration.current.screenWidthDp.dp
    Box(
        Modifier
            .fillMaxWidth()
            .height(side),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MochiTheme.textStyles.body,
            color = MochiTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RectSkeleton() {
    MochiSkeleton(loading = true) {
        Column(Modifier.width(220.dp)) {
            Box(Modifier.fillMaxWidth().height(124.dp))
            Spacer(Modifier.height(8.dp))
            Text("占位标题", style = MochiTheme.textStyles.subhead)
        }
    }
}

/** 最近播放横架：紧凑卡，封面 + 歌名 + 歌手 */
@Composable
private fun HistoryRail(
    songs: List<Song>,
    onPlay: (Song) -> Unit
) {
    val railState = rememberLazyListState()
    LazyRow(
        state = railState,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = PagePadding),
        modifier = Modifier.mochiScrollFadeMask(railState, extent = 16.dp, vertical = false)
    ) {
        items(songs, key = { it.id.ifBlank { it.url } }) { song ->
            Row(
                Modifier
                    .width(228.dp)
                    .height(76.dp)
                    .clip(MochiRoundedRectangle(22.dp))
                    // 亮色模式下 groupedContainer 和页面底色几乎一样，往上提一档才立得出来
                    .background(MochiTheme.colorScheme.surfaceContainerHigh)
                    .mochiPressDeform()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onPlay(song) }
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MochiSongCover(song = song, size = 56.dp, corner = 14.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = song.name,
                        style = MochiTheme.textStyles.subhead,
                        color = MochiTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = song.artist,
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = MochiTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/** 听歌统计卡：环形进度 + 今日 / 连续 / 曲库 / 常听时段 */
@Composable
private fun ListeningStatsCard(modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    val context = LocalContext.current
    val stats = remember(context) { UserStatsManager(context) }
    val today = remember { stats.getTodayPlayCount() }
    val streak = remember { stats.getConsecutiveDays() }
    val totalSongs = remember { stats.getTotalSongs() }
    val favorites = remember { stats.getFavoritesCount() }
    val period = remember { stats.getFrequentTimePeriod() }
    val goal = 30
    val scheme = MochiTheme.colorScheme
    val progress = (today.toFloat() / goal).coerceIn(0f, 1f)

    Row(
        modifier
            .fillMaxWidth()
            .clip(MochiRoundedRectangle(28.dp))
            .background(MochiDefaults.groupedContainer())
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val stroke = 8.dp.toPx()
                val inset = stroke / 2
                drawArc(
                    color = scheme.surfaceContainerHighest,
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                )
                drawArc(
                    color = scheme.primary,
                    startAngle = -90f,
                    sweepAngle = 360f * progress,
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = today.toString(),
                    style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = scheme.onSurface
                )
                Text(
                    text = "首",
                    style = MochiTheme.textStyles.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.width(16.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = "今日已听",
                style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface
            )
            Text(
                text = "$today / $goal 首",
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatPill("连续 ${streak} 天")
                StatPill("曲库 ${totalSongs} 首")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = listOfNotNull(
                    favorites.takeIf { it > 0 }?.let { "收藏 $it 首" },
                    period.takeIf { it.isNotBlank() }?.let { "$it 最常打开" }
                ).joinToString(" · "),
                style = MochiTheme.textStyles.labelSmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatPill(text: String) {
    val scheme = MochiTheme.colorScheme
    Box(
        Modifier
            .clip(MochiRoundedRectangle(12.dp))
            .background(scheme.surfaceContainerHighest)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = text,
            style = MochiTheme.textStyles.labelSmall,
            color = scheme.onSurfaceVariant
        )
    }
}
