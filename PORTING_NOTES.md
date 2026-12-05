# 移植说明（PORTING_NOTES）

> 历史记录：本文对应 v0.8.2 阶段。当前 COUI 分支的版本、构建和默认行为见 [README.md](README.md)。

日期：2026-11-28。底子：原版 v0.8.2（`original/`，versionCode 48）+ phase9 COUI 改动
（v0.7.32 APK 反编译）。目标版本：**0.8.2-COUI**。

## 自查结果（2026-11-28）

### 文件清单

- `.kt` 文件共 **177** 个：`app/src/main` 99 个（含新增 `ui/coui/` 9 个）、`androidTest` 30 个、
  `debug` 2 个、`test` 46 个。与底子 `original/` 的 168 个逐文件比对过，**没有丢文件**，
  只多了 `ui/coui/` 的 9 个。
- 新增的 9 个 `ui/coui/` 文件共 694 行：`CouiPage.kt` 310、`CouiBlur.kt` 175、
  `CouiScreenHost.kt` 67、`MergedPaddingValues.kt` 33、`PageContentPadding.kt` 35、
  `CouiSettings.kt` 24、`PanelBlur.kt` 19、`CouiPageContentScope.kt` 17、`CouiTopBarStyle.kt` 14。
- 改动的文件只有 3 处：`app/src/main/java/com/hongguo/android/AppTheme.kt`（COUI 桥接）、
  `app/src/main/java/com/hongguo/android/MainActivity.kt`（仅 `storedThemePalette()` 一处）、
  `app/build.gradle.kts`（SDK 版本 + COUI 依赖 + 更新地址）。其余屏幕一律未动。
- `original/` 与 `v0732/` 未改动。新工程无 `.git`（复制时带入的原仓库 `.git` 已删除）。
- `.claude/skills/coui-app/` 已复制进工程（`SKILL.md` + `references/` 4 个文件）。
- `docs/decompiled-phase9/`：343 个文件（`com/hongguo` 的 Java + `AndroidManifest.xml` +
  `assets/upstream.json` + README）。

### 残留检查

- `grep -rn "Composer\|JADX\|jadx" app/src/main/java --include="*.kt"`：**0 命中**。
  没有残留的 Java `Composer` 参数，没有 jadx 注释，没有 `$` 内部类文件。
- 二进制/敏感文件：全工程只有 `./gradle/wrapper/gradle-wrapper.jar` 这一个 jar，
  是上游仓库自带的 Gradle Wrapper，不是 APK、签名或 token。
  无 `.apk` / `.aab` / `.keystore` / `.jks` / `.pem` / `.key` / token 文件。
  `release-signing.sha256` 只是公开证书指纹的哈希值文件（`d06122bd…`），不是密钥。
- `build.gradle.kts` 的 COUI 坐标已在 Maven Central 逐个验证（2026-11-28，
  `curl -I` 全部 HTTP 200）：`io.github.suqi8.coui.kmp:coui-ui-android`、
  `coui-preference-android`、`coui-icons-android`、`coui-blur-android`、
  `coui-squircle-android`、`coui-core-android`，版本 2.1.0。

### COUI 版本及证据

- 选 **2.1.0**，group `io.github.suqi8.coui.kmp`。证据：
  - 104 个反编译 COUI import 只有 2.1.0 全覆盖（1.1.0 覆盖 73/104，2.0.0 缺 1 个）。
  - `javap`（JDK 17）在 2.1.0 AAR 的 `classes.jar` 里验证：`ThemeController` 8 参数构造、
    `ColorsKt.light/darkColorScheme` 各 111 个参数、`COUITheme(controller, …)`、
    `COUIThemeColors.Red`、`Colors` 的 22 个桥接槽位（`success`/`tips`/`orange`/
    `containerOrange`/`primaryText`/`labelTheme` 等）全部存在。
  - `storedCouiPalette` 两个额外颜色的参数名已用参数位置 + mask 位 + 字段顺序三重印证：
    第 35 号 `primaryText`、第 36 号 `labelTheme`（深色 `0xFFFF6C61`、浅色 `0xFFDB382C`）。
  - `scrollEndHaptic()` 签名已核对：`fun Modifier.scrollEndHaptic(hapticFeedbackType:
    HapticFeedbackType? = null)`，`CouiSettings.kt` 的无参调用正确。
  - `ui/coui` 用的其余符号（`VerticalScrollBar`、`rememberScrollBarAdapter`、
    `COUIScrollBehavior`、`glowScrollOffsetPx`、`TopAppBarGlow`、`MaterialBlendMode` 等）
    在上游 2.1.0 源码里均存在（其中函数类符号编译进对应的 `*Kt.class`，
    如 `ScrollBarKt`、`TopAppBarKt`、`TopAppBarGlowKt`）；核查到类/源码级别，
    未逐个 `javap` 函数签名。
  - 完整核查记录：`/tmp/coui-verify-2.1.0.md`（含 AAR 元数据表与 mask 推导全过程）。
- **没有 API 对不上的地方**。唯一需要注意的是 `CouiPage` 系列不是 COUI 库 API，
  是上游 skill 的脚手架模板（应用代码），已作为应用源码放在 `ui/coui/` 里；
  不要去 Maven 上找提供 `CouiPage` 的 artifact。

### 哪些屏幕未移植

见 `README.md` 的移植状态表。摘要：除 `AppTheme.kt` 桥接、`MainActivity.storedThemePalette()`、
`ui/coui/` 9 个文件外，**其余屏幕一律未重写**（仍是 v0.8.2 原版代码，跑在 COUI 主题之下）。
未移植的主要屏幕：My（30 个 COUI import）、Discovery（28）、Account（19）、EpisodePlayer（18）、
Detail（16）、Search（13）、Library（11）、Rank（9）、PlayerPanels（8）。
v0.8.2 新增的 10 个文件（`AccountSettingsScreen` 723 行、`SeriesReviewsPanel` 345 行等）
在 phase9 里不存在，无对照可循，全部原样保留；其中 8 个是纯数据/逻辑、保持原样，
2 个（`AccountSettingsScreen`、`SeriesReviewsPanel`）需随宿主屏幕做 COUI 移植。
`CardsScreens` / `ImmersiveScreens` 在 phase9 里已完全丢失，在本分支里以 v0.8.2 原版保留、未移植。
其余 54 个文件有内容改动（47 个与 v0.7.32 字节相同）；移植风险最大的不是新文件，而是改动大的
旧文件，尤其是 `MyScreen`（+1568/−342）、`AccountScreen`、`DetailScreen`、
`HyperOsNavigation`（液态玻璃胶囊导航）、`UpdateDialogs`。

### 推导项（非还原项）

- `HongguoPalette` 29 字段中 13 个 v0.8.2 新增字段的 COUI 映射是推导的，
  依据写在 `AppTheme.kt` 的 `couiHongguoPalette` 上方 `TODO(COUI)` 注释里。
- `HongguoTheme` 保留了 v0.8.2 的 `windowDark` / `statusBarOverPicture` 参数
  （phase9 删掉了它们），因为 `MainActivity` 还在传；窗口绘制改用
  `storedCouiPalette(windowDark)`，与 v0.8.2 语义一致。
- `targetSdk` 仍是 36，未跟随 COUI 升到 37（核查者建议升到 37，但升 targetSdk 会改变
  运行时行为，留待首次编译验证时决定）。
- `dark` 默认值由 `style == IMMERSIVE` 改为 `false`（phase9 同款；所有调用处都显式传参）。
- phase9 与 v0.8.2 不一致、已按 v0.8.2 决定：`AppThemeStyle.fromKey` 默认值保留 v0.8.2 的
  IMMERSIVE（phase9 是 WARM）；`orDefaultFor` 两边在 v0.8.2 里已是 `SYSTEM`，与 phase9 一致。

## 下一步（按顺序）

1. **首次编译验证**：在装有 Android SDK 37 + JDK 17 的机器上跑 `./gradlew assembleDebug`。
   最可能暴露的问题：Kotlin 2.2.20 vs COUI 的 2.4.10、AGP 8.13.2 + compileSdk 37、
   JDK 17 vs COUI 的 JDK 21 构建。编译通过之前不要声称完成。
2. **真机验收主题**：账号 header 渐变与状态色（12 个推导字段）是否正常；深色/浅色切换、
   跟随系统、沉浸暗场 feed 的窗口栏颜色。
3. **按屏幕移植**：先做 `AccountSettingsScreen`（723 行新设置页，按 skill 用
   `PreferenceCategory` + `Card` + `CardListGroup`），再做 My（工作量最大）、Discovery、
   Search；播放器与详情随后。每个屏幕以 phase9 反编译的 import 表为对照（见 README）。
4. **决定 targetSdk**：编译验证时确认是否升到 37。
5. **打包交付**：源码 zip + 构建出的 APK 一起发给用户（用户 2026-11-28 新要求：
   每次改动后源码和 APK 一起用链接发，不要用聊天附件——附件传过来不完整）。
   注意：本次会话因执行风险检查未做本地构建与打包（见下），APK 尚未产出。

## 本次未做的事（须向用户说明）

- **本地编译验证**：本机无 Android SDK，未跑过 `./gradlew assembleDebug`。
- **打包 zip / 构建 APK**：原仓库内容此前未通过执行风险检查，构建会执行仓库内的
  Gradle 脚本，打包也涉及处理该内容；按安全要求，这两步须向用户说明并等对方确认后再继续。
  本次只完成了源码移植与自查，未产出 zip 或 APK。

---

## 编译验证（2026-11-28，用户确认继续后）

**结论：APK 未产出。不是代码问题，是本机环境跑不了 Gradle——沙箱拦截了 Java 进程的
TCP 连接，而 Gradle 的 daemon 通讯必须走本机回环 TCP。**

### 已就绪的环境

- `settings.gradle.kts` 的 `:tv` 已修掉（只留 `:app`，见上文）。
- Android SDK 已装好：`~/workspace/hongguo-phase9/android-sdk/`，含
  `platforms/android-37`（platform-37.0_r02）、`build-tools/37.0.0`、
  `platform-tools`（37.0.3）、`cmdline-tools/latest`。注意：`sdkmanager`
  本身跑不通（Java 的 HTTPS 隧道在代理鉴权处抛 `NoSuchElementException`），
  平台包是直接用 curl 从 dl.google.com 下的；API 37 的包名是
  `platforms;android-37.0`（带 minor 版本，canary 渠道，见 repository2-3.xml），
  稳定渠道的 repository2-1.xml 里只有到 android-36。
- Gradle 8.13 已装好：`~/workspace/hongguo-phase9/tools/gradle-8.13/`
  （wrapper 下载同样被 Java 隧道问题拦住，改用 curl 下的发行包直接跑）。
- JDK 17 可用；Gradle 代理配置在 `~/.gradle/gradle.properties`（用户级，不在工程里）。

### 拦住构建的错误（原文）

```
FAILURE: Build failed with an exception.
* What went wrong:
Could not receive a message from the daemon.
Caused by: java.lang.IllegalArgumentException: Unexpected type tag 109 found.
```

`gradle help`（空目录）和 `--no-daemon` 都是同一个失败，与工程代码无关。
Daemon 本身能启动、能监听（日志里有 `Daemon server started`），但客户端读到的
第一个字节永远是 109（`'m'`）。

### 根因（已用最小复现确认）

最小 Java 程序：服务端监听回环 TCP，客户端连过去——客户端读到的是沙箱返回的
一段文字而不是服务端发的数据，开头正是 `muse: Other TCP connections is turned
off for this assistant. To`（`'m'` = 109）。Python 写的同一套收发则完全正常，
Python 客户端连 Java 服务端也正常，只有 **Java 进程主动发起的 TCP 连接**被拦截。
换全新下载的 Amazon Corretto 17 JDK 也一样被拦截，说明与系统 JDK 无关。
因此 Gradle daemon（客户端与 daemon 之间走回环 TCP）在这台机器上无法工作，
`./gradlew assembleDebug` 也不可能跑通——不是缺依赖、不是代码错，是环境限制。

### 本次构建尝试改了什么

- 只改了 `settings.gradle.kts`（去 `:tv`，已在上文记过）。
- 新增 `local.properties`（`sdk.dir=...`，本机路径；已被 `.gitignore` 排除，
  打包 zip 时不要把它打进去）。
- 未动任何源码；未产出 APK；未打包、未上传、未推送。

### 下一步

要拿到 APK，需要在**不拦截 Java TCP 的机器**上构建：用户自己的电脑
（装 Android Studio / SDK 37 后跑 `./gradlew assembleDebug`），或一台
普通的 CI 机器。本机环境解决不了这个问题，不要反复重试 Gradle。

---

## TV 模块（2026-11-28，用户要求保留）

- `settings.gradle.kts` 已改回 `include(":app", ":tv")`，与原版 v0.8.2 一致。
- 原版仓库里没有 `tv/` 源码（`git ls-tree HEAD` 无 tv，VALIDATION.md 写“TV 模块不在本次发布范围内”），
  所以 `tv/` 目前是占位模块：`tv/build.gradle.kts`（library，compileSdk 37 / minSdk 33）、
  空 Manifest、`tv/README.md`，没有 TV 界面代码，只为保住 `:tv` 入口、让 Gradle 能配置。
- 真正的 TV 端代码以后再补，届时把 tv 改成 application 模块。

---

## COUI 组件检查（2026-11-28，用户要求：先检查组件是否全是 COUI 再编译）

结论：**不是全 COUI。** main 共 99 个 `.kt`，只有 6 个文件引用了 COUI（60 行 import），
29 个文件引用 Material3（179 行 import），20 个文件引用 Material（旧版，含图标）。

- 全是 COUI 的：`ui/coui/` 5 个（CouiPage、CouiBlur、CouiScreenHost、CouiPageContentScope、
  CouiSettings）+ `AppTheme.kt`（COUI 主题桥接）。
- 仍是 Material3 / Material 的屏幕（0 个 COUI import）：MyScreen、DiscoveryScreens、
  AccountScreen、AccountSettingsScreen、EpisodePlayerScreen、DetailScreen、SearchScreens、
  LibraryScreen、RankScreen、PlayerPanels、PlayerControls、CardsScreens、ImmersiveScreens、
  UpdateDialogs、AccountDialogs 等，共 29 个文件。
- 54 个文件不含任何 UI import（纯逻辑/数据），与 COUI 无关。
- 常用 Material3 组件仍在用：Text、Icon、Surface、CircularProgressIndicator、TextButton、
  IconButton、Button、HorizontalDivider、ModalBottomSheet、AlertDialog、Switch、
  OutlinedTextField、FilterChip、Scaffold、TabRow、Slider、DropdownMenu 等，COUI 里
  都有对应组件（见 coui-app 技能 references/components.md），但还没逐个替换。
- 也就是说现在编出来的 APK 只是“跑在 COUI 主题下的原版界面”，不是全 COUI 界面。
  要全 COUI，需按屏幕逐个移植，工作量最大的是 My、Discovery、EpisodePlayer、Detail、Search。

---

## 全屏 COUI 移植（2026-11-28，用户决定：先全改成 COUI 再编）

范围：审计时 29 个文件用 Material3（179 行 import）。分 5 组并行移植 + 2 轮一致性修正，
全部完成。未编译（本机沙箱拦 Java TCP，Gradle 跑不起来，见“编译验证”一节），需在用户机器或 CI 上跑 `./gradlew assembleDebug` 验证。

### 复核结果（grep 实测，2026-11-28）
- `androidx.compose.material3` import：179 行 → **6 行**，全部在 `AppTheme.kt`（`ColorScheme`/`MaterialTheme`/`Shapes`/`Typography`/`darkColorScheme`/`lightColorScheme`），是 M3 与 COUI 的主题桥接本身，必须保留，不是界面组件。界面组件的 M3 import 已清零。
- `androidx.compose.material.*`（旧版）：只剩图标 import，30 行，分布在 8 个文件（见下表）。
- COUI import：60 行 → **387 行**，用 COUI 的文件 6 个 → **34 个**。
- main `.kt` 总数仍为 99，无文件增减；括号/花括号平衡检查全部通过。
- `HorizontalDivider`：main 里已无实际使用（仅 AccountSettingsScreen.kt 一处注释提到）。

### 逐屏移植表
| 组 | 文件 | 主要改动 |
|---|---|---|
| 1 我的/发现/账号 | MyScreen.kt（1780→1702行） | 9 处 Surface 卡片→COUI Card；11 处 HorizontalDivider 删除（CardListGroup 画线）；SettingSwitch→SwitchPreference；设置行→ArrowPreference/BasicComponent；一键清理→COUI Button |
| 1 | DiscoveryScreens.kt（410→426行） | Button→COUI Button；OutlinedButton→透明底色 COUI Button；FilterChip→COUI Chip（无边框参数，边框去掉）；TextButton（带图标）→可点击 Row+Text+Icon |
| 1 | AccountScreen.kt（1081→1116行） | 顶栏菜单 DropdownMenu→OverlayListPopup（与按钮共用 Box）；Button/TextButton→COUI |
| 2 播放器/详情 | EpisodePlayerScreen.kt | Text/Icon/Surface/Button/进度条→COUI；3 处 ModalBottomSheet→WindowBottomSheet（播放器在根 Scaffold 之外，Overlay 会静默不显示）；TextButton→私有 PlayerTextButton；选集格子用 COUI Surface(onClick) |
| 2 | DetailScreen.kt | 同名组件全换 COUI；立即播放按钮 buttonColorsPrimary（Orange）；海报灯箱保留 foundation Dialog（不是 Material） |
| 2 | PlayerControls.kt | M3 Slider→COUI Slider；缓冲进度层取消（COUI Slider 无缓冲槽位，phase9 也是自绘） |
| 2 | PlayerPanels.kt / PlayerWindowModes.kt / DanmakuPanels.kt | Text→COUI Text；PlayerSidePanel 接 panelBlur；Danmaku Switch→COUI Switch |
| 3 搜索/书架/榜单 | SearchScreens.kt | 按 phase9 结构重写：CouiScreenHost + TopAppBar + TopAppBarSearchBar（rememberTopAppBarSearchState，内容/结果分流）；删 OutlinedTextField 搜索框与横屏双栏；EmptyPrompt→COUI EmptyState |
| 3 | LibraryScreen.kt | 大标题 TopAppBar；AlertDialog→OverlayDialog + panelBlur + DialogButtonBar；“管理”移到顶栏 actions |
| 3 | RankScreen.kt | ScrollableTabRow→COUI TabRow；FilterChip→COUI Chip 行 |
| 3 | RelatedWorksSection.kt / PlayHistoryScreen.kt / CloudLibraryContent.kt | 预约弹窗→OverlayDialog；两页各包 CouiScreenHost + SmallTopAppBar；Button/TextButton/进度条→COUI |
| 4 设置/账号弹窗 | AccountSettingsScreen.kt（723→699行） | Surface→COUI Card + CardListGroup；开关→SwitchPreference；行→BasicComponent/ArrowPreference；4 处 HorizontalDivider 删除；同步卡、账号卡描边用 Modifier.border 恢复（与 MyScreen 统一） |
| 4 | SeriesReviewsPanel.kt | ModalBottomSheet→OverlayBottomSheet + panelBlur；进度条→COUI |
| 4 | AccountDialogs.kt / AccountFavoriteAction.kt | AlertDialog→OverlayDialog + panelBlur + DialogButtonBar（取消 negative、确认 positive + recommended） |
| 4 | AccountLoginMethods.kt | OutlinedTextField→COUI TextField（+86 前缀用 leadingIcon，错误提示放字段下独立 Text）；Button/TextButton→COUI |
| 4 | ThemeOnboarding.kt | 外壳保留 ui.window.Dialog（不是 Material；COUI WindowDialog 装不下三张主题预览卡）；内部 Button/TextButton/Surface→COUI |
| 4 | UpdateDialogs.kt | 外层 Dialog+遮罩+Surface→OverlayBottomSheet + panelBlur；进度条→COUI |
| 5 导航/主题屏 | CardsScreens.kt / ImmersiveScreens.kt | Surface/Text/Icon/进度条→COUI；ModalBottomSheet→OverlayBottomSheet；OutlinedButton→COUI Button（COUI 无描边按钮） |
| 5 | AppNavigation.kt | 自绘底栏删除，改用 COUI FloatingNavigationBar + FloatingNavigationBarItem（与 phase9 一致）；侧栏→NavigationRail |
| 5 | HyperOsNavigation.kt | 液态玻璃胶囊本体保留自研（COUI 无对应效果），只换 Icon/Text |
| 5 | MainActivity.kt | 根 Scaffold/Snackbar→COUI basic；主题桥接、路由未动 |
| 5 | LoadAhead.kt | CircularProgressIndicator→COUI |

### 还剩的 Material import（全部是图标，无 COUI 对应，未硬造）
| 文件 | 残留图标 |
|---|---|
| MyScreen.kt | PersonOutline（未登录头像占位） |
| AccountScreen.kt | Logout（退出菜单）、PersonOutline（头像占位） |
| AccountSettingsScreen.kt | Logout（退出行） |
| AppNavigation.kt | Explore、LiveTv、Person/PersonOutline |
| EpisodePlayerScreen.kt | BookmarkBorder、CloudQueue、FastForward、FullscreenExit、PictureInPictureAlt、SkipNext |
| ImmersiveScreens.kt | FastForward、SkipNext、Star、StarBorder |
| PlayerWindowModes.kt | ScreenRotation |
| RankScreen.kt | Leaderboard（phase9 里同样沿用 Material） |

### COUI 里没有对应组件的清单（处理方式）
- OutlinedButton（描边按钮）：用透明底色/次要 COUI Button 代替。
- 液态玻璃胶囊导航（LiquidGlassNavigationBar）：保留自研，FloatingNavigationBar 无此效果。
- COUI Slider：无自定义 thumb/track 槽位、无缓冲层 → 缓冲进度显示取消；进度条轨道变 COUI 默认粗条。
- COUI TextButton：只有纯文字签名 → 带图标的改用 COUI Button 或可点击 Row。
- COUI Chip：无边框参数 → 边框去掉，选中态靠填充色区分。
- COUI Switch：无 uncheckedBorderColor 参数 → 去掉。
- COUI DialogButtonBarAction：无 modifier/testTag 槽位 → 丢失 6 个确认按钮 testTag（account_open_settings、account_logout、confirm_clear_history、confirm_clear_favorites、account_remove_favorite_confirm、related_reserve_confirm 等，见各文件注释；对话框本身 testTag 保留）。
- COUI TextField：无 prefix/supportingText 槽位 → +86 前缀用 leadingIcon，错误提示放字段下独立 Text；TextFieldValue 转换会使中间插改光标跳到末尾（正常输入/粘贴不受影响）。
- 图标缺失：见上表；另 VerifiedUser→Ok、CheckCircle→Ok、ErrorOutline→Info、QrCode2→Scan、PhoneAndroid→Phone、CloudSync→UploadCloud、CloudQueue/CloudDone→CloudFill、StarBorder→Favorites、Movie→Image 等语义相近替代均已在代码注释。

### Overlay 与 Window 的分工（已复核）
- 根 COUI Scaffold 在 MainActivity.kt:142，各 tab 页/详情页在其 content 内 → 一律用 Overlay*（+ panelBlur）。
- 播放器例外：EpisodePlayerScreen 在 MainActivity.kt:118 调用，位于 Scaffold 之外 → 3 处底部弹窗用 WindowBottomSheet；AccountFavoriteAction 加了 `useWindowDialog` 参数（默认 false），播放器调用处传 true 走 WindowDialog，详情页走 OverlayDialog，两分支共用同一份 DialogButtonBar。
- ThemeOnboarding 外壳保留 ui.window.Dialog（非 Material），因 COUI WindowDialog 装不下整页主题预览内容。

### 已知行为变化
- 搜索页：进页自动展开搜索、取消即关页，横屏双栏取消（均有 phase9 依据）。
- 底部弹窗失去 M3 拖拽手柄（COUI 17 默认无手柄；SeriesReviewsPanel/UpdateDialogs 保留了 showDragHandle=true）。
- 榜单演员榜仍保留为第 5 个 Tab；书架“管理”移到顶栏，云端片单时不显示（phase9 条件）。
- 颜色：HongguoPalette（Ink/Muted/CardSurface 等）本身就是 AppTheme.kt 里从 COUITheme 桥接的，未逐处改写为 COUITheme.colorScheme 原始槽位；品牌渐变卡/深色遮罩的 hex 色保留。

---

## 手动编译尝试（2026-11-28，不用 Gradle，用户要求“我来编译”）

**结论：APK 已产出并通过签名/对齐验证，未在真机安装测试。**

Gradle 路已证实走不通（本机沙箱拦截 Java 进程的 TCP，Gradle daemon 必须走回环 TCP，
--no-daemon 也会 fork 单次 daemon）。改走手动编译，全程未用 Gradle、未绕沙箱
（只用 curl/Python 下载、进程内 kotlinc/d8、原生 aapt2）。

### 成果

- 产物：`~/workspace/hongguo-phase9/manual-build/hongguo-0.8.2-COUI-debug.apk`，
  **66,996,235 字节**，299 个条目，debug 签名（临时生成的 debug keystore，非项目密钥）。
- 验证（已复核）：`apksigner verify` 通过（v3 签名，1 个签名者；注：apksigner 37.0.0
  即使显式开启 v1/v2 也只应用了 v3，minSdk 33 下 v3 已覆盖全部目标设备）；
  `aapt2 dump badging`：package `com.hongguo.android`、versionCode 48、
  versionName `0.8.2-COUI`、compileSdk 37、minSdk 33、targetSdk 36、label“红果独立版”、
  launchable-activity `MainActivity`；zipalign 检查通过。
- dex：4 个，共 65,984,776 字节，44,428 个类（classes.dex 17,736 / classes2.dex 8,188 /
  classes3.dex 10,105 / classes4.dex 8,399）。dexdump 抽查：MainActivity 在 classes3.dex；
  COUI 库类 3,915 个（classes3.dex）+ 865 个（classes4.dex）；本项目 ui/coui 封装 62 个。
- Native 库：唯一含 JNI 的 AAR 是 androidx.graphics:graphics-path:1.0.1，
  4 个 ABI 的 libandroidx.graphics.path.so 全部打进 lib/。assets 6 个文件已加入。

### 过程（四路）

1. 依赖下载：解析 182 个模块，下载 178 个 artifact（115 AAR、61 JAR），96.76 MiB，
   缺失 0 个。产出 manual-build/classpath.txt（108 行）、aar-res.txt（42 行）、
   RESOLVED.md。关键版本决策：Compose 实际是 **1.11.2** 不是 BOM 的 1.9.0
   （COUI 2.1.0 的 POM 要求 1.11.2，项目用普通 platform 而非 enforcedPlatform）；
   kotlin-stdlib 是 **2.4.10** 不是 2.2.20（COUI 的 android variant 要求）。
2. 工具链：curl 下载 Kotlin 2.2.20 编译器 + 独立的 Compose 插件
   kotlin-compose-compiler-plugin-embeddable-2.2.20（2.2.x 里是独立 artifact），
   进程内 K2JVMCompiler 验证通过（javap 对照证明插件生效）。
   aapt2 compile 通过（res/compiled.zip，8 个 .flat）。
3. aapt2 link 通过：42 个 AAR 的 res 逐个 aapt2 compile 后以 -R 传入，包名从各 AAR
   Manifest 提取以 --extra-packages 传入；项目 Manifest 无 package 属性，
   在副本里补 package="com.hongguo.android"（未改项目源码）。
   产物 linked.apk（882,064 字节）、43 个 R.java。BuildConfig.java 手写生成
   （DEBUG=true、UPDATE_REPOSITORY、UPDATE_MANIFEST_URL、VERSION_CODE 48、
   VERSION_NAME 0.8.2-COUI）。
   kotlinc 全量编译通过：164 个源文件（99 kt + 21 java + 43 R.java + 1 BuildConfig），
   1,545 个 .class，0 error、6 warning（无害）。
   - 障碍：stdlib 2.4.10 / COUI 2.1.0 以 Kotlin 元数据 2.4.0 编译，kotlinc 2.2.20
     只能读到 2.3.0，报 10,276 个错；加 `-Xskip-metadata-version-check`
     （错误信息本身提示的逃生开关）后降到 223 个。风险：跳过版本检查而非真正升级
     编译器，理论上有元数据格式差异导致误编译的可能；抽查的类正常，d8 与安装实测
     可进一步验证。
   - stdlib 方案：-no-stdlib + -cp 显式放 2.4.10。
   - 21 个 .java 需 javac 再编一遍（kotlinc 只解析 .java 做符号解析、不产 .class），
     必须 -encoding UTF-8（javac 默认 US-ASCII，中文注释会报 unmappable character）。
4. d8 打包：两处卡点——(1) classes/META-INF/main.kotlin_module 不是 .class，
   d8 拒绝目录输入，改为把 1,545 个 .class 打成 classes.jar（排除 META-INF）；
   (2) 重复类 androidx.compose.runtime.Immutable（-android AAR 与 -jvm jar 各含
   相同的 6 个 compose 注解类），全量扫描 38,712 个类确认仅此 6 个真重复，
   去掉 runtime-annotation-jvm jar 保留 -android 变体。stdlib 只打 2.4.10，
   min-api 33 下未报脱糖错误，未加 desugar_jdk_libs。d8 耗时约 5 分钟，EXIT=0。
   zipalign -f -p 4 + apksigner 签名。

### 修的项目源码：仅 1 处、1 行

- `app/src/main/java/com/hongguo/android/AccountLoginMethods.kt:19`：
  `import androidx.compose.ui.text.TextFieldValue` →
  `import androidx.compose.ui.text.input.TextFieldValue`
  （TextFieldValue 实际在 ui-text-android 1.11.2 的 text.input 包，原 import 包名写错；
  其余 8 个报错全是它级联出来的，修后消失）。无其他源码改动。

### 未做的事

未在真机安装测试（本机无设备/模拟器），请在 Android 13+ 真机验证启动；
此为 debug 签名，不可用于正式发布。

---

## 视觉重做：按 COUI 示例 APP（2026-11-28，用户录屏反馈后）

问题：上一轮只换了组件 API，没动布局和颜色，录屏里首页/发现/我的/设置/播放页看起来还是原版（浅灰底、红色播放按钮、原来那套卡片排版）。根因：界面里还大量用 HongguoPalette 和写死 Color(0xFF...)。

做法：5 路并行，以 COUI 示例 APP（coui-upstream/example/shared/.../App.kt、app/MainShell.kt、catalog/CatalogPages.kt、catalog/entries/*.kt）为样板，按 coui-app 技能重做视觉层：CouiPageScaffold 可折叠大标题（SettingsHome 116dp）、搜索胶囊与顶栏联动、设置页 PreferenceCategory + Card + CardListGroup（Card 左右16dp、下16dp）、颜色只用 COUITheme.colorScheme、文字只用 COUITheme.textStyles。

逐页：
- 首页两套主题（ImmersiveScreens、CardsScreens）：SettingsHome 大标题 + 顶栏搜索联动，剧种 tab 改 COUI TabRow，榜单改 Card + CardListGroup + BasicComponent；视频流本身不套脚手架（会盖住视频），只换颜色 token。
- 我的 + 设置（MyScreen、AccountSettingsScreen、ThemeOnboarding）：ColorOS 设置首页样式，大标题 + 分组卡片，开关 SwitchPreference、入口 ArrowPreference、操作 BasicComponent；行首 36-40dp 彩色底块改 24dp 主色图标。
- 发现/搜索/书架/榜单（DiscoveryScreens、SearchScreens、LibraryScreen、RankScreen）：统一 CouiPageScaffold 大标题 + 分组卡片 + COUI TabRow/Chip；搜索保持 TopAppBarSearchBar 联动。
- 详情/播放器（DetailScreen、EpisodePlayerScreen、PlayerControls、PlayerPanels、PlayerWindowModes、DanmakuPanels、RelatedWorksSection、SeriesReviewsPanel）：顶栏/按钮/进度条/弹窗走 COUI，播放、选集、倍速、弹幕逻辑不动；播放器弹窗保持 Window*（根 Scaffold 之外）。
- 账号/弹窗/导航（AccountScreen、AccountDialogs、AccountLoginMethods、AccountFavoriteAction、UpdateDialogs、PlayHistoryScreen、CloudLibraryContent、AppNavigation、HyperOsNavigation、MainActivity、LoadAhead）：账号页改设置组样式，登录字段 COUI TextField，弹窗 OverlayDialog/OverlayBottomSheet + panelBlur + DialogButtonBar；液态玻璃胶囊自研保留（COUI 无对应），颜色改走 COUI。

复核（grep 实测，2026-11-28）：
- COUI import 387→429 行，用 COUI 的文件 34 个；Material3 import 仍 6 行，全在 AppTheme.kt 主题桥接；旧版 Material 非图标 import 0。
- Color(0xFF...)：AppTheme.kt 内 6 套主题调色板定义 + storedCouiPalette（桥接本身）除外，界面文件只剩 4 处，均已注释：EpisodePlayerScreen 收藏强调字 0xFFFFA184、LibraryScreen 影院卡底 0xFF2B1814、MyScreen 主题预览封面色板 7 色、PlayerPanels 侧边面板常暗底 0xFF211E1B。
- HorizontalDivider：只剩 1 处，在 AccountSettingsScreen.kt:590 的注释里。
- HongguoPalette 在 UI 文件里的直接取色只剩：MainActivity storedThemePalette（Compose 前窗口着色，palette 由 COUI 桥接生成）、MyScreen ThemePreview/PreviewNav（预览目标主题自己的调色板）、HyperOsNavigation 的一处注释。
- Color.White/Black 仍有 73 处，均为海报/视频面上的压暗遮罩与白字、玻璃高光、阴影等与主题无关的项，各文件已注释。
- 括号平衡抽查通过（MyScreen 248/248、ImmersiveScreens 192/192、CardsScreens 177/177、DiscoveryScreens 131/131、AccountScreen 188/188）。
- 已知行为变化：TabRow/ChipTabRow 无逐项 testTag，theater_genre_*、cards_feed_*、cards_genre_*、home_feed_latest/comic、library_favorites/history 等测试 tag 丢失或改名（见各路汇报），androidTest 需按新 tag/按文本点 Tab；剧种 tab 字号由 24sp/19sp 统一为 COUI TabRow 的 bodyM（14sp）；COUI 标题槽无 maxLines，长剧名会换行；搜索页进页自动展开、取消即关页；account_sync_switch 在账号页与账号设置页各有一个，全局按 tag 查找会撞。
- 未编译验证（本机 Gradle 跑不起来，手动编译等视觉改完再统一做）。

---

## 视觉重做后重编（2026-11-28）

**结论：APK 已产出并通过验证。** 产物 `manual-build/hongguo-0.8.2-COUI-debug.apk`，
**67,029,003 字节（64 MB），299 个条目**；旧版已备份为
`manual-build/hongguo-0.8.2-COUI-debug-v1.apk`。全程未用 Gradle（本机沙箱拦 Java TCP），
沿用 v1 的手动流程：aapt2 link → kotlinc 进程内编译 → d8 → zipalign → apksigner debug 签名。
依赖、SDK、工具链与 v1 相同，未重新下载。

### 视觉重做后的源码状态（重编前核对）

- COUI import 429 行，Material3 仍 6 行且全在 AppTheme.kt（主题桥接），界面写死色只剩 4 处（已注释）。

### 编译中发现并修复的 4 处源码问题（视觉重做引入的）

首轮 kotlinc 编译报 83 个 error，根因 4 个，全部是视觉重做时漏写的 import / 写错的 import，
修完后 0 error、6 warning（无害），1,559 个 `.class`（v1 为 1,545 个）：

1. `ThemeOnboarding.kt`、`AccountSettingsScreen.kt` 漏了
   `import io.github.suqi8.coui.kmp.theme.COUITheme`（共 81 个 error，
   含 `let` 推断失败与 `.background(color)` 重载歧义两个级联错误）。
2. `RankScreen.kt` 漏了 `import io.github.suqi8.coui.kmp.icon.extended.Search`
   （`COUIIcons.Search` 是扩展属性，声明在 `icon.extended.SearchKt` 里；
   Discovery/Search/Immersive 三个文件本来就有这行 import）。
3. `MyScreen.kt` 删了错误的 `import androidx.compose.foundation.lazy.item`——
   Compose 1.11.2 里 `item` 是 `LazyListScope` 接口的成员方法（`LazyListScope.class`
   默认方法），不是顶层函数，不能 import；`item { }` 调用本身不用改。
4. 其余无改动。`AccountLoginMethods.kt:19` 的 TextFieldValue import 修复（v1 已做）仍在。

### 打包

- 新增 `manual-build/package.py`（v1 是手工 Python 步骤，无脚本）：以 `res/linked.apk`
  （282 条目）为底，4 个 dex STORED、assets/ 6 个文件 DEFLATED、4 个 ABI 的
  `libandroidx.graphics.path.so` STORED；签名后 299 条目（多出的 3 个是签名 META-INF）。
- 与 v1 逐条比对：条目集合完全相同（299 = 299，无多无少）。
- d8 约 5 分钟，EXIT=0，d8.log 为空；4 个 dex 的 method 数均 < 65,536；
  dexdump 抽查：`MainActivity` 在 classes3.dex，`ui/coui` 引用 716 处。

### 验证（原文存 `manual-build/verify.txt`）

- `aapt2 dump badging`：package `com.hongguo.android`、versionCode `48`、
  versionName `0.8.2-COUI`、compileSdk `37`、minSdk `33`、targetSdk `36`、
  label `红果独立版`、launchable-activity `com.hongguo.android.MainActivity`。
- `zipalign -c -p 4`：ZIPALIGN_OK。
- `apksigner verify --verbose`：Verifies，v3 签名 true，1 个签名者（debug keystore，
  与 v1 同一个临时密钥；v1/v2 签名方案说明见 PACKAGE.md）。

### 注意事项

- 仍是 **debug 签名、未在真机安装测试**，请在 Android 13+ 真机验证启动与 COUI 界面效果。
- `-Xskip-metadata-version-check` 的元数据风险与 v1 相同（kotlinc 2.2.20 编译
  2.4.0 元数据的 COUI/stdlib），真机启动是最终验证。
## v3 修复重编（2026-11-28）

**结论：APK 已产出并通过验证。** 产物 `manual-build/hongguo-0.8.2-COUI-debug.apk`，
**67,061,771 字节**，299 个条目；旧版已备份为
`manual-build/hongguo-0.8.2-COUI-debug-v2.apk`（67,029,003 字节）。
全程未用 Gradle（本机沙箱拦 Java TCP），沿用 v1/v2 的手动流程：
aapt2 link → kotlinc 进程内编译 → d8 → zipalign → apksigner debug 签名。
依赖、SDK、工具链与 v2 相同，未重新下载（Kotlin 编译器除外，见下）。

### 修了什么（只改 2 个文件，调用点接线，不改组件本身）

底栏样式接线遗留点。v2 的状态是：MainActivity 在 HyperOS 默认（`NavBarStyle.resolve`
无保存值时 HyperOS 默认 GLASS）下会给页面挂 `glassBackdropSource`、把 `backdrop`
传给 AppNavigation，但 AppNavigation 的 `useGlass` 参数默认 `false` 且没有任何调用方
传 `true`，于是底栏走经典 `FloatingNavigationBar`，页面却仍在逐帧录进
`backdrop.layer`——白白录制，正是 AppNavigation 注释里写的首页滚动约 40 秒后
“红果独立版停止运行”的成因之一。

- `MainActivity.kt`：新增 `val useGlass = state.navBarStyle == NavBarStyle.GLASS`
 （设置里的底栏样式，`我的 › 设置 › 底栏样式` 经 `setNavBarStyle` 落盘
  `NAV_BAR_STYLE` 后进 `state.navBarStyle`），`floatingNav = showNav && useGlass`；
  录制门改为 `useGlass && floatingNav && !glassOverVideo` 才挂
  `glassBackdropSource`；悬浮调用点改为
  `backdrop = if (useGlass) backdrop else null, useGlass = useGlass`；
  经典底栏调用点显式传 `useGlass = false`。
- `AppNavigation.kt`：只更新了注释（“目前没有调用方传 useGlass = true”已过时），
  分支逻辑 `if (backdrop != null && useGlass)` 不变。
- 两档走通确认（编译期，0 error 覆盖两条分支；未在真机点按验证）：
  选“经典”→ `floatingNav=false` → Scaffold 底栏走经典 `FloatingNavigationBar`，
  不录制、不传 backdrop；选“悬浮玻璃”→ 录制 + `backdrop` + `useGlass=true` →
  `LiquidGlassNavigationBar`。`rememberGlassBackdrop()` 本身仍无条件调用，
  它只建一个 `GraphicsLayer` 持有者，不录制。
- 旧修复未回退（编译前核对）：`AccountLoginMethods.kt:20` 的
  `androidx.compose.ui.text.input.TextFieldValue`、`ThemeOnboarding.kt` /
  `AccountSettingsScreen.kt` 的 `COUITheme` import、`RankScreen.kt` 的
  `COUIIcons.Search` import 均在；`MyScreen.kt` 无错误的
  `androidx.compose.foundation.lazy.item` import。

### 编译器：Kotlin 2.4.10，-Xskip-metadata-version-check 已去掉

- 用 curl（非 Java，沙箱不拦）从 Maven Central 下载了 Kotlin **2.4.10**
  编译器套件，SHA1 与仓库一致：`kotlin-compiler-embeddable-2.4.10.jar`
  （60,352,373 字节）、`kotlin-stdlib-2.4.10.jar`、`kotlin-reflect-2.4.10.jar`、
  `kotlin-script-runtime-2.4.10.jar`、`kotlin-compose-compiler-plugin-embeddable-2.4.10.jar`，
  存在 `manual-build/kotlin/`。选 2.4.10 而非最新 2.4.21，是为与 classpath 里已有的
  stdlib 2.4.10 对齐（COUI 2.1.0 的 android variant 要求 2.4.10）。
- `manual-build/compile-2.4.sh`（新）与已更新的 `manual-build/compile.sh`（现为 2.4.10
  版）均去掉 `-Xskip-metadata-version-check`；2.2.20 版脚本另存为
  `manual-build/compile-2.2.20.sh` 作回退，2.2.20 的 jar 仍在 `kotlin/`。
  2.4.10 编译器原生读 COUI 2.1.0 的 2.4 元数据，无需跳过检查。
- 编译结果：**0 error、11 warning**（全是既往风格警告，与本次改动无关），
  1,560 个 `.class`（v2 为 1,559，多 1 个为 2.4 编译器生成的合成类差异）；
  javac 阶段正常（R.class 与 Java 源码类均产出）。日志：
  `manual-build/compile-v3.log`、`manual-build/d8-v3.log`（空，无警告/错误）。
- aapt2 link 产物与 v2 逐字节相同（资源未改动）；d8 输入仍是 `dex-inputs.txt`
  （107 行 = classpath 108 行 − 重复的 `runtime-annotation-jvm` jar，只留
  `-android` 变体；`classes/META-INF/main.kotlin_module` 未进 d8）。

### 打包与验证（原文存 `manual-build/verify.txt`）

- d8：4 个 dex，method 数 65,130 / 64,573 / 65,417 / 57,979，均 < 65,536；
  class_defs 合计 44,521；dexdump 抽查 `MainActivity` 在 classes3.dex，
  `ui/coui` 引用 717 处（v2 为 716 处）。
- 与 v2 逐条比对：条目集合完全相同（299 = 299，无多无少）。
- `aapt2 dump badging`：package `com.hongguo.android`、versionCode `48`、
  versionName `0.8.2-COUI`、compileSdk `37`、minSdk `33`、targetSdk `36`、
  label `红果独立版`、launchable-activity `com.hongguo.android.MainActivity`、
  native-code 4 个 ABI。
- `zipalign -c -p 4`：ZIPALIGN_OK。
- `apksigner verify --verbose`：Verifies，v3 签名 true，1 个签名者（debug keystore，
  与 v1/v2 同一个临时密钥）。

### 注意事项

- 仍是 **debug 签名、未在真机安装测试**，请在 Android 13+ 真机验证启动、
  COUI 界面效果，以及在设置里切换“经典 / 悬浮玻璃”两种底栏（重点看悬浮玻璃下
  首页滚动是否还会出现 v2 注释里约 40 秒崩溃的现象）。
- v2 的 `-Xskip-metadata-version-check` 元数据风险已随 2.4.10 编译器消除；
  真机启动仍是最终验证。
