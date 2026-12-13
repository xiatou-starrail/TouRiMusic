package com.qian.jianyin

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.qian.jianyin.netease.NeteasePlaylistResult
import java.util.Locale
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.MochiSkeleton
import ui.feice.mochi.basic.Text
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.launch
import com.qian.jianyin.data.remote.AltMusicSource
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.effect.content.mochiBlurReveal
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.effect.mask.mochiScrollEdgeBlur
import ui.feice.mochi.effect.overscroll.MochiScrollDefaults
import ui.feice.mochi.effect.overscroll.rememberMochiOverscrollEffect
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

private val PagePadding = 16.dp

/** 网格两列之间、上下两排之间的间距（照 MeloX 发现页：横向 14、纵向 18） */
private val GridGap = 14.dp
private val RowGap = 18.dp

/** 大标题与顶栏下沿的距离，和首页同一条基线 */
private val LargeTitleTopGap = 12.dp

/** 大标题的折叠进度：完整露着时 0，滚过半高后平滑升到 1 */
private fun largeTitleProgress(scrollOffset: Int, titleHeight: Int, pastTitle: Boolean): Float {
    if (pastTitle) return 1f
    if (titleHeight <= 0) return 0f
    val p = (scrollOffset.toFloat() / titleHeight * 2f - 1f).coerceIn(0f, 1f)
    return p * p * (3f - 2f * p)
}

/** 播放量缩写：12345678 -> 1234.6万 */
private fun compactCount(value: Long): String {
    fun one(unitValue: Double, unit: String): String {
        val text = String.format(Locale.CHINA, "%.1f", unitValue).trimEnd('0').trimEnd('.')
        return "$text$unit"
    }
    return when {
        value >= 100_000_000L -> one(value / 100_000_000.0, "亿")
        value >= 10_000L -> one(value / 10_000.0, "万")
        else -> value.toString()
    }
}

/** 卡片副标题：播放量优先，没有播放量就退到曲目数 */
private fun playlistCaption(playlist: NeteasePlaylistResult): String? =
    when {
        playlist.playCount > 0L -> "${compactCount(playlist.playCount)}播放"
        playlist.trackCount > 0 -> "${playlist.trackCount} 首"
        playlist.updateFrequency != null -> playlist.updateFrequency
        else -> playlist.creatorNickname
    }

/**
 * 推荐页（mochi 版）
 *
 * 排版和数据都照 MeloX 的「发现」：
 * - 顶部一排分类芯片（推荐歌单 / 排行榜 / 精品歌单 / 华语 / 欧美 …），点一下换一批；
 * - 第一张歌单铺成大卡（1.75:1 的封面 + 底部渐变 + 白色标题），其余走两列网格；
 * - 网格卡片是封面 + 两行标题 + 一行播放量 / 曲目数，和 MeloX 的 CollectionCard 一个信息量；
 * - 下拉刷新走 mochi 的刷新指示器，切分类时先铺缓存再静默换新。
 *
 * 组件全部来自 mochi：芯片是 [MochiChip]、大标题是 [MochiTitleBar] 的折叠交接、
 * 封面圆角是 [MochiRoundedRectangle]、按下形变是 mochiPressDeform、加载态是 [MochiSkeleton]。
 * 点卡片进歌单详情，用的是主页那一页（[PlaylistDetailPage]），层级交给 [MochiNavHost]。
 *
 * @param vm 播放用的主 ViewModel（歌单详情里播放、下载都走它）
 * @param bottomInset 底栏高度
 * @param onLocateActionChange 把「定位到正在播放」交给外层迷你播放器
 */
@Composable
internal fun RecommendMochiPage(
    vm: MusicViewModel,
    bottomInset: Dp,
    onLocateActionChange: ((() -> Unit)?) -> Unit = {}
) {
    val recommendVm: RecommendViewModel = viewModel()
    val scope = rememberCoroutineScope()
    val nav = rememberMochiNavigator(AppRoutes.Recommend)
    val detailHost = rememberPlaylistDetailHost(vm, scope, nav)

    // 回到根页时清掉详情页注册的定位动作，按钮不跟着乱跑
    LaunchedEffect(nav.backStack.size) {
        if (nav.backStack.size == 1) onLocateActionChange(null)
    }

    AppMochiTheme {
        MochiNavHost(
            navigator = nav,
            modifier = Modifier.fillMaxSize().background(MochiDefaults.groupedBackground()),
            predictiveBack = true
        ) { route ->
            when {
                AppRoutes.isPlaylist(route) -> {
                    detailHost.Content(
                        bottomInset = bottomInset,
                        onLocateActionChange = onLocateActionChange
                    )
                }

                else -> RecommendBase(
                    recommendVm = recommendVm,
                    bottomInset = bottomInset,
                    onOpenPlaylist = { playlist ->
                        if (playlist.id.startsWith("qqdiss_")) {
                            scope.launch {
                                val songs = AltMusicSource.qqPlaylistSongs(
                                    playlist.id.removePrefix("qqdiss_"),
                                    limit = 120
                                )
                                if (songs.isNotEmpty()) vm.playSong(songs.first(), songs)
                            }
                        } else if (playlist.id.startsWith("qqtop_")) {
                            scope.launch {
                                val songs = AltMusicSource.qqToplistSongs(
                                    playlist.id.removePrefix("qqtop_"),
                                    limit = 100
                                )
                                if (songs.isNotEmpty()) vm.playSong(songs.first(), songs)
                            }
                        } else if (playlist.id.startsWith("kgrank_")) {
                            // 酷狗榜单不是网易云歌单，点一下就把整榜塞进队列开播
                            scope.launch {
                                val songs = AltMusicSource.kugouRankSongs(
                                    playlist.id.removePrefix("kgrank_"),
                                    limit = 100
                                )
                                if (songs.isNotEmpty()) vm.playSong(songs.first(), songs)
                            }
                        } else {
                            detailHost.openRemote(playlist.id, playlist.name)
                        }
                    }
                )
            }
        }
    }
}

/**
 * 发现页正文：大标题 + 芯片 + 大卡 + 双列网格。
 *
 * 大标题照 demo 目录页那套铺：折叠前压在纯底色上，往上滚时模糊淡出，
 * 顶栏里的 17sp 小标题同时淡入；栏底色和滚动边缘模糊只跟滚动距离走。
 */
@Composable
private fun RecommendBase(
    recommendVm: RecommendViewModel,
    bottomInset: Dp,
    onOpenPlaylist: (NeteasePlaylistResult) -> Unit
) {
    val background = MochiDefaults.groupedBackground()

    // 这一页顶部是浅底色：状态栏图标跟着主题明暗走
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

    val listState = rememberLazyListState()
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val barBottom = statusBar + MochiTitleBarDefaults.Height
    val edgeProgress = MochiScrollEdgeDefaults.progress(listState)
    // 绘制阶段读滚动状态，滚动时零重组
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
    val largeTitleReveal = remember(titleProgress) { { 1f - titleProgress() } }
    val backdrop = rememberMochiBarBackdrop(background)

    // 下拉刷新：mochi 的越界效果 + 刷新状态，指示器停在顶栏下沿
    val overscroll = rememberMochiOverscrollEffect()
    val refreshState = rememberMochiRefreshState(overscroll, listState) {
        recommendVm.refreshAwait()
    }

    val platform = recommendVm.platform
    val isKugou = platform == RecommendPlatform.KUGOU
    val isQq = platform == RecommendPlatform.QQ
    // 榜单形态的两个源（酷狗 / QQ）共用同一套卡片排版
    val isChart = isKugou || isQq
    val playlists = when (platform) {
        RecommendPlatform.NETEASE -> recommendVm.items
        RecommendPlatform.KUGOU -> recommendVm.kugouRanks
        RecommendPlatform.QQ -> recommendVm.qqTops
    }
    val loading = when (platform) {
        RecommendPlatform.NETEASE -> recommendVm.loading
        RecommendPlatform.KUGOU -> recommendVm.kugouLoading
        RecommendPlatform.QQ -> recommendVm.qqLoading
    }
    val error = when (platform) {
        RecommendPlatform.NETEASE -> recommendVm.error
        RecommendPlatform.KUGOU -> recommendVm.kugouError
        RecommendPlatform.QQ -> recommendVm.qqError
    }
    val category = recommendVm.category
    // 两列网格：按行切好，最后一行可能只有一张
    val rows = remember(playlists) { playlists.drop(1).chunked(2) }

    Box(Modifier.fillMaxSize().background(background)) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .mochiBackdropSource(backdrop)
                .mochiScrollEdgeBlur(barBottom, alpha = edgeProgress)
                .mochiRefreshHold(refreshState),
            overscrollEffect = overscroll,
            flingBehavior = MochiScrollDefaults.flingBehavior(),
            contentPadding = PaddingValues(
                top = barBottom + LargeTitleTopGap,
                bottom = bottomInset + 28.dp
            )
        ) {
            item(key = "title") {
                RecommendTitle(
                    subtitle = when (platform) {
                        RecommendPlatform.NETEASE -> "网易云上正在热的歌单 · $category"
                        RecommendPlatform.KUGOU -> "酷狗音乐上正在热的榜单"
                        RecommendPlatform.QQ -> "QQ 音乐上正在推的歌单 · ${recommendVm.qqChip}"
                    },
                    reveal = largeTitleReveal
                )
            }

            // 推荐源切换：网易云 / 酷狗
            item(key = "source") {
                PlatformSwitch(
                    current = platform,
                    onSelect = recommendVm::selectPlatform
                )
                Spacer(Modifier.height(10.dp))
            }

            item(key = "chips") {
                when {
                    isQq -> CategoryChips(
                        categories = recommendVm.qqChips.ifEmpty { listOf("推荐") },
                        selected = recommendVm.qqChip,
                        onSelect = recommendVm::selectQqChip
                    )

                    isKugou -> Text(
                        text = "点榜单直接整榜开播",
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = PagePadding)
                    )

                    else -> CategoryChips(
                        categories = recommendVm.categories,
                        selected = category,
                        onSelect = recommendVm::select
                    )
                }
                Spacer(Modifier.height(RowGap))
            }

            when {
                // 首次进这个分类、手上什么都没有：骨架撑住版式，别让页面抖一下
                loading && playlists.isEmpty() -> {
                    item(key = "hero_skeleton") { HeroCardSkeleton() }
                    items(count = 3, key = { "skeleton_row_$it" }) {
                        SkeletonRow()
                        Spacer(Modifier.height(RowGap))
                    }
                }

                playlists.isEmpty() -> {
                    item(key = "empty") {
                        EmptyState(
                            message = error ?: when {
                                isKugou -> "酷狗榜单暂时没有内容"
                                isQq -> "QQ 榜单暂时没有内容"
                                else -> "这个分类暂时没有歌单"
                            },
                            onRetry = { recommendVm.refresh() }
                        )
                    }
                }

                else -> {
                    // 有内容但这次没拉到：一行灰字提示，下面继续用旧数据
                    if (error != null) {
                        item(key = "error_hint") {
                            InlineHint("${error}，下拉可以重试")
                        }
                    }
                    item(key = "hero") {
                        HeroPlaylistCard(
                            playlist = playlists.first(),
                            badge = when {
                                isKugou -> "酷狗榜单"
                                isQq -> "QQ 榜单"
                                category == "排行榜" -> "榜单"
                                else -> "本周精选"
                            },
                            onClick = { onOpenPlaylist(playlists.first()) }
                        )
                        Spacer(Modifier.height(RowGap))
                    }
                    // LazyColumn 里按行铺，每行两张卡片，最后一张单着就补个空位
                    itemsIndexed(
                        items = rows,
                        key = { _, row -> row.joinToString("|") { it.id } }
                    ) { index, row ->
                        PlaylistGridRow(row = row, onOpen = onOpenPlaylist)
                        Spacer(Modifier.height(if (index == rows.lastIndex) 0.dp else RowGap))
                    }
                }
            }
        }

        // 下拉指示器停在顶栏下沿，和内容同一条顶边
        MochiRefreshIndicator(
            state = refreshState,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = barBottom)
        )

        MochiTitleBar(
            title = "推荐",
            subtitle = (if (isChart) "${playlists.size} 个榜单" else "${playlists.size} 张歌单")
                .takeIf { playlists.isNotEmpty() },
            titleProgress = titleProgress,
            backgroundProgress = edgeProgress,
            background = background,
            backdrop = backdrop
        )
    }
}

/** 折叠前的大标题：标题 + 一行说明，跟着折叠进度一起模糊淡出 */
@Composable
private fun RecommendTitle(subtitle: String, reveal: () -> Float) {
    val scheme = MochiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = PagePadding, end = PagePadding, bottom = 14.dp)
    ) {
        Text(
            text = "推荐",
            style = MochiTheme.textStyles.largeTitle,
            color = scheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.mochiBlurReveal(reveal)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.mochiBlurReveal(reveal)
        )
    }
}


/** 推荐源切换：网易云 / 酷狗 */
@Composable
private fun PlatformSwitch(
    current: RecommendPlatform,
    onSelect: (RecommendPlatform) -> Unit
) {
    val all = RecommendPlatform.entries
    MochiSegmentedControl(
        selectedIndex = all.indexOf(current).coerceAtLeast(0),
        onSelect = { index -> all.getOrNull(index)?.let(onSelect) },
        items = all.map { it.label }.toPersistentList(),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePadding)
    )
}

/** 分类芯片：一排可横滚的胶囊，选中是主色实底 */
@Composable
private fun CategoryChips(
    categories: List<String>,
    selected: String,
    onSelect: (String) -> Unit
) {
    MochiChipGroup(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = PagePadding),
        spacing = 8.dp
    ) {
        categories.forEach { item ->
            MochiChip(
                label = item,
                selected = item == selected,
                onClick = { onSelect(item) }
            )
        }
    }
}

/** 大卡：第一张歌单，1.75:1 封面 + 底部渐变 + 白色标题 */
@Composable
private fun HeroPlaylistCard(
    playlist: NeteasePlaylistResult,
    badge: String,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePadding)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.75f)
                .clip(MochiRoundedRectangle(28.dp))
                .mochiPressDeform()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick
                )
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MochiTheme.colorScheme.surfaceContainerHigh)
            ) {
                if (playlist.picUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(playlist.picUrl)
                            .crossfade(220)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            // 底部压一层渐变，白色标题压在任意封面上都读得出来
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.32f to Color.Transparent,
                            0.62f to Color.Black.copy(alpha = 0.28f),
                            1f to Color.Black.copy(alpha = 0.84f)
                        )
                    )
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Text(
                    text = badge,
                    style = MochiTheme.textStyles.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White.copy(alpha = 0.72f)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = playlist.name,
                    style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val caption = playlist.description?.takeIf { it.isNotBlank() }
                    ?: playlist.creatorNickname?.takeIf { it.isNotBlank() }
                if (caption != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = caption,
                        color = Color.White.copy(alpha = 0.72f),
                        style = MochiTheme.textStyles.footnote,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** 一行两张卡片；最后一行只有一张时留空位，卡片宽度不被拉变 */
@Composable
private fun PlaylistGridRow(
    row: List<NeteasePlaylistResult>,
    onOpen: (NeteasePlaylistResult) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(GridGap)
    ) {
        row.forEach { playlist ->
            PlaylistCard(
                playlist = playlist,
                modifier = Modifier.weight(1f),
                onClick = { onOpen(playlist) }
            )
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}

/** 网格卡片：封面 + 两行标题 + 一行播放量，和 MeloX 的 CollectionCard 同信息量 */
@Composable
private fun PlaylistCard(
    playlist: NeteasePlaylistResult,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme
    Column(
        modifier
            .mochiPressDeform()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(MochiRoundedRectangle(22.dp))
                .background(scheme.surfaceContainerHigh)
        ) {
            if (playlist.picUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(playlist.picUrl)
                        .crossfade(180)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = playlist.name,
            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        playlistCaption(playlist)?.let { caption ->
            Text(
                text = caption,
                style = MochiTheme.textStyles.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 大卡骨架 */
@Composable
private fun HeroCardSkeleton() {
    Box(Modifier.padding(horizontal = PagePadding)) {
        MochiSkeleton(loading = true) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.75f)
            )
        }
    }
    Spacer(Modifier.height(RowGap))
}

/** 一行两张卡片骨架 */
@Composable
private fun SkeletonRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePadding),
        horizontalArrangement = Arrangement.spacedBy(GridGap)
    ) {
        repeat(2) {
            MochiSkeleton(loading = true, modifier = Modifier.weight(1f)) {
                Column {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f))
                    Spacer(Modifier.height(8.dp))
                    Text("占位标题", style = MochiTheme.textStyles.subhead)
                }
            }
        }
    }
}

/** 有内容但这次没拉到：一行灰字，不打断已经铺好的网格 */
@Composable
private fun InlineHint(message: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePadding, vertical = 10.dp)
    ) {
        Text(
            text = message,
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 空态 / 失败态：一句话 + 重试胶囊 */
@Composable
private fun EmptyState(message: String, onRetry: () -> Unit) {
    val scheme = MochiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePadding, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = message,
            style = MochiTheme.textStyles.body,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .height(38.dp)
                .clip(MochiRoundedRectangle(19.dp))
                .background(scheme.primaryContainer)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onRetry
                )
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "重新加载",
                style = MochiTheme.textStyles.footnote.copy(fontWeight = FontWeight.Bold),
                color = scheme.onPrimaryContainer
            )
        }
    }
}
