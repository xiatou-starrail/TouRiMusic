# TouRiMusic

<div align="center">

<img src="images/logo.png" width="160" height="160" alt="TouRiMusic">

**一个多音源的 Android 音乐播放器**

包名 `com.xiatou.tourimusic` · Android 11+ (API 30) · Kotlin + Jetpack Compose · GPL-3.0

作者：XiaTou · [bilibili 主页](https://space.bilibili.com/3546919928334368)

</div>

***

## 这是什么

TouRiMusic 是一个原生 Android 音乐客户端，在开源项目 [简音](https://github.com/qianqianhhh3/jianyin)（qianqianhhh3，GPL-3.0）基础上二次开发：

- 界面、导航、歌单详情等沿用简音原有的 mochi 组件体系
- 应用名、包名、图标、签名、关于页换成作者自己的
- 去掉了原作者相关的团队卡片与更新检查通道
- 新增多音源检索与多平台账号体系（见下）

## 音源

| 入口 | 数据来源 | 播放 |
| --- | --- | --- |
| 网易云 | 官方接口（登录后可用） | 官方直链 |
| bilibili | 站内搜索接口 | 视频音轨 |
| 酷我 / 波点 | 酷我检索接口 | 酷我直链 |
| 酷狗 | 酷狗检索接口 | 酷我同曲兜底 |
| QQ 音乐 | `c.y.qq.com` 搜索与歌单接口 | 酷我同曲兜底 |

首页「推荐源」可在 网易云 / 酷狗 / QQ 之间切换：网易云是分类歌单，酷狗是 25 张人气榜，QQ 是分类歌单（分类从 QQ 歌单分类接口实时拉取）。

> QQ 音乐的音频需要 vkey 签名，第三方客户端拿不到，所以目前只做到「检索、封面、歌单齐全，播放落到酷我同曲」。酷狗直链接口对多数曲目返回 `status: 2`（版权受限），同理。

## 账号

账号管理里支持 QQ 音乐 / 酷狗音乐 / 波点音乐（酷我同源）的网页版扫码登录，登录后把 Cookie 加密存在本地（EncryptedSharedPreferences），也支持直接粘贴 Cookie。网易云另有一套扫码 / 验证码 / Cookie 登录。

扫码登录时会把页面里的二维码节点抓出来全屏铺满，其余网页界面遮住，扫完即可。

资料库里的「其他平台 · 我喜欢的」目前只打通了 QQ（歌单 201），酷狗/酷我需要 token 与 csrf，尚未接入。

## 构建

需要 JDK 17 与 Android SDK Platform 36：

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleRelease
```

产物在 `app/build/outputs/apk/release/app-release.apk`。

签名配置在 `app/build.gradle` 的 `signingConfigs.release`，请换成自己的 keystore；仓库里不放任何密钥文件。

R8 目前是关闭状态（`minifyEnabled false`），内存小的机器开 R8 容易被 OOM 杀掉。

## 许可证

GPL-3.0，见 [LICENSE](LICENSE)。本项目基于简音二次开发，同样以 GPL-3.0 分发。