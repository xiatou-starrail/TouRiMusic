package com.qian.jianyin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.content.MochiBlurText
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.theme.animateMochiColorScheme
import ui.feice.mochi.theme.emphasized

/**
 * 大播放器上的两个弹窗：倍速、播放模式。
 *
 * 设计按 mochi 的规范来，不是把 M3 控件换皮：
 * - 一屏一个视觉焦点：倍速的焦点是那个读数，滑块和档位依次退到次要层级；
 * - 拖动时读数直出（规范 1 优先于「内容不瞬切」），松开后由播放器回写才走滚动／模糊过渡；
 * - 1.0× 是中性点，滑块用 `origin` 从原速往两边填充，跨过原速有刻度触感；
 * - 列表行保持单行标题 + 行尾对勾，说明文字收到分组底脚，而不是往行里塞副标题。
 *
 * 两个弹窗都挂在全屏播放器这一层，外面没有 mochi 主题，所以各自套一层 [AppMochiTheme]。
 */

/** Media3 的倍速范围 */
private const val SpeedMin = 0.25f
private const val SpeedMax = 4.0f

/** 原速：滑块的中性点 */
private const val SpeedNormal = 1.0f

/** 快捷档位：6 个正好折成两行，不落单 */
private val SpeedPresets = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/** 数值文案：整数档留一位小数（1.0），其余留两位（0.75） */
private fun speedNumber(value: Float): String {
    val rounded = value.coerceIn(SpeedMin, SpeedMax)
    val text = String.format(Locale.US, "%.2f", rounded).trimEnd('0')
    return if (text.endsWith('.')) text + "0" else text
}

/** 带单位的文案（档位芯片、两端刻度） */
private fun speedLabel(value: Float): String = speedNumber(value) + "×"

/**
 * 倍速弹窗：读数居中做主视觉，下面一条从中性点（原速）往两边填的拖动条，再一排快捷档位。
 *
 * 拖动过程只更新草稿并直接刷新读数，松手才写回播放器——每帧都重设 Media3 的播放参数既费又抖。
 *
 * @param speed 播放器当前速度，弹窗打开时作为草稿初值
 * @param onApply 松手 / 点档位 / 重置时写回播放器
 */
@Composable
internal fun MochiSpeedDialog(
    visible: Boolean,
    speed: Float,
    onApply: (Float) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(speed) { mutableFloatStateOf(speed.coerceIn(SpeedMin, SpeedMax)) }
    // 不提前 return：MochiDialog 自己按 visible 挂载浮层，收起动画才不会被打断
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = visible,
            onDismissRequest = onDismiss,
            title = "播放速度",
            actions = persistentListOf(
                MochiDialogAction("重置", MochiDialogActionRole.Default) { onApply(SpeedNormal) },
                MochiDialogAction("完成", MochiDialogActionRole.Primary)
            ),
            dismissOnOutsideTap = true,
            content = {
                // 焦点：读数。数字用强调色大字，单位压成次要色的小字，右对齐基线
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        speedNumber(draft),
                        style = MochiTheme.textStyles.headlineMedium.emphasized(),
                        color = MochiTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        "×",
                        style = MochiTheme.textStyles.titleLarge,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
                Spacer(Modifier.height(2.dp))
                // 中性点：轨道从 1.0× 往两边填，拖过原速轻震一下
                MochiSlider(
                    value = draft,
                    onValueChange = { draft = (it * 10f).roundToInt() / 10f },
                    valueRange = SpeedMin..SpeedMax,
                    origin = SpeedNormal,
                    onValueChangeFinished = { onApply(draft) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SpeedCaption(speedLabel(SpeedMin))
                    SpeedCaption("原速 ${speedLabel(SpeedNormal)}")
                    SpeedCaption(speedLabel(SpeedMax))
                }
                MochiChipGroup(
                    wrap = true,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    SpeedPresets.forEach { preset ->
                        MochiChip(
                            label = speedLabel(preset),
                            selected = abs(draft - preset) < 0.005f,
                            onClick = {
                                draft = preset
                                onApply(preset)
                            }
                        )
                    }
                }
            }
        )
    }
}

/** 拖动条两端的刻度注脚 */
@Composable
private fun SpeedCaption(text: String) {
    Text(
        text,
        style = MochiTheme.textStyles.footnote,
        color = MochiTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * 播放模式弹窗：一个分组卡片，单选行 + 行尾对勾，当前模式的一句话说明收在分组底脚。
 *
 * 点行即时生效、弹窗留着——这样能挨个翻过去读说明，看完再「完成」。
 *
 * @param current 当前模式，决定哪一行打勾、底脚写哪句说明
 * @param onSelect 选中某个模式（调用方负责切歌单逻辑）
 */
@Composable
internal fun MochiPlayModeDialog(
    visible: Boolean,
    current: PlaybackMode,
    onSelect: (PlaybackMode) -> Unit,
    onDismiss: () -> Unit
) {
    AppMochiTheme(colors = animateMochiColorScheme(rememberMochiScheme())) {
        MochiDialog(
            visible = visible,
            onDismissRequest = onDismiss,
            title = "播放模式",
            actions = persistentListOf(MochiDialogAction("完成", MochiDialogActionRole.Primary)),
            dismissOnOutsideTap = true,
            content = {
                MochiListSection {
                    PlaybackMode.entries.forEach { mode ->
                        MochiListRow(
                            title = mode.label,
                            onClick = { onSelect(mode) },
                            leading = { PlayModeIcon(mode) },
                            checked = mode == current
                        )
                    }
                }
                // 底脚说明跟着选中项换：程序化变化，走模糊替换
                MochiBlurText(
                    current.hint(),
                    style = MochiTheme.textStyles.footnote,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = MochiListDefaults.TextRowPadding,
                            end = MochiListDefaults.TextRowPadding,
                            top = MochiListDefaults.FooterGap
                        )
                )
            }
        )
    }
}

/** 一行说清每个模式干什么：心动模式、持续播放光看名字猜不出来 */
private fun PlaybackMode.hint(): String = when (this) {
    PlaybackMode.SEQUENCE -> "按歌单顺序一首接一首，播到最后停下。"
    PlaybackMode.RANDOM -> "每次随机抽一首，不按顺序走。"
    PlaybackMode.SINGLE -> "当前这首反复播，切歌后才换。"
    PlaybackMode.CONTINUOUS -> "播完接着播下一个歌单，全部播完才停。"
    PlaybackMode.HEARTBEAT -> "从今日推荐、个性化推荐和曲库里按比例挑歌。"
}

/**
 * 行首符号图标：走 mochi-icons 的 Ionicons，和设置页那批列表行同一套描边、同一 22dp。
 * 颜色交给 [MochiListRow] 的强调色槽（`LocalContentColor`），不自己写死，选中态由行尾对勾标。
 */
@Composable
private fun PlayModeIcon(mode: PlaybackMode) {
    MochiIonicon(
        name = mode.iconName(),
        // 列表行里用线框；颜色跟主题色走（主题源选封面时就是封面取色）
        style = MochiIconStyle.Outline,
        tint = MochiTheme.colorScheme.primary,
        size = 22.dp
    )
}

/** Ionicons 里没有 repeat-one，单曲循环用重复箭头，持续播放用无限符号 */
internal fun PlaybackMode.iconName(): String = when (this) {
    PlaybackMode.SEQUENCE -> "list-outline"
    PlaybackMode.RANDOM -> "shuffle-outline"
    PlaybackMode.SINGLE -> "repeat-outline"
    PlaybackMode.CONTINUOUS -> "infinite-outline"
    PlaybackMode.HEARTBEAT -> "heart-outline"
}
