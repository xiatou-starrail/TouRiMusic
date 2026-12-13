package com.qian.jianyin

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSearchBarDefaults
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.list.LocalMochiListItemSpacing
import ui.feice.mochi.list.MochiListColors
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSectionHeader
import ui.feice.mochi.list.MochiSelectableRow
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rememberMochiListEditState
import ui.feice.mochi.list.rows
import ui.feice.mochi.list.withMochiItemAnimation
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.utils.rememberMochiHaptics

/** 封面：照 Cirro 的搜索结果行，48dp */
private val SearchCoverSize = 48.dp

/** 六个搜索范围：网易云 / B站 / 酷我 / 酷狗 / QQ / 两边聚合（和 SearchScope 一一对应） */
private val SearchScopeLabels = persistentListOf("网易云", "B站", "酷我", "酷狗", "QQ", "聚合")

private fun SearchScope.labelIndex(): Int = when (this) {
    SearchScope.NETEASE -> 0
    SearchScope.BILI -> 1
    SearchScope.KUWO -> 2
    SearchScope.KUGOU -> 3
    SearchScope.QQ -> 4
    SearchScope.ALL -> 5
}

private fun searchScopeAt(index: Int): SearchScope = when (index) {
    0 -> SearchScope.NETEASE
    1 -> SearchScope.BILI
    2 -> SearchScope.KUWO
    3 -> SearchScope.KUGOU
    4 -> SearchScope.QQ
    else -> SearchScope.ALL
}

/** 搜索历史 / 推荐每一行的高度由列表行自己给（52dp），这里只定左右边距 */
private val SearchRowHorizontalPadding = 16.dp

/** 搜索结果一行的稳定标识：有 id 用 id，没有就用播放地址 */
private fun Song.searchRowKey(): String = if (id.isNotBlank()) id else url

/** 来源文字：原来那一枚小徽标改成行尾的值，位置和配色都交给列表行 */
private fun SongSource.labelText(): String = when (this) {
    SongSource.NETEASE -> "网易云"
    SongSource.BILI -> "Bilibili"
    SongSource.LOCAL -> "本地"
    SongSource.QQ -> "QQ 音乐"
    SongSource.KUGOU -> "酷狗"
    SongSource.KUWO -> "酷我"
}

/**
 * 搜索页（mochi 版）
 *
 * 排版照 Cirro 的搜索页：
 * - 静息态最上面是大标题「搜索」，搜索框在它下面；一聚焦或有内容，大标题收起来（高度和透明度一起走弹簧），
 *   搜索框贴到状态栏下面，和 Cirro 的激活态一致；
 * - 搜索历史、推荐搜索都是一行一个关键词（放大镜 + 文字），不是芯片；「清除」在小标题右边；
 * - 正文从头部下沿滚过去时被渐进模糊 + 半透明底色盖住（Cirro 的 progressiveTopBlur + TopShade）；
 * - 结果一行 = 48dp 封面 + 歌名 + 歌手，来源放行尾。
 *
 * 功能照旧：边输边搜（不落历史）、回车或搜索钮落一条历史、历史与推荐都能一点就搜、
 * 点一首从这首开始放、长按进多选、自动滚到正在播放那一行。
 * 多选 / 全选 / 下载 / 加歌单照歌单详情页那一套：长按进多选、行首出现勾选圈、顶栏显示「已选择 N 首 / 共 M 首」，
 * 右下角圆按钮换成「全选」「加入歌单」「下载」，滚动时自动淡出。
 *
 * @param innerPadding 外层 Scaffold 让出的内边距，这里只用它的底部（标签栏 + 导航条）
 */
@Composable
fun SearchScreen(
    vm: MusicViewModel,
    innerPadding: PaddingValues
) {
    AppMochiTheme {
        ProvideMochiOverscroll {
            SearchPage(vm = vm, bottomInset = innerPadding.calculateBottomPadding())
        }
    }
}

@Composable
private fun SearchPage(vm: MusicViewModel, bottomInset: Dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val haptics = rememberMochiHaptics()
    val cs = MochiTheme.colorScheme
    val background = MochiDefaults.groupedBackground()

    val listState = rememberLazyListState()
    var searchText by remember { mutableStateOf("") }
    var fieldFocused by remember { mutableStateOf(false) }
    // 搜索范围：网易云 / bilibili / 聚合（默认聚合，两个源一起搜）
    var searchScope by remember { mutableStateOf(SearchScope.ALL) }
    // 多选状态：key 就是结果里的下标，和原来那套选中逻辑一一对应
    val edit = rememberMochiListEditState()

    // 这一页是浅底色：状态栏图标跟着主题明暗走
    val view = LocalView.current
    val darkScheme = cs.isDark
    DisposableEffect(view, darkScheme) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = !darkScheme
        onDispose {
            if (previous != null) controller.isAppearanceLightStatusBars = previous
        }
    }

    val results = vm.searchResults
    val history = vm.searchHistory

    fun selectedSongs(): List<Song> = edit.selected.mapNotNull { key ->
        (key as? Int)?.let { index -> results.getOrNull(index) }
    }

    fun exitSelection() {
        edit.editing = false
        edit.clear()
    }

    fun enterSelection(index: Int) {
        haptics.longPress()
        edit.clear()
        edit.editing = true
        if (index >= 0) edit.toggle(index)
    }

    fun submitSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        exitSelection()
        vm.executeMultiSourceSearch(trimmed, saveHistory = true, scope = searchScope)
        focusManager.clearFocus()
    }

    fun applyQuery(query: String) {
        searchText = query
        submitSearch(query)
    }

    // 下载：和歌单详情页同一个流程、同一句提示
    fun downloadSelected() {
        val songs = selectedSongs()
        if (songs.isEmpty()) return
        val customUri = if (DownloadSettingsStore.isUsingCustomPath(context)) {
            DownloadSettingsStore.getCustomUri(context)
        } else null
        if (!PermissionManager.ensureDownloadStorage(context, customUri)) return
        scope.launch {
            DownloadStateManager.startDownload(songs.size)
            DownloadManager.downloadSongs(
                context = context,
                songs = songs,
                customUri = customUri,
                progressCallback = { index, _, songName, progress ->
                    DownloadStateManager.updateCurrentSong(index, songName)
                    DownloadStateManager.updateProgress(progress)
                }
            ).onSuccess { downloaded ->
                val successCount = downloaded.count { it.startsWith("下载完成") }
                Toast.makeText(context, "下载完成：成功 $successCount 首", Toast.LENGTH_LONG).show()
                DownloadStateManager.downloadComplete()
                exitSelection()
            }.onFailure { e ->
                if (DownloadStateManager.isCancelled) {
                    DownloadStateManager.downloadCancelled()
                } else {
                    Toast.makeText(context, "下载失败：${e.message}", Toast.LENGTH_SHORT).show()
                    DownloadStateManager.downloadFailed(e.message ?: "未知错误")
                }
            }
        }
    }

    // 头部：状态栏 + （多选时的标题栏 / 静息时的大标题）+ 搜索胶囊
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val searchBarHeight = MochiSearchBarDefaults.Height
    val searchRowTop = 16.dp
    val searchRowBottom = 8.dp
    val searchRowHeight = searchBarHeight + searchRowTop + searchRowBottom
    val titleBarHeight = if (edit.editing) MochiTitleBarDefaults.Height else 0.dp
    // 搜索范围分段控件：聚焦或有关键词时才出现。高度和透明度两条各走各的：
    // 收起时先淡出（180ms）再收高度，最后一帧被裁掉的时候早就看不见了，不会硬切
    val scopeVisible = searchText.isNotEmpty() || fieldFocused
    val scopeSpace by animateDpAsState(
        targetValue = if (scopeVisible) 46.dp else 0.dp,
        animationSpec = MochiSprings.smooth(durationMillis = 300),
        label = "searchScope"
    )
    val scopeAlpha by animateFloatAsState(
        targetValue = if (scopeVisible) 1f else 0f,
        animationSpec = MochiSprings.smooth(durationMillis = 180),
        label = "searchScopeAlpha"
    )
    // 实底这一段：标题 / 搜索胶囊 / 范围控件都落在里面，正文从它下面开始
    val headerSolid = statusBar + titleBarHeight + searchRowHeight + scopeSpace
    // 下沿渐隐：和底栏那一层反过来，内容从底色里淡进来，不用模糊
    val headerTail = 32.dp
    val sectionSpacing = MochiListDefaults.SectionSpacing

    // 正在播放那一行：结果换了、歌换了都重新定位一次
    val currentSong = vm.currentSong.value
    val playingIndex = results.indexOfFirst { song ->
        currentSong != null && (
            (song.id.isNotBlank() && song.id == currentSong.id) ||
                (song.url.isNotBlank() && song.url == currentSong.url)
            )
    }

    val defaultRowColors = MochiListDefaults.colors()

    Box(Modifier.fillMaxSize().background(background)) {
        CompositionLocalProvider(LocalMochiListItemSpacing provides sectionSpacing) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = SearchRowHorizontalPadding,
                    end = SearchRowHorizontalPadding,
                    top = headerSolid + headerTail + 6.dp,
                    bottom = bottomInset + MochiListDefaults.SectionSpacing
                ),
                verticalArrangement = Arrangement.spacedBy(sectionSpacing)
            ) {
                with(withMochiItemAnimation()) {
                    when {
                        // 没关键词也没结果：搜索历史 + 推荐，一行一个关键词（Cirro 的排法）
                        searchText.isEmpty() && results.isEmpty() -> {
                            if (history.isNotEmpty()) {
                                item(key = "history-header") {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(end = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        MochiListSectionHeader("搜索历史", Modifier.weight(1f))
                                        MochiButton(
                                            onClick = {
                                                history.clear()
                                                vm.saveSearchHistory()
                                                haptics.tick()
                                            },
                                            style = MochiButtonStyle.Text,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                            minHeight = 44.dp
                                        ) {
                                            Text(
                                                text = "清除",
                                                style = MochiTheme.textStyles.subhead,
                                                color = cs.primary
                                            )
                                        }
                                    }
                                }
                                mochiListSection(key = "history") {
                                    rows(count = history.size, key = { index -> history[index] }) { index ->
                                        val keyword = history[index]
                                        MochiListRow(
                                            title = keyword,
                                            onClick = { applyQuery(keyword) },
                                            leading = { MochiIcon("search") }
                                        )
                                    }
                                }
                            }
                            item(key = "suggest-header") {
                                MochiListSectionHeader("推荐搜索")
                            }
                            mochiListSection(key = "suggest") {
                                rows(
                                    count = vm.recommendedSearches.size,
                                    key = { index -> vm.recommendedSearches[index] }
                                ) { index ->
                                    val keyword = vm.recommendedSearches[index]
                                    MochiListRow(
                                        title = keyword,
                                        onClick = { applyQuery(keyword) },
                                        leading = { MochiIcon("search") }
                                    )
                                }
                            }
                        }

                        vm.isSearching.value -> item(key = "loading") {
                            Box(
                                Modifier.fillMaxWidth().padding(vertical = 64.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                MochiActivityIndicator(size = 28.dp, color = cs.primary)
                            }
                        }

                        results.isEmpty() -> item(key = "empty") {
                            MochiEmptyState(
                                title = "没有找到「$searchText」",
                                modifier = Modifier.padding(vertical = 32.dp),
                                message = "换个关键词再试试。",
                                icon = {
                                    MochiIcon(
                                        name = "search",
                                        tint = cs.onSurfaceVariant,
                                        size = 44.dp,
                                        contentDescription = null
                                    )
                                }
                            )
                        }

                        else -> mochiListSection(
                            key = "results",
                            header = "搜索结果",
                            footer = "共 ${results.size} 首"
                        ) {
                            rows(
                                count = results.size,
                                key = { index -> "${results[index].searchRowKey()}#$index" }
                            ) { index ->
                                val song = results[index]
                                val playing =
                                    (song.id.isNotBlank() && song.id == currentSong?.id) ||
                                        (song.url.isNotBlank() && song.url == currentSong?.url)
                                // 正在播放这一行换成底栏选中标签那套底色，和歌单页一致
                                val rowColors = if (playing) {
                                    remember(cs) {
                                        MochiListColors(
                                            container = cs.secondaryContainer,
                                            content = cs.onSecondaryContainer,
                                            secondary = cs.onSecondaryContainer.copy(alpha = 0.72f),
                                            divider = cs.outlineVariant.copy(alpha = 0.6f),
                                            highlight = cs.onSecondaryContainer.copy(alpha = 0.08f),
                                            accent = cs.onSecondaryContainer,
                                            destructive = cs.error
                                        )
                                    }
                                } else {
                                    defaultRowColors
                                }
                                if (edit.editing) {
                                    // 多选态和歌单页一样：行首是勾选圈，点行就是勾 / 取消
                                    MochiSelectableRow(
                                        state = edit,
                                        key = index,
                                        title = song.name,
                                        subtitle = song.artist.takeIf { it.isNotBlank() },
                                        leading = { SearchRowCover(song = song, playing = playing) },
                                        colors = rowColors
                                    )
                                } else {
                                    MochiListRow(
                                        title = song.name,
                                        subtitle = song.artist.takeIf { it.isNotBlank() },
                                        value = song.source.labelText(),
                                        leadingStyle = MochiListLeadingStyle.Tile,
                                        leadingSize = SearchCoverSize,
                                        leading = { SearchRowCover(song = song, playing = playing) },
                                        colors = rowColors,
                                        onClick = {
                                            if (song.source == SongSource.NETEASE) {
                                                vm.playNeteaseSong(song, results.toList())
                                            } else {
                                                vm.playSong(song, results.toList())
                                            }
                                        },
                                        // 长按进多选：整行都能按（和歌单页同一个手势）
                                        modifier = Modifier.pointerInput(index) {
                                            detectTapGestures(onLongPress = { enterSelection(index) })
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 固定的一段：大标题 / 多选标题栏 + 搜索胶囊
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                // 实底盖住滚上来的正文，下沿再拉一条 32dp 的渐隐，内容从底色里淡进来
                .drawBehind {
                    drawRect(background)
                    val tail = headerTail.toPx()
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to background,
                            1f to Color.Transparent,
                            startY = size.height,
                            endY = size.height + tail
                        ),
                        topLeft = Offset(0f, size.height),
                        size = Size(size.width, tail)
                    )
                }
        ) {
            if (edit.editing) {
                // 多选：和歌单详情页同一个顶栏 —— 返回退出、标题是已选数量、「完成」收尾
                MochiTitleBar(
                    title = "已选择 ${edit.selected.size} 首",
                    subtitle = "共 ${results.size} 首",
                    navigationIcon = { MochiBackButton(onClick = { exitSelection() }) },
                    actions = {
                        MochiBarIconButton(onClick = { exitSelection() }) {
                            Text(
                                text = "完成",
                                style = MochiTheme.textStyles.labelLarge,
                                color = cs.primary
                            )
                        }
                    },
                    background = Color.Transparent
                )
            } else {
                // 不再摆大标题：搜索框直接贴状态栏，只留一条状态栏的呼吸
                Spacer(Modifier.height(statusBar))
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .onFocusChanged { fieldFocused = it.hasFocus }
                    .padding(
                        start = SearchRowHorizontalPadding,
                        end = SearchRowHorizontalPadding,
                        top = searchRowTop,
                        bottom = searchRowBottom
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MochiSearchBar(
                    query = searchText,
                    onQueryChange = { value ->
                        searchText = value
                        if (edit.editing) exitSelection()
                        if (value.isEmpty()) {
                            vm.clearSearchResults()
                        } else {
                            // 边输边搜不落历史，和原来一样
                            vm.executeMultiSourceSearch(value, saveHistory = false)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    placeholder = "搜索音乐 / 歌手",
                    cancelText = "清空",
                    onSearch = { query -> submitSearch(query) },
                    onCancel = { vm.clearSearchResults() }
                )
                if (searchText.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    MochiIconButton(
                        onClick = { submitSearch(searchText) },
                        style = MochiButtonStyle.Filled,
                        size = searchBarHeight
                    ) {
                        MochiIcon(
                            name = "search",
                            contentDescription = "搜索",
                            tint = cs.onPrimary,
                            size = 16.dp,
                            style = MochiIconStyle.Filled
                        )
                    }
                }
            }

            // 搜索范围：网易云 / B站 / 酷我 / 酷狗 / QQ / 聚合。换一个就按当前关键词重搜
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(scopeSpace)
                    // 高度收拢时把控件裁掉，配下面的淡出，不会压到列表上
                    .clipToBounds(),
                contentAlignment = Alignment.TopCenter
            ) {
                if (scopeSpace > 0.dp) {
                    MochiSegmentedControl(
                        selectedIndex = searchScope.labelIndex(),
                        onSelect = { index ->
                            val next = searchScopeAt(index)
                            if (next != searchScope) {
                                searchScope = next
                                if (searchText.isNotBlank()) {
                                    vm.executeMultiSourceSearch(searchText, saveHistory = false, scope = next)
                                }
                            }
                        },
                        items = SearchScopeLabels,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = SearchRowHorizontalPadding, vertical = 3.dp)
                            .graphicsLayer {
                                alpha = scopeAlpha
                                translationY = -(1f - scopeAlpha) * 8.dp.toPx()
                            }
                    )
                }
            }
        }

        // 右下角圆按钮：平时「选择」，多选态换成「全选」「下载」，
        // 滚动时自动淡出、停下再回来 —— 和歌单详情页一致
        val allSelected = results.isNotEmpty() && edit.selected.size >= results.size
        val isScrolling by remember(listState) {
            derivedStateOf { listState.isScrollInProgress }
        }
        AnimatedVisibility(
            visible = !isScrolling && results.isNotEmpty(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = bottomInset + 16.dp),
            enter = fadeIn(animationSpec = MochiSprings.smooth(220)) +
                scaleIn(initialScale = 0.9f, animationSpec = MochiSprings.snappy(320)),
            exit = fadeOut(animationSpec = MochiSprings.smooth(160)) +
                scaleOut(targetScale = 0.9f, animationSpec = MochiSprings.smooth(180))
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.End
            ) {
                if (edit.editing) {
                    FloatingCircleButton(
                        icon = if (allSelected) "remove-circle" else "checkmark-done",
                        description = if (allSelected) "取消全选" else "全选",
                        onClick = {
                            if (allSelected) {
                                edit.clear()
                            } else {
                                edit.selectAll(results.indices.toList())
                            }
                        }
                    )
                    FloatingCircleButton(
                        icon = "download",
                        description = "下载选中",
                        onClick = { downloadSelected() }
                    )
                } else {
                    FloatingCircleButton(
                        icon = "checkmark-circle",
                        description = "选择歌曲",
                        onClick = { enterSelection(-1) }
                    )
                }
            }
        }
    }

    // 自动滚到正在播放那一行：结果列表里一行就是一条列表项，下标能直接对上
    LaunchedEffect(playingIndex, results.size) {
        if (playingIndex >= 0 && results.isNotEmpty()) {
            delay(120)
            runCatching { listState.animateScrollToItem(playingIndex) }
        }
    }

}

/**
 * 结果行首的封面：正在播放时，左下角盖一枚 primaryContainer 胶囊的跳动条 ——
 * 和资料库「最近最爱」的封面是同一套表示，不在行尾另挂一个。
 */
@Composable
private fun SearchRowCover(song: Song, playing: Boolean) {
    val scheme = MochiTheme.colorScheme
    Box(Modifier.size(SearchCoverSize)) {
        MochiSongCover(song = song, size = SearchCoverSize, corner = 12.dp)
        if (playing) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .clip(MochiRoundedRectangle(8.dp))
                    .background(scheme.primaryContainer)
                    .padding(horizontal = 5.dp, vertical = 4.dp)
            ) {
                PlayingBars(color = scheme.onPrimaryContainer)
            }
        }
    }
}

/** 页面右下角那颗圆按钮：primaryContainer 底、纯图标、按下不出水波，和歌单页同一套 */
@Composable
private fun FloatingCircleButton(
    icon: String,
    description: String,
    onClick: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(scheme.primaryContainer)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        MochiIcon(
            name = icon,
            contentDescription = null,
            tint = scheme.onPrimaryContainer,
            size = 20.dp,
            style = MochiIconStyle.Filled
        )
    }
}
