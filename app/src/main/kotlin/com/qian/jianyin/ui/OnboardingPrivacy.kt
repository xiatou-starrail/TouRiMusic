package com.qian.jianyin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/**
 * 引导页里那份条款的一条：标题 + 若干段落 + 若干「名词：说明」条目。
 *
 * 段落和条目分开存，是为了在页面上把条目排成两列对齐的清单，
 * 而不是把「权限 / 用途」硬拼成一句话。
 */
internal data class PolicySection(
    val title: String,
    val paragraphs: List<String> = emptyList(),
    /** 「名词：说明」两列条目：权限、第三方服务、你的权利这类 */
    val bullets: List<Pair<String, String>> = emptyList(),
    /** 不带头名词的要点：一口气列几条禁令或风险，加标题反而碍眼 */
    val points: List<String> = emptyList()
)

internal data class PolicyDocument(
    val title: String,
    val version: Int,
    val updatedAt: String,
    val summary: String,
    val sections: List<PolicySection>
) {
    /** 「查看《隐私政策》」这类按钮上用的书名号标题 */
    val quotedTitle: String get() = "《$title》"
}

/** 隐私政策版本号：条款实质改动时 +1，老用户下次启动会被要求重新确认 */
internal const val POLICY_VERSION = 1

internal val PrivacyPolicyDocument = PolicyDocument(
    title = "隐私政策",
    version = POLICY_VERSION,
    updatedAt = "2026 年 12 月 9 日",
    summary = "TouRiMusic把数据留在你自己的手机上：没有开发者服务器，没有账号体系，不上传歌单与播放记录。",
    sections = listOf(
        PolicySection(
            title = "一、这份政策管什么",
            paragraphs = listOf(
                "TouRiMusic（应用包名 com.qian.jianyin，以下简称「本应用」）是一个开源的音乐播放器。" +
                    "在线曲库与播放地址通过网易云音乐、哔哩哔哩的公开接口取得。",
                "本政策说明本应用会接触哪些信息、这些信息放在哪里、可能被谁看到，以及你可以怎么查看、" +
                    "更正、删除或撤回授权。"
            )
        ),
        PolicySection(
            title = "二、本应用会处理的信息",
            bullets = listOf(
                "登录凭证" to
                    "你在应用内通过网易云音乐 / 哔哩哔哩的官方网页完成登录后，登录 Cookie 保存在本机。" +
                    "存储位置是 Android 系统加密存储（EncryptedSharedPreferences，密钥由 Android Keystore 保护），" +
                    "仅本应用可读。它只用于代你向对应平台请求歌单、收藏、播放地址与会员音质，不会发给本应用的开发者。",
                "设置与偏好" to
                    "播放音质、下载音质、下载目录、深色模式、主题配色、进度条样式、淡入淡出、触感反馈、" +
                    "歌词字号等开关，保存在本机应用私有目录。",
                "播放与收藏数据" to
                    "播放记录、播放次数、最近播放、我喜欢的歌曲、自建歌单、搜索历史，均写入本机数据库或文件，" +
                    "用于在界面上回显与统计。",
                "下载与缓存文件" to
                    "你下载的歌曲与自动缓存的文件保存在你指定的目录（默认 Download/jianyin）。" +
                    "这些文件由你自行管理，删除应用不会自动删除你移动或另存过的文件。",
                "崩溃信息" to
                    "本应用集成腾讯 Bugly 崩溃上报 SDK。发生闪退时，它会记录崩溃堆栈、设备型号、系统版本、" +
                    "应用版本并上传至腾讯 Bugly 服务器，用于定位问题。这些信息不包含你的账号凭证、歌单内容或播放记录。",
                "不会收集的信息" to
                    "通讯录、短信、通话记录、精确位置、相册内容、麦克风与环境音、剪贴板内容、已安装应用列表，" +
                    "本应用都不读取。"
            )
        ),
        PolicySection(
            title = "三、需要哪些系统权限，用来做什么",
            bullets = listOf(
                "网络" to "搜索、获取播放地址、同步歌单、检查更新。拒绝后只能播放已下载的内容。",
                "通知" to "显示播放控制通知与下载进度。拒绝后播放仍可继续，只是通知栏不显示控制。",
                "存储 / 所有文件访问" to
                    "写入下载与缓存文件；你从系统里选择用TouRiMusic打开音频文件时也会用到。拒绝后无法下载到公共目录。",
                "前台服务与唤醒锁" to "熄屏后继续播放。拒绝后切到后台或熄屏时播放可能被系统中断。",
                "电池优化白名单" to "减少后台被系统清理的概率。拒绝后长时间后台播放可能被中断。",
                "蓝牙连接" to "在蓝牙耳机断开时自动暂停。拒绝后需要手动暂停。",
                "悬浮窗（桌面歌词）" to "在你主动开启桌面歌词时把歌词显示在其他应用上层。不开启则完全不使用。",
                "开机自启" to "开机后恢复播放服务。拒绝后需要手动打开应用。"
            )
        ),
        PolicySection(
            title = "四、第三方服务清单",
            bullets = listOf(
                "网易云音乐（music.163.com、interface.music.163.com）" to
                    "搜索、歌单、收藏、播放地址、登录。你的请求带着你自己的登录凭证直达该平台，" +
                    "数据处理同时受网易云音乐的用户协议与隐私政策约束。",
                "哔哩哔哩（www.bilibili.com、api.bilibili.com）" to
                    "读取你的收藏夹与音频内容，同样受该平台的协议约束。",
                "GitHub（api.github.com）" to
                    "检查新版本、读取更新说明与贡献者列表。请求不携带任何账号信息。",
                "腾讯 Bugly（bugly.qq.com）" to "崩溃上报，见上文「崩溃信息」。",
                "网易云 / 哔哩哔哩的图片 CDN" to "加载专辑封面与头像。",
                "你自行填写的备用音源地址" to
                    "由你决定填什么；本应用只按你填写的地址发起请求，该地址的运营方如何处理数据由对方负责。"
            )
        ),
        PolicySection(
            title = "五、数据存在哪里、留多久",
            paragraphs = listOf(
                "全部在你的设备上。应用私有目录里的设置与数据库随卸载或「清除数据」一起消失；" +
                    "登录 Cookie 在你退出登录时立即清除；备份文件由你手动导出到你选择的目录，" +
                    "删除那份备份文件即删除其中的内容。",
                "本应用没有云端账号，也没有开发者侧的数据库，因此不存在「服务端保留期限」这回事。"
            )
        ),
        PolicySection(
            title = "六、本应用不会做的事",
            points = listOf(
                "不出售、不出租、不交换你的任何信息。",
                "不建立云端账号，不把你的歌单、听歌记录、搜索词上传到开发者服务器。",
                "不接入广告 SDK，也不接入行为分析 / 用户画像 SDK。",
                "不在后台录音、读通讯录、读短信、读取与音乐无关的文件。",
                "不会因为功能需要而要求你提供手机号、身份证或人脸信息。"
            )
        ),
        PolicySection(
            title = "七、你的权利",
            bullets = listOf(
                "查看" to "设置页里能看到全部开关、账号状态与版本信息。",
                "删除" to "退出登录清除凭证；删除歌单 / 清空播放记录；清除缓存；在系统设置里清除应用数据。",
                "导出" to "设置 → 备份与恢复，可把歌单与设置导出成文件带走。",
                "撤回同意" to "关闭对应权限、退出登录、或直接卸载应用。撤回后不影响此前基于同意完成的处理。",
                "拒绝" to "不同意本政策时，可以在引导页选择「不同意并退出」，不会因此产生任何费用。"
            )
        ),
        PolicySection(
            title = "八、未成年人",
            paragraphs = listOf(
                "本应用不面向 14 周岁以下儿童单独提供服务，也不会主动收集儿童的个人信息。" +
                    "若你是未成年人，请在监护人陪同下阅读本政策，并在监护人同意后使用在线功能。"
            )
        ),
        PolicySection(
            title = "九、安全措施",
            paragraphs = listOf(
                "登录凭证使用 Android Keystore 保护的加密存储；对外请求一律走 HTTPS；" +
                    "不把凭证写进日志；导出备份时由你选择保存位置。",
                "任何系统都无法保证绝对安全。若你怀疑凭证泄露，请在应用内退出登录，" +
                    "并到对应平台修改密码、下线其他设备。"
            )
        ),
        PolicySection(
            title = "十、政策更新与联系方式",
            paragraphs = listOf(
                "条款有实质变化时，本页顶部的版本号与更新日期会一起变；" +
                    "版本号提升后，下次启动会重新请你确认，确认前不会启用需要登录的功能。",
                "项目是开源的，问题与建议可以提到 github.com/qianqianhhh3/jianyin 的 Issues；" +
                    "你也可以直接对照仓库里的代码核验本政策的每一条。"
            )
        )
    )
)

internal val TermsDocument = PolicyDocument(
    title = "用户协议",
    version = POLICY_VERSION,
    updatedAt = "2026 年 12 月 9 日",
    summary = "TouRiMusic是第三方开源播放器，不是任何平台的官方客户端；曲库内容与账号规则归各平台所有。",
    sections = listOf(
        PolicySection(
            title = "一、协议适用范围",
            paragraphs = listOf(
                "你安装、启动或使用TouRiMusic，即表示你已阅读并同意本协议与《隐私政策》。" +
                    "若你不同意其中任何一条，请停止使用并卸载应用。"
            )
        ),
        PolicySection(
            title = "二、服务说明",
            paragraphs = listOf(
                "TouRiMusic是一款免费、开源、按「现状」提供的音乐播放器：播放功能由本应用实现，" +
                    "在线曲库、歌单同步、会员音质等能力依赖网易云音乐、哔哩哔哩等第三方平台的公开接口。",
                "本应用与上述平台没有隶属或合作关系，不是官方客户端。第三方接口调整、限流或关闭时，" +
                    "相关功能可能随时不可用，这不构成对本应用的违约。"
            )
        ),
        PolicySection(
            title = "三、账号与第三方平台规则",
            points = listOf(
                "你在应用内登录的是你自己的第三方平台账号，账号的注册、使用与注销遵循该平台的规则。",
                "请勿在共享设备上保持登录；共用设备时建议用完退出登录。",
                "因你的账号被平台限制、封禁或凭证失效导致的功能不可用，由你与该平台处理。"
            )
        ),
        PolicySection(
            title = "四、开源许可",
            points = listOf(
                "本应用代码以 GNU General Public License v3.0 发布：你可以阅读、修改、再分发，" +
                    "但再分发时需要同样以 GPL-3.0 开源，并保留版权与许可声明。",
                "界面组件库 mochi-compose 采用 Apache License 2.0；图标集 Ionicons 采用 MIT 许可。",
                "歌曲、专辑封面、歌词等内容的著作权归原权利人所有，本应用不主张任何权利。"
            )
        ),
        PolicySection(
            title = "五、使用规范",
            paragraphs = listOf("使用本应用时，你同意不进行下列行为："),
            points = listOf(
                "把通过本应用取得的音源用于商业传播、批量转售或搭建公开下载站。",
                "绕过平台的付费墙、会员限制或数字版权保护措施。",
                "对第三方平台接口进行自动化批量抓取，或以其他方式增加其不合理负载。",
                "移除、隐藏内容中的版权标识，或声称这些内容由你所有。",
                "利用本应用从事违反所在地法律法规的活动。"
            )
        ),
        PolicySection(
            title = "六、内容与版权",
            paragraphs = listOf(
                "在线内容来自第三方平台，本应用只做展示与播放，不存储、不转码、不分发这些内容。" +
                    "若你是权利人并认为某处使用不当，请通过项目仓库的 Issues 联系，我们会在核实后处理。"
            )
        ),
        PolicySection(
            title = "七、免责与责任限制",
            points = listOf(
                "在线功能依赖第三方接口与你的网络环境，可能出现搜索失败、播放中断、歌单不同步。",
                "下载与缓存文件可能因系统清理、存储空间不足或误操作丢失，重要数据请自行备份。",
                "在法律允许的范围内，本应用不对因使用或无法使用本应用造成的间接损失承担责任。"
            )
        ),
        PolicySection(
            title = "八、协议变更与终止",
            paragraphs = listOf(
                "本协议可能随功能调整而更新，更新后会在引导页或设置页提示版本变化。" +
                    "你可以随时停止使用并卸载应用来终止本协议。"
            )
        ),
        PolicySection(
            title = "九、适用法律",
            paragraphs = listOf(
                "本协议的解释与争议解决适用你所在地的法律；若其中某条被认定无效，" +
                    "不影响其余条款的效力。"
            )
        )
    )
)

/**
 * 条款阅读页：引导页里点「查看《隐私政策》」后整页盖上来。
 *
 * 用整页而不是弹窗：条款是长文，要能滚动着读，关掉之后还要能回到刚才那一步。
 *
 * @param document 要展示的条款
 * @param onClose 关闭回到引导页
 */
@Composable
internal fun PolicyDocumentScreen(
    document: PolicyDocument,
    onClose: () -> Unit
) {
    val scheme = MochiTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(MochiDefaults.groupedBackground())
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏：标题 + 关闭
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = document.title,
                        style = MochiTheme.textStyles.navTitle.copy(fontWeight = FontWeight.Bold),
                        color = scheme.onBackground
                    )
                    Text(
                        text = "版本 ${document.version}.0 · 更新于 ${document.updatedAt}",
                        style = MochiTheme.textStyles.footnote,
                        color = scheme.onSurfaceVariant
                    )
                }
                MochiButton(onClick = onClose, style = MochiButtonStyle.Text) {
                    Text("关闭", style = MochiTheme.textStyles.body, color = scheme.primary)
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 20.dp, end = 20.dp, top = 12.dp, bottom = 40.dp
                )
            ) {
                // 摘要卡：一段话把结论说清楚，长条款前面先给读者抓得住的结论
                item(key = "summary") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(MochiRoundedRectangle(20.dp))
                            .background(scheme.primaryContainer)
                            .padding(16.dp)
                    ) {
                        Text(
                            text = "要点",
                            style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold),
                            color = scheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = document.summary,
                            style = MochiTheme.textStyles.body,
                            color = scheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                }

                itemsIndexed(document.sections) { index, section ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            text = section.title,
                            style = MochiTheme.textStyles.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = scheme.onBackground
                        )
                        Spacer(Modifier.height(8.dp))
                        section.paragraphs.forEach { paragraph ->
                            Text(
                                text = paragraph,
                                style = MochiTheme.textStyles.body,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        section.points.forEach { point ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                                Box(
                                    Modifier
                                        .padding(top = 7.dp)
                                        .size(5.dp)
                                        .clip(MochiCapsule)
                                        .background(scheme.onSurfaceVariant.copy(alpha = 0.75f))
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = point,
                                    style = MochiTheme.textStyles.body,
                                    color = scheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        section.bullets.forEach { (label, text) ->
                            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                                Box(
                                    Modifier
                                        .padding(top = 8.dp)
                                        .size(6.dp)
                                        .clip(MochiRoundedRectangle(3.dp))
                                        .background(scheme.primary)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = label,
                                        style = MochiTheme.textStyles.subhead.copy(fontWeight = FontWeight.Bold),
                                        color = scheme.onBackground
                                    )
                                    Text(
                                        text = text,
                                        style = MochiTheme.textStyles.body,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        if (index != document.sections.lastIndex) {
                            Spacer(Modifier.height(14.dp))
                        }
                    }
                }

                item(key = "tail") {
                    Spacer(Modifier.height(16.dp))
                    MochiButton(
                        onClick = onClose,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        style = MochiButtonStyle.Filled
                    ) {
                        Text("我知道了", style = MochiTheme.textStyles.body.copy(fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
    }
}

/** 引导页里条款条目的图标名（实心、圆角），页面和摘要共用一份，避免两边写歪 */
internal object PolicyIcons {
    const val Shield = "shield-checkmark"
    const val Document = "document-text"
    const val Lock = "lock-closed"
    const val Server = "server"
    const val Person = "person-circle"
}
