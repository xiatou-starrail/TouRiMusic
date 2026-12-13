package com.qian.jianyin

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.qian.jianyin.MusicViewModel
import com.qian.jianyin.Song
import com.qian.jianyin.netease.NeteaseAlbumSummary
import com.qian.jianyin.netease.NeteaseArtistDetail
import com.qian.jianyin.netease.api.NeteaseApiService
import com.qian.jianyin.toSong
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.effect.content.mochiAnimateHeight
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.mask.mochiScrollFadeMask
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListSectionHeader
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.defaultTextStyles

/**
 * 歌手页（mochi 版）
 *
 * 按 demo 的骨架写：`MochiLazyLargeTitleScaffold` 负责状态栏间距、大标题折叠与顶栏小标题浮现，
 * 正文只排内容——头像作为整页唯一视觉重心，名称交给大标题，统计与别名退到 subhead / footnote；
 * 主操作用文字按钮「播放全部」，随机是它旁边的 48dp 图标钮；作品架与热歌各占一个分组，
 * 歌曲行用列表行自带的 leading 放封面，当前曲行尾是循环动画的跳动条。
 *
 * 配色从外层 Material 的 ColorScheme 一一映射过来，和 app 其他页面同色。
 *
 * @param artistId 网易云歌手 id
 * @param vm 音乐视图模型
 * @param onBack 返回
 * @param onOpenAlbum 点专辑进专辑页
 */
@Composable
fun MochiArtistPage(
    artistId: String,
    vm: MusicViewModel,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit = {}
) {
    val scheme = rememberMochiScheme()

    MochiTheme(
        colors = animateMochiColorScheme(scheme),
        textStyles = defaultTextStyles(),
        // 系统栏图标深浅由外层 Activity 统一托管
        systemBarAppearance = false
    ) {
        var artist by remember(artistId) { mutableStateOf<NeteaseArtistDetail?>(null) }
        var loading by remember(artistId) { mutableStateOf(true) }
        var reloadToken by remember(artistId) { mutableStateOf(0) }

        LaunchedEffect(artistId, reloadToken) {
            loading = true
            artist = runCatching { NeteaseApiService.getArtistDetail(artistId) }.getOrNull()
            loading = false
        }

        ProvideMochiOverscroll {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MochiDefaults.groupedBackground())
                    // 吃掉整页点击，避免穿透到下层播放器控件
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { }
            ) {
                val detail = artist
                when {
                    loading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MochiTheme.colorScheme.primary)
                        }
                        LoadingBar(onBack)
                    }

                    detail == null -> {
                        ArtistLoadFailed(onBack = onBack, onRetry = { reloadToken++ })
                        LoadingBar(onBack)
                    }

                    else -> ArtistScaffold(
                        artist = detail,
                        vm = vm,
                        onBack = onBack,
                        onOpenAlbum = onOpenAlbum
                    )
                }
            }
        }
    }
}

/** 加载 / 失败态只有返回按钮的顶栏 */
@Composable
private fun LoadingBar(onBack: () -> Unit) {
    MochiTitleBar(
        title = "",
        navigationIcon = { MochiBackButton(onClick = onBack) },
        titleProgress = { 0f },
        backgroundProgress = { 0f },
        background = MochiDefaults.groupedBackground()
    )
}

@Composable
private fun ArtistScaffold(
    artist: NeteaseArtistDetail,
    vm: MusicViewModel,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit
) {
    val songs: List<Song> = remember(artist) { artist.hotSongs.map { it.toSong() } }
    val playingId = vm.currentSong.value?.id
    var expanded by remember(artist.id) { mutableStateOf(false) }
    val collapsedCount = 5
    val canCollapse = songs.size > collapsedCount
    val shown = if (canCollapse && !expanded) songs.take(collapsedCount) else songs
    val listState = rememberLazyListState()

    MochiLazyLargeTitleScaffold(
        title = artist.name,
        subtitle = artist.alias?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) },
        listState = listState,
        navigationIcon = { MochiBackButton(onClick = onBack) }
    ) {
        item(key = "hero") {
            ArtistHero(
                artist = artist,
                enabled = songs.isNotEmpty(),
                onPlayAll = { songs.firstOrNull()?.let { vm.playNeteaseSong(it, songs) } },
                onShuffle = {
                    val shuffled = songs.shuffled()
                    shuffled.firstOrNull()?.let { vm.playNeteaseSong(it, shuffled) }
                }
            )
        }

        val description = artist.description
            ?.let { if (it.equals("null", ignoreCase = true)) "" else it }
            ?.trim()
            .orEmpty()
        if (description.isNotEmpty()) {
            item(key = "bio") {
                var bioExpanded by remember(artist.id) { mutableStateOf(false) }
                MochiListSection(header = "艺人简介") {
                    Text(
                        text = description,
                        style = MochiTheme.textStyles.footnote,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (bioExpanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .mochiAnimateHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { bioExpanded = !bioExpanded }
                            .padding(horizontal = MochiListDefaults.RowPadding, vertical = 14.dp)
                    )
                }
            }
        }

        val fullAlbums = artist.albums.filterNot { it.isSingleOrEpAlbum() }
        val singles = artist.albums.filter { it.isSingleOrEpAlbum() }
        if (fullAlbums.isNotEmpty()) {
            item(key = "albums") {
                AlbumRail(title = "专辑", albums = fullAlbums, onOpenAlbum = onOpenAlbum)
            }
        }
        if (singles.isNotEmpty()) {
            item(key = "singles") {
                AlbumRail(title = "单曲与 EP", albums = singles, onOpenAlbum = onOpenAlbum)
            }
        }

        if (shown.isNotEmpty()) {
            item(key = "songs") {
                MochiListSection(header = "热门歌曲") {
                    shown.forEach { song ->
                        val playing = playingId != null && playingId == song.id && song.id.isNotBlank()
                        MochiListRow(
                            title = song.name,
                            subtitle = listOf(song.album, song.artist)
                                .filter { it.isNotBlank() }
                                .joinToString(" · ")
                                .takeIf { it.isNotBlank() },
                            onClick = { vm.playNeteaseSong(song, songs) },
                            leadingStyle = MochiListLeadingStyle.Tile,
                            leading = { MochiSongCover(song = song, size = 38.dp, corner = 9.dp) },
                            trailing = if (playing) {
                                { PlayingBars(color = MochiTheme.colorScheme.primary) }
                            } else null
                        )
                    }
                }
            }
        }

        if (canCollapse) {
            item(key = "songs_expand") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    MochiButton(
                        onClick = { expanded = !expanded },
                        style = MochiButtonStyle.Text
                    ) {
                        MochiBlurText(
                            text = if (expanded) "收起" else "展开全部 ${songs.size} 首",
                            style = MochiTheme.textStyles.body,
                            color = MochiTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

/** 头像 + 统计 + 播放 / 随机 */
@Composable
private fun ArtistHero(
    artist: NeteaseArtistDetail,
    enabled: Boolean,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    val context = LocalContext.current

    // 进场：头像从 0.94 弹到 1，和 app 里其他内容的节奏一致
    var entered by remember(artist.id) { mutableStateOf(false) }
    LaunchedEffect(artist.id) { entered = true }
    val scale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.94f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
        label = "portraitScale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(200),
        label = "portraitAlpha"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(artist.picUrl)
                .crossfade(220)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(168.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
                .clip(MochiRoundedRectangle(30.dp))
                .background(scheme.surfaceContainerHigh)
        )

        val stats = listOfNotNull(
            artist.musicSize.takeIf { it > 0 }?.let { "$it 首单曲" },
            artist.albumSize.takeIf { it > 0 }?.let { "$it 张专辑" }
        ).joinToString(" / ")
        if (stats.isNotEmpty()) {
            Text(
                text = stats,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MochiButton(
                onClick = onPlayAll,
                enabled = enabled,
                style = MochiButtonStyle.Filled
            ) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "播放全部",
                    style = MochiTheme.textStyles.body,
                    color = scheme.onPrimary
                )
            }
            MochiIconButton(
                onClick = onShuffle,
                enabled = enabled,
                style = MochiButtonStyle.Tonal,
                size = 48.dp
            ) {
                Icon(
                    Icons.Rounded.Shuffle,
                    contentDescription = "随机播放",
                    tint = scheme.onSecondaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

/** 作品横架：专辑 / 单曲与 EP */
@Composable
private fun AlbumRail(
    title: String,
    albums: List<NeteaseAlbumSummary>,
    onOpenAlbum: (String) -> Unit
) {
    val scheme = MochiTheme.colorScheme
    val context = LocalContext.current
    val railState = rememberLazyListState()

    Column(Modifier.fillMaxWidth()) {
        MochiListSectionHeader(text = title)
        Spacer(Modifier.height(MochiListDefaults.HeaderGap))
        LazyRow(
            state = railState,
            contentPadding = PaddingValues(end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.mochiScrollFadeMask(railState, extent = 16.dp, vertical = false)
        ) {
            items(albums, key = { it.id }) { album ->
                Column(
                    modifier = Modifier
                        .width(124.dp)
                        .mochiPressDeform()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onOpenAlbum(album.id) }
                ) {
                    Box(
                        Modifier
                            .size(124.dp)
                            .clip(MochiRoundedRectangle(20.dp))
                            .background(scheme.surfaceContainerHigh)
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(album.picUrl).crossfade(180).build(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = album.name,
                        style = MochiTheme.textStyles.subhead,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(
                            album.type.takeIf { it.isNotBlank() },
                            album.publishTime.takeIf { it > 0 }?.let { albumYearLabel(it) }
                        ).joinToString(" · ").ifBlank { album.artist },
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtistLoadFailed(onBack: () -> Unit, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "歌手信息加载失败",
            style = MochiTheme.textStyles.titleMedium,
            color = MochiTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "检查网络与网易云登录状态后重试",
            style = MochiTheme.textStyles.footnote,
            color = MochiTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MochiButton(onClick = onRetry, style = MochiButtonStyle.Filled) {
                Text("重试", style = MochiTheme.textStyles.body)
            }
            MochiButton(onClick = onBack, style = MochiButtonStyle.Text) {
                Text("返回", style = MochiTheme.textStyles.body)
            }
        }
    }
}

/** 是否单曲 / EP 类作品，判定规则和专辑页一致 */
private fun NeteaseAlbumSummary.isSingleOrEpAlbum(): Boolean {
    val t = type.lowercase()
    return t.contains("single") || t.contains("ep")
}
