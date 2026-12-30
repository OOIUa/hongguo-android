<div align="center">

<img src="docs/images/logo.png" width="112" alt="有个果 logo">

# 有个果

**在小小的果园里面摘呀摘呀摘**

基于 Kotlin、Jetpack Compose 与 Media3 构建的原生 Android 客户端。<br>问题及需求反馈请提交issue，在此感谢各位提交的issue及PR。

[![Release](https://img.shields.io/github/v/release/OOIUa/hongguo-android?label=Release&color=F15A2B)](https://github.com/OOIUa/hongguo-android/releases/latest) [![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](#下载与安装) [![UI](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4)](#功能一览) [![License](https://img.shields.io/badge/License-GPL--3.0--only-blue)](LICENSE)

[**下载 APK**](https://github.com/OOIUa/hongguo-android/releases/latest) · [iPhone 版](https://github.com/OOIUa/hongguo-ios) · [界面预览](#界面预览) · [使用说明](#快速上手) · [源码构建](#源码构建) · [反馈问题](https://github.com/OOIUa/hongguo-android/issues)

</div>

## 下载与安装

当前正式版为 **v0.9.3**（versionCode 64），支持 Android **8.0 / API 26** 及以上（手机、平板与 Android TV / 电视盒子通用单包）。

最新 Beta 版已将最低系统降至 **Android 7.0 / API 24**。Android 7 可使用电视模式和 MP4 下载，画中画与 3GP 封装需要 Android 8.0 或更高版本。

体验新版可下载 [v0.9.4-beta.6](https://github.com/OOIUa/hongguo-android/releases/tag/v0.9.4-beta.6)（versionCode 70）。手机版也可在「我的 → 关于软件」开启「参与 Beta 版本更新」。下表提供正式版下载。

| 下载方式 | 链接 |
| --- | --- |
| GitHub 直连 | [下载 v0.9.3 APK](https://github.com/OOIUa/hongguo-android/releases/download/v0.9.3/hongguo-android-0.9.3.apk) |
| 加速线路 1 | [通过 gh-proxy.com 下载](https://gh-proxy.com/https://github.com/OOIUa/hongguo-android/releases/download/v0.9.3/hongguo-android-0.9.3.apk) |
| 加速线路 2 | [通过 ghfast.top 下载](https://ghfast.top/https://github.com/OOIUa/hongguo-android/releases/download/v0.9.3/hongguo-android-0.9.3.apk) |
| 加速线路 3 | [通过 gh.monlor.com 下载](https://gh.monlor.com/https://github.com/OOIUa/hongguo-android/releases/download/v0.9.3/hongguo-android-0.9.3.apk) |
| 发布说明与源码 | [全部版本](https://github.com/OOIUa/hongguo-android/releases) · [v0.9.3 完整源码](https://github.com/OOIUa/hongguo-android/releases/download/v0.9.3/hongguo-android-0.9.3-source.zip) · [SHA-256 校验文件](https://github.com/OOIUa/hongguo-android/releases/download/v0.9.3/SHA256SUMS-0.9.3.txt) |

下载后打开 APK，按 Android 系统提示完成安装。GitHub 连接不畅时可尝试加速线路，公共代理的可用性取决于网络与服务状态。

> **已有旧版？请直接覆盖安装，保留收藏、历史与续播位置。** 同签名版本可覆盖升级；卸载或清除应用数据会删除本机记录。0.1 / 0.2 版本需先手动覆盖安装一次新版，0.3.0 起支持应用内更新，0.4.0 起支持加速线路。

### iPhone 版

iOS 客户端独立托管在 [OOIUa/hongguo-ios](https://github.com/OOIUa/hongguo-ios)，基于 SwiftUI 与 AVFoundation 原生实现，支持 iOS 16.0 及以上。发布的是**无签名 IPA**，需用自己的签名工具签名后安装。

| 获取方式 | 链接 |
| --- | --- |
| 下载 IPA | [iOS 最新版本](https://github.com/OOIUa/hongguo-ios/releases/latest) |
| 全能签软件源（官方） | `https://raw.githubusercontent.com/OOIUa/hongguo-ios/main/distribution/source.json` |
| 全能签软件源（加速） | `https://gh-proxy.com/https://raw.githubusercontent.com/OOIUa/hongguo-ios/main/distribution/source.json` |

更多线路与安装说明见 [iOS 版 README](https://github.com/OOIUa/hongguo-ios#下载与安装)，iOS 问题请到 [hongguo-ios Issues](https://github.com/OOIUa/hongguo-ios/issues) 反馈。

## 界面预览

<table>
  <tr>
    <th align="center">暖白精修 · 首页</th>
    <th align="center">沉浸暗场 · 首页刷剧</th>
    <th align="center">内容卡片 · 首页</th>
  </tr>
  <tr>
    <td><img src="docs/images/home.png" width="240" alt="暖白精修主题首页：今日推荐、继续观看与双列海报"></td>
    <td><img src="docs/images/home-immersive.png" width="240" alt="沉浸暗场主题首页：全屏上下滑动试看，右侧追剧、选集与详情"></td>
    <td><img src="docs/images/home-cards.png" width="240" alt="内容卡片主题首页：继续看、为你推荐榜单与猜你想看瀑布流"></td>
  </tr>
  <tr>
    <th align="center">发现与筛选</th>
    <th align="center">主题样式</th>
    <th align="center">我的</th>
  </tr>
  <tr>
    <td><img src="docs/images/categories.png" width="240" alt="发现页面：短剧、漫剧、AI 剧、筛选条件与双列海报"></td>
    <td><img src="docs/images/themes.png" width="240" alt="主题样式页面：三套主题与跟随系统、浅色、深色外观模式"></td>
    <td><img src="docs/images/my.png" width="240" alt="我的页面：账号登录、本机收藏与看过、设置和检查更新"></td>
  </tr>
</table>

截图来自 v0.7.23 的 Android 模拟器实拍，内容列表随上游更新。

## 功能一览

| 功能 | 说明 |
| --- | --- |
| 首页与续看 | 本机最新观看记录一键续播。首页默认打开推荐，可左右滑动切换真人剧、漫剧和推荐。沉浸暗场上下滑动自动试看第 1 集。播放设置中的「首页试看画幅」可选自动适配、完整显示或等比铺满。默认自动适配，竖屏裁切超过 12% 时显示完整画面 |
| 发现与搜索 | 浏览短剧、漫剧、AI 剧，按上游提供的条件筛选；从首页或发现进入独立搜索页 |
| 作品资料 | 首页和榜单有评分时显示剧评分。详情页可看分类标签和演员，点制作方可浏览其其他作品 |
| 剧评 | 从榜单进入详情后，详情页和剧评面板沿用榜单评分。列表和总数来自红果官网的整剧剧评，分集评论单独显示 |
| 创作者合集 | 搜索合集名称即可打开完整选集。收藏和历史保留合集名称，播放进度按分集记录 |
| 电视搜索 | 在搜索框按遥控器确认键可重新唤起系统输入法。没有可用输入法时，按右键选择「遥控器键盘」，可输入字母、数字或逐字拼音选字，用 V 代替 ü |
| 电视触控 | 使用触屏大屏时，轻点画面可显示或隐藏播放控件，点按或拖动进度条可跳转。也可继续用遥控器操作 |
| 电视投屏（Beta） | 手机或平板播放时可选择同一局域网的 DLNA 电视，控制暂停、进度、选集和连播，结束投屏后回到手机 |
| 本机预约（Beta） | 未登录时可预约待上线作品，在「我的预约」中查看排期、取消预约或开启上线提醒 |
| 上新日历 | 查看真人短剧今日上新、漫剧和 AI 剧近 7 天上新，以及三个剧种近 14 天的新作；「即将上线」提供官网预约榜和我的预约 |
| 演员榜 | 在「榜单 → 演员榜」切换剧星榜和星光榜，分别查看演员人气和星光值。点演员可搜索其作品 |
| 竖屏播放 | 上划下一集、下划上一集，也可点左下角的「选集」跳转。使用「原始比例」播放竖屏视频时，保留完整画面，上下留白默认显示纯黑。可在播放设置中开启「竖屏视频模糊背景」或「竖屏默认隐藏状态栏」 |
| 横屏全屏 | 轻点画面，顶栏显示剧名、集数、时间和电量。点击剧名从左侧展开简介，点「查看详情」进入详情页，返回后继续观看。收藏、小窗、选集在顶栏右侧，选集从右侧半屏滑出。底部为时间、进度条与播放按钮，进度条上方不放其他内容，避免误触 |
| 播放控制 | 轻点显示或隐藏控件，双击任意位置暂停 / 继续；竖屏长按后左右滑动预览目标时间，松手跳转，横屏可在手势设置中开启或关闭直接横滑调进度；拖动底部进度条时画面实时更新，松手后保持原来的播放或暂停状态，支持缓冲进度显示和播放失败重试 |
| 选集与切集 | 当前集高亮，观看历史中播过的其他集显示为灰色，跳过的集数不标记。超过 30 集的剧在横竖屏选集面板中每 30 集分段，可点击区间快速定位。手动切集时保留上一帧，等待新画面时只显示加载图标 |
| 多季选集（Beta） | 手机和电视选集时会高亮当前季，可横向选择其他季继续播放。待上线的季支持预约，有排期时显示预计上线时间。无法确认季号时隐藏切季栏 |
| 横屏手势 | 默认在画面任一侧上滑切下一集、下滑切上一集。在「我的 → 软件设置 → 播放设置 → 横屏手势设置」中，可分别自定义两侧手势或关闭横滑调进度 |
| 亮度与音量 | 横屏播放时，点击左侧亮度或右侧音量按钮，拖动滑条调节。启用默认静音后，可在沉浸首页或播放器点击喇叭按钮临时开声，也可按音量加键。重新启动后仍按默认设置播放 |
| 同时播放 | 「我的 → 软件设置 → 播放设置」可开启「与其他应用同时播放」。默认关闭，实际效果取决于系统和其他应用的音频策略 |
| 倍速与解码兼容 | 遇到音画不同步，可在播放设置里将「倍速处理」从 Media3 改为系统 AudioTrack。视频解码可选自动、软解优先或硬解优先，重新打开视频生效。设备缺少对应解码器时会尝试其他可用解码器 |
| 系统播放器 | 手机和平板播放正片时，在「更多设置」切换到系统播放器，沿用本集进度、倍速、静音和暂停状态。切到后台暂停，退出、播放失败或切至下一集时恢复默认播放器 |
| 进度和状态 | 横竖屏进度条的已播放部分均为橙色，拖动时保持同色。播放设置中可开启「横屏常显时间和电量」，隐藏控件、清屏或锁定播放器后仍能在右上角查看 |
| 弹幕 | 支持官方表情与文字混排。默认将 3 秒内的相同弹幕合并为一条并显示次数，可在弹幕设置中关闭。底栏的弹幕开关在开启时显示橙色，关闭时显示白色。竖屏可从「更多 → 弹幕设置」调整显示样式和屏蔽词，横屏可点开关旁边的齿轮 |
| 播放快捷面板 | 竖屏进度条下方依次为选集、弹幕开关和倍速。弹幕和倍速按钮使用等宽等高的圆角背景，平板上整排按钮居中。点右上角「更多」进入弹幕设置或切换清晰度。横屏可在底栏直接切换弹幕设置、清晰度和倍速 |
| 画面比例 | 手机和平板可在「更多」中分别设置横屏和竖屏画面比例，切集和重启后也会保留。默认「原始比例」显示完整画面。「等比铺满」可能裁掉画面边缘。「拉伸填充」不裁切，但人物比例可能变化。升级后，原有设置用于横屏，竖屏默认使用「原始比例」 |
| 长按临时加速 | 播放中长按画面临时切换到 2×，当前倍速更高时保持原速，同时隐藏界面文字和按钮；竖屏长按后横滑会结束临时加速并预览进度。长按后下滑可锁定倍速，再次长按下滑解除。暂停和同剧切集保留锁定，退出播放后恢复原速度 |
| 清屏播放 | 播放中双指外拉只显示视频画面；轻点屏幕、双指内捏或返回键恢复 |
| 无级倍速 | 在 0.5× 到 3× 之间拖动调速，实时试听，松手保存。加减按钮每次微调 0.01×，也可一键选择 0.75×、1×、1.25×、1.5×、2× |
| 倍速弹窗 | 在「我的 → 软件设置 → 外观设置」选择悬浮玻璃卡（默认）、滚动刻度尺或单手竖滑。横竖屏共用所选样式，切换样式保留当前倍速 |
| 连播与预加载 | 可分别开关自动连播和下一集预加载，末集不循环。关闭自动连播后，仍可提前准备下一集供手动切换 |
| 离线缓存 | 在详情页或播放器「更多设置」中选集。新缓存默认保存在应用专用目录，相册不可见，卸载应用时会删除。可在「我的 → 软件设置 → 下载设置」改用公共下载目录或自选文件夹。原有文件和已加入队列的任务保留原位置 |
| 片单与续播 | 片单概览的「预约已上线」汇总已可观看的预约。片单合并展示本机与当前账号的收藏，同一部剧只显示一次。云端取消收藏失败时，可选择「仅从本机移除」。观看历史记录集数和集内位置 |
| 连载追更（实验性） | 验证账号后，可在详情和选集面板追更或取消追更单剧。点「本机已追更」可将旧记录逐部同步到红果账号。游客和合集仅在本机追更。片单批量移除只影响本机 |
| 账号收藏夹（实验性） | 在「片单 → 收藏」和账号云片单按云端自定义收藏夹筛选作品。空夹也会显示，未读全时标注可见数量。分组仅供查看，取消收藏请切回「全部收藏」 |
| 本机备份与恢复 | 在「我的 → 软件设置 → 存储设置」导出本机预约、收藏、游客观看历史、续播进度及常用设置。导入先预览，确认后只补充缺少的记录，可另选恢复常用设置。JSON 文件为明文，请妥善保管。备份不含登录信息、云端记录或下载视频 |
| 观看统计 | 在「我的」查看今日、本周、近 730 天的观看时长及连续观看天数。可在近 16 周热力图上按天查看。首页试看、全屏播放和电视模式均按实际观看时间计入，数据保存在本机，可在存储设置中单独清空 |
| 个人红果账号 | 官网网页登录、扫码与手机号验证码入口；官网和手机云账号验证分开，失败可复制脱敏诊断 |
| 账户片单 | 手机云账号通过验证后可读取收藏、最近 50 部历史及预约，待上线的预约显示预计上线日期 |
| 可选进度上报 | 云账号验证通过后可开启，默认关闭，按账号保存选择。电视端可在「我的 → 播放设置」或 Beta 版账号页切换 |
| 边播边缓存 | 对支持的片源按需下载与处理，不兼容时回退完整缓存播放 |
| 应用内更新 | 手动 / 启动检查，支持直连、三条加速线路及自动切换 |
| 界面主题 | 暖白精修、沉浸暗场、内容卡片三套主题，各有独立的首页、发现、片单、详情与我的页面布局，点选即时生效；可在系统深色模式时自动使用沉浸暗场；底栏可选经典或液态玻璃 |



## 在线更新

打开「**我的 → 检查更新**」即可手动检查。开启启动检查后，每次重新启动应用会在后台检查一次，有兼容的新版本才弹窗；没有新版或检查失败时保持安静。普通前后台切换和旋转屏幕不会重复检查，手动检查不受启动开关限制。

发现新版后，点击「下载更新」才开始下载。下载完成会校验文件大小、SHA-256、包名、版本、最低系统要求与签名，再交给 Android 系统确认安装。首次更新可能需要允许本应用安装来自此来源的应用。

更新窗口可手动指定线路，选择保存在本机。自动模式依次尝试 GitHub 直连、`gh-proxy.com`、`ghfast.top` 和 `gh.monlor.com`。下载中断或取消后会保留已下载的部分，重试同一版本时，支持续传的线路会接着下载。安装包下载完成后仍会校验完整性和签名。

应用默认通过 `update.json` 检查正式版。手机版可在「我的 → 关于软件」开启「参与 Beta 版本更新」，同时检查预发行版。应用会提示 `versionCode` 更高且兼容当前系统的版本。关闭 Beta 更新后，已安装的 Beta 可在正式版的 `versionCode` 更高时覆盖升级。 [GitHub Releases](https://github.com/OOIUa/hongguo-android/releases) · [正式版更新清单](https://github.com/OOIUa/hongguo-android/releases/latest/download/update.json)

## 本机预约（Beta）

1. 未登录时，在「发现 → 上新日历 → 即将上线 → 官方预约榜」或详情页的「相关作品」点「本机预约」，确认后保存在当前设备。清除应用数据或卸载会删除这些记录。
2. 打开「我的 → 我的预约」或日历中的「我的预约」，可以查看排期、手动刷新或取消预约。登录后，列表合并显示本机和当前账号的预约，同一作品只显示一次。两边都有记录时可分别取消。本机预约不会自动上传，退出账号后依然保留。
3. 「上线提醒」默认关闭。开启并允许通知后，应用在打开时检查本机预约，确认有可播放分集后发送一次通知。点击通知进入「我的预约」。应用关闭时不会定时检查。预计日期可能有变，查不到对应正片时仍保留预约，之后可点「刷新排期」再试。

## 电视投屏（Beta）

1. 把手机和支持 DLNA 接收的电视接入同一局域网，在电视上开启 DLNA 投屏。电视端无需安装本应用。
2. 在手机或平板上打开剧集。竖屏点右上角「更多 → 电视投屏」，横屏点右上角投屏图标，再按名称和 IP 地址选择电视。从下载管理打开的剧集也可投屏。
3. 在遥控界面暂停、拖动进度或选择剧集。连播沿用播放设置，离线播放会跳过未下载的剧集。点「结束投屏」回到手机，按电视最后报告的进度和播放状态继续。

投屏期间手机负责提供视频，请保持应用在运行、手机与电视在同一网络。应用只在打开设备列表或重新搜索时发现设备，只向选中设备的 IP 提供当前集的临时地址，切集或结束后关闭。局域网传输使用 HTTP，请在信任的网络中选择自己的电视。

搜不到设备时，检查电视是否启用 DLNA、两端是否在同一 IPv4 网段，以及路由器是否开启访客隔离。只支持屏幕镜像或 Google Cast 的设备不适用。电视对视频格式、拖动定位和进度回报的支持不同，无法获取进度时可能无法准确续播或自动切集。


## 源码构建

### 环境准备

- JDK **17 或 21**。
- Android SDK **Platform 36**，通过 `ANDROID_HOME` 或本机 `local.properties` 中的 `sdk.dir` 指定 SDK 位置。
- 仓库已包含 **Gradle Wrapper**；首次构建需要联网下载 Gradle 与依赖。也可使用 Android Studio 打开项目。

```bash
git clone https://github.com/OOIUa/hongguo-android.git
cd hongguo-android
```

Windows / PowerShell：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Linux / macOS：

```bash
chmod +x gradlew
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

以上命令生成开发测试包 `app/build/outputs/apk/debug/app-debug.apk`。正式发布使用[发布指南](RELEASING.md)中的 Release 构建。

有 Android 设备或模拟器时，可运行设备测试：

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```

Linux / macOS 使用 `./gradlew` 执行同一任务。联网用例会访问真实上游内容并下载视频，可用性与耗时取决于网络和内容源。

> 当前发布包沿用既有测试签名。自行构建时自动生成的其他测试密钥无法覆盖现有安装。发布须保留同一密钥并核对 [公开证书指纹](release-signing.sha256)；构建发布资产、对应源码和更新清单的步骤见 [发布指南](RELEASING.md)。

### 项目结构

```text
app/src/
├── main/
│   ├── java/com/hongguo/android/  # Compose 界面、播放、收藏历史与在线更新
│   ├── java/com/hongguo/api/      # Java 请求、签名与媒体处理核心
│   └── assets/                   # 上游参数与许可证通知
├── test/                         # JVM 回归测试
└── androidTest/                  # Android 设备与播放验证
scripts/prepare-release.ps1       # 发布资产生成脚本
```

### 验证范围

[验证记录](VALIDATION.md) 包含构建、静态检查、模拟器回归及覆盖更新的数据保留记录。实体手机、Android 8–15 设备及全部编码 / MP4 布局尚未全面验证，账号功能的实际登录与同步结果需由本人核对。

## 常见问题

**怎么切换界面主题？**

打开「我的」，点右上角齿轮或「设置」，进入「主题样式」即可切换，选择即时生效并会记住。三套主题的页面布局不同：暖白精修为经典布局，沉浸暗场首页可上下滑动刷剧，内容卡片以热度榜和瀑布流为主。主题选择只在首次打开 0.7.4 时出现一次，选“暂不选择”会保留当前主题。播放页始终为深色，三套主题共用。

**更新下载失败怎么办？**

在更新窗口切换线路重试，或从本文的 APK 下载链接手动覆盖安装。保留旧版应用数据，避免先卸载。

**如何反馈问题？**

请在 [Issues](https://github.com/OOIUa/hongguo-android/issues) 提供应用版本、Android 版本、手机型号、复现步骤与错误截图。播放问题可补充剧名和集数，方便定位。

## 来源与许可证

本 Android 应用按 **GPL-3.0-only** 分发。协议与媒体核心参考 [sunnysky123/hongguo-web](https://github.com/sunnysky123/hongguo-web)，其中部分实现注明来自 [jackotom/hongguo-drama](https://github.com/jackotom/hongguo-drama)；保留原有来源注释及 MIT / GPL 通知。

完整条款、来源版本与改动说明见 [LICENSE](LICENSE) 和 [第三方通知](THIRD_PARTY_NOTICES.md)。发布 APK 时应同时提供该版本对应的完整源码与构建文件。

## Star History

<a href="https://www.star-history.com/#OOIUa/hongguo-android&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=OOIUa/hongguo-android&type=Date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=OOIUa/hongguo-android&type=Date" />
    <img alt="Star History Chart" src="https://api.star-history.com/svg?repos=OOIUa/hongguo-android&type=Date" />
  </picture>
</a>
