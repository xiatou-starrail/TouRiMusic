package com.qian.jianyin

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.qian.jianyin.data.remote.LikedSongs
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiSkeleton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.mochiBlurReveal
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.effect.mask.mochiScrollEdgeBlur
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.theme.MochiTheme

/** 资料库里两个可点进去的分组 */
internal enum class LibraryGroup { NETEASE, BILI }

/** 页面左右边距，和首页 / 设置页同一套 16dp */
private val LibPagePadding = 16.dp

/** 网格列宽下限，和 Cirro 的 AlbumGridMinSize 一样：手机上两列大封面，平板自动加列 */
private val FavoriteCellMin = 140.dp

/**
 * 大标题的折叠进度：和大标题页同一条曲线，滚过半高平滑升到 1。
 */
private fun libraryTitleProgress(scrollOffset: Int, titleHeight: Int, pastTitle: Boolean): Float {
    if (pastTitle) return 1f
    if (titleHeight <= 0) return 0f
    val p = (scrollOffset.toFloat() / titleHeight * 2f - 1f).coerceIn(0f, 1f)
    return p * p * (3f - 2f * p)
}

/**
 * 资料库首页（mochi 版）
 *
 * 排版照 Cirro 的资料库页：大标题在最上面，下面那张分组卡片列出入口
 * （我喜欢的 / 播放列表 / bilibili），再往下是「最近添加」那一段 —— 这里叫「最近最爱」，
 * 收藏的歌曲按封面摊成自适应网格，点哪首就从那一首开始放。
 *
 * 动效和首页同一套：大标题随滚动模糊淡出、顶栏小标题浮现，内容滚进顶栏时出滚动边缘毛玻璃，
 * 网格卡片按下随手指形变。页面推入与返回交给外层 MochiNavHost，层级和主页完全一致。
 *
 * @param bottomInset 底栏 + 导航条高度
 * @param favorites 「我喜欢的」，null 表示还在读盘
 * @param onPlay 点歌播放，第二个参数是整段队列
 */
@Composable
internal fun LibraryBaseMochi(
    bottomInset: Dp,
    favorites: UserSyncedPlaylist?,
    neteasePlaylists: List<UserSyncedPlaylist>,
    biliPlaylists: List<UserSyncedPlaylist>,
    isSyncing: Boolean,
    currentSongId: String?,
    onSync: () -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenGroup: (LibraryGroup) -> Unit,
    onOpenSettings: () -> Unit,
    onPlay: (Song, List<Song>) -> Unit,
    onPlayPlatformLiked: (List<Song>) -> Unit = {}
) {
    // 这一页是浅底色：状态栏图标跟着主题明暗走
    val view = LocalView.current
    val darkScheme = MochiTheme.colorScheme.isDark
    DisposableEffect(view, darkScheme) {
        val window = (view.context as? android.app.Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = !darkScheme
        onDispose {
            if (previous != null) controller.isAppearanceLightStatusBars = previous
        }
    }

    val gridState = rememberLazyGridState()
    val background = MochiDefaults.groupedBackground()
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val barBottom = statusBar + MochiTitleBarDefaults.Height
    // 大标题折叠进度：绘制阶段读网格滚动状态，滚动时零重组
    val titleProgress = remember(gridState) {
        {
            val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }
            libraryTitleProgress(
                scrollOffset = gridState.firstVisibleItemScrollOffset,
                titleHeight = info?.size?.height ?: 0,
                pastTitle = gridState.firstVisibleItemIndex > 0
            )
        }
    }
    val largeTitleReveal = remember(titleProgress) { { 1f - titleProgress() } }
    val edgeProgress = MochiScrollEdgeDefaults.progress(gridState)
    val backdrop = rememberMochiBarBackdrop(background)

    val songs = remember(favorites) { favorites?.songs.orEmpty() }
    // 「最近最爱」按播放次数排：收藏里放得最多的排前面，用的是主界面上那块统计同一份数据
    val context = LocalContext.current
    val recent = remember(songs, context) {
        MusicStatsManager(context).getTopFavorites(songs)
    }

    Box(Modifier.fillMaxSize().background(background)) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(FavoriteCellMin),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .mochiBackdropSource(backdrop)
                .mochiScrollEdgeBlur(barBottom, alpha = edgeProgress),
            contentPadding = PaddingValues(
                start = LibPagePadding,
                end = LibPagePadding,
                top = barBottom + 12.dp,
                bottom = bottomInset + 28.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "资料库",
                    style = MochiTheme.textStyles.largeTitle,
                    color = MochiTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .mochiBlurReveal(largeTitleReveal)
                )
            }

            item(key = "entries", span = { GridItemSpan(maxLineSpan) }) {
                LibraryEntryCard(
                    favoritesCount = songs.size,
                    neteaseCount = neteasePlaylists.size,
                    biliCount = biliPlaylists.size,
                    onOpenFavorites = onOpenFavorites,
                    onOpenGroup = onOpenGroup
                )
            }

            item(key = "platform_liked", span = { GridItemSpan(maxLineSpan) }) {
                PlatformLikedCard(onPlay = onPlayPlatformLiked)
            }

            item(key = "recent_title", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "最近最爱",
                    style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MochiTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 14.dp)
                )
            }

            when {
                favorites == null -> items(count = 6, key = { "skeleton_$it" }) {
                    SkeletonCell()
                }

                recent.isEmpty() -> item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = "还没有收藏的歌曲。收藏后，会按封面排在这里。",
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant
                    )
                }

                else -> items(recent.size, key = { index -> "cell_$index" }) { index ->
                    val song = recent[index]
                    FavoriteCell(
                        song = song,
                        playing = currentSongId != null && currentSongId == song.id && song.id.isNotBlank(),
                        onClick = { onPlay(song, songs) }
                    )
                }
            }
        }

        MochiTitleBar(
            title = "资料库",
            titleProgress = titleProgress,
            backgroundProgress = edgeProgress,
            background = background,
            backdrop = backdrop,
            actions = {
                MochiBarIconButton(onClick = onSync, enabled = !isSyncing) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MochiTheme.colorScheme.primary
                        )
                    } else {
                        MochiIcon(
                            name = "sync",
                            contentDescription = "同步账号",
                            tint = MochiTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                            style = MochiIconStyle.Filled
                        )
                    }
                }
                MochiBarIconButton(onClick = onOpenSettings) {
                    MochiIcon(
                        name = "cog",
                        contentDescription = "设置",
                        tint = MochiTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp),
                        style = MochiIconStyle.Filled
                    )
                }
            }
        )
    }
}

/**
 * 资料库（mochi 版）
 *
 * 层级照主页：`rememberMochiNavigator` + `MochiNavHost` 管三条路由 ——
 * 根页（[LibraryBaseMochi]）、分组页（[LibraryPlaylistGroupPage]）、歌单详情（主页那个 [PlaylistDetailPage]）。
 * 侧推、底页压暗、预见性返回、边缘侧滑全是库里的同一套，和主页不会各走一套。
 *
 * @param onPlaylistMore 歌单行尾「⋮」打开的菜单（重命名 / 排序 / 删除）交给外层
 * @param onBackToRoot 回到根页时重读一遍歌单
 */
@Composable
internal fun LibraryMochiScreen(
    vm: MusicViewModel,
    bottomInset: Dp,
    onLocateActionChange: ((() -> Unit)?) -> Unit = {},
    favorites: UserSyncedPlaylist?,
    neteasePlaylists: List<UserSyncedPlaylist>,
    biliPlaylists: List<UserSyncedPlaylist>,
    isSyncing: Boolean,
    onSync: () -> Unit,
    onPlaylistMore: (UserSyncedPlaylist) -> Unit,
    onBackToRoot: () -> Unit,
    settingsContent: @Composable (route: String, nav: MochiNavigator) -> Unit
) {
    val scope = rememberCoroutineScope()
    // 和主页同一个导航器类型：推入 / 返回 / 预测性返回都由库里实现
    val nav = rememberMochiNavigator(AppRoutes.Library)
    val playlistHost = rememberPlaylistDetailHost(vm, scope, nav)

    // 回到根页就把歌单重读一遍，最近最爱不会停在旧数据上
    LaunchedEffect(nav.backStack.size) {
        if (nav.backStack.size == 1) onBackToRoot()
    }

    AppMochiTheme {
        MochiNavHost(
            navigator = nav,
            modifier = Modifier.fillMaxSize().background(MochiDefaults.groupedBackground()),
            predictiveBack = true
        ) { route ->
            when {
                // 设置：和歌单页共用这一层导航，推入 / 返回动画完全一致
                AppRoutes.isSettings(route) -> settingsContent(route, nav)

                // 歌单详情：主页那一页，进来先按 id 拉最新歌曲
                AppRoutes.isPlaylist(route) -> {
                    playlistHost.Content(bottomInset = bottomInset, onLocateActionChange = onLocateActionChange)
                }

                AppRoutes.isGroup(route) -> {
                    val group = if (AppRoutes.isBiliGroup(route)) LibraryGroup.BILI else LibraryGroup.NETEASE
                    val playlists = if (group == LibraryGroup.BILI) biliPlaylists else neteasePlaylists
                    LibraryPlaylistGroupPage(
                        title = if (group == LibraryGroup.BILI) "bilibili" else "播放列表",
                        emptyHint = if (group == LibraryGroup.BILI) {
                            "还没拉到 B 站收藏夹。登录 B 站后点右上角同步，收藏夹会整批落在这里。"
                        } else {
                            "还没拉到网易云歌单。登录网易云后点右上角同步，歌单会整批落在这里。"
                        },
                        playlists = playlists,
                        isSyncing = isSyncing,
                        onBack = { nav.pop() },
                        onSync = onSync,
                        onOpen = { playlist -> playlistHost.open(playlist) },
                        onMore = onPlaylistMore
                    )
                }

                else -> LibraryBaseMochi(
                    bottomInset = bottomInset,
                    favorites = favorites,
                    neteasePlaylists = neteasePlaylists,
                    biliPlaylists = biliPlaylists,
                    isSyncing = isSyncing,
                    currentSongId = vm.currentSong.value?.id,
                    onSync = onSync,
                    onOpenFavorites = {
                        favorites?.let { favorite ->
                            playlistHost.openLocal(favorite.id, "我喜欢的", favorite.songs)
                        }
                    },
                    onOpenGroup = { group ->
                        nav.push(if (group == LibraryGroup.BILI) AppRoutes.GroupBili else AppRoutes.GroupNetease)
                    },
                    onOpenSettings = { nav.push(AppRoutes.Settings) },
                    onPlay = { song, queue ->
                        if (song.source == SongSource.NETEASE) vm.playNeteaseSong(song, queue)
                        else vm.playSong(song, queue)
                    },
                    onPlayPlatformLiked = { songs ->
                        if (songs.isNotEmpty()) vm.playSong(songs.first(), songs)
                    }
                )
            }
        }
    }
}


/**
 * 「其他平台」我喜欢的：只列已登录的账号。
 * QQ 能用 Cookie 直接拉歌单 201（我喜欢）；酷狗/酷我要 token / csrf，先标明暂未打通。
 */
@Composable
private fun PlatformLikedCard(onPlay: (List<Song>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logged = WebAccount.entries.filter { WebAccountStore.isLoggedIn(context, it) }
    if (logged.isEmpty()) return

    var busyAcc by remember { mutableStateOf<WebAccount?>(null) }
    var hint by remember { mutableStateOf<Map<WebAccount, String>>(emptyMap()) }

    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            text = "其他平台",
            style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MochiTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 20.dp, bottom = 10.dp)
        )
        MochiListSection {
            logged.forEach { acc ->
                val supported = acc == WebAccount.QQ
                MochiListRow(
                    title = "我喜欢的",
                    subtitle = when {
                        busyAcc == acc -> "正在读取…"
                        hint[acc] != null -> hint[acc]
                        supported -> "点一下拉取这个账号的收藏并开播"
                        else -> "这个平台的收藏接口暂未打通"
                    },
                    value = acc.title.removeSuffix("账号"),
                    chevron = supported,
                    onClick = {
                        if (supported && busyAcc == null) {
                            busyAcc = acc
                            scope.launch {
                                val result = try {
                                    LikedSongs.qqLiked(context)
                                } catch (e: Exception) {
                                    LikedSongs.LikedResult(emptyList(), "请求失败：" + (e.message ?: ""))
                                }
                                val songs = result.songs
                                busyAcc = null
                                if (songs.isEmpty()) {
                                    hint = hint + (acc to result.note.ifBlank { "没读到收藏，重登一次试试" })
                                } else {
                                    hint = hint + (acc to "已读取 ${songs.size} 首")
                                    onPlay(songs)
                                }
                            }
                        }
                    },
                    leading = { WebAccountBadge(acc, 26) }
                )
            }
        }
    }
}

/** 入口分组卡片：我喜欢的 / 播放列表 / bilibili，行尾是数量 */
@Composable
private fun LibraryEntryCard(
    favoritesCount: Int,
    neteaseCount: Int,
    biliCount: Int,
    onOpenFavorites: () -> Unit,
    onOpenGroup: (LibraryGroup) -> Unit
) {
    MochiListSection {
        MochiListRow(
            title = "我喜欢的",
            value = "$favoritesCount 首",
            chevron = true,
            onClick = onOpenFavorites,
            leading = { MochiIcon("heart", style = MochiIconStyle.Filled) }
        )
        MochiListRow(
            title = "播放列表",
            value = "$neteaseCount 个",
            chevron = true,
            onClick = { onOpenGroup(LibraryGroup.NETEASE) },
            leading = { MochiIcon("list", style = MochiIconStyle.Filled) }
        )
        MochiListRow(
            title = "bilibili",
            value = "$biliCount 个",
            chevron = true,
            onClick = { onOpenGroup(LibraryGroup.BILI) },
            // 用设置页「B站账号」那个图标，但跟着行首图标的主题色走（设置页里是原色）
            leading = {
                Icon(
                    painter = painterResource(R.drawable.ic_bilibili),
                    contentDescription = "bilibili",
                    tint = MochiTheme.colorScheme.primary
                )
            }
        )
    }
}

/** 网格里的一首收藏：方形封面 + 歌名 + 歌手，点一下就播 */
@Composable
private fun FavoriteCell(
    song: Song,
    playing: Boolean,
    onClick: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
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
                .clip(MochiRoundedRectangle(20.dp))
                .background(scheme.surfaceContainerHigh)
        ) {
            if (song.pic.isNotBlank()) {
                val context = LocalContext.current
                AsyncImage(
                    model = ImageRequest.Builder(context).data(song.pic).crossfade(180).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            if (playing) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .clip(MochiRoundedRectangle(10.dp))
                        .background(scheme.primaryContainer)
                        .padding(horizontal = 7.dp, vertical = 5.dp)
                ) {
                    PlayingBars(color = scheme.onPrimaryContainer)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = song.name,
            style = MochiTheme.textStyles.subhead,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = song.artist,
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SkeletonCell() {
    MochiSkeleton(loading = true) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            )
            Spacer(Modifier.height(8.dp))
            Text("占位歌名", style = MochiTheme.textStyles.subhead)
        }
    }
}

/**
 * 播放列表 / bilibili 收藏夹的分组页（mochi 版）
 *
 * 一行一个歌单：封面方块 + 名字 + 曲目数，点进去还是主页那个歌单详情；
 * 行尾「⋮」打开原来那套歌单菜单（重命名 / 上移 / 下移 / 删除）。
 */
@Composable
internal fun LibraryPlaylistGroupPage(
    title: String,
    emptyHint: String,
    playlists: List<UserSyncedPlaylist>,
    isSyncing: Boolean,
    onBack: () -> Unit,
    onSync: () -> Unit,
    onOpen: (UserSyncedPlaylist) -> Unit,
    onMore: (UserSyncedPlaylist) -> Unit
) {
    val listState = rememberLazyListState()
    ProvideMochiOverscroll {
        MochiLazyLargeTitleScaffold(
            title = title,
            subtitle = if (playlists.isEmpty()) "还没有歌单" else "${playlists.size} 个",
            listState = listState,
            navigationIcon = { MochiBackButton(onClick = onBack) },
            actions = {
                MochiBarIconButton(onClick = onSync, enabled = !isSyncing) {
                    if (isSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MochiTheme.colorScheme.primary
                        )
                    } else {
                        MochiIcon(
                            name = "sync",
                            contentDescription = "同步账号",
                            tint = MochiTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp),
                            style = MochiIconStyle.Filled
                        )
                    }
                }
            }
        ) {
            if (playlists.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = emptyHint,
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                item(key = "list") {
                    MochiListSection {
                        playlists.forEach { playlist ->
                            MochiListRow(
                                title = playlist.name,
                                value = "${playlist.songs.size} 首",
                                chevron = true,
                                onClick = { onOpen(playlist) },
                                leadingStyle = MochiListLeadingStyle.Tile,
                                leading = {
                                    MochiCover(
                                        url = playlist.coverPic.ifBlank {
                                            playlist.songs.firstOrNull()?.pic.orEmpty()
                                        },
                                        size = 28.dp,
                                        corner = 6.dp
                                    )
                                },
                                trailing = {
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(MochiRoundedRectangle(14.dp))
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) { onMore(playlist) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        MochiIcon(
                                            name = "ellipsis-vertical",
                                            contentDescription = "歌单菜单",
                                            tint = MochiTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp),
                                            style = MochiIconStyle.Filled
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }

            item(key = "tail") { Spacer(Modifier.height(MochiListDefaults.SectionSpacing)) }
        }
    }
}
