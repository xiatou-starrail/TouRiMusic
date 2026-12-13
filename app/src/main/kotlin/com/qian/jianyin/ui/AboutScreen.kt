package com.qian.jianyin

import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.effect.mask.mochiScrollEdgeBlur
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import androidx.compose.foundation.lazy.items
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiListRow
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Groups
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.elastic.mochiPressDeform
import ui.feice.mochi.effect.overscroll.ProvideMochiOverscroll
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 关于页（mochi 版）
 *
 * 排版照原页：应用图标与名称居中、版本号、「检查更新」按钮、两行简介，
 * 接着「开发团队」横排人员卡、「项目信息」的 GitHub 卡、赞助卡，最后版权。
 *
 * 组件全部换成 mochi：
 * - 顶栏是 [MochiLazyCompactTitleScaffold] + [MochiBackButton]（系统栏、底栏留白、回弹由它自己管）；
 * - 卡片一律 groupedContainer + [MochiRoundedRectangle] 的 G2 圆角，按下走 mochiPressDeform；
 * - 按钮是 [MochiButton]，转圈是 [MochiActivityIndicator]，图标是 mochi 的 Ionicons；
 * - 颜色与字阶只从 [MochiTheme] 取，明暗主题跟着 app 走。
 */
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    appVersion: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var showVersionUpdateDialog by remember { mutableStateOf(false) }
    var versionUpdateInfo by remember { mutableStateOf<VersionUpdate?>(null) }
    fun checkUpdate() {
        if (isCheckingUpdate) return
        scope.launch {
            isCheckingUpdate = true
            val updateInfo = VersionChecker(context).checkForUpdates()
            if (updateInfo != null) {
                versionUpdateInfo = updateInfo
                showVersionUpdateDialog = true
            } else {
                Toast.makeText(context, "当前已是最新版本", Toast.LENGTH_SHORT).show()
            }
            isCheckingUpdate = false
        }
    }

    AppMochiTheme {
        ProvideMochiOverscroll {
            val background = MochiDefaults.groupedBackground()
            val listState = rememberLazyListState()
            val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val barBottom = statusBar + MochiTitleBarDefaults.Height
            val edgeProgress = MochiScrollEdgeDefaults.progress(listState)
            val backdrop = rememberMochiBarBackdrop(background)
            val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

            Box(Modifier.fillMaxSize().background(background)) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .mochiBackdropSource(backdrop)
                    .mochiScrollEdgeBlur(barBottom, alpha = edgeProgress),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = barBottom + 8.dp,
                    bottom = bottomInset + 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                item(key = "hero") {
                    AboutHero(
                        appVersion = appVersion,
                        isCheckingUpdate = isCheckingUpdate,
                        onCheckUpdate = ::checkUpdate
                    )
                }

                item(key = "me") {
                    SectionHeading("开发者")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            AboutPersonCard(
                                avatarRes = R.drawable.ic_shiroko_face,
                                name = "XiaTou",
                                role = "独立开发",
                                description = "",
                                githubUrl = null
                            )
                        }
                    }
                }

                item(key = "links") {
                    SectionHeading("找到我")
                    MochiListSection {
                        MochiListRow(
                            title = "bilibili 主页",
                            subtitle = "XiaTou_XoXTuu",
                            chevron = true,
                            onClick = { context.openUrl(BILI_SPACE_URL) },
                            leading = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_bilibili),
                                    contentDescription = "bilibili",
                                    tint = MochiTheme.colorScheme.primary
                                )
                            }
                        )
                        MochiListRow(
                            title = "GitHub 仓库",
                            subtitle = "xiatou-starrail / TouRiMusic",
                            chevron = true,
                            onClick = { context.openUrl(GITHUB_REPO_URL) },
                            leading = {
                                Icon(
                                    imageVector = Icons.Filled.Code,
                                    contentDescription = "GitHub",
                                    tint = MochiTheme.colorScheme.primary
                                )
                            }
                        )
                        MochiListRow(
                            title = "QQ 群",
                            subtitle = "应用or快应用交流官方群",
                            chevron = true,
                            onClick = { context.openUrl(QQ_GROUP_URL) },
                            leading = {
                                Icon(
                                    imageVector = Icons.Filled.Groups,
                                    contentDescription = "QQ 群",
                                    tint = MochiTheme.colorScheme.primary
                                )
                            }
                        )
                    }
                }

                item(key = "footer") {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(bottom = 20.dp)
                                .height(1.dp)
                                .background(MochiTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        )
                        Text(
                            text = "© 2026 TouRiMusic",
                            style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
                            color = MochiTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Made with ❤️ for music lovers",
                            style = MochiTheme.textStyles.labelSmall.copy(textAlign = TextAlign.Center),
                            color = MochiTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                        )
                    }
                }
            }
                MochiTitleBar(
                    title = "关于",
                    navigationIcon = { MochiBackButton(onClick = onBack) },
                    titleProgress = { 1f },
                    backgroundProgress = edgeProgress,
                    background = background,
                    backdrop = backdrop
                )
            }
        }
    }

    // 版本更新弹窗（本身就是 mochi 的 MochiDialog）
    VersionUpdateDialog(
        isVisible = showVersionUpdateDialog,
        versionUpdate = versionUpdateInfo,
        onDismissRequest = { showVersionUpdateDialog = false }
    )
}

/** 头部：图标、名字、版本、检查更新、两行简介 */
@Composable
private fun AboutHero(
    appVersion: String,
    isCheckingUpdate: Boolean,
    onCheckUpdate: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(112.dp)
                .clip(MochiRoundedRectangle(30.dp))
                .background(scheme.surfaceContainerHigh)
        ) {
            Image(
                painter = painterResource(id = R.drawable.icon),
                contentDescription = "TouRiMusic图标",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(Modifier.height(20.dp))
        Text(
            text = "TouRiMusic",
            style = MochiTheme.textStyles.largeTitle,
            color = scheme.onBackground,
            maxLines = 1
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "版本 $appVersion",
            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.primary
        )

        Spacer(Modifier.height(18.dp))
        MochiButton(
            onClick = onCheckUpdate,
            enabled = !isCheckingUpdate,
            modifier = Modifier.width(200.dp),
            minHeight = 48.dp,
            contentPadding = PaddingValues(horizontal = 24.dp),
            content = {
                if (isCheckingUpdate) {
                    MochiActivityIndicator(size = 20.dp, color = scheme.onPrimary)
                } else {
                    Text(
                        text = "检查更新",
                        style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                        color = scheme.onPrimary
                    )
                }
            }
        )

        Spacer(Modifier.height(16.dp))
        Text(
            text = "一个简洁、优雅的音乐播放应用",
            style = MochiTheme.textStyles.footnote.copy(textAlign = TextAlign.Center),
            color = scheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "享受纯净的音乐体验",
            style = MochiTheme.textStyles.labelSmall.copy(textAlign = TextAlign.Center),
            color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
        )
    }
}

/** 区块标题：和设置页里的大标题同字号 */
@Composable
private fun SectionHeading(title: String) {
    Text(
        text = title,
        style = MochiTheme.textStyles.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = MochiTheme.colorScheme.onBackground,
        modifier = Modifier.padding(bottom = 12.dp)
    )
}

/**
 * 人员卡：头像 + 名字 + 角色 + 一句话。
 *
 * @param avatarUrl GitHub 头像；没有就退回内置的 [avatarRes]
 */
@Composable
private fun AboutPersonCard(
    name: String,
    role: String,
    description: String,
    githubUrl: String?,
    avatarUrl: String? = null,
    avatarRes: Int? = null
) {
    val context = LocalContext.current
    val scheme = MochiTheme.colorScheme
    // 固定宽高 + 固定行数：卡片一多也不会参差不齐，横排看起来是一条线
    Column(
        Modifier
            .width(200.dp)
            .height(if (description.isBlank()) 150.dp else 198.dp)
            .clip(MochiRoundedRectangle(26.dp))
            .background(MochiDefaults.groupedContainer())
            .mochiPressDeform()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = githubUrl != null
            ) { githubUrl?.let { context.openUrl(it) } }
            .padding(16.dp)
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(MochiRoundedRectangle(16.dp))
                .background(scheme.primaryContainer)
        ) {
            when {
                !avatarUrl.isNullOrBlank() -> AsyncImage(
                    model = ImageRequest.Builder(context).data(avatarUrl).crossfade(180).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                avatarRes != null -> Image(
                    painter = painterResource(id = avatarRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = name,
            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = role,
            style = MochiTheme.textStyles.labelSmall,
            color = scheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        // 简介留空时不占位，卡片自己收高
        if (description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = description,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(38.dp)
            )
        }
    }
}

/** 卡片行：左边一块色底图标，中间标题与说明，右边箭头（或自定义尾巴） */
@Composable
private fun AboutLinkCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    leading: @Composable () -> Unit,
    leadingTint: androidx.compose.ui.graphics.Color? = null,
    titleColor: androidx.compose.ui.graphics.Color? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    val scheme = MochiTheme.colorScheme
    val tint = leadingTint ?: scheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MochiRoundedRectangle(26.dp))
            .background(
                if (leadingTint != null) {
                    // 赞助卡带一层很淡的强调色底，和普通卡区分开
                    Brush.linearGradient(
                        listOf(tint.copy(alpha = 0.10f), tint.copy(alpha = 0.04f))
                    )
                } else {
                    Brush.linearGradient(
                        listOf(MochiDefaults.groupedContainer(), MochiDefaults.groupedContainer())
                    )
                }
            )
            .mochiPressDeform()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(50.dp)
                .clip(MochiRoundedRectangle(16.dp))
                .background(tint.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            leading()
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(
                text = title,
                style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.SemiBold),
                color = titleColor ?: scheme.onSurface,
                maxLines = 1
            )
            Text(
                text = subtitle,
                style = MochiTheme.textStyles.footnote,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailing != null) {
            trailing()
        } else {
            MochiIcon(
                name = "chevron-forward",
                tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
                size = 18.dp
            )
        }
    }
}

/** 打开外部链接：失败不炸，只提示一句 */
private fun android.content.Context.openUrl(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Toast.makeText(this, "打不开链接：$url", Toast.LENGTH_SHORT).show() }
}

/** 作者本人的 B 站主页。点「找到我」直接跳过去 */
internal const val GITHUB_REPO_URL = "https://github.com/xiatou-starrail/TouRiMusic"

internal const val QQ_GROUP_URL = "https://qun.qq.com/universal-share/share?ac=1&authKey=n%2FcG9CIA4lslh%2ByXEUU3lPushnOK9Bg6Q03%2F0zjhoBmTUvKGTs7fBcKACLqvfF6U&busi_data=eyJncm91cENvZGUiOiIxMDc4MjgwNTE2IiwidG9rZW4iOiI2WS9zY3NXVWNaUXBpQXJYZ0IxZEZwNzM4aGlueUY5c1FIWmZSaHN4ak9XOExKME91Q2M3S0ltbGNZNWVNVmRRIiwidWluIjoiMzc5MzQzMjYwNiJ9&data=sHwngd94mWQS1ZnTWLo38xzHh1uJFYw8IjQ7ZS_nrPC2_akvNKwvcJafL15HNuOgPAN_pa3M3vomP590_QwFYQ&svctype=4&tempid=h5_group_info"

internal const val BILI_SPACE_URL = "https://space.bilibili.com/3546919928334368"
