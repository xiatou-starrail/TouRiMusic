package com.qian.jianyin

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import com.qian.jianyin.netease.api.NeteaseApiService
import com.qian.jianyin.ui.components.rememberCoverPlaceholderPainter
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import ui.feice.mochi.anim.MochiSprings
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSearchBar
import ui.feice.mochi.basic.MochiSkeleton
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.effect.content.mochiBlurReveal
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.effect.mask.mochiScrollEdgeBlur
import ui.feice.mochi.list.mochiListSection
import ui.feice.mochi.list.rows
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListColors
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiSelectableRow
import ui.feice.mochi.list.rememberMochiListEditState
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.theme.MochiMaterials
import ui.feice.mochi.theme.MochiScrollEdge
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.defaultTextStyles

@OptIn(ExperimentalMaterial3Api::class, ExperimentalAnimationApi::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    vm: MusicViewModel,
    innerPadding: PaddingValues,
    onLocateActionChange: ((() -> Unit)?) -> Unit = {}
) {
    val context = LocalContext.current
    val homeVm: HomeScreenViewModel = viewModel()
    val colorScheme = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    // 登录是在独立 Activity 里完成的，回到首页时对比登录态，变了就重拉个人日推
    val lifecycleOwner = LocalLifecycleOwner.current
    var lastNeteaseLoggedIn by remember { mutableStateOf(NeteaseApiService.isLoggedIn) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val loggedIn = NeteaseApiService.isLoggedIn
                if (loggedIn != lastNeteaseLoggedIn) {
                    lastNeteaseLoggedIn = loggedIn
                    homeVm.refresh()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 页面栈交给 mochi 的导航：推入是侧推 + 底页压暗，返回带预测性返回和全屏侧滑，和库里的组件同一套曲线
    val nav = rememberMochiNavigator(AppRoutes.Home)
    val playlistHost = rememberPlaylistDetailHost(vm, scope, nav)
    fun openPlaylist(id: String, name: String) {
        playlistHost.openRemote(id, name)
    }

    AppMochiTheme {
    MochiNavHost(
        navigator = nav,
        modifier = Modifier.fillMaxSize().background(MochiDefaults.groupedBackground()),
        // 跟手的预见性返回：手势还没松就已经按进度推回去，取消会原地弹回
        predictiveBack = true
    ) { route ->
        when {
            route == AppRoutes.Stats -> {
                    MochiStatsPage(
                        onBack = { nav.pop() },
                        history = vm.historyList.toList()
                    )
            }
            // ── 歌单详情页 ──
            AppRoutes.isPlaylist(route) -> {
                playlistHost.Content(
                    bottomInset = innerPadding.calculateBottomPadding(),
                    onLocateActionChange = onLocateActionChange
                )
            }
            else -> HomeBaseMochi(
                vm = vm,
                homeVm = homeVm,
                bottomInset = innerPadding.calculateBottomPadding(),
                onOpenPlaylist = { id, name -> openPlaylist(id, name) },
                onOpenStats = { nav.push(AppRoutes.Stats) }
            )
        }
    }
    }
}

// ── Playlist Detail Page ──
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PlaylistDetailPage(
    playlistName: String,
    songs: List<Song>,
    isLoading: Boolean,
    isSelectionMode: Boolean,
    selectedSongs: Set<Int>,
    showAddToPlaylistDialog: Boolean,
    showCreatePlaylistDialog: Boolean,
    createPlaylistName: String,
    bottomInset: Dp,
    currentPlayingIndex: Int?,
    currentSong: Song?,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onSongClick: (Song, Int) -> Unit,
    /** 编辑态里行被点过之后，把当前整份选中集合（按整张歌单的下标）交回外部 */
    onSelectionChange: (Set<Int>) -> Unit,
    onSongLongClick: (Int) -> Unit,
    onAddToPlaylist: () -> Unit,
    onDownload: () -> Unit,
    onSelectAll: () -> Unit,
    onLocateActionChange: ((() -> Unit)?) -> Unit,
    onCreatePlaylistName: (String) -> Unit,
    onConfirmCreatePlaylist: () -> Unit,
    onDismissAddDialog: () -> Unit,
    onDismissCreateDialog: () -> Unit,
    onDismissCreateDialogCancel: () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme

    var showSearchBox by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current

    // 过滤结果带着原始下标走：选中集合、行的 key 都按整张歌单的下标算，
    // 歌单里同一首歌出现两次（或搜索后行序变了）也不会互相串位
    val filteredEntries: List<Pair<Int, Song>> = if (searchQuery.isNotEmpty()) {
        songs.withIndex().filter { (_, song) ->
            song.name.contains(searchQuery, ignoreCase = true) ||
                song.artist.contains(searchQuery, ignoreCase = true)
        }.map { it.index to it.value }
    } else {
        songs.indices.map { it to songs[it] }
    }
    val filteredSongs = filteredEntries.map { it.second }

    val listState = rememberLazyListState()

    // 进页面不再自动定位；右下角按钮需要时才跳转（列表按搜索过滤后的顺序算）
    val playingListIndex = currentSong?.let { playing ->
        filteredSongs.indexOfFirst { song ->
            (song.id.isNotBlank() && song.id == playing.id) ||
                (song.url.isNotBlank() && song.url == playing.url)
        }.takeIf { it >= 0 }
    }

    // 播放行滑出视野才露出按钮，滑回来自动收起
    val playingRowVisible by remember(listState, playingListIndex) {
        derivedStateOf {
            val target = playingListIndex?.let { it + 1 } ?: return@derivedStateOf false
            listState.layoutInfo.visibleItemsInfo.any { it.index == target }
        }
    }

    // 页内还有搜索框、选择模式时自己吃掉返回；平时交给 MochiNavHost 的预见性返回，
    // 拖动边缘就能按进度把这一页推回去
    BackHandler(enabled = showSearchBox || isSelectionMode) {
        if (showSearchBox) {
            showSearchBox = false
            searchQuery = ""
        } else {
            onBack()
        }
    }

    val background = MochiDefaults.groupedBackground()
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val barBottom = statusBarTop + MochiTitleBarDefaults.Height
    // 头图里有没有本歌单的曲子在放：决定播放胶囊里要不要换成律动条
    val playingInPlaylist = currentPlayingIndex != null

    // 折叠进度：头图是高图，滚过头图小一半时顶栏标题就该浮上来了
    val heroHeightPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenWidthDp.dp.toPx()
    }
    val detailTitleProgress = remember(listState, heroHeightPx) {
        {
            val target = (heroHeightPx * 0.45f).coerceAtLeast(1f)
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                val t = (listState.firstVisibleItemScrollOffset / target).coerceIn(0f, 1f)
                t * t * (3f - 2f * t)
            }
        }
    }
    val detailTitleReveal = remember(detailTitleProgress) { { 1f - detailTitleProgress() } }
    val edgeProgress = MochiScrollEdgeDefaults.progress(listState)
    val barBackdrop = rememberMochiBarBackdrop(background)
    // 多选态跟父级那个 Set<Int> 双向同步：行自己切勾选（MochiSelectableRow 内部维护），
    // 所以要把行里的选中集合抬回父级——顶部「已选择 N 首」、下载、加歌单读的都是父级那一份；
    // 父级改集合（全选 / 清空 / 下载完退出）时这里按差量补回去，不整体 clear 重勾，免得每行勾选动画闪一下
    val editState = rememberMochiListEditState()
    LaunchedEffect(isSelectionMode) { editState.editing = isSelectionMode }
    LaunchedEffect(selectedSongs, isSelectionMode) {
        if (!isSelectionMode) {
            if (editState.selected.isNotEmpty()) editState.clear()
        } else if (editState.selected.filterIsInstance<Int>().toSet() != selectedSongs) {
            // 整段放进一个快照：下面那条上报流只会看到最终结果，
            // 不会把全选的中间态当成「用户点了这几行」回传，把父级集合带偏
            Snapshot.withMutableSnapshot {
                editState.selected.toList().forEach { key ->
                    if (key !in selectedSongs) editState.toggle(key)
                }
                selectedSongs.forEach { key ->
                    if (!editState.isSelected(key)) editState.toggle(key)
                }
            }
        }
    }
    val currentSelectedSongs by rememberUpdatedState(selectedSongs)
    LaunchedEffect(editState, isSelectionMode) {
        if (!isSelectionMode) return@LaunchedEffect
        snapshotFlow { editState.selected.filterIsInstance<Int>().toSet() }
            .collect { keys -> if (keys != currentSelectedSongs) onSelectionChange(keys) }
    }
    val jumpScope = rememberCoroutineScope()
    // 定位动作注册给底栏：迷你播放器旁边会因此长出定位按钮，点它就跳到正在播放那一行
    val jumpToPlaying: (() -> Unit)? = remember(listState, playingListIndex) {
        playingListIndex?.let { target ->
            val action: () -> Unit = {
                jumpScope.launch {
                    // 头部固定两条：hero + 搜索框（搜索框收起时高度为 0，但 item 一直在）
                    val headerItems = 2
                    listState.animateScrollToItem((headerItems + target).coerceAtLeast(0))
                }
                Unit
            }
            action
        }
    }
    DisposableEffect(jumpToPlaying) {
        onLocateActionChange(jumpToPlaying)
        onDispose { onLocateActionChange(null) }
    }

    AppMochiTheme {
        // 普通行配色在这里取一次（列表 scope 里不是 composable，取不了）
        val defaultRowColors = MochiListDefaults.colors()
        Box(Modifier.fillMaxSize().background(background)) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .mochiBackdropSource(barBackdrop)
                    .mochiScrollEdgeBlur(barBottom, alpha = edgeProgress),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = barBottom + 12.dp,
                    bottom = bottomInset + 96.dp
                )
            ) {
                // 头图：首页那个 hero 的静态版（封面铺满整宽、混合字标题压左下、播放胶囊）
                // 只是不轮播；滚到下一屏时它跟着走，顶栏小标题浮上来
                item(key = "hero") {
                    HeroHeader(
                        imageUrl = songs.firstOrNull()?.pic.orEmpty(),
                        title = playlistName,
                        subtitle = when {
                            isLoading -> "正在载入"
                            songs.isEmpty() -> "还没有歌曲"
                            else -> "${songs.size} 首"
                        },
                        badge = "歌单",
                        playText = if (playingInPlaylist) "播放中" else "播放",
                        playing = playingInPlaylist,
                        onPlay = onPlayAll
                    )
                }

                item(key = "search") {
                    // 点顶栏放大镜长出来、再点或取消收回去：淡入淡出和高度一起走，不硬切
                    AnimatedVisibility(
                        visible = showSearchBox,
                        enter = fadeIn(animationSpec = MochiSprings.smooth(220)) +
                            expandVertically(animationSpec = MochiSprings.smooth(280)),
                        exit = fadeOut(animationSpec = MochiSprings.smooth(160)) +
                            shrinkVertically(animationSpec = MochiSprings.smooth(240))
                    ) {
                        Column {
                            MochiSearchBar(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                placeholder = "搜索歌曲",
                                onCancel = { showSearchBox = false }
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }

                when {
                    // 手上已经有上次拉到的歌就先显示，后台刷新完自动替换；
                    // 只有一首都没有（第一次进歌单）才铺骨架
                    isLoading && songs.isEmpty() -> item(key = "loading") {
                        MochiSkeleton(loading = true) {
                            Column(Modifier.fillMaxWidth()) {
                                repeat(6) {
                                    Spacer(Modifier.height(52.dp))
                                }
                            }
                        }
                    }
                    filteredSongs.isEmpty() -> item(key = "empty") {
                        MochiEmptyState(
                            title = if (songs.isEmpty()) "歌单是空的" else "没有匹配的歌曲",
                            message = if (songs.isEmpty()) "去搜索里找几首歌加进来" else "换个关键词再试试"
                        )
                    }
                    else -> mochiListSection(key = "songs") {
                        // 一首一行一个 item：卡片仍然连成一整块，但定位按钮能精确落到某一行
                        rows(
                            count = filteredEntries.size,
                            key = { index ->
                                val (originalIndex, song) = filteredEntries[index]
                                // 下标拼进 key：同一首歌在歌单里出现两次也不会撞 key
                                "${song.id.ifBlank { song.url }.ifBlank { "song" }}#$originalIndex"
                            }
                        ) { index ->
                            val (originalIndex, song) = filteredEntries[index]
                            val isPlaying = currentSong?.let { current ->
                                (song.id.isNotBlank() && song.id == current.id) ||
                                    (song.url.isNotBlank() && song.url == current.url)
                            } ?: false
                            val subtitle = buildString {
                                append(song.artist)
                                if (song.isPreview) append(" · 试听")
                            }
                            // 正在播放的这一行换成底栏选中标签那套底色（secondaryContainer + onSecondaryContainer）
                            val scheme = MochiTheme.colorScheme
                            val rowColors = if (isPlaying) {
                                remember(scheme) {
                                    MochiListColors(
                                        container = scheme.secondaryContainer,
                                        content = scheme.onSecondaryContainer,
                                        secondary = scheme.onSecondaryContainer.copy(alpha = 0.72f),
                                        divider = scheme.outlineVariant.copy(alpha = 0.6f),
                                        highlight = scheme.onSecondaryContainer.copy(alpha = 0.08f),
                                        accent = scheme.onSecondaryContainer,
                                        destructive = scheme.error
                                    )
                                }
                            } else {
                                defaultRowColors
                            }
                            if (isSelectionMode) {
                                MochiSelectableRow(
                                    state = editState,
                                    key = originalIndex,
                                    title = song.name,
                                    subtitle = subtitle.takeIf { it.isNotBlank() },
                                    leading = { MochiSongCover(song = song, size = 44.dp, corner = 12.dp) },
                                    colors = rowColors,
                                    onClick = { onSongClick(song, originalIndex) }
                                )
                            } else {
                                MochiListRow(
                                    title = song.name,
                                    subtitle = subtitle.takeIf { it.isNotBlank() },
                                    leading = { MochiSongCover(song = song, size = 44.dp, corner = 12.dp) },
                                    colors = rowColors,
                                    onClick = { onSongClick(song, originalIndex) },
                                    // 长按进多选：整行都能按
                                    modifier = Modifier.pointerInput(originalIndex) {
                                        detectTapGestures(onLongPress = { onSongLongClick(originalIndex) })
                                    },
                                    trailing = if (isPlaying) {
                                        { PlayingBars(color = rowColors.accent) }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }

            // 右下角浮动按钮组，竖向排：平时是「选择」「定位到正在播放」，
            // 编辑态换成「全选 / 取消全选」「下载」，顶栏只留一个按钮，标题不会被挤到图标下面。
            // 贴着底栏放，滚动时自动淡出、停下再回来
            val allSelected = songs.isNotEmpty() && selectedSongs.size >= songs.size
            val isScrolling by remember(listState) {
                derivedStateOf { listState.isScrollInProgress }
            }
            AnimatedVisibility(
                visible = !isScrolling,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = bottomInset + 4.dp),
                enter = fadeIn(animationSpec = MochiSprings.smooth(220)) +
                    scaleIn(initialScale = 0.9f, animationSpec = MochiSprings.snappy(320)),
                exit = fadeOut(animationSpec = MochiSprings.smooth(160)) +
                    scaleOut(targetScale = 0.9f, animationSpec = MochiSprings.smooth(180))
            ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.End
            ) {
                if (isSelectionMode) {
                    FloatingCircleButton(
                        icon = if (allSelected) Icons.Outlined.Deselect else Icons.Outlined.SelectAll,
                        description = if (allSelected) "取消全选" else "全选",
                        onClick = onSelectAll
                    )
                    FloatingCircleButton(
                        icon = Icons.Filled.Download,
                        description = "下载选中",
                        onClick = onDownload
                    )
                } else {
                    FloatingCircleButton(
                        icon = Icons.Outlined.CheckCircle,
                        description = "选择歌曲",
                        onClick = { onSongLongClick(-1) }
                    )
                }
            }
            }

            // 顶栏：折叠后小标题浮上来；编辑态固定显示已选数量，动作是全选 / 下载 / 完成
            MochiTitleBar(
                title = if (isSelectionMode) "已选择 ${selectedSongs.size} 首" else playlistName.trim().shortTitle(),
                subtitle = if (isSelectionMode) "共 ${songs.size} 首" else null,
                // 多选时标题要一直看得见，不跟折叠进度走
                titleProgress = if (isSelectionMode) ({ 1f }) else detailTitleProgress,
                backgroundProgress = edgeProgress,
                background = background,
                backdrop = barBackdrop,
                navigationIcon = { MochiBackButton(onClick = onBack) },
                actions = {
                    if (isSelectionMode) {
                        // 完成 = 退出多选（父级的 onBack 已经处理这个分支）
                        MochiBarIconButton(onClick = onBack) {
                            MochiText(
                                "完成",
                                style = MochiTheme.textStyles.labelLarge,
                                color = MochiTheme.colorScheme.primary
                            )
                        }
                    } else {
                        MochiBarIconButton(onClick = { showSearchBox = !showSearchBox }) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = "搜索歌曲",
                                tint = MochiTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            )
        }
    }

    if (showAddToPlaylistDialog) {
        // 跟着 revision 走：弹窗开着的时候别的页面加了歌单，这里也会换成新的
        val otherPlaylists = remember(PlaylistDataStore.revision) {
            PlaylistDataStore.getAll(context).filter {
                !it.id.startsWith("local_") || it.isLocalPlaylist
            }
        }
        AlertDialog(
            onDismissRequest = onDismissAddDialog,
            title = { Text("添加到歌单") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (otherPlaylists.isEmpty()) {
                        Text("没有其他歌单可添加", modifier = Modifier.padding(vertical = 16.dp))
                    } else {
                        otherPlaylists.forEach { target ->
                            val coverPlaceholder = rememberCoverPlaceholderPainter()
                            ListItem(
                                headlineContent = { Text(target.name) },
                                supportingContent = { Text("${target.songs.size} 首歌曲") },
                                leadingContent = {
                                    AsyncImage(
                                        model = target.coverPic,
                                        contentDescription = null,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(8.dp)),
                                        contentScale = ContentScale.Crop,
                                        placeholder = coverPlaceholder,
                                        error = coverPlaceholder
                                    )
                                },
                                modifier = Modifier.clickable {
                                    val songsToAdd =
                                        selectedSongs.mapNotNull { songs.getOrNull(it) }
                                    var addedCount = 0
                                    songsToAdd.forEach { s ->
                                        if (PlaylistDataStore.addSongToPlaylist(
                                                context, target.id, s
                                            )
                                        ) addedCount++
                                    }
                                    onDismissAddDialog()
                                    Toast.makeText(
                                        context,
                                        "已添加 $addedCount 首到 ${target.name}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    ListItem(
                        headlineContent = { Text("创建新歌单", color = colorScheme.primary) },
                        leadingContent = {
                            Icon(Icons.Default.Add, null, tint = colorScheme.primary)
                        },
                        modifier = Modifier.clickable {
                            onDismissAddDialog()
                            onCreatePlaylistName("")
                            onDismissCreateDialogCancel()
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissAddDialog) { Text("取消") }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }

    if (showCreatePlaylistDialog) {
        AlertDialog(
            onDismissRequest = onDismissCreateDialogCancel,
            title = { Text("创建新歌单") },
            text = {
                OutlinedTextField(
                    value = createPlaylistName,
                    onValueChange = onCreatePlaylistName,
                    label = { Text("歌单名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmCreatePlaylist,
                    enabled = createPlaylistName.isNotBlank()
                ) { Text("创建并添加") }
            },
            dismissButton = {
                TextButton(onClick = onDismissCreateDialogCancel) { Text("取消") }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}

/** 大标题折叠进度：滚过半高后平滑升到 1，滚出屏幕后固定 1（与首页同一条曲线） */
private fun detailLargeTitleProgress(scrollOffset: Int, titleHeight: Int, pastTitle: Boolean): Float {
    if (pastTitle) return 1f
    if (titleHeight <= 0) return 0f
    val p = (scrollOffset.toFloat() / titleHeight * 2f - 1f).coerceIn(0f, 1f)
    return p * p * (3f - 2f * p)
}

/** 顶栏折叠标题最长留 12 个字符，太长会压到右边按钮下面 */
private fun String.shortTitle(max: Int = 12): String =
    if (length <= max) this else take(max - 1) + "…"

/** 右下角那组浮动圆按钮：实底 primaryContainer，任何封面上都看得见 */
@Composable
private fun FloatingCircleButton(
    icon: ImageVector,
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
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = scheme.onPrimaryContainer,
            modifier = Modifier.size(20.dp)
        )
    }
}
