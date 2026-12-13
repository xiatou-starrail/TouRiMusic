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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.qian.jianyin.MusicViewModel
import com.qian.jianyin.Song
import com.qian.jianyin.netease.NeteaseAlbumDetail
import com.qian.jianyin.netease.api.NeteaseApiService
import com.qian.jianyin.toSong
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.mochiAnimateHeight
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.defaultTextStyles

/**
 * 专辑页（mochi 版），骨架和歌手页一致：
 * 大标题 = 专辑名、顶栏副标题 = 歌手；封面是整页唯一视觉重心，主操作是文字按钮「播放全部」，
 * 专辑自身的元信息收进一个分组卡片（艺人一行可点进歌手页），曲目用列表行 + 行首封面，当前曲行尾是跳动条。
 *
 * @param albumId 网易云专辑 id
 * @param vm 音乐视图模型
 * @param onBack 返回
 * @param onOpenArtist 点「艺人」行进歌手页
 */
@Composable
fun MochiAlbumPage(
    albumId: String,
    vm: MusicViewModel,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit = {}
) {
    val scheme = rememberMochiScheme()

    MochiTheme(
        colors = animateMochiColorScheme(scheme),
        textStyles = defaultTextStyles(),
        systemBarAppearance = false
    ) {
        var album by remember(albumId) { mutableStateOf<NeteaseAlbumDetail?>(null) }
        var loading by remember(albumId) { mutableStateOf(true) }
        var reloadToken by remember(albumId) { mutableStateOf(0) }

        LaunchedEffect(albumId, reloadToken) {
            loading = true
            album = runCatching { NeteaseApiService.getAlbumDetail(albumId) }.getOrNull()
            loading = false
        }

        ProvideMochiOverscroll {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MochiDefaults.groupedBackground())
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { }
            ) {
                val detail = album
                when {
                    loading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = MochiTheme.colorScheme.primary)
                        }
                        LoadingBarForPage(onBack)
                    }

                    detail == null -> {
                        AlbumLoadFailed(onBack = onBack, onRetry = { reloadToken++ })
                        LoadingBarForPage(onBack)
                    }

                    else -> AlbumScaffold(
                        album = detail,
                        vm = vm,
                        onBack = onBack,
                        onOpenArtist = onOpenArtist
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadingBarForPage(onBack: () -> Unit) {
    MochiTitleBar(
        title = "",
        navigationIcon = { MochiBackButton(onClick = onBack) },
        titleProgress = { 0f },
        backgroundProgress = { 0f },
        background = MochiDefaults.groupedBackground()
    )
}

@Composable
private fun AlbumScaffold(
    album: NeteaseAlbumDetail,
    vm: MusicViewModel,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit
) {
    val songs: List<Song> = remember(album) { album.songs.map { it.toSong() } }
    val playingId = vm.currentSong.value?.id
    val listState = rememberLazyListState()

    MochiLazyLargeTitleScaffold(
        title = album.name,
        subtitle = album.artist.cleanText(),
        listState = listState,
        navigationIcon = { MochiBackButton(onClick = onBack) }
    ) {
        item(key = "hero") {
            AlbumHero(
                album = album,
                trackCount = songs.size,
                enabled = songs.isNotEmpty(),
                onPlayAll = { songs.firstOrNull()?.let { vm.playNeteaseSong(it, songs) } },
                onShuffle = {
                    val shuffled = songs.shuffled()
                    shuffled.firstOrNull()?.let { vm.playNeteaseSong(it, shuffled) }
                }
            )
        }

        item(key = "meta") {
            MochiListSection(header = "专辑信息") {
                val artistName = album.artist.cleanText()
                if (artistName != null) {
                    MochiListRow(
                        title = "艺人",
                        value = artistName,
                        chevron = album.artistId.isNotBlank(),
                        onClick = album.artistId.takeIf { it.isNotBlank() }
                            ?.let { id -> { onOpenArtist(id) } }
                    )
                }
                if (album.publishTime > 0) {
                    MochiListRow(title = "发行日期", value = albumDateLabel(album.publishTime))
                }
                album.company.cleanText()?.let { company ->
                    MochiListRow(title = "唱片公司", value = company)
                }
                album.type.cleanText()?.let { type ->
                    MochiListRow(title = "类型", value = type)
                }
                if (songs.isNotEmpty()) {
                    MochiListRow(title = "曲目", value = "${songs.size} 首")
                }
            }
        }

        val description = album.description.cleanText()
        if (description != null) {
            item(key = "bio") {
                var bioExpanded by remember(album.id) { mutableStateOf(false) }
                MochiListSection(header = "专辑简介") {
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

        if (songs.isNotEmpty()) {
            item(key = "tracks") {
                MochiListSection(header = "曲目") {
                    songs.forEachIndexed { index, song ->
                        val playing = playingId != null && playingId == song.id && song.id.isNotBlank()
                        MochiListRow(
                            title = song.name,
                            subtitle = trackSubtitle(song.album, song.artist),
                            onClick = { vm.playNeteaseSong(song, songs) },
                            leadingStyle = MochiListLeadingStyle.Tile,
                            leading = { TrackLeading(position = index + 1, coverUrl = song.pic) },
                            trailing = if (playing) {
                                { PlayingBars(color = MochiTheme.colorScheme.primary) }
                            } else null
                        )
                    }
                }
            }
        }
    }
}

/** 专辑封面 + 年份/曲目数 + 播放 / 随机 */
@Composable
private fun AlbumHero(
    album: NeteaseAlbumDetail,
    trackCount: Int,
    enabled: Boolean,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit
) {
    val scheme = MochiTheme.colorScheme

    var entered by remember(album.id) { mutableStateOf(false) }
    LaunchedEffect(album.id) { entered = true }
    val scale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.94f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
        label = "coverScale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(200),
        label = "coverAlpha"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            Modifier
                .size(176.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.alpha = alpha
                }
        ) {
            MochiCover(url = album.picUrl, size = 176.dp, corner = 34.dp)
        }

        val meta = listOfNotNull(
            album.publishTime.takeIf { it > 0 }?.let { albumYearLabel(it) },
            trackCount.takeIf { it > 0 }?.let { "$it 首" }
        ).joinToString(" / ")
        if (meta.isNotEmpty()) {
            Text(
                text = meta,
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

/** 曲目行首：封面右下角压一个序号 */
@Composable
private fun TrackLeading(position: Int, coverUrl: String) {
    val scheme = MochiTheme.colorScheme
    Box(Modifier.size(38.dp)) {
        MochiCover(url = coverUrl, size = 38.dp, corner = 9.dp)
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .clip(MochiRoundedRectangle(6.dp))
                .background(scheme.surface.copy(alpha = 0.82f))
                .padding(horizontal = 3.dp, vertical = 1.dp)
        ) {
            Text(
                text = position.toString(),
                style = MochiTheme.textStyles.labelSmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AlbumLoadFailed(onBack: () -> Unit, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "专辑信息加载失败",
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
