package com.qian.jianyin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import com.qian.jianyin.ui.components.PlayCountBarChart
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.effect.mask.mochiScrollEdgeBlur
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListSectionHeader
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.defaultTextStyles

/**
 * 听歌统计详情页（mochi 版），排版照 Rhythm Stats：
 * 左上返回 + 大标题，下面一个大号读数 + 一行说明，再是三个数据块（今日 / 连续 / 曲库），
 * 最后是「常听歌曲」列表——行首封面、行尾播放次数。
 *
 * @param onBack 返回
 */
@Composable
fun MochiStatsPage(
    onBack: () -> Unit,
    history: List<Song>
) {
    val scheme = rememberMochiScheme()
    AppMochiTheme(colors = animateMochiColorScheme(scheme)) {
        val context = LocalContext.current
        val userStats = remember(context) { UserStatsManager(context) }
        val musicStats = remember(context) { MusicStatsManager(context) }
        val today = remember { userStats.getTodayPlayCount() }
        val streak = remember { userStats.getConsecutiveDays() }
        val totalSongs = remember { userStats.getTotalSongs() }
        val favorites = remember { userStats.getFavoritesCount() }
        val period = remember { userStats.getFrequentTimePeriod() }
        val topSongs = remember(history) {
            val counts = musicStats.getPlayCountMap()
            history
                .distinctBy { it.id.ifBlank { it.url } }
                .map { it to (counts[it.id.ifBlank { it.url }] ?: 0) }
                .filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(20)
        }

        // 播放趋势：7 / 14 / 30 天，用 mochi 的分段选择器切，数据是本地每日计数
        var rangeIndex by remember { mutableIntStateOf(0) }
        val ranges = remember { listOf(7, 14, 30) }
        val rangeDays = ranges[rangeIndex]
        val rangeCounts = remember(rangeDays) { userStats.getRecentPlayCounts(rangeDays) }
        val rangeLabels = remember(rangeDays) { userStats.getRecentDayLabels(rangeDays) }
        val rangeTotal = remember(rangeCounts) { rangeCounts.sum() }
        val rangePeak = remember(rangeCounts) { rangeCounts.maxOrNull() ?: 0 }

        val listState = rememberLazyListState()
        val barProgress by remember {
            derivedStateOf {
                when {
                    listState.firstVisibleItemIndex > 0 -> 1f
                    else -> (listState.firstVisibleItemScrollOffset / 240f).coerceIn(0f, 1f)
                }
            }
        }
        val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val background = MochiDefaults.groupedBackground()
        // 顶栏下沿：滚动边缘模糊按这条线裁
        val barBottom = statusBar + MochiTitleBarDefaults.Height
        // 顶栏按钮是玻璃时才录这层，纯色主题下是 null
        val backdrop = rememberMochiBarBackdrop(background)
        // 栏底色与滚动边缘模糊共用滚动进度：内容滚进栏下 16dp 内渐显，停在顶部时不盖第一行
        val edgeProgress = MochiScrollEdgeDefaults.progress(listState)

        // 返回键默认交给 MochiNavHost 的预见性返回（跟手预览 + 侧滑回去），
        // 这里只在有大播放器压在上面时拦一下，先关播放器

        ProvideMochiOverscroll {
            Box(Modifier.fillMaxSize().background(MochiDefaults.groupedBackground())) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .mochiBackdropSource(backdrop)
                        .mochiScrollEdgeBlur(barBottom, alpha = edgeProgress),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = statusBar + 64.dp,
                        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 32.dp
                    )
                ) {
                    item(key = "title") {
                        Text(
                            text = "听歌统计",
                            style = MochiTheme.textStyles.displaySmall.copy(fontWeight = FontWeight.Bold),
                            color = MochiTheme.colorScheme.onBackground
                        )
                        Spacer(Modifier.height(22.dp))
                    }

                    item(key = "headline") {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = today.toString(),
                                    style = MochiTheme.textStyles.displayLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MochiTheme.colorScheme.onBackground
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "首",
                                    style = MochiTheme.textStyles.headlineSmall,
                                    color = MochiTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(bottom = 12.dp)
                                )
                            }
                            Text(
                                text = if (period.isNotBlank()) "$period 最常打开" else "今天的播放记录",
                                style = MochiTheme.textStyles.body,
                                color = MochiTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                    }

                    item(key = "blocks") {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatBlock("今日", "$today", "首", Modifier.weight(1f))
                            StatBlock("连续", "$streak", "天", Modifier.weight(1f))
                            StatBlock("曲库", "$totalSongs", "首", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(28.dp))
                    }

                    item(key = "trend_header") {
                        MochiListSectionHeader(text = "播放趋势")
                        Spacer(Modifier.height(MochiListDefaults.HeaderGap))
                    }

                    item(key = "trend_chart") {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(MochiRoundedRectangle(22.dp))
                                .background(MochiDefaults.groupedContainer())
                                .padding(14.dp)
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Column {
                                    Text(
                                        text = "$rangeTotal 首",
                                        style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = MochiTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (rangePeak > 0) "单日最多 $rangePeak 首" else "还没有播放记录",
                                        style = MochiTheme.textStyles.footnote,
                                        color = MochiTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "按天",
                                    style = MochiTheme.textStyles.footnote,
                                    color = MochiTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            MochiSegmentedControl(
                                selectedIndex = rangeIndex,
                                onSelect = { rangeIndex = it },
                                items = remember { persistentListOf("7 天", "14 天", "30 天") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(14.dp))
                            PlayCountBarChart(
                                labels = rangeLabels,
                                values = rangeCounts,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(168.dp)
                            )
                        }
                        Spacer(Modifier.height(28.dp))
                    }

                    item(key = "top_header") {
                        MochiListSectionHeader(text = "常听歌曲")
                        Spacer(Modifier.height(MochiListDefaults.HeaderGap))
                    }

                    item(key = "top_songs") {
                        if (topSongs.isEmpty()) {
                            Text(
                                text = "还没有可统计的播放记录",
                                style = MochiTheme.textStyles.footnote,
                                color = MochiTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            MochiListSection {
                                topSongs.forEach { (song, plays) ->
                                    MochiListRow(
                                        title = song.name,
                                        subtitle = song.artist.takeIf { it.isNotBlank() },
                                        leadingStyle = MochiListLeadingStyle.Tile,
                                        leading = { MochiSongCover(song = song, size = 44.dp, corner = 12.dp) },
                                        trailing = {
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    text = "$plays 次",
                                                    style = MochiTheme.textStyles.subhead,
                                                    color = MochiTheme.colorScheme.onSurface
                                                )
                                                if (favorites > 0) {
                                                    Text(
                                                        text = "收藏 $favorites",
                                                        style = MochiTheme.textStyles.labelSmall,
                                                        color = MochiTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                MochiTitleBar(
                    title = "听歌统计",
                    titleProgress = { barProgress },
                    backgroundProgress = edgeProgress,
                    background = background,
                    backdrop = backdrop,
                    navigationIcon = { MochiBackButton(onClick = onBack) }
                )
            }
        }
    }
}

/** 数据块：大数字 + 单位 + 标签 */
@Composable
private fun StatBlock(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    Column(
        modifier
            .clip(MochiRoundedRectangle(22.dp))
            .background(MochiDefaults.groupedContainer())
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(2.dp))
            Text(
                text = unit,
                style = MochiTheme.textStyles.labelSmall,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 3.dp)
            )
        }
        Text(
            text = label,
            style = MochiTheme.textStyles.footnote,
            color = scheme.onSurfaceVariant
        )
    }
}
