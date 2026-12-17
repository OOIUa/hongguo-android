# 多季选集（2026-12-18，本地测试）

- [#137](https://github.com/OOIUa/hongguo-android/issues/137) 在手机横竖屏播放器、详情页、追更选集、电视详情和电视播放器的选集面板中展示已知季数和当前季。已上线的季按各自进度播放，待上线的季可查看预计日期并预约。离线播放和投屏遥控器保持原有选集方式。
- 沿用「相关作品」接口。优先采用当前剧名中的明确季号，否则仅在其他季的编号能确定唯一空缺时推断当前季。排除同 IP、重复作品和无效季号。仅有一季或信息冲突时不显示切季栏。统计只包括已识别的季，包含待上线作品。
- 在 API 37 手机模拟器使用游客模式搜索《谁让这个文盲修仙的》，样本返回 9 季。在竖屏选集从第一季切到第二季，横屏选集从第二季切到第三季后仍处于全屏，重开选集确认第三季高亮、全 121 集。第九季显示「预计12月31日上线」，实际添加本机预约后取消并核对按钮恢复。未写入真实账号。
- 在 API 34 电视模拟器用遥控器从第一季（144 集）切到第二季（127 集），确认第二季第 1 集实际播放，重新打开选集高亮第二季。手机 10 项、电视 8 项设备测试通过，覆盖切季、预约、长剧分段、追更、遥控器焦点和单季回归。
- 本地联测版本 `0.9.4-beta.1`（65，包含同期账号修复）。Debug 和 Release 各 94 套、911 项 JVM 测试通过，无跳过。Lint 均为 0 错误、43 警告、2 提示。Release 签名与仓库记录一致，权限与上一测试包一致，在两台模拟器上覆盖安装后回读 SHA-256 均一致。

# 电视扫码登录恢复与进度同步（2026-12-18，本地测试）

- [#135](https://github.com/OOIUa/hongguo-android/issues/135) 修复冷启动读取加密账号失败时误入扫码页、验证后回写失败时卡在恢复中，以及扫码确认后保存失败仍显示旧二维码的问题。电视账号页的同步入口可用遥控器开关进度上报。新账号默认关闭，按账号保存选择。
- Android TV API 34 模拟器上，用独立目录、独立 Android Keystore 密钥和模拟扫码账号运行两轮跨进程测试。每轮通过 ADB 单独运行 `AccountColdStartTest` 的 `accountPhase=write` 和 `accountPhase=read`，中间强制停止应用。核对读写进程 PID 不同，账号资料、设备信息和已开启的同步选项一致，清除后读取为空。另有 4 项存储测试和 4 项电视界面测试通过，覆盖旧备份、密钥暂不可用、密文损坏、清除后重登、失效提示、手动重读和遥控器操作。
- API 37 临时手机模拟器上，账号、官网会话、「我的」和快捷入口共 10 项通过。首轮系统无响应弹窗影响窗口焦点，关闭弹窗后复测通过。最终 Release 在两个模拟器上覆盖安装并回读 SHA-256 一致。另在手机模拟器启动电视界面，确认未登录时「我的 → 播放设置 → 同步此后的观看进度」显示「需登录」并禁用。
- 本地版本 `0.9.4-beta.1`（65）。Debug 和 Release 各 94 套、906 项 JVM 测试全部通过，无跳过。两种构建 Lint 均为 0 错误、43 警告、2 提示。签名与仓库记录相符，权限与上一测试包一致。
- 扫码确认、断网重连、账号过期及云端读写使用模拟数据和测试接口验证。未用真实账号扫码，未在反馈者的小米 MiTV-MFTPO（Android 9）上复现。

# 未登录本机预约（2026-12-18，本地测试）

- [#102](https://github.com/OOIUa/hongguo-android/issues/102) 增加本机预约，入口包括预约榜和详情页「相关作品」。本机数据单独保存在应用私有目录。登录后「我的预约」按预约编号及作品编号合并展示，账号片单仍只展示当前账号记录。两端都有预约时分别取消，保留各自的原始编号。未增加游客云端写入，也不会自动上传本机预约。
- 本机预约新增后查询公开排期及正片编号。应用进入前台或打开预约页时，自动检查最多 12 条待上线记录，优先检查最久未查的作品，同时最多检查 2 部。正常结果间隔 4 小时，查询失败 5 分钟后可重试，预计上线时间到达时可提前复查。手动刷新检查全部待上线记录。只对已核实正片分集且首次变为已上线的本机预约发通知，需用户提前打开提醒并授权。应用关闭期间没有后台轮询。
- 使用本地版本参数 `0.9.4-beta.1`（65），Debug 和 Release 各 94 套 JVM 测试共 896 项通过，无跳过。覆盖排期变更、同名异剧、编号映射、预告片过滤、离线重试、预约合并、刷新中取消和提醒去重。两种构建 Lint 均为 0 错误、43 警告、2 提示，未新增警告。
- API 37 临时模拟器 28 项设备测试全部通过，涵盖「我的」入口、相关作品本机预约读写、三种主题的取消确认、通知发送与撤销、权限拒绝、日历、追剧和账号页面。另验证电视模式下的预约入口、返回以及通知路由。
- 最终 Release 测试包签名和权限清单与前一测试包一致，覆盖安装后回读 SHA-256 一致。未登录时从实际官方预约榜添加 1 部作品，强制结束应用后从「我的 → 我的预约」仍能看到，取消后列表恢复为空。正片上线和账号合并通过测试数据验证，未等待实际剧集发布，也未向真实账号写入预约。

# 电视投屏（2026-12-17 至 18 日，本地测试）

- 使用本地版本参数 `0.9.4-beta.1`（65）。Debug 和 Release 各 92 套 JVM 测试、870 项通过，无跳过。两种构建 Lint 均为 0 个错误、43 个警告和 2 项提示，与本次改动前一致。不可调试 Release 测试包沿用原证书，未新增权限，真机覆盖安装后 SHA-256 一致，冷启动成功，登录状态保留。
- [#118](https://github.com/OOIUa/hongguo-android/issues/118) 在手机和平板播放器中增加 DLNA 投屏。用户打开设备列表才搜索，选择电视后才提供当前剧集。使用现有网络、播放前台服务和通知权限，保留应用原来的明文流量设置。
- 新增 19 项 JVM 测试。使用本地回环模拟电视核对 SSDP 应答和设备描述解析、AVTransport 命令与状态、单段 HTTP Range、并发读取、文件和设备隔离、切集顺序、定时暂停、连接中断及其他投屏接管。
- API 37 模拟器上 8 个测试类共 30 项通过，涵盖投屏界面、下载剧集投屏、渐进媒体、离线播放、横竖屏控制和后台连播。下载用例实际通过 HTTP 读取测试 MP4，进入后台后模拟电视播完当前集，确认自动切集、旧地址失效、断开后手机从电视进度继续播放。渐进用例从视频中段读取 96 KiB，投屏结束后原会话仍能读取，释放全部引用后缓存已清理。
- OPPO PCGM00（Android 11）通过 ADB 测试时，搜索进度消失会使设备行移动，有误选风险。修正后从首台设备出现起预留列表高度，将搜索提示与重新搜索按钮放在相同高度的底栏。新增界面测试核对第二台设备出现、搜索结束时弹窗和原有设备行位置不变。
- 修正后用已登录的真机，通过同一局域网连接 Mac 上的 DLNA 测试接收端。两集在线剧集的文件头及中段 HTTP Range 均返回 206，AVFoundation 从每集起始和中段各解出一帧 1920×1080 画面。暂停、跳转、恢复、下一集及选集通过。熄屏期间接收端仍收到进度查询。暂停在 42 秒后结束投屏，重新投屏从 42 秒起播。关闭接收端后，手机回到本机暂停页。
- 接收端模拟播放时钟，视频按实际数据抽帧验证。实体电视的持续播放、音画同步、遥控器交互和不同厂商的格式兼容性仍需单独验证。

# 下载管理删除共享剧集（2026-12-17，本地测试）

- [#133](https://github.com/OOIUa/hongguo-android/issues/133) 在 API 33、37 模拟器上用本地 MP4 样本复现。默认下载目录下的剧集子目录含 `.nomedia` 时，MediaStore 返回 `external_primary/file/<id>`。原代码只接受 `external_primary/downloads/<id>`，旧记录在更换默认目录后仍报权限错误。尚未在反馈者的设备上确认触发条件。
- 两套系统的对照实验均验证了修复。普通目录、含 `.nomedia` 的目录及同一记录的等价 Files 地址均能删除，回读确认记录与文件一起消失。文件名、目录、提供方、存储卷或查询参数不匹配时均保留文件和记录。
- 合入后在 API 37 模拟器上用普通目录、含 `.nomedia` 的目录各运行一次 `OfflineDownloadManagerTest`，每轮 5 项通过。覆盖旧记录重载、拒绝删除不匹配的文件、批量删除错误提示和重试成功后清除旧提示。未操作用户的下载文件。

# 首页单列推荐流与跨刷新去重（2026-12-17，本地测试）

- [#123](https://github.com/OOIUa/hongguo-android/issues/123) 对照官方 Android 7.4.9.32 的单列频道。推荐、真人剧和漫剧的 `tab_type` 依次为 16、39、36。真人剧和漫剧按当前频道选择含视频的续页单元，跳过无视频的头部。首屏或续页不可用、连续三批没有新作品时，尝试原热度列表或漫剧榜单。切换来源时保留本轮作品，从备用源的起始位置开始翻页。
- 三个频道按账号和游客独立记录最近 540 部作品。服务端过滤使用推荐分组 ID、原始过滤记录和实际可见卡片的近期分组。真人剧和漫剧随下一次列表请求带上曝光信息，不额外发送曝光统计请求。推荐原有曝光上报改为仅对可见卡片触发。真人剧、漫剧只持久化作品 ID。540 部为本应用的本地窗口。
- 匿名直读单列接口，真人剧、漫剧各 4 轮，每轮 1 次首屏加 5 次续页。两者各返回 132 张卡，按作品 ID 分别重复 17 次、14 次。31 次重复均更换了推荐分组。样本来自不同请求，不能据此推断某个过滤字段的独立效果。
- 最终代码在空目录下匿名交替测试三个频道的 ViewModel。每频道共 4 轮，每轮 1 次初始加载或刷新加 5 次续页，共 72 批。按追加的卡片统计，推荐 170 部、真人剧 150 部、漫剧 150 部，频道内续页和跨刷新作品 ID 重复均为 0，均未切换备用源。这里统计应用交付数量，一批可能对应多次接口请求。
- API 37 arm64 匿名模拟器上 6 项回归通过。覆盖 `HomeChannelRefreshTest` 的首屏、手动刷新、切回频道、重建 Application 和 ViewModel，以及真人剧续页、备用漫剧榜单续页、推荐历史恢复、启动首卡和三套主题的频道切换。另测三套主题各加载 15 张卡，沉浸、卡片、暖白分别记录本屏 1、7、10 张可见卡片，预加载卡片未提前计入曝光。未使用个人账号。
- Debug 和 Release 各 89 套 JVM 测试，851 项全部通过，无跳过。Android Lint 两种构建各报告 0 个错误、43 个警告和 2 项提示。测试包括跨频道与账号隔离、同剧换组、异剧同组、过滤请求过长、整页重复、备用源游标、请求取消和超过 540 部后的同轮去重。
- 本地使用版本参数 `0.9.4-beta.1`（65）构建不可调试 Release 测试包，原安装证书验证通过，模拟器回读 APK 的 SHA-256 与构建产物一致。沉浸首页进入三个频道后分别连续刷新两次，每个频道的三次首屏剧名都不同。强制结束应用后再进入真人剧和漫剧，首部作品分别与重启前三次不同。
- Android 11 真机登录后用 ADB 检查暖白精修首页。三个频道交替加载 4 轮，每轮各取 28 张卡，再连续手动刷新两次，每次取首屏 4 张。各频道的 120 张卡内均未发现相同剧名。推荐与真人剧有 2 个相同剧名，与漫剧有 23 个，真人剧和漫剧之间没有重名。频道之间允许重复。真机按界面完整剧名比对，未读取作品 ID。

# 0.9.3 / versionCode 64（2026-12-16）

- 使用 `-PuseDistributionSigning=true :app:assembleRelease` 构建。正式包不可调试，清单和 DEX 均不含调试专用的播放及账号测试入口。证书与 `release-signing.sha256` 和 0.9.3-beta.7 一致，权限未增加。最低 API 26，目标 API 36。打包脚本拒绝了可调试的对照包。
- 安装包为 12,914,494 字节，SHA-256 为 `7124a4099cdedaaafa42c35f55e3980cb266024271d8731fd1f505b6e2ecf653`。内置批量播放资源和许可说明与源码一致。
- 在 API 37 arm64 模拟器中从 0.9.3-beta.7（63）覆盖升级，首次安装时间不变。回读已安装 APK 与本次发布包的 SHA-256 相同。冷启动后从首页打开《灵葫仙缘：凡夫问道》第 1 集，画面正常推进，暂停和续播通过。未验证真机、个人账号或已有收藏及历史数据迁移。
- Debug 和 Release 各运行 87 套 JVM 测试，均为 828 项通过，0 项跳过。两种构建的 Android Lint 各报告 0 个错误、43 个警告、2 项提示。以下另列发布前测试包的取源对照和实播结果。

## 上游批量 TAB_V5 播放验证

- Android 9 及以上使用禁用联网的本地 WebView 执行 [hongguo-drama v9.9.2 的批量请求构造模块](scripts/upstream-tab/README.md)。`TAB_V5` 仍在取源顺序的第六位。Android 8.x 或本地构造器不可用时保留原生构造方式。上游请求一旦发出，便不会再用原生构造器重发该请求。
- API 37 arm64 模拟器独立测试包使用同一匿名会话单独测试该线路。《铁血信使》第 1 集返回播放信息耗时 1,291 毫秒，画面为 1080×1920，共渲染 214 帧。《万妖图录传第九季》第 46 集耗时 492 毫秒，画面为 1920×1080，共渲染 220 帧。两集均直接取源，Media3 首帧、拖动、暂停后续播均通过。
- 另用带脱敏线路标记的临时测试包，按正常取源顺序播放《铁血信使》第 1、2 集。两集均命中上游 `TAB_V5`，均为 1080p，拖动和暂停后续播通过。未使用电脑代取、个人账号或实体手机。
- 随后在可见模拟器中从应用搜索页打开《铁血信使》第 1 集。预览包曾出现一次无响应，重新打开后首次选集遇到官网备用线路返回空信息。点击“重新播放”后日志显示 `Resolved TAB_V5`，画面正常推进并可暂停。未定位首次失败的具体原因，单线实测结果不代表每次冷启动都能成功。
- 复测使用 `LivePlaybackV5Test`。单线用 `upstreamTabOnlyRenders` 和 `-e upstreamTabProbe --live`，正常顺序用 `nativePlaybackOnPublicOpeningEpisodes` 和 `-e playbackLiveProbe true`。
- Debug 应用和设备测试包构建成功，87 套 JVM 测试共 828 项通过。`upstreamTabBuildsOffline` 和 `node scripts/upstream-tab/verify.cjs` 通过。两端资源可复现构建，生成文件逐字节相同。

## 分集 preload 对照测试

- 在 API 37 arm64 模拟器上，用独立测试包对比 `17e206c` 与本次改动。两版都通过 `SINGLE_V5` 取得《铁血信使》第 1、2 集及《万妖图录传第九季》第 46、47 集的 1080p 片源。Media3 均渲染首帧，拖动和暂停后续播通过。没有复现原播放故障。
- 单独请求 `PRELOAD_V5` 时，《铁血信使》第 1 集和《万妖图录传第九季》第 46 集都在取播放信息时收到空响应，未进入解码。此次没有实网样本由 preload 恢复播放。未使用个人账号或实体手机。
- 复测使用 `LivePlaybackV5Test` 的 `nativePlaybackOnPublicOpeningEpisodes`、`issue40ReportedEpisodeAndNext` 和 `preloadOnlyRenders`。实网测试需传 `-e playbackLiveProbe true`。单独验证 preload 时另传 `-e preloadLiveProbe true -e preloadEpisodeId 7696085244503411774`，第 46 集改用 `7663320678182947865`。
- Debug 应用和设备测试包构建成功。86 套 JVM 测试共 818 项通过。模拟响应覆盖单集为空后 preload 命中、继续回退、错集、明确拒绝、限流及取消。

# 0.9.3-beta.7 / versionCode 63（2026-12-16）

- 应用与设备测试 APK 构建成功。86 套 JVM 测试共 812 项全部通过。Android Lint 报告 0 个错误、44 个警告和 2 项提示。
- 发布 APK 与先前测试包逐字节一致，大小为 18,800,239 字节，SHA-256 为 `9800017fdd72e90b834dfcf2fcd3abc79d05df98bd08de2483f902e4d356ea24`。包名为 `com.hongguo.android`，最低 API 为 26，签名证书与仓库记录一致，没有新增录音或音频设置权限。
- 在 API 37 arm64 模拟器中从 0.9.3-beta.6（62）覆盖升级，首次安装时间不变，冷启动成功。含 1 部收藏和 2 条历史的测试片单文件逐字节一致，第 3 集 32.1 秒和第 4 集 64.2 秒的续播位置均保留。
- 发布前在 API 37 模拟器补测 29 项，全部通过，覆盖安装包校验、启动更新检查、自动连播、倍速与弹幕面板、主题选择、片单、账号页面和渐进播放。安装校验时临时允许测试应用请求安装，随后恢复默认权限。
- [#125](https://github.com/OOIUa/hongguo-android/issues/125) 和 [#120](https://github.com/OOIUa/hongguo-android/issues/120) 的对照实验使用 0.9.2、0.9.3-beta.5 和 0.9.3-beta.6 源码的临时诊断构建。Android 14、16 和 API 37 模拟器使用不同音调的 H.264/AAC 片段，覆盖预加载开关、不同采样率和倍速。79 次正常自动切集没有自然触发持续失声。每集取 0.4 到 3 秒之间的波形，共 1,945 个采样点均有输出。
- 在 Android 14 的 0.9.2 和 Android 16 的 Beta 5 上，自动进入第二集后单独暂停复用的 AudioTrack。Media3 仍报告播放，音频播放头停住，波形归零，随后进度也停住。手动暂停并继续后输出恢复。Beta 6 的故障回归测试等待 7 秒仍未恢复。这个受控故障能说明复用音轨的恢复缺口，原机随机失声的触发原因尚未确认。
- 修复后只在输出流切换后的 3 秒内检查复用的音轨。音频渲染器仍处于启动状态且音轨连续暂停至少 200 毫秒时，尝试恢复一次。两次故障注入后分别约 351 毫秒和 335 毫秒采到第二集音调。用户主动暂停后保持暂停，手动恢复后播放头继续前进。Android 14 和 16 另完成 27 次正常自动切集，666 个采样点均有输出。波形采集仅用于临时诊断构建。
- [#121](https://github.com/OOIUa/hongguo-android/issues/121) 移除两项旧模糊算法单元测试，改用设备测试比对三种倍速面板外的像素，检查 0.5× 与 3× 边界和 0.01× 步进。横竖屏检查倍速、清晰度和弹幕设置直接切换、弹幕状态同步及点画面收起。
- 同一份测试 APK 在 Android 14 模拟器通过 44 项定向测试，在 Android 16 模拟器通过 36 项。两台模拟器各另通过一次线上剧集的暂停调速、进度拖动、滑动切集、自动连播和选集流程。线上流程检查播放器状态与画面，音频输出测量使用上面的本地片段。未使用小米平板 6 或反馈者的原机。
- Android 14 首次按顺序回归时，转屏后截图的蓝白条纹边缘有 1 级色值差，像素比对失败。保存两帧核对后，仅在条纹边缘允许 1 级舍入差，条纹内部仍精确比较。原顺序重跑全部通过，应用 APK 未变。

# 0.9.3-beta.6 / versionCode 62（2026-12-15）

- 应用与设备测试 APK 构建成功。86 套 JVM 测试共 814 项全部通过。Android Lint 报告 0 个错误、45 个警告和 2 项提示。
- APK 为 18,816,623 字节，SHA-256 为 `abcc695d2f7b7796c9d015a1800519af5ad0aa35f68dce54f89bb65794386621`。包名为 `com.hongguo.android`，最低 API 为 26，签名证书与仓库记录一致。
- 在 API 37 arm64 只读模拟器中，从 0.9.3-beta.5（61）覆盖升级到最终 APK，首次安装时间不变，新版冷启动成功。含 1 部收藏和 2 条历史的测试片单文件逐字节一致，第 3 集 32.1 秒和第 4 集 64.2 秒的续播位置均保留。
- 共 77 项定向设备测试通过。首轮 68 项中有 2 项因缺少安装权限跳过，在模拟器临时开启权限后，安装校验组 7 项全部通过，随后恢复默认权限。另补测 9 项，均通过。
- 验证了三种倍速弹窗与外观设置持久化、电视端遥控器调速、首页画幅与回滑对齐、横屏评论与详情返回、发现页「AI 剧」动效、国际区号输入和更新检查。使用线上剧集验证暂停调速、进度拖动、上下滑切集、选集与自动连播，使用受控片源验证提前出画和跳至未缓存位置续播。
- 最终 APK 的覆盖升级与设备回归均在模拟器完成，未使用真实账号收发境外短信或验证登录后的同步。

# 0.9.3-beta.5 / versionCode 61（2026-12-14）

- 应用与设备测试 APK 构建成功。84 套 JVM 测试共 785 项全部通过。Android Lint 报告 0 个错误、44 个警告和 2 项提示。
- APK 为 21,666,274 字节，SHA-256 为 `b7727225e9002002dea072f99112aa1afbeb27f826f04d2f7f541088ec9ebcf7`。包名为 `com.hongguo.android`，最低 API 为 26，签名证书与仓库记录一致。
- 在 API 37 arm64 只读模拟器中，从 0.9.3-beta.4（60）覆盖升级到最终 APK，前后均可冷启动，首次安装时间不变。含 1 部收藏和 5 条历史的片单文件逐字节一致，测试剧的第 3 集 32.1 秒和第 4 集 64.2 秒续播位置均保留。
- 竖屏切集测试发现后台播放状态同步可能跨线程访问播放器，改为在主线程同步。重新构建后，40 项定向设备测试通过 39 项，覆盖切集与后台连播、首页试看续播、画面比例、发现页横滑、片单追更、观看统计和更新安装校验。
- 另 1 项上新日历深色模式测试在 Compose 测试时钟测量网格时出现一次布局节点已分离异常。使用同一最终 APK 连续复跑 3 轮深浅色切换测试，每轮 3 项均通过。按原顺序连同前后相邻用例复测 12 项，全部通过。
- 本次使用模拟器与测试数据，未做真机、真实账号和线上片源回归。

# 0.9.3-beta.4 / versionCode 60（2026-12-12）

- 应用与设备测试 APK 构建成功。76 套 JVM 测试共 731 项全部通过。Android Lint 报告 0 个错误、45 个警告和 2 项提示。
- APK 为 18,478,872 字节，SHA-256 为 `df4593485f33dd34c53aab869ba09a07fe27ad2a5a97ed94faa77b0d7f50479c`。包名为 `com.hongguo.android`，最低 API 为 26，签名证书与仓库记录及 beta.3 一致。
- 在 API 37 arm64 只读模拟器上，从 0.9.3-beta.3（59）覆盖升级到 0.9.3-beta.4（60），首次安装时间不变。升级前后「我的」均显示测试用的 1 部收藏、2 条历史和第 3 集续播进度，冷启动后片单文件与升级前逐字节一致。
- 38 项定向设备测试首次通过 36 项。启动检查测试改为等待既有的 4 秒延迟，转场测试改为先确认首帧再推进动画。包含这两项的 13 项复测全部通过，应用 APK 哈希未改变。覆盖更新检查与安装校验、进度条实时预览、分段选集、切集保帧、首页续播、下载入口与页面转场、横竖屏切集、受控片源渐进播放。
- 本次使用模拟器和测试数据，未进行真机、真实账号及线上片源回归。

# 0.9.1 / versionCode 55（2026-12-06）

- 应用与设备测试 APK 构建成功。67 套 JVM 测试共 628 项全部通过。Android Lint 报告 0 个错误、52 个警告和 2 项提示。
- APK 为 29,744,724 字节，SHA-256 为 `e30527d12755dd88712172af68aa3f0d59a25e16a025eb04107f93fc8d8918d2`。包名为 `com.hongguo.android`，最低 API 为 26，签名证书与仓库记录一致。
- 在 API 37 arm64 模拟器上从 GitHub 正式版 0.9.0（54）覆盖安装并冷启动 0.9.1（55）成功。首次安装时间一致，包含一部本机收藏、两条历史及续播位置的片单文件在安装前后逐字节一致。
- 同一模拟器共运行 59 项定向设备测试，58 项通过。覆盖页面滑动过渡、列表封面、上新日历、横屏亮度和音量滑条、横屏手势切集、竖屏状态栏、「更多」进入弹幕设置、片单和更新入口。另有一项在线加速测试未通过，模拟器未能从加速线路 1 获取旧版公开清单。本次设备回归使用模拟器和本机访客数据。

# 0.8.7 / versionCode 53（2026-12-03）

- 应用与设备测试 APK 构建成功。63 套 JVM 测试共 595 项全部通过，含单剧、批量、空结果和搜索回归。Android Lint 报告 0 个错误、37 个警告和 2 项提示。
- APK 为 27,309,254 字节，SHA-256 为 `7eff64c03ca45b5633ebabd210844d74ead9a22813fa72a00974f7df84a3345a`。已核对包名、版本、最低 API 26，签名证书与仓库记录一致。
- 发布前用相同目录代码匿名实测 7 部剧。单剧《风口上的石斑》返回 58 集，批量查询另 6 部全部成功。各剧均有简介，分集数与总集数一致，集号连续且分集 ID 无重复。
- 在 API 37 模拟器上用 `7b01176` 实网验证《初见玫瑰》共 78 集，第 1 至 4 集均能起播。上下滑动切集、选集跳转和第 1 集片尾自动进入第 2 集均通过。核对了画面和进度，未逐集完整观看。
- 发布前另在 API 37 模拟器上运行 32 项播放器和手势测试，均通过。未在实体手机、电视上复测，未使用个人账号验证登录、云收藏或进度上报。

# 0.8.6 / versionCode 52（2026-12-02）

- 61 套 JVM 测试共 584 项全部通过。Android Lint 报告 0 个错误、37 个警告和 1 项提示。API 37 arm64 模拟器的播放器控制、渐进播放和启动更新检查共 9 项设备测试通过。
- APK 大小为 27,276,482 字节，SHA-256 为 `fe2af142e8ff06161176b85a40dd911491e36bca878d93ea36f49f9d9e30b548`。包名、版本、最低 API 26 和原签名证书校验通过。从 0.8.5 覆盖安装后，两部本机收藏和主题偏好保留。
- 在该模拟器上匿名实测《我靠翻新系统变废为宝》第 31 集直开成功。将第 30 集和第 31 集分别拖到接近片尾，都能自动进入下一集。《危城新帝：加特林镇京师》第 1 集也能首次起播。均核对了正片画面和进度。本次未逐集完整观看，未验证实体手机、电视或个人账号。

# 0.8.5 / versionCode 51（2026-12-02）

- 应用与设备测试 APK 构建通过。60 套、567 项 JVM 测试通过。Android Lint 报告 0 个错误、37 个警告和 1 项提示。
- APK 大小为 27,276,486 字节，SHA-256 为 `e6acdccb50a293c4fd948a3e6f4cbf4e33c010f8d1afd085ee2603be29e69109`。已校验包名、版本、最低 API 26 和签名证书。
- API 37 arm64 模拟器用同签名正式版 0.8.4 建立测试数据，覆盖安装 0.8.5 后仍能读取收藏、历史、第 4 集 37.125 秒的进度及 720p 偏好。剧评界面 5 项测试通过。
- 0.8.5 实网验证《铁血信使》第 1、2 集均能以 1080p 起播、跳转及暂停续播。发布前同一播放实现测试《万妖图录传第九季》时，从第 45 集进入第 46 集可完整播放并切到第 47 集，但直接打开第 46 集仍多次收到空响应。此问题继续跟踪。未验证实体手机、电视及个人账号。

# 0.8.4 / versionCode 50（2026-12-01）

- 应用与设备测试 APK 构建成功。60 套 / 559 项 JVM 单元测试全部通过（含新增 `AppIconsTest`、`BackgroundUpdateFlowTest` 7 项与清晰度默认/回落单测）。Android Lint 报告 0 个错误、44 个警告和 1 项提示。
- 发布 APK 为 27,260,102 字节，SHA-256 为 `85ec217f93d91c4c305384af4d3b833dd415b6441ceaa91afb310482f0635d85`。`aapt` 核对包名 `com.hongguo.android`、版本名 0.8.4、versionCode 50、minSdk 26；`apksigner` 核验的证书指纹与 `release-signing.sha256` 一致。
- 在 Android API 37 arm64 模拟器上用 0.8.4（50）同签名覆盖安装旧版 0.8.3（49）成功，`StartupUpdateWiringTest`、`BackgroundUpdateUiTest`、`LiquidGlassOrientationTest` 设备测试全部通过，并实机截屏核对液态玻璃导航栏像素级遮罩变色、圆润图标体系与详情页相关作品预约胶囊样式。

# 0.8.3 / versionCode 49（2026-11-28）

- 应用与设备测试 APK 构建成功。541 项 JVM 测试全部通过（含新增 `TvModeTest` 6 项）。Android Lint 报告 0 个错误（TV 源码及 Manifest 新增改动 0 项警告）。
- 发布 APK 为 27,145,410 字节，SHA-256 为 `0a912c1503854d82e8fa39c884cc6b2810de86424083a6bb9580b263e1e06c7b`。`aapt` 核对包名 `com.hongguo.android`、版本名 0.8.3、versionCode 49、minSdk 26，确认同时包含 `MainActivity`（`LAUNCHER`）与 `TvActivity`（`LEANBACK_LAUNCHER` + `tv_banner`），且 `touchscreen` 与 `leanback` 均声明为可选特性。`apksigner` 核验的证书指纹与 `release-signing.sha256` 一致。
- 合并前已在本地 Android TV 1080p（API 34 arm64）模拟器实测单包安装、`MainActivity` 自动跳转 `TvActivity`、首页第 1 集试看起播、遥控器焦点切换及 TV 在线更新弹窗。

# 0.8.2 / versionCode 48（2026-11-27）

- 应用与设备测试 APK 构建成功。535 项 JVM 测试全部通过。Android Lint 报告 0 个错误、36 个警告和 1 项提示。
- 发布 APK 为 26,888,837 字节，SHA-256 为 `05925a41e4a604094b92aecb1f6145376fb548d728bb8f9c7cf99af804cf451b`。`aapt` 核对包名 `com.hongguo.android`、版本名 0.8.2、versionCode 48、minSdk 26。`apksigner` 核验的证书指纹与 `release-signing.sha256` 一致。
- 在 Android API 37 arm64 模拟器上用正式 0.8.1（47）覆盖升级到 0.8.2（48）。两版均可冷启动，首次安装时间一致。升级前后包含 1 部收藏、8 条历史及续播位置的片单文件逐字节一致。
- 41 项定向设备测试全部通过，覆盖横竖屏玻璃导航与剧评、横屏锁定与旋转、切集缓冲、画中画设置、账号草稿旋转、收藏历史、渐进播放和更新包校验。渐进播放使用受控片源，账号测试使用测试数据。

# 0.8.1 / versionCode 47（2026-11-26）

本版包含官方弹幕增强（PR #16）、「我的账号」影院氛围通栏重构与登录精简、统一追剧与观看历史体验（含完播续看状态与账号隔离）、全站 7:10 完整海报，以及默认「沉浸暗场」主题与「跟随系统」明暗外观。TV 模块不在本次发布范围内。

- `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug` 全部通过：501 项 JVM 测试 0 失败，Android Lint 0 个错误、42 个警告和 1 项提示。
- 应用 APK 为 26,708,613 字节，SHA-256 为 `bbdcded4fc343b43cea2750fb2c16099030ae7aa0843feabf6960b306902f287`。`aapt` 核对包名 `com.hongguo.android`、versionCode 47、versionName 0.8.1、minSdk 26；`apksigner` 证书 SHA-256 与 `release-signing.sha256` 一致。
- Android API 37 arm64 模拟器安装 0.8.1 实测：`AccountUiFlowTest`、`ThemeOnboardingFlowTest`、`ThemeSettingsFlowTest`、`NavigationFlowTest`、`MyPageFlowTest`（10/10）及独立进程 `AccountWebsiteSessionDeviceTest`（1/1）全部通过；实机截图确认首次启动默认选中「沉浸暗场」并自适应系统浅色、账号登录页仅保留 Logo 与「登录红果账号」及手机验证码 / 扫码双登录方式。
- 未连接实体手机；本轮未做个人账号真实登录与云端同步验收。

# 0.8.0 / versionCode 46（2026-11-24）

本版包含 PR #19 的 App 级片源恢复，以及「我的 / 软件设置 / 账号设置 / 存储设置 / 关于软件」、底部抽屉在线更新弹窗、详情页完整竖版海报、追剧页海报墙重构和 2.5× / 3× 倍速。TV 模块不在本次发布范围内。

- `:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug` 全部通过：470 项 JVM 测试 0 失败，Android Lint 0 个错误、47 个警告和 1 项提示。
- 应用 APK 为 26,643,077 字节，SHA-256 为 `d4c4c29fb34cf2ac1d63588f8776585a053f2f3e431f8bce4a0d50c5e054058e`。`aapt` 核对包名 `com.hongguo.android`、versionCode 46、versionName 0.8.0、minSdk 26；`apksigner` 证书 SHA-256 与 `release-signing.sha256` 一致。
- Android API 37 arm64 模拟器从同签名旧版覆盖安装 0.8.0 成功，本机偏好、收藏与历史沿用。`LivePlaybackV5Test` 前两集真实生产流首帧、跳转与暂停续播通过；收尾时 `ProgressiveMedia.deleteTree` 与后台分片下载并发删除临时文件触发一次 `NoSuchFileException`，不影响播放，待后续修复。
- `MyPageFlowTest`、`ThemeSettingsFlowTest`、`AccountWebsiteSessionDeviceTest`、`LibraryFlowTest` 在模拟器通过。`UpdateSourceUiTest` 中加速线路 2 一次公网超时，其余线路通过。
- 未连接实体手机；本轮未做个人账号登录与云同步验收。

# 0.7.34 / versionCode 45（2026-11-23）

Android 同步 iOS 0.1.32 的官网访客播放回退。463 项 JVM 测试全部通过，Android Lint 报告 0 个错误、32 个警告和 1 项提示。应用与仪器测试 APK 均构建成功。应用 APK 为 27,690,683 字节，SHA-256 为 `36dde8aa4d233e481856b54dd50b3d835024ac428669cb5d3ac918af5e3f78de`，签名证书与既有发布指纹一致。

在 Android API 37 arm64 模拟器上，从应用准备分集的入口进入 ExoPlayer。测试在本地模拟原生接口的空响应和临时断线。官网分集页面、访客播放信息和视频 CDN 均使用真实网络。下面三集均收到首帧，连续播放超过 11 秒，并在跳至片尾后渲染了新画面。

| 剧集 | 分辨率 | 跳转后帧时间 / 总时长 |
| --- | --- | --- |
| 《铁血信使》第 1 集 | 360 × 640 | 122.366 / 125.140 秒 |
| 《铁血信使》第 2 集 | 360 × 640 | 110.866 / 113.667 秒 |
| 《灾荒之年，我能往返两界》第 1 集 | 640 × 360 | 184.560 / 187.329 秒 |

《分家住破屋，我赶山带妻女吃肉》第 31 集返回官网访客不可用。最终安装包的这四项设备测试均通过。

GitHub Latest 已发布 `v0.7.34`。通过 GitHub 直连、gh-proxy.com 和 ghfast.top 匿名下载应用内更新清单和完整 APK，三条线路均与发布文件逐字节一致。gh-proxy.com 首次检查仍返回 0.7.33 的清单，缓存刷新后复验通过。GitHub 上的对应源码 ZIP 和 SHA-256 校验文件也已核对。

# 0.7.32 / versionCode 43（2026-11-21）

本版新增官方弹幕（时间轴评论、渲染层与弹幕设置），并将取源默认路径切换为 video_tab 的 v5 无正文 GET，修复 2026-11-20 起取源接口变更导致的播放地址获取失败。两项改动分别同步自 jackotom/hongguo-drama 7.7 与 tsukiyo-zero/hongguoTV、jycao2/hongguoTV（均 GPL-3.0-only），`THIRD_PARTY_NOTICES.md` 已更新。

- 432 项 JVM 测试通过，0 失败，0 跳过，其中包含本轮新增的弹幕仓库与 emoji 字形套件；`:app:assembleDebug`、`:app:testDebugUnitTest`、`:app:lintDebug` 全部通过。
- 正式候选 APK 为 26,495,621 字节，SHA-256 为 `2348c62b1de20ef72fb3044a3ec8fc23f16e3c62d7d59b28753d87072c097fbe`。`aapt` 核对包名 `com.hongguo.android`、versionCode 43、versionName 0.7.32、minSdk 26；`apksigner` 证书 SHA-256 与 `release-signing.sha256` 一致。
- Android API 37 模拟器（4 核 / 4 GB）从同签名 0.7.31（42）覆盖安装 0.7.32（43），应用正常启动，已有偏好与数据沿用；进入播放器后取源成功，第 1 集播放推进至 00:47 / 01:40（倍速 1.5×），弹幕开关与设置面板（屏幕占比、字体大小、不透明度、文字效果、移动速度）均可打开调整；弹幕设置面板打开期间连续换集无崩溃。此前的合并验证构建曾在同一环境自动连播 18 集，全部取源成功。
- 官方弹幕的评论内容在该模拟器会话中未出现：弹幕层与设置已启用并随播放重绑，推测为该剧评论数据稀疏或评论接口对模拟器设备身份的网控冷却；弹幕仓库逻辑以 JVM 套件覆盖，未在真实账号数据面验收评论内容。
- 未连接实体手机；本轮未做个人账号登录与云同步验收。
- GitHub Latest 已发布 `v0.7.32`。通过 GitHub 直连、gh-proxy.com 和 ghfast.top 分别匿名下载稳定更新清单与完整 APK，三条线路的版本、大小与 SHA-256 均与发布资产相符（清单 `e437a6c50d2b5a11ea7c4e2a6befdc8bb125fff766d768a42f1189bd5d7e939d`，APK 26,495,621 字节、`2348c62b1de20ef72fb3044a3ec8fc23f16e3c62d7d59b28753d87072c097fbe`，清单 apkUrl 指向 v0.7.32 附件）。

# 0.7.31 / versionCode 42（2026-11-20）

首次播放和切集若遇到间歇性 HTTP 200 空正文，会在同一会话重查一次。针对读取播放信息的 GET 请求，单次请求和整集请求的剩余时间共同限制断线重试。客户端收到明确的退避要求后停止本次请求。

- 395 项 JVM 测试通过，0 失败，0 跳过。MockWebServer 在连续两集分别返回带 gzip 头的零字节正文，再返回当前集的压缩数据，两集均在同一会话恢复。另测了连接重置、非空损坏 gzip、取消和超时。Android Lint 为 0 错误。
- APK 和设备测试包构建通过。正式候选 APK 为 26,413,642 字节，SHA-256 为 `bc829da25e17464c480cfc02a37d6b05819cdc49296c11566f004e95c49175f2`，签名证书与 `release-signing.sha256` 一致。Android API 37 模拟器从 0.7.30（41）覆盖安装到 0.7.31（42），片单、本机设置和安装标识的三个已有偏好文件逐字节一致。
- 在正式候选 APK 上使用空白测试 Activity 承载应用的播放器界面，两集均先收到受控 HTTPS 空响应，再取得同集信息。第一集播放 7.062 秒、渲染 143 帧，通过上滑切到第二集，播放 7.085 秒、渲染 144 帧。两集使用自制测试视频。该用例、3 项渐进播放用例及 15 项手势和前后台用例共 19 项通过。未在实体机或线上 App 分集接口验收。
- GitHub Latest 已发布 `v0.7.31`。通过 GitHub 直连、gh-proxy.com 和 ghfast.top 分别匿名下载稳定更新清单与完整 APK，三条线路的版本、大小与 SHA-256 均与发布资产相符。官方线路首次下载发生 TLS 连接错误，重试后取得完整文件并通过校验。

# 0.7.29 / versionCode 40：播放空响应恢复（2026-11-16）

## 0.7.30 / versionCode 41：新版 v5 播放接口（2026-11-16）

- 移植 N3urda/hongguoTV `6672b55`（GPL-3.0-only）的纯 Kotlin v04.10.03 签名与 gzip mobile 模型接口；`device_level=1` 请求兼容视频档位，精确选择本集，兼容 flat / data.1004 映射。独立 `api/playback` 包不改变账号、目录与搜索签名；无原生签名 SDK、远程签名服务或账号 Cookie。
- 保留已成功匿名身份复用、有界空响应恢复、旧单集及兼容接口、20 秒请求启动预算、明确拒绝和取消保护。空响应文案改为原因未确认。
- 391 项 JVM 测试通过，包含上游 32 组独立 SDK 摘要、4 组载体向量、压缩体/签名一致性、双映射/错误分集/拒绝解析；Debug APK、测试 APK 构建及 lint 通过。
- Android 37 ARM64 模拟器实网：生产 `ProgressiveMedia.open` → 新模型接口 → 范围下载/解密 → Media3 渲染，验证问题剧前两集（7703065456646556696、7703065456650767384）及另一剧样本 7674087321058167832；三集均解出真实首帧、播放推进、跳到 15 秒后超过 18 秒、暂停并恢复到超过 19 秒，无播放器错误。最终版本 APK 的重复验收 1 项、0 失败，27.4 秒。
- 使用仅 Debug 的空 Activity 承载生产媒体组件；MainActivity 的自动化启动曾因持续绘制等待空闲超时，未计为通过。本轮未宣称完整业务 UI、真机或个人账号验收。
- 最终 APK 的证书 SHA-256 与 `release-signing.sha256` 一致，可沿用既有安装签名。日志 `/tmp/hongguo-v5-android-release-checks.log`、`/tmp/hongguo-v5-android-release-live.log`；线上发布及更新清单以 GitHub Release 为准。
- 发布完成：GitHub `v0.7.30`，APK 26,517,987 字节，SHA-256 `1ab5d364a798c4d42e011ed4a808dd3f9885ebaca356e326d49f3259c3f77146`。官方及两条国内加速线路的固定 latest 更新清单、完整 APK 均匿名下载并核对版本、大小和哈希通过；报告 `build/online-0.7.30-verification.json`。


安卓和 iOS 同步修复。本轮版本 0.7.29 / versionCode 40，沿用既有签名；包含此前预约提示修复。实际发布状态见 GitHub Release 与 update.json。

- 仅复用已成功返回可用轨道的匿名播放身份；单集接口空响应时先延迟 300ms 并换新身份，最多 5 次，然后按现有兼容路径继续。空响应清除相应旧身份，其他并发请求已经验证成功的身份不被旧失败清除或覆盖。
- HTTP 403/429 及已识别的登录/风控业务码停止后续取流；界面直接显示拒绝或连续空响应，避免误报“检查网络”。ByteVC2 与模型错误优先级保留。
- 注册前开始计算 20 秒请求启动预算，超过预算不再发起新尝试；每次 HTTP 请求仍有独立超时，不宣称把已发出的请求强行截断在 20 秒。取消恢复等待或旧请求时不继续注册、取流或发布成功缓存。
- JVM 回归覆盖身份复用、空响应优先恢复、次数上限、HTTP/业务拒绝、预算、取消、并发旧失败和界面错误文案。完整 385 项 JVM 测试、0 失败、0 跳过，APK 构建和 lint 通过，见 `/tmp/hongguo-playback-android-final.log`。
- 匿名实网使用本次编译的生产 Java 类，在 JDK 17 连续取流、完整下载解密两集，5,360,372 / 13,929,228 字节，第二集复用首集成功身份。两份解密 MP4 在 macOS AVFoundation 各解码 50 帧通过；这不是 Android 真机解码验收。
- 日志：`/tmp/hongguo-playback-android-live.log`、`/tmp/hongguo-playback-android-decode.log`。无个人账号或云写入；未做实体 Android 手机验收。
- 发版复核：0.7.29 / code 40 的 385 项 JVM 测试、APK 与仪器包构建、lint 通过（`/tmp/hongguo-android-0729-build.log`）。专用干净 Android 17 / API 37 模拟器上，渐进首帧与跳转、播放器进度控制、长按/滑动/前后台手势及三主题预约结果，共 24 项通过。沿原签名从 0.7.28 覆盖安装 0.7.29，测试收藏、历史与续播位置的 SharedPreferences 字节保持一致，新版 Activity 与回归运行后仍一致。日志 `/tmp/hongguo-android-0729-device-final.log`、`/tmp/hongguo-android-0729-upgrade.log`。首轮因 ADB 连接中断未完成，完整结果以最终重跑为准。

# 0.7.29 同步修复：Issue #7 预约结果提示与排查

验证日期：2026-11-14（Asia/Shanghai）。本轮随 0.7.29 发布；0.7.28 不包含此提示修复。

- 预约结果由应用主界面统一展示，包含作品名、结果及已有业务错误码，覆盖三种主题；离开详情页仍可查看。提示只保存在内存中，切换登录或退出时清理。旧提示的关闭回调不能清除较新的结果。
- 区分读取预约列表失败、写入被明确拒绝、写入已接受但回读失败。预约前读取被业务拒绝时不再误报“检查网络”，回读失败保留错误码；未确认时仍不显示预约成功、不自动重放写入。
- 预约确认绑定打开确认框时的账号；登录流程取消旧请求时同时清理预约 busy 状态，避免按钮持续显示“预约中”。
- 核对 `tsukiyo-zero/hongguoTV` 提交 `77a99f509b8a5c586bf6ef453147cf1003203970`：预约路径、item_id/item_type/op_type/subscribe_source 和 gzip 与本项目一致。没有据此改动生产签名、轮换账号设备或增加写入重试。
- `:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` 通过，377 项 JVM 测试、0 失败、0 跳过。新增 MockWebServer 测试核对真实 gzip 正文、正文摘要、注册设备与安装号、会话 Cookie、业务拒绝错误码和单次写入。
- 专用全新 Android 17 / API 37 模拟器：`ReservationResultUiTest` 三种主题共 3 项通过，验证错误码和作品名可见、页面内容切换后提示仍在、可关闭。初次运行的文本子串断言配置错误已修正并重跑通过。构建日志 `/tmp/hongguo-issue7-build.log`，最终设备日志 `/tmp/hongguo-issue7-device-final.log`。
- **未使用受影响账号实测预约，未证实消除 `101144`。** 同账号、同作品的官方 App 对照与后续诊断见 `docs/ACCOUNT_INTEGRATION.md`。

# 0.7.28：首页推荐去重、漫剧续页与数据保护

验证日期：2026-11-14（Asia/Shanghai）。versionName 0.7.28、versionCode 39。沿用历史签名；实际发布状态与安装包元数据见 GitHub Release 的 update.json 和 SHA256SUMS。

- 推荐：按匿名与稳定账号分别持久化最近 540 部推荐，磁盘仅保存账号键哈希、剧集 ID 和时间；重建分页器或重开应用后恢复去重，不同账号隔离，取消的响应不提交。最近记录文件损坏时保留原文件。
- 首页：暖白顶部推荐不再重复进入下方网格；卡片主题原本已将前五条与网格分开，保持其行为。
- 漫剧榜单：参考 hongguo-web `1b00f06`，上游 offset 被忽略时改用 filter_ids 续页，缓存本轮唯一作品并按已展示条数切页；每次最多四次请求，无新增时停止。
- 本机片单：严格区分空片单与读取失败；损坏或读取异常时保留原数据、暂停写入，并保留最后一次成功读取的内存记录；本机片单、历史与收藏页面支持重新读取，恢复成功后再开放写入。
- 预约：写入已被确认后，回读遭业务拒绝只提示结果未确认，不再误报“未写入”；新增生产 AccountRepository 状态流回归，未进行真实账号写入。
- 构建：使用本机 Temurin 17.0.21、Android SDK 36；`:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` 全部通过，372 个 JVM 测试、0 失败、0 跳过，lint 无错误。APK 在 `app/build/outputs/apk/debug/app-debug.apk`；发布时附对应源码、update.json 和 SHA-256 校验文件。
- 设备：专用干净 Android 17 / API 37 ARM64 模拟器，`HomeRegressionTest` 4 项、0 失败（约 9.4 秒）。覆盖暖白首页顶部与网格无重复、真实 SharedPreferences 损坏保护与恢复、Android 文件系统上的推荐落盘和分页器重建，以及匿名实网漫剧两页各 18 部、交集为 0、游标递增。通过仪器参数 `live=true` 显式开启最后一项联网测试，其余三项使用本机构造数据，不下载媒体。
- 本轮证据：`/tmp/hongguo-android-home-complete.log`、`/tmp/hongguo-android-home-final-device.log`、`/tmp/hongguo-android-home-warm.png`。未验证实体设备、真实账号推荐及真实账号预约写入，也未重跑全部旧版设备 UI 流程。

# 0.7.27 排行榜改读内联数据、收藏改读新书架列表、预约拒绝如实提示

验证日期：2026-11-12（Asia/Shanghai）。versionName 0.7.27、versionCode 38。来源：issue #6（收藏读取失败）、#7（无法预约）、#8（排行榜接口已失效）。

- 排行榜（#8）：官网榜单页不再输出带 `content` 载荷的 `data-fn-args`，改为内联 `_ROUTER_DATA = {...}`，数据位于 `loaderData["rank_<route>/page"].content`。解析器先读内联数据，旧格式保留兜底。实网：综合、真人剧、漫剧、AI 剧四榜第 1 页及综合第 2 页各 20 条、共 5 页；模拟器（Medium_Phone_API_37.0）中四个分榜均正常显示。
- 收藏（#6）：匿名注册设备实测 `bookshelf/video/info/v1/` 返回 `code 0 + data:null`，原解析器视为格式变化而报「收藏读取失败」；官方新版（据 Zxingtsai/HG-ATV 对 7.4.1.32 的静态分析）改用 `bookshelf/video/list/v1/`，匿名实测返回 `{video_shelf_info:[], max_bookshelf_cnt}`。改为先读 list，再用 multi-detail 分批补名称（最近 200 部）；list 失败回退 info，list 为空时再试 info 且 info 的空数据按空书架处理，登录失效不被回退掩盖。**未经本人登录账号实测。**
- 预约（#7）：匿名设备下 `search/uncover_subscribe/v1/` 一律返回 `101144 HIT_SHARK_RULE`（换真签名、版本号、加 `shark_extra`、不压缩正文均同），加收藏写入亦同。现在服务端业务码拒绝时提示「红果风控拒绝了本次预约（错误码 101144），未写入账号」，HTTP 错误仍提示结果不确定。2026-11-12 维护者用本人登录账号在 0.7.27 实测：预约成功写入账号，账号预约列表可见；匿名设备被风控拦截应与未登录有关（未单独确证）。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`clean :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过（363 项单元测试，新增内联榜单、轻量书架与回退、预约拒绝提示；lint 0 错误）。

# 0.7.26 单集取流接口与完整签名、修复起手偏横的上下滑

验证日期：2026-11-11（Asia/Shanghai）。versionName 0.7.26、versionCode 37。

- 播放：北京时间 2026-11-11 中午起，多集接口的全部路径（签名 GET `video_tab`、签名 POST、两个主机、不同版本号与新注册身份）都只回 HTTP 200 + 0 字节，剧集列表等接口正常；hongguo-drama 6.8、hongguoTV、hongguo-web 同时失效。`AppSource.fetch` 改为先用同一注册身份请求 `POST /novel/player/video_model/v1/`（7.3.5.32 设备参数、按键名排序的 query），由新的 `PlayerSign` 计算完整 x-gorgon / x-argus / x-ladon（同步自 LiuWQ0809/hongguo-android，算法源自 Xanerix/guoapp，见 THIRD_PARTY_NOTICES）；失败再按原顺序试旧路径，单集接口的模型错误优先于旧路径空响应报告。内联 `video_list` 也接受对象 map。
- 实网（JDK 17 直接运行 Java 核心）：两部剧共 8 集（含原来只有 ByteVC2 的《谁让这个文盲修仙的第六季》第 2、7、58 集，以及无 `encrypt_info` 的明文第 14、22 集）都由单集接口取到片源，完整下载、解密后由 AVFoundation 在开头、中段、结尾各解码一帧（hvc1 720P/1080P）。
- 上下滑：播放页拖动进度手势在 0.7.21 加入「明显横滑不做任何事」，一旦起手横向位移先超过触摸阈值，就在 Main pass 消费整次手势的后续事件，外层 VerticalPager 在达到纵向阈值前看到被消费的事件即放弃该手势，起手带一点横向弧线的上下滑因此切不了集。改为只在 Final pass 消费（翻页器已先看过事件），并把该处理放到点击检测之前，使点击与长按 2× 仍被取消。新增仪器测试 `swipeThatStartsSidewaysStillChangesThePage`：修改前失败（页码保持 0），修改后通过。
- 模拟器（Medium_Phone_API_37.0）实机操作：推荐页「立即播放」出画面；直滑切到第 2 集；起手先横移约 100px 再上滑约 1600px 切到第 3 集。
- 模拟器仪器测试：PlayerHoldSpeedGestureTest、PlayerControlsTest、PlayerInsetsTest、PlayerSidePanelTest 共 24 项通过。`VerticalPlayerFlowTest` 与 `AccountUiFlowTest` 仍按旧版首页的 `home_search` 查找控件，而首页加载动画使 Compose 一直不空闲，两者都会挂起，与本次改动无关，未计入。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过（356 项单元测试，新增签名逐字节对照、单集请求参数、三种模型形态、单集优先与回退顺序、对象 map 内联片源）。

# 0.7.25 ByteVC2 分集改取 H.265、预约上线时间

验证日期：2026-11-10（Asia/Shanghai）。versionName 0.7.25、versionCode 36。来源：issue #3（《谁让这个文盲修仙的第六季》第 58 集「准备播放失败，请检查网络后重试」，重试无效；希望像官方一样显示预约剧集的上线时间）。

- 播放：第 58 集所有请求路径的内联片源与备用接口（原参数 `codec_type=4`）都只有 ByteVC2，旧的兼容请求 `codec_type=0&force_codec=h264` 仍返回 ByteVC2；`codec_type=1` 各档返回 h265（`codec_type=3` 返回 bytevc1）。`AppSource` 在全档 ByteVC2 时依次试 `codec_type=1` 与旧参数，单次失败继续试下一个，仍校验同一视频与完整时长。`readableFailure` 对 ByteVC2 单独提示，不再提示检查网络。
- 实网（JDK 17 直接运行 Java 核心）：第六季前 95 集中 45 集只有 ByteVC2，改后全部取到 1080p h265；第 56–60 集完整读完（第 58 集 15,021,626 字节）。第一至五季、其他 15 部短剧抽查约 200 集未见此情况。批量扫描过快会触发匿名设备注册限流，与用户使用无关。
- 预约上线时间：相关作品接口对待上线作品只给「预告」与预约人数；按完整标题搜索时，综合结果的预约卡片 `subscribe_items` 带 `sub_info`（如「预计11月21日上线」）与秒级 `schedule_publish_time`，按 `item_id_str` 与作品编号匹配。详情页相关作品的待上线卡片、预约确认弹窗与最后一集播完提示显示该日期；账号预约列表依次使用 `expected_rec_text`、`schedule_publish_time`（北京时间「预计M月d日上线」），都没有时显示「上线时间暂未公布」（优先级参考 tsukiyo-zero/hongguoTV）。预约文案随账号缓存保存，旧数据兼容。实网：第七季返回「预计11月21日上线」。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过（343 项单元测试）。新增 ByteVC2 兼容参数顺序与失败续试、搜索预约卡片解析、上线文案格式、预约文案缓存往返测试。未在真机上验证界面；账号预约列表未用本人账号实测。

# 0.7.24 详情返回播放页、横屏左侧详情与底部布局

验证日期：2026-11-09（Asia/Shanghai）。versionName 0.7.24、versionCode 35。来源：用户反馈从播放页进入详情后返回直接回到首页；横屏点剧名改为从左侧展开详情；横屏标题偏下、底部控件布局不合理（参考 iOS 横屏布局）。

- 返回逻辑：竖屏点播放页剧名进入详情时保留当前分集的已准备媒体，不再关闭播放器；详情页左上角返回、系统返回键或「播放第 N 集」都回到播放页并从原位置继续。其他方式进入的详情页返回仍回列表；离开详情（返回列表、换剧、搜索、切换底栏）时释放保留的媒体。
- 横屏详情：点顶栏剧名从左侧滑出半屏面板（封面、剧名、集数与当前集、故事简介、「选集 · 全 N 集」），点暗处或返回键关闭，不离开播放器。
- 横屏顶栏：状态栏已隐藏，不再保留其高度，标题上移；下拉临时显示的状态栏覆盖在顶栏上方。左右仍避开刘海。
- 横屏底部：当前时间、进度条、总时长一行，下方为播放 / 下一集与倍速 / 退出全屏；左右避开刘海和导航栏，边距与顶栏对齐。竖屏底部不变。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest` 通过。
- 模拟器（Medium Phone，Android 17 / API 37）：新增 `PlayerSidePanelTest`（左侧详情贴左边、右侧选集贴右边、点暗处关闭）1 项、`PlayerInsetsTest` 3 项（横屏改为只要求避开刘海）、`PlayerControlsTest` 5 项通过。实网手动：第 5 集播放中点剧名进详情，系统返回与左上角返回都回到第 5 集并接着播放；播放器返回到详情后再返回仍回首页；横屏标题贴近上沿，底部两行布局正常，点剧名左侧展开详情，面板内「选集」切到右侧选集面板，倍速列表仍在按钮上方。未在真机上验证。

# 0.7.23 横屏全屏布局：剧名误触、侧边面板与倍速列表

验证日期：2026-11-09（Asia/Shanghai）。versionName 0.7.23、versionCode 34。来源：issue #5（横屏进度条上方整条剧名行容易误触）及用户对横屏布局的后续要求，参考 iOS 横屏布局。

- 横屏：去掉进度条上方的剧名 / 收藏行；收藏移到顶栏（小窗与选集之间的星标，已收藏为橙色）；顶栏剧名与集数拆开，只有「剧名 >」可点，点击关闭播放器回到详情。选集与收藏改为右侧半屏面板（最窄 340dp），左侧画面变暗，点暗处或返回键关闭；面板画在播放器内，不另开窗口。
- 竖屏：剧名行保留，只有文字和箭头可点（`weight(fill = false)`），中间空白不响应；选集与收藏仍为底部弹窗。
- 倍速：横竖屏都改为「倍速」按钮正上方的竖向列表（2× 在上），点外部、返回键或再次点按钮收起。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest` 通过。
- 模拟器（Medium Phone，Android 17 / API 37 Google Play 镜像）：`PlayerInsetsTest` 3 项通过（新增顶栏收藏与顶栏剧名点击断言）。实网手动：竖屏剧名可点区域只到文字；横屏顶栏星标打开右侧收藏面板、加入后变橙色；倍速列表位于按钮上方，选 1.5× 后按钮显示「倍速 1.5×」；右侧选集面板选第 3 集后收起并播放第 3 集；点暗处关闭面板；点顶栏剧名进入详情页。
- `VerticalPlayerFlowTest` 在该模拟器上找不到首页 `home_search` 失败；切回 0.7.22 源码同样失败，属测试环境问题，与本版改动无关。
- 本机 adb 37.0.1 的 mDNS 模块在当前网络会崩溃，需设置 `ADB_MDNS=0`。未在真机上验证。

# 0.7.22 移除两侧双击快进快退

验证日期：2026-11-09（Asia/Shanghai）。versionName 0.7.22、versionCode 33。对应 iOS 0.1.20。来源：用户要求只保留长按后拖动调整进度（issue #3 也建议取消双击快进快退、改为双击暂停）。

- 播放页：双击画面任意位置暂停或继续；移除两侧双击 ±10 秒、跳转角标与读屏“快退 / 快进 10 秒”操作，以及 `tapZone` / `skipTarget`。进度只能长按 2 倍速后横向拖动（0.7.21 行为不变），或拖动进度条。
- 单元测试删去 `outerThirdsSkipAndTheMiddlePlays`、`skipStaysInsideTheEpisode`；仪器测试 `VerticalPlayerFlowTest` 中间双击暂停仍适用。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin` 通过，lint 无错误。
- 未验证：没有真机或模拟器，仪器测试只编译未运行；同样的手势在 iOS 0.1.20 模拟器上实测（见 iOS 验证记录）。

# 0.7.21 修复部分分集无法播放、拖动进度误触与小窗连播

验证日期：2026-11-09（Asia/Shanghai）。versionName 0.7.21、versionCode 32。对应 iOS 修复见 hongguo-ios 同日版本。来源：issue #3（第二季第 5 集起无法播放、下拉通知栏误触进度、竖屏清屏进入全屏、拖动进度易误触）与 issue #4（小窗播放下一集卡住、位移、被剧名遮挡）。

- 片源：实网探测《和离后我带女儿横扫魔域第二季》发现未加密的分集整体省略 `encrypt_info`（媒体为明文 hvc1，只带 `gear_des_key`），旧版一律视为加密信息缺失而在所有路径失败；同一集在不同请求路径 / 身份下的模型也不一致。`AppSource.fetch` 在某条路径模型解析失败时继续下一条，全部失败才报告模型错误；内联档位完全未声明加密且备用片源无法核对时按明文选用，明确声明加密却缺 `spade_a` 的仍拒绝。明文由 `Mp4Progressive.inspect` 与 `Stream.validateMp4(path, requirePlain)` 检查索引中不含 encv / enca / sinf 后才播放。
- 实网：修复后以 `ProgressiveMedia.open` 读取第二季第 1–30 集前 1 MiB，30 集全部成功；修复前第 14、18、22、25、28 集失败。
- 手势：拖动进度改为长按触发 2 倍速后再横向移动，开始拖动时 2 倍速结束并显示进度条，松手跳转；未长按的明显横向滑动不点击、不长按、不调进度；从状态栏 / 底部手势区起手不调进度；拖动中窗口失去焦点（通知栏拉下）则取消。
- 竖屏清屏与长按 2 倍速只隐藏播放器控件，系统状态栏与导航栏保持显示；仅横屏全屏观看隐藏系统栏。
- 小窗：自动连播时直接切到下一页（无滑动动画），小窗内不显示“第 N 集 + 剧名”占位；新一集尺寸未知前沿用上一集宽高比。
- 单元测试新增 `PlaybackSourceTest`（路径回退、未声明加密按明文、索引保护检查）与 `PlayerSystemBarsTest.seekDragIgnoresSystemEdges`；仪器测试改为 `dragAfterLongPressSeeksWithoutTappingOrPaging`、`swipeWithoutLongPressNeverSeeks`、`refusedDragNeitherSeeksNorTaps`。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin` 通过，单元测试 341 项无失败，lint 无错误。
- 未验证：没有真机或模拟器，仪器测试只编译未运行；长按后拖动、通知栏下拉、竖屏系统栏与小窗连播均未在设备上实际操作。

# 0.7.20 左右滑动调整进度

验证日期：2026-11-08（Asia/Shanghai）。versionName 0.7.20、versionCode 31。对应 iOS 0.1.18。来源：issue #3 建议“像官方那样手势划动拖动进度”。

- 播放页：在画面上横向拖动（越过触摸阈值后）显示目标时间与快进 / 快退秒数，进度条同步，松手 `seekTo` 并保存进度；整屏宽度对应整集，超过 3 分钟的视频对应 3 分钟，停在片尾前 1 秒。纵向拖动仍交给 VerticalPager 切集；长按 2 倍速期间不开始拖动；双指捏合会取消拖动。推荐流预览不启用。
- 单元测试 `PlayerSystemBarsTest.sidewaysDragMovesThroughTheEpisodeAndStaysInside`；仪器测试 `PlayerHoldSpeedGestureTest` 新增横向拖动不触发点击 / 长按 / 翻页、上滑仍翻页、被拒绝的拖动不产生点击。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin` 通过，单元测试 336 项无失败，lint 无错误。
- 未验证：没有真机或模拟器，仪器测试只编译未运行，滑动手势未在设备上实际操作（同样的交互在 iOS 0.1.18 模拟器上实测过）。

# 0.7.19 修复偶发播放失败

验证日期：2026-11-08（Asia/Shanghai）。versionName 0.7.19、versionCode 30。对应 iOS 0.1.17。来源：issue #3（“准备播放失败”“视频播放失败”，需重试多次）。

- 原因：片源主机把单个 Range 请求 302 到其他 CDN 节点（实网见到 vegslb.com、idouyinvod.com、smtcdns.com）。同一文件在不同节点的 ETag / Last-Modified 不一致，有的节点不带 ETag。`ProgressiveMedia` 记下首段的校验值后要求每段一致，并发送 If-Range，节点切换时报“媒体来源已更新”或因 200 响应判为不支持；另外单段读取超时只有 5 秒，任何一段失败都不重试，错误原因被统一包装成“请检查网络后重试”。
- 修复：只用 Content-Range 中的文件总长度确认同一片源，不再比较 ETag/Last-Modified，也不发送 If-Range；读取超时改为 10 秒；分段失败（含超时、中途断开、异常响应）最多尝试 5 次，间隔 0.4/0.8/1.6/3.2 秒，取消立即生效；超时、DNS、TLS 失败保留异常类型，界面显示对应提示。
- `ProgressiveMediaTest` 新增：节点切换后 ETag 缺失或不同仍可继续读取、请求不带 If-Range；两次失败后自动恢复、持续失败仍报错；总长度变化仍拒绝。
- 实网 A/B（JVM 直接运行 Java 核心，匿名，《和离后我带女儿横扫魔域》同一批 40 集，新旧代码同时完整读取整集）：0.7.18 成功 39 集，第 257 集 5 秒读取超时失败；0.7.19 成功 40 集。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:compileDebugAndroidTestKotlin` 通过，单元测试 335 项无失败，lint 无错误。
- 未验证：没有真机或模拟器，播放界面未在设备上运行；本轮实网未恰好遇到 ETag 不一致的节点切换（由单元测试覆盖，节点 ETag 差异来自 iOS 侧抓包）。

# 0.7.18 左右两侧长按 2 倍速

验证日期：2026-11-07（Asia/Shanghai）。versionName 0.7.18、versionCode 29。

- 长按：播放页和沉浸暗场推荐流预览中，长按画面左侧或右侧（整个画面）都临时 2 倍速，松手、取消或离开页面后恢复原速度和界面，不改变保存的倍速；暂停时长按不生效，未改动。
- `PlayerHoldSpeedGestureTest` 中右侧长按改为断言会进入并退出 2 倍速、且不触发点击。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:testDebugUnitTest :app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin` 通过，lint 无错误。
- 未验证：没有真机或模拟器，只编译、未在设备上运行。

# 0.7.17 B 站式播放手势、点击剧名回到详情

验证日期：2026-11-07（Asia/Shanghai）。versionName 0.7.17、versionCode 28。对应 iOS 0.1.15。

- 播放手势（竖屏与横屏相同）：轻点显示或隐藏控件；双击中间暂停或继续，暂停时控件自动出现；双击左右各约 30% 的区域快退或快进 10 秒，该侧显示「-10 秒 / +10 秒」提示，提示显示期间在同一侧继续点击会累加。跳转停在本集结尾前 1 秒，不会因快进直接进入下一集。左侧长按 2×、上下滑换集、双指清屏不变。单击需等待双击判定，约慢 0.25 秒。沉浸暗场推荐流预览不变，单击仍是暂停。
- 读屏：视频区的点击为播放或暂停，另有「快退 10 秒」「快进 10 秒」「隐藏/显示控制栏」自定义操作。
- 剧名：播放页底部剧名整行可点（带 ›），关闭播放器回到该剧详情页并保存进度。
- 单元测试新增点击区域划分和跳转边界；`VerticalPlayerFlowTest` 的暂停步骤改为双击中间。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:testDebugUnitTest :app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin` 通过，lint 无错误。
- 未验证：没有真机或模拟器，手势只编译、未在设备上运行。相同交互的 iOS 0.1.15 已在模拟器上用 UI 测试验证。

# 0.7.16 全屏观看、小窗播放、推荐流同步与 ByteVC2 兼容请求

验证日期：2026-11-07（Asia/Shanghai）。versionName 0.7.16、versionCode 27。对应 iOS 0.1.14。

- 全屏观看：宽大于高的片源在画面下方显示「全屏观看」，点击后锁定横屏；退出全屏后在播放页内保持竖屏，关闭播放页时恢复原方向。横屏时轻点显示或隐藏控件，播放 4 秒后控件自动隐藏，不能上下滑换集，双指外拉不起作用；底栏有播放/暂停、下一集、倍速和退出全屏，返回键先退出全屏。双指外拉在竖屏仍是清屏，未改动。
- 小窗播放：`MainActivity` 声明 `supportsPictureInPicture`，并把方向和尺寸变化改为不重建 Activity。播放页顶栏有小窗按钮；正在播放时离开应用自动进入小窗（Android 12+ 用系统自动进入，更早版本用 user-leave hint）。小窗只显示画面，比例按片源限制在 1:2.39–2.39:1，带播放/暂停操作。
- 推荐流同步 hongguoTV 0.1.26（3d319a6、62910e0）：复用注册的匿名身份并按 7.4.3.32 完整签名请求；首屏声明单列无限流时改走 `bookmall/cell/change` 并使用服务端 `next_offset`；明确返回 110 时回退原无签名请求；刷新保留最近 540 条去重，不再把旧批次当新推荐重播；单批不再截断到 30 部；账号历史空响应提示具体阶段。
- ByteVC2：整集只有 ByteVC2 时，在备用接口上加 `codec_type=0`、`force_codec=h264` 再请求一次并确认是同一视频（hongguoTV 0.1.20，265472f，issue #56）；拿不到仍提示不支持。
- 实网（匿名）：推荐流 10 页累计 88 部不同作品，请求全部带签名。ByteVC2 样本集（上游 #56）现已直接下发 HEVC，兼容分支实网未触发，只有单元测试。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:testDebugUnitTest :app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin` 通过，lint 无错误。
- 未验证：没有真机或模拟器，全屏、小窗、旋转不重建 Activity 后各页面的表现都只编译未运行；账号态推荐未用真实账号验证。相同交互的 iOS 0.1.14 已在模拟器上看过全屏，小窗因模拟器不支持画中画未实测。

# 0.7.15 修复无法播放、详情页状态栏沉浸

验证日期：2026-11-06（Asia/Shanghai）。versionName 0.7.15、versionCode 26。对应 iOS 0.1.13。

- 播放：2026-11-05 起未签名请求返回 HTTP 200 + 0 字节，0.7.14 及更早版本无法取得播放信息。`AppSource.fetch` 改为带完整签名（x-gorgon、khronos、ladon、argus、helios、medusa），带上注册返回的 Cookie 和 POST 的 `x-ss-stub`。在 20 秒预算内依次尝试 GET、POST、换新身份 GET、备用域名 POST，单次请求最多 8 秒。协议参考 hongguoTV 0.1.25。
- 详情页：沉浸暗场和内容卡片的封面铺到状态栏下方，封面在状态栏后时用浅色图标，滚走后状态栏盖上页面底色并换回主题图标色（新增 `DetailStatusBar`）。暖白精修顶部没有大图，未改动。
- 实网（匿名）：临时 JVM 测试连续取 20 集播放信息全部成功，测试文件随后删除。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:testDebugUnitTest :app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin` 通过，单元测试 317 个全部通过，lint 无错误。
- 未验证：没有真机或模拟器，Android 端未实际下载和播放视频，详情页状态栏未实际查看。第一条路线之后的重试路线只有单元测试，实网未触发过。相同播放协议的 iOS 0.1.13 已在模拟器上实际播放。
- 已知风险：每次取播放信息都注册新身份，与上游复用身份的做法不同；平台若限制注册会表现为播放失败。

# 0.7.14 榜单、相关作品、账号记录、亮暗主题与清屏播放

验证日期：2026-11-04（Asia/Shanghai）。versionName 0.7.14、versionCode 25。对应 iOS 0.1.12。

- 新增接口：官网完整榜单（综合、真人剧、漫剧、AI 剧，第 1 页不带 `page` 参数）、搜索联想、相关作品与续季、短剧预约、红果账号点赞记录、观看记录与资料计数。点赞和观看记录的片名由 `multi-detail` 接口补全。
- 主题：外观模式与界面风格分开保存，三套主题都有浅色和深色，可选跟随系统。沉浸版刷剧页始终深色。
- 播放器：长按左侧 2 倍速时隐藏全部文字、按钮和系统栏；双指外拉进入清屏，轻点、双指内捏或返回键退出；出错、非手动暂停、最后一集播完时自动恢复控件。
- 首页：频道顺序改为热度、最新、漫剧、推荐，默认选中推荐。
- 片单：追剧、播放历史、账号片单改为三列海报。修复从底部进入追剧时来源总被重置为本机，登录后现在优先显示红果账号。“我的”里的本机看过、历史和本机收藏改为独立页面，返回回到原页面。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:testDebugUnitTest :app:assembleDebug :app:lintDebug :app:compileDebugAndroidTestKotlin` 通过，单元测试 314 个全部通过，lint 无错误。
- 未验证：没有真机或模拟器，界面和手势（含新增 `PlayerPinchGestureTest`）只编译未运行；账号点赞、资料、观看记录未用本人账号实测；真实预约未提交；自动播放下一季未实际走通。相同逻辑的界面已在 iOS 0.1.12 模拟器上查看，预约和下一季同样未实测。

# 0.7.13 手机验证码改走 App 通道、同步上游推荐与播放修复

验证日期：2026-11-04（Asia/Shanghai）。versionName 0.7.13、versionCode 24。

- 手机验证码：新增 `AppPhoneLogin`，同步 hongguoTV 0.1.17–0.1.19 的 passport 通道（`security.snssdk.com`，固定设备号，同一验证码按序尝试登录端点，得到明确结果即停止）。不跟随跳转，不展示平台原文。平台要求滑块或其他验证时弹窗引导到官方登录页手动完成。
- 猜你喜欢：登录后不再带 `device_id` / `iid`，只带账号自身登录 Cookie；错误码非 0 时换域名并从头加载；offset 按实际下发条数前进（hongguoTV PR #59，发布时仍未合并）。
- 播放：每次取播放信息注册新的匿名身份，注册失败冷却改为 10 秒（hongguo-drama 5.5、5.6）；只提供 ByteVC2 的集明确提示；缺加密信息的内联片源可使用校验通过的备用片源。
- 同版本合入另一会话的改动：登录页按手机验证码、官网、扫码分开，列表提前加载下一页（`LoadAhead`）。
- 实网（匿名）：三个推荐域名都返回 code 0；连续 6 批翻页，步长 1 时 33 条里 11 部不重复，按条数前进时 33 部都不重复。passport 通道不带手机号的探测返回 HTTP 200 + JSON（错误码 1003），未跳转。
- 本人账号：相同协议的 iOS 0.1.11 已在模拟器上用本人手机号完成发码、验码并连接云账号。Android 端未用本人账号实测；滑块弹窗未实际触发过。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过，单元测试 291 个全部通过，lint 无错误。未在真机或模拟器上查看界面。
- 已知风险：固定设备号由使用该方案的用户共用，平台限制后短信登录会同时失效；每次取播放信息都注册，平台若限制注册会表现为播放失败。

# 0.7.12 播放信息改读 video_tab 接口

验证日期：2026-11-02（Asia/Shanghai）。versionName 0.7.12、versionCode 23。

- 2026-11-02 起 `POST /novel/player/multi_video_model/v1/` 对请求返回 HTTP 200 + 0 字节，0.7.11 无法取得播放信息（iOS 同逻辑实网测试在取播放信息阶段失败，与 hongguoTV 的排查一致）。`AppSource.fetch` 现先以注册的匿名身份、无签名请求一次 `GET /reading/bookapi/video_tab/multi_video_model/v1/`（带齐 GetVideoModelRequest 字段，`device_level=1`），解析 `data.video_model_data[vid].video_model`；失败、非 0 code 或 `video_list` 为空时回退原有旧接口流程（空响应换身份重试一次不变）。同步自 hongguoTV 0.1.15。
- 旧接口回退路径的空响应重试同步 hongguo-drama 5.4：换新身份后隔 300ms 经备用域名 `api5-normal-hl.fqnovel.com`、新连接重试一次；换身份失败时仍以原身份重试，而不是直接报错。未同步其恢复的请求签名（hongguoTV 实测完整签名对旧接口同样返回空）。hongguoTV 的「两整轮全空后轮换身份」与 hongguo-web 的按被拒 ID 失效注册均已被现有「首次空响应即换身份、并发调用共享一次换新」覆盖。
- README 下载区去掉逐版更新说明段落，版本变化见 GitHub Release 与本文件。
- 实网：临时 JVM 测试以新注册的匿名身份请求一集，只经新接口取得 1080p 加密片源（CDN 位于 qznovelvod.com 白名单内），未调用旧接口；测试文件随后删除。
- 新增 4 个单元测试（请求字段、响应归一化与拒绝、新接口命中不打旧接口、新接口不可用回退旧接口），并更新空响应重试用例（备用域名、换身份失败仍重试）。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过，单元测试 263 个全部通过、lint 0 错误。未运行 `connectedDebugAndroidTest`（无设备）。
- 已知限制：新接口低于 1080P 的档位均为 bytevc2，按既有策略过滤，目前只剩 1080P 一档；新接口一次只接受一集。未在真机上播放。

# 0.7.11 沉浸暗场自动试看、推荐设为首个标签

验证日期：2026-10-30（Asia/Shanghai）。versionName 0.7.11、versionCode 22。

- 沉浸暗场首页自动试看：新增 `rememberFeedPreview`，只为停稳（`settledPage`）的那一页创建一个 ExoPlayer，经 `previewFirstEpisode` 取详情与第 1 集渐进会话（`allowFallback = false`，不为试看整集下载）。首页离开、打开详情或完整播放器、应用进入后台时释放；不写本机历史、不上报账号进度。首帧前显示封面，之后横屏剧集置于黑底。点画面暂停 / 继续；复用 `PlayerInteractionLayer` 支持按住左侧 2 倍速并显示「2× 临时加速中」。「立即播放」经 `playFromPreview` 从试看位置进入完整播放器；第 1 集看完后同一按钮以颜色、缩放与上下滑动的过渡变为「继续播放 · 第 2 集」。播放接口偶发拒绝匿名身份时，试看在 2 秒后重试一次，失败则保留封面。
- 长按 2 倍速震动反馈：`PlayerInteractionLayer` 接受长按时执行 `HapticFeedbackType.LongPress`，完整播放器与首页一致。
- 首页标签：「推荐」（猜你喜欢推荐流）改为首个且默认标签，原热度列表改名「热度」（暖白为「热度精选」），内容卡片榜单在推荐下显示「为你推荐」；沉浸暗场信息行去掉「第几部 / 共几部」。
- 同版本合入另一会话的界面细节优化：新增 `TabMotion.kt`（标签滑动胶囊 / 下划线指示器），用于片单来源与历史/收藏切换、内容卡片与发现页标签；「我的」页布局调整（设置入口改为 `my_settings` 行，`ThemeSettingsFlowTest` 同步）。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，Build Tools 36.0.0，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过，单元测试 259 个全部通过、lint 0 错误。未运行 `connectedDebugAndroidTest`（无设备）。
- 已知限制：本机无安卓设备，自动试看、长按 2 倍速、震动与按钮过渡未在真机或模拟器上查看；同一逻辑的 iOS 版本已在 iPhone 18 Pro 模拟器实测试看、上滑切换、暂停、长按 2 倍速与立即播放续播。

# 0.7.10 首页猜你喜欢、同步上游播放修复

验证日期：2026-10-30（Asia/Shanghai）。versionName 0.7.10、versionCode 21。

- 猜你喜欢：新增 `GuessFeedClient`（参考 tsukiyo-zero/hongguoTV `RecommendationFeed.kt`），读取官方 App 书城 `/reading/bookapi/bookmall/tab/v1/`（tab_type=16）的「猜你喜欢」流，不签名、不上报曝光 / 点击 / 完播。未登录时匿名请求，不带 Cookie 与账号设备；仅 App 账号验证通过（`LOGGED_IN`）时携带账号 Cookie 与该账号注册的 device_id / iid。请求走账号传输层（不跟随跳转、无 Cookie 存储），响应上限放宽到 16 MiB（每批约 1.4 MiB、仅 3 部）。服务端 session 与 offset 只存内存，每页最多 3 批、凑够 6 部即止，整批无新作品时本轮结束；登录、退出、切换账号时自动刷新，旧会话分页不混入新账号。三套主题首页入口均新增「猜你喜欢」，沉浸暗场顶栏间距 22dp → 16dp。
- 播放修复（同步上游）：播放请求 `device_level` 3 → 1（hongguoTV 0.1.12：level=3 时部分剧集 360P–720P 下发为不可解码的 bytevc2，只剩 1080P）；播放接口空响应时经 `PlaybackDevice.renew` 换一个新注册的匿名设备只重试一次（hongguo-drama 5.0），并发调用共享同一次换新，换新仍受 30 秒失败冷却约束，取消的播放不重试。
- 匿名真实请求（2026-10-30）：猜你喜欢接口 HTTP 200、code 0，返回 cell_name「猜你喜欢」、3 部作品；用该响应离线运行 `GuessFeedClient.parse`，标题、集数、封面均正确解析。未用本人账号请求，登录后的推荐是否与官方 App 同账号一致尚未核对。
- 单元测试：新增 `GuessFeedTest`（账号 / 匿名请求参数与 Cookie、跳转不转发 Cookie、无效设备拒绝、会话注入、大响应）、`GuessFeedPagerTest`（批次拼页、会话传递、全重复结束）、`AccountRepositoryTest.guessFeedCarriesCredentialsOnlyForTheCurrentOwner`，`PlaybackSourceTest` 新增空响应换设备重试 4 例。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，Build Tools 36.0.0，原 debug 签名）：`clean :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过，单元测试 259 个全部通过、lint 0 错误；APK 包名 `com.hongguo.android`、versionCode 21、versionName 0.7.10，`apksigner` 证书 SHA-256 与 `release-signing.sha256` 一致。未运行 `connectedDebugAndroidTest`（无设备）。
- 已知限制：首页新入口未在真机 / 模拟器上查看（窄屏沉浸暗场顶栏需确认）；device_level=1 与空响应重试未用真实上游播放回归。

# 0.7.9 头像昵称规则对齐 iOS、底栏拖动到「我的」

验证日期：2026-10-29（Asia/Shanghai）。versionName 0.7.9、versionCode 20。

- 头像与昵称（对齐 iOS `AccountRules`）：新增 `ProfileRules`。昵称优先取 App 资料 `user_name`，为空时取官网资料 `screen_name` / `nickname` / `user_name` / `name`（依次查 `data`、`data.user`、`data.user_info`，去首尾空白、最多 64 字、不含控制字符），都没有时显示「红果用户」。头像依次取 App 资料与官网资料中的 `avatar_url`、`avatar_large_url`、`avatar_large`、`avatar_medium`、`avatar_thumb`、`avatar`（字符串或 `url_list` 图片对象），只接受 HTTPS（http 与 `//` 开头升级为 https），拒绝带账号信息、空白或其他协议的地址。`CloudProfile` 新增 `avatarUrl` 并加密保存；官网已登录、云账号未接通（`WEBSITE_ONLY`）时保存并显示官网昵称与头像（`WebsiteProfile`，不作为账号身份）。「我的」三套布局与账号页显示头像，加载中或失败时保留原占位图标。
- 底栏拖动到「我的」：两种底栏的拖动检测（`pointerInput(tabs.size)`）一直沿用创建底栏时的选中项与回调。从设置、账号等无底栏页面回到「我的」后底栏重建，记下的选中项为「我的」；之后切到其他页面再拖回「我的」，松手时与旧值比较相等而不切换，点击不受影响。改为 `rememberUpdatedState` 读取当前选中项、Tab 列表与回调。
- 单元测试：新增 `ProfileRulesTest`（与 iOS 自测相同的头像 / 昵称用例）、`AccountProtocolTest.appProfileFallsBackToWebsiteNameAndAvatarLikeIos`、`AccountDiskCodecTest` 头像与官网资料往返及不安全头像丢弃，`AccountRepositoryTest` 检查 `WEBSITE_ONLY` 保存官网资料。
- 本机构建（macOS arm64，Temurin JDK 17.0.21，Build Tools 36.0.0，原 debug 签名）：`:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` 通过，单元测试 246 个全部通过、lint 无错误；APK 包名 `com.hongguo.android`、versionCode 20、versionName 0.7.9，`apksigner` 证书 SHA-256 与 `release-signing.sha256` 一致。未运行 `connectedDebugAndroidTest`（无设备）。
- 已知限制：未用本人账号核对官网与 App 实际返回的头像字段；拖动修复需真机确认（设置页返回我的 → 切到首页 → 拖回我的）。

# 0.7.8 底栏拖动切换、设置页独立与沉浸暗场状态栏

验证日期：2026-10-28（Asia/Shanghai）。versionName 0.7.8、versionCode 19。

- 底栏拖动（仿 iOS）：悬浮玻璃底栏（`HyperOsNavigation.kt`）按住后选中胶囊跳到手指下并跟随移动，拖动中胶囊放大、带高光描边，整条胶囊轻微鼓起，镜下图标放大上浮；每经过一个 Tab 触发 `SegmentTick` 震动，两端有少量橡皮筋；松手以弹簧落到最近的 Tab，快速一甩最多多走一格并切换。经典底栏（`AppNavigation.kt`）可左右拖动，选中颜色与标记跟随手指，松手切换。两种底栏新选中的图标有轻微回弹。点击行为、`nav_*` 标签与选中语义不变。
- 设置页独立：「设置」「主题样式」改为独立页面（`AppTab.SETTINGS` / `THEME_STYLE`），不显示底栏，从右侧滑入；返回回到打开它的页面。此前它们是「我的」页内部的状态，切到其他 Tab 再回到「我的」仍停在设置页。
- 沉浸暗场状态栏：顶部系统栏一直是透明的，但页面整体留出状态栏高度，推荐流与详情封面上方是一条实色带。现在沉浸暗场的首页推荐流和剧集详情封面延伸到状态栏下方，顶部 Tab、搜索与返回按钮仍避开状态栏；其他页面不变。
- 顶部标签：首页、剧场、片单等的文字标签点击时使用默认水波纹，会在文字后方短暂出现白色或灰色方块；改为点击时短暂变淡（`quietSelectable`），暖白首页 / 发现的标签颜色与下划线增加过渡动画。
- 云端构建（与发布签名无关）：`:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` 通过，结果见下一条。Robolectric：我的 → 设置 → 主题样式 → 返回 → 返回回到我的；打开设置后切到首页再回我的显示我的；经典底栏拖过三个 Tab 后切到我的；悬浮玻璃慢拖两个 Tab 切到片单、快速一甩 1.1 个 Tab 落到片单（多走一格）、点击仍正常；拖动中截图确认胶囊放大与高光。新增设备用例 `ThemeSettingsFlowTest.settingsIsItsOwnPageAndLeavingItReturnsToMine`，待发布机器运行。
- 已知限制：未在实体手机上检查拖动跟手程度与震动强度（`SegmentTick` 在部分机型上可能没有震感）；Robolectric 不提供状态栏高度，沉浸暗场顶部效果需真机确认。

# 0.7.7 简约红果图标、播放切集与页面过渡动画

验证日期：2026-10-28（Asia/Shanghai）。versionName 0.7.7、versionCode 18。

- 图标：启动图标换为简约红果（米白底、红果 + 播放键 + 叶片），改为自适应图标 `mipmap-anydpi/ic_launcher(_round).xml`（背景 / 前景 / 单色三层，Android 13 起支持主题图标），清单改用 `@mipmap/ic_launcher` 并补 `roundIcon`；旧的整幅 `drawable/ic_launcher.xml` 不再使用，已删除。首页标题旁的「果」字标改为同源矢量 `ic_logo.xml`，README 顶部加入 logo。Robolectric 确认安装包图标解析为 `AdaptiveIconDrawable`，首页标题 logo 显示正常；遮罩形状（圆形 / 圆角方形）由各品牌桌面决定。
- 播放页（`EpisodePlayerScreen.kt` / `VideoPlayer.kt`）：此前拖动一开始就释放当前播放器，0.7.6 去掉背景封面后上下滑动只剩黑屏，看不出切换。现在拖动期间保留当前画面随页面滑动，拖动开始即以「手势暂停」暂停（不改用户的播放/暂停意图、不切换状态文字、不强制上报进度），滑回本集继续播放，滑到其他集在停稳后释放；相邻页显示「第 N 集」。自动连播与选集面板跳转改为 320 ms 滑动切换，切换期间暂停用户滑动，避免中途被触摸打断落到错误的集；首帧渲染后画面淡入（仅在绘制层读取动画值）。
- 页面过渡（`MainActivity.kt`）：详情、搜索、账号页从右侧滑入、返回滑出；Tab 间淡入淡出；播放器打开上滑出现、关闭淡出。离场页面按键值绘制自己的状态（离场详情保留原剧集，历史/收藏各自按自身 Tab 绘制），离场期间不接收触摸，搜索、账号与我的页的返回处理也随之停用；播放器开始关闭即交还系统栏与前台状态，关闭途中再次打开会重新接管。
- 其他：经典底栏选中颜色与标记动画（标记在绘制层读取）；暖白片单与沉浸「继续看」删除条目时其余条目平滑移动。
- 独立代码审查发现并已修复：模型驱动滑动可被触摸打断后落到相邻集；关闭途中重开播放器时系统栏沿用主题样式；离场的历史页绘制成收藏；离场搜索/账号页抢先处理返回键；拖动暂停经用户意图路径导致每次滑动强制上报进度；沉浸追剧行重新分组时的残影；动画值在组合阶段读取导致逐帧重组。
- 云端构建（与发布签名无关）：`:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` 通过，单元测试 241 项，Lint 无错误、无新增警告。Robolectric 逐帧检查：详情进入与返回、Tab 淡入淡出、播放器关闭、自动连播与远距离选集的滑动均有中间帧；关闭途中重开播放器后系统栏为浅色图标，关闭后恢复主题样式。
- 已知限制与待补充：未在实体手机上检查真实视频拖动时 SurfaceView 跟随滑动的流畅度；自动连播与选集跳转时上一集画面在切换开始即消失（以集数占位滑动），新一集在滑动结束后开始准备；`connectedDebugAndroidTest` 待发布机器补充。

# 0.7.6 底栏样式（经典 / 悬浮玻璃）与播放页去掉背景封面

验证日期：2026-10-28（Asia/Shanghai）。versionName 0.7.6、versionCode 17。本版内容原计划作为 0.7.5.1 发布，未单独发布，与播放页改动合并为 0.7.6。

- 播放页（issue #1）：去掉视频后方 24% 透明度的剧集封面（`EpisodePlayerScreen.kt`；横屏视频两侧原会露出封面），加载、缓冲、切集和出错时为纯黑背景；视频画面、手势、控件与竖屏系统栏处理不变。
- 功能：「我的 › 设置 › 外观」新增「底栏样式」，经典 / 悬浮玻璃二选一，点选即时生效并保存（`nav_bar_style`）。未选择过时按设备给默认值：澎湃OS（系统属性 `ro.mi.os.version.code` 存在，覆盖小米、红米、POCO）默认悬浮玻璃，其他手机默认经典。MIUI 不带该属性，按经典处理。
- 悬浮玻璃实现（`HyperOsNavigation.kt`，纯 Compose，无新增依赖）：页面录制到 GraphicsLayer，胶囊在自身区域重绘该层。Android 13+ 先模糊再经 AGSL 圆角矩形透镜在边缘折射（含轻微色散），Android 12 仅模糊，Android 8–11 退化为接近不透明的磨砂底。另有高光描边、投影，以及在 Tab 间弹性滑动的选中胶囊。页面延伸到胶囊下方，首页、发现/剧场、片单（本机与云端）、我的、设置、主题样式的列表底部加入胶囊高度留白，沉浸推荐流的剧集信息同步上移；经典底栏时留白为 0，布局与 0.7.5 相同。
- 依赖：曾试用 Miuix 0.7.2 的底栏组件，因其胶囊底栏无玻璃效果、带玻璃效果的新版要求 Kotlin 2.4 / Compose 1.12，最终未引入任何新依赖。
- 云端构建（与发布签名无关）：`:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` 通过。新增 `SystemRomTest`（澎湃OS 判定、默认底栏与已保存选择优先）。
- 界面检查（Robolectric 硬件 PixelCopy，非真机）：三套主题下悬浮玻璃胶囊在彩色海报内容上的模糊、高光与选中胶囊；关闭折射对照渲染确认 AGSL 透镜生效（差异仅在胶囊区域）；Android 12（仅模糊）与 Android 11（磨砂实底）降级路径；饱和色背景下未选中文字对比度经调整后清晰。Tab 测试标签（`nav_home` 等）、选中语义及「片单 → 历史」映射保持不变。设置项在三套主题下显示正常。
- 发布前复核：云端重新应用补丁并加入播放页改动后构建、单元测试 241 项与 Lint 通过（无错误、无新增警告；`AppNavigation` 的 `modifier` 参数调整为首个可选参数）；README 中 v0.7.5.1 源码包与 SHA-256 校验文件链接改为 0.7.5.1 的文件名（0.7.5 README 的校验文件链接误指 0.7.4，一并更正）。
- 已知限制：未在实体手机上检查滚动时玻璃的流畅度、三键导航模式下胶囊位置；低端机实时模糊的帧率未测量。

# 0.7.5 竖屏播放不再全屏

验证日期：2026-10-27（Asia/Shanghai）。versionName 0.7.5、versionCode 16。

- 问题：自最早的竖屏播放实现起，播放页打开时不分方向隐藏状态栏与导航栏（`hide(systemBars)`），竖屏看剧也被系统当作全屏：可能出现“正在全屏查看”提示，时间、电量和手势条不可见，部分系统收起悬浮通知，下拉通知栏与返回手势需先唤出系统栏。
- 修复：`EpisodePlayerScreen.kt` 改为按方向处理（`playerHidesSystemBars`）：竖屏显示系统栏，横屏才隐藏；回到前台、旋转和关闭选集/倍速/收藏面板后按当前方向重新应用。播放期间系统栏为透明背景、白色图标（含 Android 8–9 与三键导航的导航栏），关闭播放页后由当前主题重新接管。顶部控件原本就按状态栏忽略可见性的安全区排布，位置不变；底部控件按导航栏留出空间。
- 云端构建（与发布签名无关）：`:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` 通过，结果见下一条。新增 `PlayerSystemBarsTest`（竖屏不隐藏、仅横屏全屏）。Robolectric 中打开播放页逐步核对窗口请求的系统栏状态：竖屏可见且为浅色图标，横屏隐藏，转回竖屏重新可见，关闭播放页后恢复暖白主题的深色图标。
- 待发布机器补充：原签名构建与指纹核对、`connectedDebugAndroidTest`，以及实体手机竖屏/横屏观看检查。

# 0.7.4 三套主题各自的页面布局

验证日期：2026-10-27（Asia/Shanghai）。versionName 0.7.4、versionCode 15。

- 背景：0.7.3 的三套主题只替换配色，页面结构相同，用户反馈“选择后还是旧样式”。本版让首页、分类/剧场、片单、详情、我的与底栏按主题使用不同布局；播放器、设置、主题样式、账号与更新弹窗仍为共用页面。
- 范围：暖白精修保留 0.7.2/0.7.3 结构并新增今日推荐位、继续观看横滑与三列封面（大字号或窄屏回退两列）；沉浸暗场新增 `ImmersiveScreens.kt`（竖屏上下滑推荐流、剧场热播榜与筛选面板、追剧页、沉浸式详情）；内容卡片新增 `CardsScreens.kt`（频道切换、热度榜、双列瀑布流、带简介的发现列表与快捷筛选、三列进度网格片单、卡片式详情、搜索页“大家都在看”）。新增 `playDrama`：从推荐流、榜单与列表直接播放上次看到的集数。0.7.3 用户升级后会再看到一次主题选择（`theme_onboarding_version` = 2，已选主题预先选中）。
- 云端构建（与发布签名无关）：`:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` 通过，结果见下一条。
- 界面检查（Robolectric 模拟，非真机）：三套主题下首页、发现/剧场、片单、我的、详情、搜索共 18 屏截图并排比对，布局各不相同，未见重叠或裁切（内容卡片详情标题与头图重叠已在截图检查中修正）。新增 `ThemeOnboardingFlowTest.answerFrom073IsAskedAgainOnceWithItsChoicePreselected`。
- 独立代码审查后修复：筛选面板未点“查看结果”就关闭时丢弃未应用的选择，避免“加载更多”、重试与快捷筛选被隐藏草稿卡住；沉浸推荐流末页显示加载失败重试或“已经看到最后一部了”，并新增刷新按钮；推荐页右侧操作栏并入底部信息区，矮屏/横屏时隐藏简介与提示，避免重叠；追剧页只有收藏时也能进入管理，列表清空后自动退出管理；从“立即播放”进入后详情读取失败再重试仍会自动播放；删除角标、来源切换、选集区间与卡片页签触控区域不小于 48dp；无剧集时播放按钮显示“暂无可播放剧集”；内容卡片详情标题随大字号向下扩展；沉浸“我的”打开主题样式后返回回到“我的”；暖白首页平板/横屏按宽度增加列数，推荐位文字区域加深遮罩。修复后重新执行构建、单元测试、Lint 与 18 屏截图检查。
- 已知限制：沉浸暗场推荐流为静态封面，不自动播放预览视频；三套主题共用同一播放器；冷启动系统启动窗口仍为浅色。
- 待发布机器补充：原签名构建与指纹核对、`connectedDebugAndroidTest`、从 0.7.3 覆盖安装后的数据保留，以及实体手机检查。

# 0.7.3 界面主题与首次启动主题选择

验证日期：2026-10-27（Asia/Shanghai）。versionName 0.7.3、versionCode 14。

- 范围：新增暖白精修 / 沉浸暗场 / 内容卡片三套主题；颜色改由主题调色板提供（`AppTheme.kt`），暖白精修数值与 0.7.2 一致。我的页新增齿轮与「设置」入口，设置新增 外观 › 主题样式；主题样式页点选即时生效并保存在 `hongguo_local`（`theme_style`、`theme_dark_follows_system`）。0.7.3 首次启动弹出主题选择，仅在弹窗内预览，确认或“暂不选择”/返回后写入 `theme_onboarding_done`，并以 Snackbar 提示可在设置中切换；启动更新提示在主题选择完成前只延迟显示，其生命周期回调照常运行。播放取链与 0.7.2 相同。
- 云端构建（与发布签名无关）：`:app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug` 通过，单元测试 235 项全部通过，Lint 无错误、无新增警告。新增 `AppThemeStyleTest`：持久化键稳定、未知值回退暖白、只有沉浸暗场为深色、暖白关键色值与 0.7.2 一致，三套主题正文、次要文字、按钮文字、强调文字与提示条对比度均不低于 4.5:1。
- 界面流程（Robolectric 模拟，非真机，在代码审查修复前运行）：`ThemeOnboardingFlowTest`（选择并保存、不再出现；返回键保留默认）、`ThemeSettingsFlowTest`（设置入口、三选一、深色跟随开关、重建 ViewModel 后保持）与原有 `MyPageFlowTest` 分别单独运行通过；三套主题下首页、发现、我的、设置、主题样式和首次选择弹窗已截图检查。同一进程连续运行多个 Robolectric 用例时存在用例间状态串扰，原有 `NavigationFlowTest` 在未修改的 0.7.2 上同样失败，不计入本版结论。
- 独立代码审查后修复：播放页内旋转后返回时系统栏图标颜色与主题不符（播放期间主题不接管系统栏，关闭后重新应用）；系统栏改经 enableEdgeToEdge 按主题设置，使 Android 8–9 导航栏底色同样跟随主题；“可在设置中切换”提示保存在 ViewModel，等更新弹窗关闭后显示，旋转不丢失；账号页筛选标签、云片单标签与更新弹窗版本标签在深色主题下改用高对比强调色。修复后重新执行构建、单元测试与 Lint 通过，界面流程未重跑。
- 有意变化与已知限制：设置开关关闭态的滑块与描边改用次要文字色，三套主题（含暖白精修）都更易辨认，是相对 0.7.2 唯一的可见差异；冷启动时系统启动窗口仍为浅色（themes.xml），沉浸暗场用户可能看到短暂浅色闪屏。
- 待发布机器补充：原签名构建与指纹核对、`connectedDebugAndroidTest`（含新增两项，测试 runner 改为 `HongguoTestRunner` 以便既有用例跳过首次选择）、从 0.7.2 覆盖安装后本机数据保留与首次主题选择、深色模式自动切换，以及实体手机检查。

# 0.7.2 播放取链恢复

验证日期：2026-10-27（Asia/Shanghai）。versionName 0.7.2、versionCode 13。

- 背景：上游播放接口 `multi_video_model/v1` 自 2026-10-27 起拒绝每次随机合成的 iid/device_id，并不再接受签名请求，返回 HTTP 200 + 0 字节。0.7.1 的取链在同日实网对照中失败（“App 接口未返回播放数据”）。
- 修复同步自 tsukiyo-zero/hongguoTV `3889318`、jackotom/hongguo-drama 3.9 `5febca2`、sunnysky123/hongguo-web 1.1.5 `79babdf`：新增 `PlaybackDevice` 匿名注册（ttEncrypt），播放请求改用注册身份（device_id / iid / cdid）且不带签名头，UA 换为 `com.phoenix.read/71532`；优先使用内联 `video_model.video_list`，仅旧模型回退 `fallback_api`；内联片源声明加密却缺少 `spade_a` 时拒绝，不当作明文播放；空响应单独提示。目录、搜索与账号模块不变。
- 本地取舍：身份只存进程内存，与账号模块的注册设备隔离；成功注册由播放、预加载和重试共享；注册失败仅在 30 秒冷却内复用（上游 JS 实现缓存到重启），线程取消不计为失败。
- JVM 回归：新增 `PlaybackSourceTest` 17 项，覆盖 ttEncrypt 解密往返与 SHA-512 摘要、注册头无签名、19 位 ID 精确保留及非法值拒绝、并发共享一次注册、失败冷却与恢复、播放 URL 身份字段与 python quote 编码、播放头无签名、空响应提示、内联数组模型、清晰度选择、缺密钥拒绝、CDN 白名单与只取所请求分集。
- 发布机器本地构建（原签名密钥）：`:app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug` 通过，单元测试 231 项全部通过，Lint 无错误；aapt2 核对包名、versionCode 13、versionName 0.7.2；`apksigner` 证书指纹与 `release-signing.sha256` 一致。证据为上级 `qa/release072/gradle-build.log`、`step1-summary.log`、`step1-result.json`。
- 实网对照（同一分集、同一时间）：0.7.1 原代码取链失败；0.7.2 取得 1080p 加密轨道。随后用推荐榜前 3 部剧各前 2 集走完整链路（取链 → 下载 → spade 解密 → 去加密信令）6/6 成功，ffprobe 均为 HEVC + AAC，时长 113–209 秒，其中一集完整解码无错误；渐进播放路径对 2 集实测首次读取在约 1.1–1.2 MB 已下载时即返回 `ftyp`，无需等待整集。所有取链复用同一进程内匿名身份，未逐集注册；身份、密钥与完整媒体 URL 未记录。
- Android 16 模拟器（API 36）：在已装 0.7.1 并有本机记录的设备上覆盖安装 0.7.2，versionCode 12 → 13，安装身份、片单、本机设置、更新设置等 10 个私有数据文件逐字节一致，记录在上级 `qa/release072/upgrade-071-to-072-before.txt` / `upgrade-071-to-072-after.txt`。随后 `StandaloneFlowTest`（真实上游搜索 → 选集 → 渐进播放并实际渲染首帧）、`ProgressivePlaybackTest`（3 项）与 `VerticalPlayerFlowTest` 共 5 项通过，证据为 `qa/release072/device-tests.log`。
- 范围与限制：云端实网对照在海外出口网络下进行，设备测试在本机模拟器完成；未覆盖实体手机及 Android 8–15 全部版本。平台接口可能再次变化，本次样本成功不代表长期可用。

# 0.6.3 业务账号标识格式修复

验证日期：2026-10-25（Asia/Shanghai）。versionName 0.6.3、versionCode 10。

- 本人实际脱敏诊断为 `BUSINESS_ID_INVALID`、`agw=1`、`biz_user_id:string`、`has_set_username=true`。这明确定位到本地数字格式限制，不能继续将该案例解释为资料缺失或会话必然不互通。没有索取或记录实际账号标识。
- 资料解析改为独立的有界不透明账号字符串规则，原样保留大小写、Unicode、前导零和合法符号；拒绝 JSON 对象/数组/布尔/浮点或原生负数被强制转成账号。新兼容格式要求同一份当前本人资料响应的正向网关状态；不回退其他 UID、昵称或设备身份。
- 同步修正账号资料、账号缓存键、登录和重启恢复，账号切换仍逐字精确比较；内容、设备与安装 ID 保持原数字规则。原始长整数的精度保护只处理正数，避免原生大负数被当作不透明字符串。
- 协议回归使用与真实诊断结构一致的合成账号，覆盖成功读取、授权未确认、来源门禁、Unicode/长度边界、无效类型、匿名/设备身份拒绝、存储往返、重启及旧播放器隔离。它验证已定位的代码缺陷，不等同于已经取得用户本人最终登录或片单成功结果。
- 最终构建、协议与状态回归、Lint 通过；Android 16 模拟器验证包含非数字账号 ID 的真实 Keystore 加密读写、官网会话保留/退出、登录入口及原有片单、设置和播放操作。证据为上级 `qa/build-063-final.log`、`device-063-final-account.log`、`device-063-final-website.log`、`device-063-final.log`。
- 从 0.6.2 覆盖升级，本机设备身份、设置、收藏与历史文件保持逐字节一致，记录在上级 `qa/upgrade-062-to-063-before.txt` / `upgrade-062-to-063-after.txt`。版本及签名与既有更新约定一致。

已保留的 0.6.2 官网会话可以在覆盖升级后直接重读资料。实际昵称、片单、收藏及跨设备进度继续由本人核对。

# 0.6.2 官网会话保留与账号诊断

验证日期：2026-10-25（Asia/Shanghai）。versionName 0.6.2、versionCode 9。

- 用户在 0.6.1 提供实际结果：官网会话已经验证，但 App 资料没有有效业务身份。因此此前的官网解析修复不能等同于个人手机云账号接通，本次发布不宣称该问题已经解决。
- 网站与 App 来源分别验证；仅用户明确选择 App 登录态导入时跳过官网产品校验，仍严格要求有效且非设备/安装身份的业务 ID。没有使用 Passport UID、昵称、内部请求 ID 或 `code=0` 替代授权。
- 业务资料失败后加密保留已验证官网会话，支持显式重读、退出和重启恢复；没有账号所有者，不启动云片单或写入。新过期候选不能误删已保存的另一会话，迟到回调不能在退出后恢复会话；成功后清除旧失败诊断。
- 诊断只保留固定分类、白名单字段类型、布尔标志与严格数字网关状态，不保存身份值或服务端原文；只有主动点击才写入剪贴板。未添加猜测的 Cookie-to-token 转换、自动枚举登录接口或业务账号初始化写操作。
- 真实匿名只读对照再次确认：某些接口在无登录态时仍返回 `code=0`，不能作为鉴权探针；官网的通用 SDK 具备某项能力也不代表本产品有使用权限。证据在上级 `qa/account-062-anonymous-evidence-20261025.json`、`account-auth-cross-aid-evidence-20261025.md`。
- 最终构建、协议/状态/旧格式兼容回归与 Lint 通过；Android 16 模拟器验证网站会话恢复、云权限关闭、导入来源切换清空输入、显式退出，以及原有账号回执、加密保存、页面、片单与播放交互。证据为上级 `qa/build-062-final.log`、`device-062-website-session.log`、`device-062-final.log`。
- 从实际发布的 0.6.1 覆盖升级后，设备身份、设置、本机收藏与历史文件逐字节保持不变，记录为上级 `qa/upgrade-061-to-062-before.txt` / `upgrade-061-to-062-after.txt`。APK 元数据和签名与既有升级规则一致。

手机云账号互通仍需要用户本人失败响应的脱敏结构证据；本次包提供获取该证据及避免重复发码的路径。

# 0.6.1 登录验证兼容修复

验证日期：2026-10-25（Asia/Shanghai）。versionName 0.6.1、versionCode 8，包名及最低系统要求保持不变。

- 本次依据用户反馈定位到三种登录共同的后置校验。官网当前允许 `has_login=true/1` 而不返回数字 UID，也支持外层状态及 `data.user`；原实现强制数字官网 UID 并判断未有官方语义依据的标志，会拒绝官网支持的响应。已修正，并继续要求 App 返回有效业务身份。
- 对照官网当前账号组件与 Passport SDK 核对实际路径、状态解析和 CSRF 默认令牌回退；资料请求与网页登录使用同一桌面 UA。注册设备 Cookie 按原域、根路径与白名单筛选，单独加密保存，仅用于 App 请求，`install_id` 与已保存 `iid` 一致。旧加密凭据格式保持兼容。
- 构建、协议与状态回归、Lint 已通过。定向覆盖无公开 UID、外层/嵌套响应、匿名与异常信号、真实业务 ID 约束、CSRF、Cookie 作用域、设备身份复用、失败阶段及原始异常脱敏。
- Android 16 模拟器验证跨进程一次性登录回执、官网来源限制、包含新增设备 Cookie 的真实 Keystore 加密读写与篡改拒绝、登录入口及原有本机片单、设置和播放操作；匿名二维码和设备注册探测通过，未发送短信或操作个人账号。
- 以已发布的 0.6.0 APK 覆盖安装本次构建，升级前后 `installation.xml`、`hongguo_local.xml`、`hongguo_library.xml` 完全一致，未卸载或清除用户数据。
- 具体证据位于上级 `qa/build-061-final.log`、`device-061-final.log`、`upgrade-060-to-061-before.txt`、`upgrade-060-to-061-after.txt` 与 `account-auth-official-evidence-20261025.md`；对应 JVM XML 与 Lint 报告位于本地构建目录。
- 这些结果证明已修复的契约差异及回归范围；没有取得用户真实登录成功响应，不能据此确认此次手机登录已恢复。需本人升级后重新登录并核对身份与片单；如仍失败，新提示会区分官网会话、设备初始化及 App 资料校验。

# 0.6.0 个人账号本地测试版

验证日期：2026-10-24（Asia/Shanghai）。源码与本地 APK 为 versionName 0.6.0、versionCode 7，包名 `com.hongguo.android`，minSdk 26。GitHub 已发布版本和更新清单仍是 0.5.1。

- `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest` 通过。147 项 JVM 测试全部通过；Lint 为 0 errors、41 warnings、1 hint，没有新增 baseline 或忽略错误。
- 账号协议测试覆盖官网与 App 资料双校验、匿名/空会话拒绝、19 位 ID、设备身份复用、响应大小与错误结构、同源 Cookie、禁止跨域重定向和写入自动重放、取消及签名固定向量。
- 状态测试覆盖账号恢复与断网、迟到磁盘读取/登录结果、账号切换、登录持久化失败、收藏回读不确定与旧读取保护、进度观测的 IO 持久化/15 秒节流/强制刷新、旧确认保护新进度、退出写入失败的加密文件擦除后备。
- Android 16 / API 36.1 模拟器完整同批通过 14 项设备测试：AccountSecurityDeviceTest 3 项、AccountUiFlowTest 1 项、AccountAnonymousProbeTest 2 项、MyPageFlowTest 1 项、LibraryFlowTest 1 项、PlayerControlsTest 5 项、VerticalPlayerFlowTest 1 项。
- 设备上验证真实 Keystore AES-GCM 读写、密文无明文凭据、篡改拒绝、跨进程一次性登录回执、官网顶层 HTTPS 来源限制、账号入口/无效手机号禁止发送、本机记录保持，以及原有控制与真实媒体的首帧、暂停、拖动、重建、上下划、自动下一集与选集。
- 匿名联网探测已取得可解码的官网二维码，并确认未扫码不能视为已认证；匿名设备注册返回有效设备及安装身份。没有发送短信、扫描确认二维码或登录任何个人账号。
- 手机官网页面实测已出现官方“登录红果短剧”对话框、验证码登录、获取验证码、登录/注册及扫码区域。修复了 Macintosh 桌面 UA 在触屏环境被官网当作 iPad、从而不挂载 PC 登录组件的问题，改用 Windows 桌面 UA；未注入平台/触屏属性，未发送短信或提交登录表单。XML 证据为上级 `qa/hongguo-060-official-login-windows.xml`。
- 真实切集测试首轮出现一次第二集准备失败，单独重试及随后完整 14 项同批回归均通过。未发现预加载取消向新请求传播的确定代码问题；保留该网络/上游瞬态记录，不将其解释为全部片源稳定性证明。
- APK 包名、versionCode/name、API 26 和签名证书已核对，证书 SHA-256 与 `release-signing.sha256` 一致；可以覆盖既有同签名安装。本次只提供本地测试包和对应源码，不替换 GitHub Release 或现有 `dist/update.json`。
- 个人账号及跨设备写回仍待本人验收：实际短信/官网授权、昵称与 UID 核对、收藏增删、手机片单回读、云端集号和毫秒位置。账户历史仅最近 50 部，预约各 20 部，收藏分页未宣称完整。实体手机及 Android 8–15 尚未验收。

最终交付 APK 重新安装后，14 项设备用例在同批再次全部通过（31.915 秒）；147 项 JVM 用例仍全部通过。主要证据：`build-060-final-package.log`、`device-060-delivery.log`、JVM XML 和 Lint 报告；界面及匿名网页登录证据在上级 `qa/`。

# 0.5.1 验证记录

验证日期：2026-10-24（Asia/Shanghai）。versionName 0.5.1、versionCode 6，包名 `com.hongguo.android`、minSdk 26，沿用既有签名证书。

- 最终升版后 assembleDebug、assembleDebugAndroidTest、107 项 JVM 测试通过；Lint 为 0 errors、30 warnings、1 hint。
- 最终 APK 在 Android 16 独立模拟器通过 12 项设备测试：5 项进度条控件交互、7 项更新安装包拒绝边界。倍速、暂停、拖动、Activity 重建、跨集和连播的真实上游回归在本次功能开发阶段通过，见下方记录。
- APK 元数据与签名已核对：versionCode 6 / versionName 0.5.1 / API 26，证书 SHA-256 与 `release-signing.sha256` 完全相同。
- GitHub Latest 已发布为正式 `v0.5.1`（非草稿、非 prerelease），对应源码提交 `2011b52`。APK、完整源码 ZIP、update.json、SHA256SUMS-0.5.1.txt 四份附件的 GitHub digest 和大小均与本地一致；源码 ZIP 与标签提交的源码一致，无密钥、本机配置或 Git 内部目录。
- GitHub 直连、gh-proxy.com、ghfast.top 三路匿名 latest 清单均为 versionCode 6 / versionName 0.5.1，753 字节，与本地清单逐字节一致。三路完整 APK 均为 15,360,111 字节，SHA-256 为 `a52ea4e53edda4631e3fa52633a6406c1d72d1c4232ed1f334c5835e8cdc68b3`，全部通过；本次完整 APK 获取时间依次约 5.38、9.34、5.87 秒，仅代表此次网络。
- 模拟器保留数据并覆盖装回真实已发布的 0.5.0；旧版从“我的 → 检查更新”发现 0.5.1，经加速线路 1 下载并通过应用校验，设备缓存包 SHA-256 与公开发布包完全相同。经 Android 系统更新确认、Play Protect 扫描显示安全并继续安装后，安装器显示“App updated”，PackageManager 确认为 code 6 / 0.5.1。
- 实际覆盖安装前后 `installation.xml`、`hongguo_local.xml`、`hongguo_library.xml` 的 SHA-256 完全一致，设备身份、收藏、历史与续播设置保持不变。测试数据包含 1 部收藏、1 部历史及非零集内续播位置；未卸载旧版或清除数据。
- 更新后在“我的”再次经加速线路 1 检查更新，显示“当前已是最新版本（0.5.1）”。截图及三路下载、安装包哈希与数据保留记录保存在项目上级 `qa/` 下。本轮升级验证为 Android 16 模拟器，未将其等同于实体手机验证。

# 播放页优化验证（升版前本地测试）

验证日期：2026-10-24（Asia/Shanghai）。保留 0.5.0 / versionCode 5，仅生成本地测试包，未更新 GitHub Release 或在线更新清单。

- 进度条改为统一绘制细轨道、缓冲进度、已播放进度和圆形滑块，触摸高度 48 dp；拖动时显示目标时间，松手立即同步播放器位置。倍速提供 0.5×、0.75×、1×、1.25×、1.5×、2×，在本机保存并跨剧集与播放器重建生效。
- assembleDebug、assembleDebugAndroidTest、107 项 JVM 测试通过；Lint 为 0 errors、30 warnings、1 hint，未增加警告。
- Android 16 独立模拟器的 5 项 PlayerControlsTest 全部通过：真实轨道首尾点击、无障碍 SetProgress、禁用控件、取消拖动后释放交互及再次拖动。端点测试使用实际布局坐标，避免误点 Material3 向两侧各扩出的 10 dp 无障碍语义边界。
- VerticalPlayerFlowTest 在同一独立模拟器复测通过：暂停时从 UI 选择 1.5×，实际 ExoPlayer 保持同一实例、位置、暂停状态与原始音调；拖动进度不误切集；Activity 重建恢复位置、暂停及倍率；新 ViewModel 读取已保存倍率；上下滑、自动连播、选集均继承倍率，始终至多一个播放器，离开播放页后释放。
- 测试中发生过上游准备失败，完整流程单独复测通过，不据此保证上游持续可用。旧模拟器仅剩约 387 MiB 时系统删除了活动媒体缓存，导致另一次跳转失败；最终验证使用新建 12 GiB 数据分区、约 10 GiB 可用空间的独立模拟器，未为此更改媒体缓存代码。
- 截图人工检查进度轨道、滑块及倍速面板正常，文件位于项目上级 `qa/hongguo-player-controls.png`、`qa/hongguo-player-speed-sheet.png`。本轮仅验证模拟器，未验证实体手机。
- 本地测试包：`../dist/hongguo-android-player-controls-test.apk`，15,716,754 字节，SHA-256 为 `25ef01f3a24a390c41c10d50807d67d1f44b069c2cb1643b340942275ceb3055`。签名证书与 `release-signing.sha256` 一致，可用于同签名本地覆盖测试。

# 0.5.0 验证记录

验证日期：2026-10-23（Asia/Shanghai）。versionName 0.5.0、versionCode 5，包名及签名沿用此前测试版。

- assembleDebug、assembleDebugAndroidTest 成功；107 项 JVM 测试全部通过，Lint 为 0 errors、30 warnings、1 hint。
- Android 16 模拟器共 16 项设备用例通过：发现页、收藏历史、真实搜索选集播放续播、全屏上下滑集、我的及设置各 1 项，渐进播放 3 项、安装包拒绝边界 7 项、代理线路 UI 集成 1 项。媒体兼容性修复后，重新安装构建并重跑真实播放、上下滑集和渐进播放 5 项，全部通过。
- ProgressivePlaybackTest 用设备 AVC 编码器生成视频，经生产渐进会话和真实 Media3 解码器，在受控限速下证明首帧出现时仍有未下载区块；拖到后段会获取缺失区块并继续解码。另覆盖 DataSpec/EOF、单个 reader 取消及会话复用、旧播放器读取取消后新 source 仍可使用。
- StandaloneFlowTest 删除首集完整缓存，强制真实上游首集使用渐进会话并渲染首帧；通过 Activity 重建恢复、第二集播放、进度拖动、重播、至少 4 秒的历史续播与收藏。未使用自建服务器或替代视频。
- 实网测试修复了对标准 roll/prol 恢复分组的过度拒绝；它们原样保留，加密覆盖 seig 及未知分组仍拒绝。新增两项 JVM 回归覆盖分组保留及拒绝边界。独立真实片源探针在 10,163,913 字节媒体中取得 1,251,017 字节即完成渐进准备，尚未下载整集；这只代表该次片源。
- VerticalPlayerFlowTest 通过首集边界拖动、短拖动后保持原暂停状态，上下滑、播完自动下一集、选集跳转和返回详情；同时校验最多绑定一个播放器，旧播放器释放。
- MyPageFlowTest 通过底部“我的”进入历史并返回；三个设置开关持久化并由新 ViewModel 恢复；更新从“我的”进入，首页无更新按钮，底部无独立历史导航。截图检查“我的”、系统设置页面布局正常。

## 0.5.0 发布与实际覆盖更新

- GitHub Latest 为正式 v0.5.0，对应源码提交 802fe0a；APK、对应完整源码 ZIP、update.json、SHA256SUMS-0.5.0.txt 四个资产的大小和 GitHub digest 均匹配本地。
- GitHub 直连与 gh-proxy.com、ghfast.top 三路匿名 latest 清单均为 code 5、786 字节，与本地清单逐字节一致；三路完整 APK 均为 15,702,481 字节，SHA-256 为 faa1d8ebbc5a77003c6128285790505c09a25f3aa043d10f73c4a99ae215ef63。
- 本次网络中，三路完整 APK 首次请求均成功，耗时依次为 12.30、7.47、8.57 秒。ghfast.top 的清单经同域根相对跳转取得，客户端支持该路径。时间只代表本次测试网络，公共代理不能保证持续可用。
- 模拟器保留数据并装回真实已发布的 0.4.0；在旧版更新窗口选择加速线路 1，实际下载公开 0.5.0，应用私有缓存包的 SHA-256 与发布包一致。
- 经系统更新确认、Play 保护机制扫描和继续安装，安装器显示“应用已更新”，PackageManager 确认为 versionCode 5 / versionName 0.5.0。安装前后 installation.xml、hongguo_local.xml、hongguo_library.xml 的 SHA-256 完全一致，设备身份、续播设置、收藏和历史均保留。
- 打开已安装版本，“我的”可进入原历史并继续真实视频；在“我的”检查更新，经加速线路 1 返回“当前已是最新版本（0.5.0）”。全屏画面、选集入口与进度布局截图检查正常。

## 播放与缓存范围

常见非碎片 CENC MP4 使用 Range 取块与按需解密，媒体不支持该路径时走完整缓存兼容回退。下一集预热仅在前台、开关开启、当前首帧已渲染且缓冲至少 5 秒时启动；索引与样本探测之外，额外预热最多 512 KiB 的文件前段。渐进缓存与完整缓存各有独立 512 MiB 额度，会话关闭会清除渐进缓存。本轮未测量所有网络下的流量与缓存峰值。

尚未在实体手机或 Android 8–15 设备验证，也未穷举全部编码与封装。下方保留旧版本当时的验证结果。

# 0.4.0 验证记录

验证日期：2026-10-23（Asia/Shanghai）。versionCode 4，包名及签名沿用此前测试版。

- assembleDebug 成功；96 项 JVM 测试全部通过，Lint 为 0 errors、27 warnings、1 hint。
- 新增自动线路顺序、指定单线路、HTTP/超时/HTML/错误清单后的回退、取消后禁止回退、每条线路独立临时文件与清理、错误 SHA-256 回退、APK 身份错误终止、低速停滞判断、代理白名单和嵌套目标边界验证。
- 代理实测只访问公开 GitHub 发布资源，不携带凭据。两代理均取得与 GitHub 原件一致的 0.3.0 更新清单，并完整下载 15,489,913 字节 APK；SHA-256 均为 a3d75d7d6c84e190dab68317638ca1be75d3f0c18b0ad7de95eb84d914c80bb6。
- 模拟器中真实 UI 选中加速线路 1、线路 2 并分别检查更新成功；选择持久化后，新 UpdateViewModel 实例能恢复线路，最后恢复测试前偏好。
- 11 项设备测试整组通过：发现页、收藏历史、真实搜索选集播放续播各 1 项，安装包拒绝边界 7 项，代理线路 UI 集成 1 项。
- 设备测试定位并修复了 Android URI.resolve 对代理路径中嵌入 https:// 的斜杠处理：共享跳转解析保留代理根相对 Location 的原始路径，随后重新检查 HTTPS、主机白名单与内嵌 GitHub Release 目标。实际 ghfast.top latest 的 302 跳转现已验证可读。

## 0.4.0 发布后的真实加速升级

- GitHub Latest 为 v0.4.0，对应应用源码提交 5d5dbcd；四个发布资产上传后均核对 GitHub 的 sha256 digest 与大小，公开清单为 versionCode 4。
- 两代理 latest 清单首次请求即返回版本 4，与本地发布清单逐字节一致。gh-proxy.com 为 HTTP 200，无跳转；ghfast.top 经一次同域根相对 302 跳转后 HTTP 200。
- 两代理均在单次匿名 GET 内完整返回本版 APK，无需续传：gh-proxy.com 约 13.10 秒，ghfast.top 约 9.47 秒。这些时间仅代表本次测试网络。
- APK 大小均为 15,520,706 字节，SHA-256 均为 bd12e246323d4a5708d89b87131c30b7934acfd6d5f76ccf3ff22c6c7d7a63d8，与 GitHub 和本地发布包一致。
- 模拟器安装仅供测试的同代码低版本号包（code 3 / 0.3.0-proxy-qa，不对外发布），在 UI 指定加速线路 1，实际下载公开的 0.4.0。应用校验通过，设备缓存包 SHA 与发布包一致；经系统安装确认和扫描后，安装器显示“应用已更新”，PackageManager 确认 code 4 / 0.4.0。
- 覆盖安装前后 installation.xml、hongguo_local.xml、hongguo_library.xml 的 SHA-256 完全相同，设备身份、续播、收藏和历史均保留。

公共代理可用性取决于网络及服务状态，不能保证任何网络下均可下载；应用保留直连与另一条代理作为选择。尚未在实体手机或 Android 8–15 设备验证。

# 0.3.0 验证记录

验证日期：2026-10-23（Asia/Shanghai）。包名 com.hongguo.android，versionCode 3；Android 8.0 及以上。

- assembleDebug 成功，APK 与此前 0.1/0.2 测试版使用相同证书，指纹见 release-signing.sha256。
- JVM 测试 72/72 通过：保留此前 47 项，新增清单模型 11、匿名 HTTP 6、更新包文件与地址边界 8 项。
- Lint：0 errors、23 warnings、1 hint。
- Android 16 模拟器真实内容回归：DiscoveryFlowTest、LibraryFlowTest、StandaloneFlowTest 全部通过，覆盖推荐、分类、搜索、选集、实际首帧、续播和收藏历史。
- 更新元数据测试覆盖整数版本比较、应用 ID、同仓库 APK 地址、HTTPS 跳转主机限制、128 KiB 上限、损坏 UTF-8、超时和不泄露地址的错误信息。
- 文件测试覆盖大小、ZIP 头和 SHA-256 校验、篡改、取消及异常下载地址。
- UpdateInstallerFlowTest：7/7 通过。使用设备已安装 APK，验证错误版本、错误包名、同长度篡改、截断、错误头、未经登记的文件和目录边界均被拒绝。两项安装权限用例由宿主 adb 在测试前允许、测试后恢复；测试进程不修改安装 app-op。

## GitHub 在线更新实测

发布 tag：v0.3.0，对应应用源码提交 32c6b57446ec0719d435c59ef3ee085d7ab3103b。

- 公开的 latest/download/update.json 可匿名取得；清单指向固定 v0.3.0 APK，匿名下载后的大小为 15,489,913 字节，SHA-256 为 a3d75d7d6c84e190dab68317638ca1be75d3f0c18b0ad7de95eb84d914c80bb6，与本地 APK 及 GitHub 上传资产 digest 一致。
- APK、对应完整源码 ZIP、update.json、SHA256SUMS-0.3.0.txt 四个资产均核对大小与 GitHub sha256 digest 后发布，release 为 Latest、非草稿、非 prerelease。
- 先保留旧版数据，以相同更新代码构建仅供 QA 的 versionCode=2 / versionName=0.2.0-update-qa；该包不作为发布资产。普通 0.2.0-test 本身没有更新器，需要先手动安装 0.3.0。
- Android 16 模拟器内手动检查实际 GitHub 清单，显示 0.3.0、更新说明与包大小；实际下载显示进度。中途取消显示已取消，cache/updates 不残留临时包；随后重试并完成真实公开 APK 下载与校验。
- 首次安装进入系统来源权限页面，授权返回后打开系统安装确认。经设备的 Play 保护机制扫描并继续安装，安装器显示“应用已更新”；PackageManager 实际版本为 code 3 / name 0.3.0。
- 系统安装前后 installation.xml、hongguo_local.xml、hongguo_library.xml 的 SHA-256 完全一致，设备身份、续播和收藏历史数据保留。
- 打开已安装的 0.3.0 再检查实际清单，显示“当前已是最新版本（0.3.0）”。

实体手机以及 Android 8–15 设备兼容性尚未验证。GitHub 和上游片源的网络可达性取决于用户网络。

# 0.2.0-test 验证记录

验证日期：2026-10-23（Asia/Shanghai）。

## 安装包

- 包名：com.hongguo.android；versionName：0.2.0-test；versionCode：2。
- Android 8.0（API 26）及以上，compileSdk / targetSdk 为 36。
- JDK 21、Gradle 8.13、Android Gradle Plugin 8.13.2。
- assembleDebug 成功；APK Signature Scheme v2 签名校验成功。
- 与 0.1.0-test 使用同一签名，保留 arm64-v8a、armeabi-v7a、x86、x86_64 支持。

## 自动检查

- JVM 测试 47/47 通过：核心 12、媒体 6、发现页分页 10、发现页映射 7、收藏历史编解码 12。
- Android Lint：0 errors、23 warnings、1 hint；未屏蔽错误。警告主要为依赖更新提示、Locale 与布局 API 建议。
- 三组 Android UI 测试全部通过；播放组另加非零时间点的历史续播验证并单独通过。

## 真实安卓链路

设备：Medium_Phone_API_36.1 模拟器，Android 16。内容源由 APK 直接访问；视频由手机进程下载和处理，没有使用自建后端或替代视频。

DiscoveryFlowTest：

- 首页真实短剧热度推荐首屏、续页、去重及游标前进。
- 最新短剧及明确标注的漫剧榜单均返回真实数据。
- 分类加载真实主题和排序等筛选项；修改草稿不改变已应用条件，应用后请求对应数据。
- 切换短剧/漫剧时重置旧条件并加载匹配的筛选面板与结果。

LibraryFlowTest：

- 收藏单条移除、清空确认/取消、历史单条删除及清空。
- 收藏和历史独立，清空一份不删除另一份。
- SharedPreferences 单快照落盘及重新构造读取；长 ID 保持字符串。
- 已删除的历史不会被旧位置更新重新创建。

StandaloneFlowTest：

- 保留真实搜索、选集、本机媒体处理、两集首帧播放、拖动进度及播放器重建恢复。
- 详情收藏不会提前创建历史，真正首帧才建立历史记录。
- 历史条目点击后自动恢复相应集数与集内位置；额外实测保存至少 4 秒的位置后继续播放，播放器进度达到保存点。
- 缓存重播仍可实际渲染视频帧。

## 覆盖安装和进程重启

先安装 0.1.0-test 并实际搜索/播放，再覆盖安装 0.2.0-test。设备身份文件及原续播配置的前后 SHA-256 保持一致。

新收藏和历史写入后，执行 am force-stop 并冷启动。两份列表均能从 UI 恢复，持久化快照前后校验一致。

## 本轮修复的接口问题

原项目列表请求默认未签名，实测上游会返回空 HTTP 200。本版默认使用已有签名逻辑发送列表请求，真实推荐、上新及筛选已验证可用；空响应会显示内容服务错误，不再伪装为空列表。

## 范围与限制

- 未连接实体手机，Android 8–15 的实际设备兼容性仍待测试。
- 未穷举全部剧集、筛选组合、编码与特殊 MP4 布局；片源可用性随上游变化。
- 首页为热度、上新及榜单，不提供个性化推荐。
- 收藏和历史仅在本机保存，各最多 200 部；清除数据或卸载会删除这些数据。
- 0.2.0-test 首播仍需整集下载并处理，当时没有边下载边播放、FFmpeg 兜底、后台播放或批量离线下载；0.5.0 的渐进播放范围见文首。

## 重跑

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest
```

联网 UI 测试会使用真实内容并下载视频，需要可访问上游的网络。测试覆盖安装时，应先安装旧版，再用 adb install -r 安装新版；不要先卸载旧版。
