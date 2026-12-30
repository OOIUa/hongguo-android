# Sources and notices

This Android application is distributed under GPL-3.0-only. See LICENSE.

The protocol and media core are adapted from sunnysky123/hongguo-web:

- Java baseline: v1.0.7, commit a54a5de88c77ea81b8d5d39bdfec51cecebb40c3.
- Current behavior reference: v1.1.4, commit 71d25c2e23c2663d9bc7f1e52a4ed44fd878050b.
- Source: https://github.com/sunnysky123/hongguo-web
- Copyright (c) 2026 sunnysky123. The upstream MIT notice is preserved in app/src/main/assets/licenses/hongguo-web-MIT.txt.

Upstream PureSign, Sm3 and WebSource identify jackotom/hongguo-drama as an implementation source under GPL-3.0. These attribution comments are preserved, and the GPL-3.0 text is included in app/src/main/assets/licenses/GPL-3.0.txt.

- Source: https://github.com/jackotom/hongguo-drama

Android adaptations replace desktop configuration, console handling, HTTP service routing, process launching and FFmpeg invocation. The Android application calls the protocol and media core in its own process and reads prepared media as local files.

AndroidX, Kotlin, Kotlin Coroutines and Coil are used as build/runtime dependencies. Their original dependency metadata and license notices remain applicable. The Gradle wrapper is from Gradle 8.13.

Complete application source, build scripts and modifications accompany the test APK in this project directory. No signing private key, local SDK configuration or build cache is part of the source distribution.

## Personal account integration (0.6.0)

The native account protocol in `app/src/main/java/com/hongguo/account/protocol/` is adapted from:

- tsukiyo-zero/hongguoTV, commit `34c793055fa897075d9061dc7d62ee84031ef855` (2026-10-24), GPL-3.0-only.
  https://github.com/tsukiyo-zero/hongguoTV/tree/34c793055fa897075d9061dc7d62ee84031ef855/kotlin-tv
- Its original account device/login reference is charlie901208/HGTV, `feat/phone-login` (GPL-3.0-only), as identified in the upstream NOTICE.
  https://github.com/charlie901208/HGTV/tree/feat/phone-login
- Account endpoint and parsing references include pan8664716/HGTV, commit `ad69d589bbf472e72ce4f2e985a376f8a10bf99a` (GPL-3.0-only).
  https://github.com/pan8664716/HGTV/tree/ad69d589bbf472e72ce4f2e985a376f8a10bf99a
- The account request signer originated from the Kotlin port of woshishiq1/drpys, commit `22261adfa31435e3b3ef5a730b8a2a75bcaf1715`, GPL-3.0.
  https://github.com/woshishiq1/drpys/tree/22261adfa31435e3b3ef5a730b8a2a75bcaf1715

Original authors' copyrights and SPDX notices are retained. The Compose account UI, encrypted account state, lifecycle isolation and durable progress scheduling are adapted or implemented for this application. No private account samples, credentials, proprietary desktop binaries or unlicensed account implementations are bundled.

Additional runtime dependencies: OkHttp 4.12.0 and Okio (Apache-2.0), Bouncy Castle bcprov-jdk18on 1.79 (MIT). The upstream notices and license texts are included under `app/src/main/assets/licenses/` and in corresponding source. org.json, MockWebServer and kotlinx-coroutines-test are used only for JVM tests; Android supplies its built-in JSON implementation.

## Playback recovery (0.7.2)

On 2026-10-27 the upstream playback endpoint began rejecting per-request synthetic device IDs and signed requests. `app/src/main/java/com/hongguo/api/service/PlaybackDevice.java` (anonymous device registration via ttEncrypt) and the unsigned playback request / inline `video_list` handling in `AppSource.java` were synchronized from:

- tsukiyo-zero/hongguoTV, commit `388931852ddc614db8b00775a3dc54c5ede6307f` (2026-10-27), GPL-3.0-only — `kotlin-tv/core/.../DeviceRegister.kt` and `PlaybackDeviceSession.kt`.
  https://github.com/tsukiyo-zero/hongguoTV/tree/388931852ddc614db8b00775a3dc54c5ede6307f/kotlin-tv
- jackotom/hongguo-drama 3.9, commit `5febca2e5fca0fff4f4a5f21db50f5de75cbeab6` (2026-10-27), GPL-3.0-only — `src/native/playback-device.js` and `src/native/app-source.js`.
  https://github.com/jackotom/hongguo-drama/tree/5febca2e5fca0fff4f4a5f21db50f5de75cbeab6
- sunnysky123/hongguo-web 1.1.5, commit `79babdfefb6a80284e371b1ba14be897f7988c96` (2026-10-27), MIT — `server/src/service/playback-device.js` and `app-source.js`.
  https://github.com/sunnysky123/hongguo-web/tree/79babdfefb6a80284e371b1ba14be897f7988c96

Local changes: the registered identity (device_id / iid / cdid only) is kept in process memory and is fully separate from the personal account module; no device token, cookie or raw response is stored. Successful registration is shared by playback, prefetch and retries; a failed registration is reused only for a 30-second cooldown instead of until process restart, because an Android process may first play while offline and then stay resident.

## Playback source sync (0.7.10)

- `AppSource.java` playback request now sends `device_level=1` instead of 3. At level 3 the server delivers some episodes' 360P–720P renditions as bytevc2, which Android cannot decode, leaving only 1080P. Synchronized from tsukiyo-zero/hongguoTV, commit `ef61f68105e832fefe79baf069ca2feb2d11ebe6` (2026-10-29, TV 0.1.12), GPL-3.0-only — `kotlin-tv/core/.../ContentRepository.kt`.
  https://github.com/tsukiyo-zero/hongguoTV/tree/ef61f68105e832fefe79baf069ca2feb2d11ebe6/kotlin-tv
- An empty playback response (suspected rejected anonymous identity) now triggers one renewed device registration and a single retry; a second empty response, or a failed renewal, is reported as before. Synchronized from jackotom/hongguo-drama 5.0, commit `1fa218a196478c9bd3908bea9666bc23f23b921f` (2026-10-30), GPL-3.0-only — `src/native/app-source.js` and `src/native/playback-device.js`.
  https://github.com/jackotom/hongguo-drama/tree/1fa218a196478c9bd3908bea9666bc23f23b921f

Local changes: concurrent callers that see the same rejected identity share one renewal; renewal still honors the 30-second registration failure cooldown, and a cancelled playback thread does not retry.

## video_tab playback model (0.7.12)

On 2026-11-02 the `POST /novel/player/multi_video_model/v1/` endpoint began answering every request with HTTP 200 and an empty body. `AppSource.java` now first requests `GET /reading/bookapi/video_tab/multi_video_model/v1/` once (registered anonymous identity, unsigned, every `GetVideoModelRequest` field, `device_level=1`) and falls back to the previous flow when that fails. Synchronized from tsukiyo-zero/hongguoTV, commit `8fc02a4aa768` (2026-11-02, TV 0.1.15), GPL-3.0-only — `kotlin-tv/core/.../ContentRepository.kt` `tabVideoModel`.
  https://github.com/tsukiyo-zero/hongguoTV/tree/eddeb64e2436/kotlin-tv

Local changes: no registration cookie is sent (verified unnecessary on 2026-11-02). The endpoint serves bytevc2 below 1080P, which is filtered out as before, so playback is currently 1080P only.

The fallback's empty-response retry now renews the identity, waits 300 ms and retries once on `api5-normal-hl.fqnovel.com` over a fresh connection; if renewal fails it retries with the previous identity instead of giving up. Synchronized from jackotom/hongguo-drama 5.4, commit `93e694e3f4ab` (2026-11-02), GPL-3.0-only — `src/native/app-source.js` `fetchAppPlayUrl`. Its restored request signing is not adopted: hongguoTV reports that fully signed requests to the old endpoint are also answered with 0 bytes.
  https://github.com/jackotom/hongguo-drama/tree/93e694e3f4ab

## Related works, seasons and reservations

`app/src/main/java/com/hongguo/account/protocol/RelatedWorks.kt` (request parameters, cell parsing) is adapted from tsukiyo-zero/hongguoTV, commit `f22bb3f` (2026-11-03), GPL-3.0-only — `kotlin-tv/core/.../RelatedWorks.kt` and `ContentRepository.kt` `related`. The reservation request was already adapted from the same project's `CloudAccount.kt` `reserve`.
  https://github.com/tsukiyo-zero/hongguoTV/tree/f22bb3f/kotlin-tv

Local changes: content types 1 and 1002 are also accepted, because anonymous requests on 2026-11-04 returned them as a playable drama family. The next season is taken from the single gap in the season numbering, and autoplay only follows that result. Reservations are confirmed by a separate list read and never retried; no reservation has been submitted on a real account here.

## Website boards, suggestions, likes, watch records and account counters

`app/src/main/java/com/hongguo/account/protocol/WebsiteCatalog.kt` (rank routes, page data shape, suggestion request) is adapted from tsukiyo-zero/hongguoTV, commit `f22bb3f` (2026-11-03), GPL-3.0-only — `kotlin-tv/core/.../RankBrowser.kt`, `ComicRank.kt` and `ContentRepository.kt`. The like list and account counters follow charlie901208/HGTV `android/core/.../Account.kt` and `ContentRepository.kt`, GPL-3.0-only. The watch record request and fields follow jackotom/hongguo-drama 5.6, GPL-3.0-only — `src/native/account-session.js`.

Local changes: the rank payload is read with a small attribute parser instead of Jsoup, and the first page omits `?page=1` because the site redirects it. Like and watch record names come from the detail batch, because the list title is often a synopsis. Website requests never carry account cookies. Watch records and account counters are best effort and leave the existing lists unchanged when they fail.

## 猜你喜欢 (0.7.10)

`app/src/main/java/com/hongguo/account/protocol/GuessFeed.kt` (request parameters, card parsing) is adapted from tsukiyo-zero/hongguoTV, commit `97c5b1d15dc2233e53f6152918c7e3cc3bbebb84` (2026-10-30), GPL-3.0-only — `kotlin-tv/core/.../RecommendationFeed.kt`, whose endpoint path and card shape reference Xanerix/guoapp `native/core/provider_hongguo_recommendations.go`.
  https://github.com/tsukiyo-zero/hongguoTV/tree/97c5b1d15dc2233e53f6152918c7e3cc3bbebb84/kotlin-tv

Local changes: signed out, the feed is requested anonymously without any cookie or account device; signed in (verified app account only), it carries the account cookie and that account's registered device_id / iid. The request uses the account transport (no redirects, no cookie jar), so the cookie cannot be forwarded to another host. The server session and offset are kept in memory per browse round and discarded on login, logout or account switch. No exposure, click or completion events are reported, and whether the signed-in results match the official App's 猜你喜欢 for the same account has not been verified on a real account.

## 猜你喜欢 110 recovery

A signed-in feed request no longer carries the account's device_id / iid: with them the server answers `110 ILLEGAL_ACCESS`, and with the login cookie alone `0 SUCCESS`. A non-zero `code` now retries the alternate hosts `api5-normal-hl` and `api5-normal-lf` from offset 0 without the old pagination session. Synchronized from tsukiyo-zero/hongguoTV, commits `4131e40`, `6263b54` and `500dc97` (2026-11-03, TV 0.1.17–0.1.19), GPL-3.0-only — `kotlin-tv/core/.../RecommendationFeed.kt`.
  https://github.com/tsukiyo-zero/hongguoTV/tree/f22bb3f/kotlin-tv

Local changes: the signed-in cookie is the account's own login cookie, without the registration cookies and `install_id` that other app requests add, because that is the form hongguoTV measured. The retry also runs on the first page, where upstream reports the error at once when it holds no session. HTTP and network failures do not rotate hosts. Only the three hosts' anonymous responses were checked (2026-11-04, `code` 0 on each); the signed-in behavior has not been verified on a real account here.

The feed offset now advances by the rows the server sent instead of by one, because the server counts its offset in rows. Taken from tsukiyo-zero/hongguoTV PR #59, still open on 2026-11-04, GPL-3.0-only. Rechecked with anonymous requests on 2026-11-04: six batches stepping by one returned 11 unique titles out of 33 rows, and stepping by rows returned 33 out of 33. The offset limit rose from 100 to 600 to keep the round length.

## Playback source sync (ByteVC2 and inline fallback)

An episode that offers only ByteVC2 now reports that directly. Message and rationale follow jackotom/hongguo-drama 5.6, commit `eaae8da` (2026-11-04), and the per-episode codec finding in tsukiyo-zero/hongguoTV commit `9d26de6` (2026-11-02), both GPL-3.0-only.

Inline rows with neither a key nor a declared encryption state may now use the model's `fallback_api`. The fallback must match the video id and full duration (within 0.5 s), must not be lower quality, and must carry a key or declare itself unencrypted. Synchronized from jackotom/hongguo-drama 5.5, commit `4c0855d` (2026-11-03), GPL-3.0-only — `src/native/app-source.js`, with the alternate source parsing and offline cases credited there to PR #92.
  https://github.com/jackotom/hongguo-drama/tree/552566d

Every playback model request now registers its own anonymous identity, because an identity may be single-use, and the registration failure cooldown is 10 seconds. Synchronized from jackotom/hongguo-drama 5.5 and 5.6, commits `4c0855d` and `eaae8da`, GPL-3.0-only — `src/native/app-source.js` and `src/native/playback-device.js`. If `video_tab` fails, the fallback request reuses that identity once before registering another on an empty reply.

## App passport SMS login

SMS login now uses the official App's passport channel on `security.snssdk.com`, with the fixed device from upstream's device table, because the website channel demands a slider before sending. Adapted from tsukiyo-zero/hongguoTV `kotlin-tv/core/.../PhoneLogin.kt` at `f22bb3f` (2026-11-03, TV 0.1.17–0.1.19), GPL-3.0-only, whose origin is charlie901208/HGTV `feat/phone-login`. The message for a session without a business account follows hongguoTV commit `d07b655` (TV 0.1.18).
  https://github.com/tsukiyo-zero/hongguoTV/blob/f22bb3f/kotlin-tv/core/src/main/kotlin/com/hongguotv/core/PhoneLogin.kt

Local changes: redirects are never followed, raw provider text is never shown, one attempt never accepts the same code twice from the user, and 1202 also allows typing a different code. A slider request opens a dialog that sends the user to the official login page to pass it manually; it is not solved or bypassed. The same protocol completed a real number login on iOS 0.1.11 in a simulator; Android has not been verified with a real account.

### Signed playback requests (2026-11)

`AppSource.signPlayback` and the route order in `AppSource.fetch` follow tsukiyo-zero/hongguoTV 0.1.22–0.1.25, commit `0c639bc` (2026-11-06), GPL-3.0-only — `kotlin-tv/core/.../ContentRepository.kt` `playbackRequest`, `Signer.signPlayback` and `PLAYBACK_STABILITY.md`. Since 2026-11-05 the model endpoints answer unsigned requests with an empty body; requests now carry the full signature, the registration cookies and `x-ss-stub`.
  https://github.com/tsukiyo-zero/hongguoTV/tree/0c639bc/kotlin-tv

### Signed recommendation feed and cell continuation (2026-11)

`GuessFeedClient`, `GuessFeedPager`, `AppSource.signRecommendation` and `PlaybackDevice.recommendation` follow tsukiyo-zero/hongguoTV TV 0.1.26, commits `3d319a6` and `62910e0` (2026-11-06), GPL-3.0-only — `kotlin-tv/core/.../RecommendationFeed.kt`, `PlaybackDeviceSession.kt`, `CloudAccount.kt` and `APP_RECOMMENDATION_REFERENCE.md`. The recommendation request carries a registered anonymous identity, the full App signature and the 7.4.3.32 context; when the entry declares `bottom_unlimited` with template 7, later batches use `bookmall/cell/change/v1/` with the server's `next_offset`; an explicit 110 on a signed request returns to the unsigned form. The 30-card cap is removed, a refresh keeps the recent dedupe window, and an empty account reply names its stage.
  https://github.com/tsukiyo-zero/hongguoTV/tree/70edaff/kotlin-tv

Local changes: playback still registers a fresh identity per model request, so the recommendation identity is a separate process-wide one; a registration failure falls back to the unsigned request instead of failing the feed, and an empty reply to a signed request drops that identity and rereads the entry on the next host. `filter_ids` sends at most the 120 most recent ids. Upstream's playback recovery cooldown and 300 ms settle delay address the TV client's shared rotating identity and remote-control browsing and are not ported. Anonymous live check on 2026-11-07: 10 pages, 86 distinct works, all signed; signed-in recommendations have not been verified with a real account.

### ByteVC2 compatibility request (2026-11)

When every rendition of the fallback model is ByteVC2, `AppSource.fallbackTrack` reads the same `fallback_api` once more with `codec_type=0&force_codec=h264`, the compatibility parameters of the official player. Upstream obtained HEVC (hvc1, 1254×720) this way for episodes that had offered only ByteVC2. Synchronized from tsukiyo-zero/hongguoTV TV 0.1.20, commit `265472f2d310f1f979dfcbb325e9453c6582fc96` (2026-11-04, issue #56), GPL-3.0-only — `kotlin-tv/core/.../ContentRepository.kt`. This supersedes the earlier note that no parameter changes an episode's codec.
  https://github.com/tsukiyo-zero/hongguoTV/tree/265472f2d310f1f979dfcbb325e9453c6582fc96/kotlin-tv

Local changes: inline models whose rows are all ByteVC2 also go to the fallback; the other query parameters are kept byte-for-byte; the answer is still filtered by its actual codec, and a replacement that declares another video id or a full duration more than 0.5 s apart is refused. Not verified against a live ByteVC2-only episode.

### Single-episode endpoint and player signature (2026-11-11)

From 2026-11-11 every multi-episode playback route (signed GET `video_tab`, signed POST, both hosts) answered 200 with an empty body; the placeholder `x-argus` / `x-ladon` produced by `PureSign` are no longer accepted. `core/PlayerSign.java` computes the full `x-gorgon`, `x-argus` and `x-ladon`, and `AppSource.fetch` first posts to `/novel/player/video_model/v1/` (7.3.5.32 profile, sorted query) with the request's registered identity, then tries the earlier routes. Synchronized from LiuWQ0809/hongguo-android, commits `3eaf813` (`PlayerSign.java`), `675f895`, `10bda56`, `1765bfa` and `5a29948` (2026-11-11), GPL-3.0-only; its signature algorithm cites Xanerix/guoapp `ad8dc125` (GPL-3.0).
  https://github.com/LiuWQ0809/hongguo-android/tree/1267cdb
  https://github.com/Xanerix/guoapp

Local changes: the single model goes through the same `parseModel` rules (ByteVC2, fallback, undeclared plain rows); its model error is reported ahead of empty answers from the old routes; no cookie is sent with the single request, as upstream verified. Anonymous live check on 2026-11-11: 8 episodes from two series, including previously ByteVC2-only episodes, were downloaded in full, decrypted and decoded (hvc1 720P/1080P).

## 漫剧榜单续页修复（2026-11-14）

参考 [sunnysky123/hongguo-web `1b00f06`](https://github.com/sunnysky123/hongguo-web/commit/1b00f06)（2026-11-13，MIT）：`cell/change` 不依赖 offset，而以 `filter_ids` 排除已展示作品。本地 Java 实现保留有界请求、取消检查、唯一 ID 累积和绝对榜单序号。

## 播放空响应恢复与匿名身份复用（2026-11-16）

参考 [LiuWQ0809/hongguo-android `89169c0`](https://github.com/LiuWQ0809/hongguo-android/commit/89169c0ddfdc1fff3fbdf6a097df5802881375e9) 及其前置 `409a18d`、`aa38908`、`16d1495`（GPL-3.0-only）：优先对新版单集接口的空响应有限换新身份恢复、复用已成功取流的匿名身份、HTTP 403/429 停止后续请求。

本地保留原有兼容路径顺序、模型错误优先级、注册失败冷却和取消语义；恢复与旧路径共用从初次注册前开始的 20 秒请求启动预算，单次播放 HTTP 请求仍受 8 秒超时约束，预算不强行截断已发出的请求。成功身份仅保存在进程内，按具体身份清除，旧请求不覆盖或清除其他请求的新身份。账号设备与推荐设备不参与此缓存；已识别的登录/风控业务拒绝亦停止恢复。

Playback v5 model endpoint (2026-11-16)

- N3urda/hongguoTV, commit 6672b55d5308ea1ec26d2fe0bc0b2401ef4aa0c3, GPL-3.0-only.
  https://github.com/N3urda/hongguoTV/tree/6672b55d5308ea1ec26d2fe0bc0b2401ef4aa0c3/kotlin-tv
- References: Signer.kt, AesV3.kt, V5Constants.kt, MobilePlayback.kt, SIGNING_V5.md,
  signing-v5-f13.json and signing-v5-carrier.json. The earlier GPL algorithm cites drpys 22261ad.
- Playback now prefers /novel/player/multi_video_model/player/v1 with gzip JSON and
  Android v04.10.03 Medusa/Helios/Khronos. The exact final query and compressed body
  are signed with the same timestamp and registered anonymous identity. device_level=1
  requests platform-compatible renditions. Both flat and data.1004 response maps select
  only the requested episode. No account cookie or native signing SDK is used.
- Local adaptations retain the proven-identity cache, bounded empty-response recovery,
  previous single/model fallback paths, refusal handling and cancellation. Existing
  catalogue, search and account signing stays unchanged. SDK-derived synthetic digest
  vectors and carrier vectors verify the pure-code ports; the referenced research VM
  was not copied or included.

## 官方弹幕（0.7.31 起）

`app/src/main/java/com/hongguo/android/danmaku/`（DanmakuRepository、DanmakuLoader、DanmakuView、DanmakuPrefs、DanmakuEmoji）以及播放页的弹幕开关与参数面板，是以下 GPL-3.0-only 原生 Kotlin 实现的移植：

- jycao2/hongguoTV，commit `09019a35691fcbf054217eb7fcf039c7a8dc25e7`（2026-11-16）— `kotlin-tv` 中的 DanmakuRepository.kt、DanmakuLoader.kt、DanmakuView.kt、DanmakuPrefs.kt、DanmakuEmoji.kt，以及其 NOTICE.md 记载的上游来源。
  https://github.com/jycao2/hongguoTV
- 本项目与本上游同为 GPL-3.0-only，移植后不再附加额外限制；原作者的著作权与来源注释保留在各文件头部。

改动：请求仍走同一条评论列表接口，但签名与匿名安装 ID 改用本应用自己的 `api.playback.Signer` 和 `VendorConstants`，与播放请求同源；参数由原来的滑杆与行数档位改为「开关 + 屏幕占比 / 字体大小 / 不透明度 / 文字效果 / 移动速度」候选按钮，屏占比按整屏高度定高、行数由字号和屏高换算；转屏时屏幕上已有的弹幕按已滚比例重新锚定续播；弹幕字号以 dp 为基准，不随系统字号设置放大；新增自绘的弹幕开关与设置图标。未复制对方的 APK、应用图标或任何美术素材。

## 单集播放请求

Android 0.8.5 优先使用单集播放接口。请求格式和直接返回画质列表的响应格式参考 [Amor5207/lvguo-core 1.1.7](https://github.com/Amor5207/lvguo-core/commit/59c02cc19c07a6aa740c02cd7a64e213ef75e6c8)（GPL-3.0，2026-12-02）。实现沿用本项目的 Kotlin 和 Java 播放组件，空响应仅在同一会话内重试一次。应用未打包绿果的动态库。

Android 0.8.6 的分集请求格式和响应解析参考 [Amor5207/lvguo-core 1.1.9](https://github.com/Amor5207/lvguo-core/commit/98e13a601012d70a87ef0aaf409e4c25f727148d)（GPL-3.0）和 [OOIUa/hongguo-ios v0.1.36](https://github.com/OOIUa/hongguo-ios/tree/v0.1.36/Sources/Networking)（GPL-3.0-only）。取源时优先使用单集接口，空响应时沿用同一身份尝试其余接口，收到拒绝或限流后停止。

## 分集预加载接口

请求体和分集索引选择参考 jackotom/hongguo-drama v9.9.2（GPL-3.0-only）的 [app-source.js](https://github.com/jackotom/hongguo-drama/blob/v9.9.2/src/native/app-source.js#L282-L300) 和 [app-race-source.js](https://github.com/jackotom/hongguo-drama/blob/v9.9.2/src/native/app-race-source.js#L341-L366)。本应用每次只查当前分集，沿用本机播放会话、请求签名和解码器选择逻辑。

## 官网访客播放器

官网访客分集校验和片源解析移植自 OOIUa/hongguo-ios 的 `PublicEpisodeSource.swift`（GPL-3.0-only），其公开片源流程参考 jackotom/hongguo-drama v8.0 的 `src/native/hongguo.js`（GPL-3.0）。Android 实现沿用分集开放范围和媒体域名检查，通过独立的匿名 HTTP 客户端读取网页数据。[iOS 源码](https://github.com/OOIUa/hongguo-ios/blob/665868b5275b7d7c02767a32f30a5670a5e71efa/Sources/Networking/PublicEpisodeSource.swift) · [桌面端源码](https://github.com/jackotom/hongguo-drama/blob/8d14d07b3aaf99ecbe6b3ecb8ba2d0308261845d/src/native/hongguo.js)

## 整剧剧评

红果官网整剧剧评的请求参数和分页字段参考 [Amor5207/lvguo-core `1e6a8c4a`](https://github.com/Amor5207/lvguo-core/blob/1e6a8c4a619482305b40068b88f8f59debc98d50/core/src/upstream/content.rs#L2015-L2103)（GPL-3.0）。Android 端使用本项目的官网客户端匿名读取剧评。

## 本集评论

评论的列表请求、文字发表及回执字段从 iOS 项目同步，参考 [Amor5207/lvguo-core `faa878c3`](https://github.com/Amor5207/lvguo-core/tree/faa878c3c781b830c0781114751e5bb0f8dbbcdc/core/src)（GPL-3.0）和 [tsukiyo-zero/hongguoTV `e510388`](https://github.com/tsukiyo-zero/hongguoTV/blob/e51038899efb559a8911f4ca7354a7b8767ecdf1/kotlin-tv/core/src/main/kotlin/com/hongguotv/core/AppCommentPages.kt)（GPL-3.0-only）。Android 端沿用本应用的账号会话、本机签名和弹幕表情组件，评论抽屉使用本项目的 Compose 界面。

## 单剧账号追更

账号追更的请求字段和分页规则与本项目 iOS 端同步，参考 [jackotom/hongguo-drama `e5b66cce`](https://github.com/jackotom/hongguo-drama/tree/e5b66cce659516f0fa30fe8567067fc7d8ad1067/scripts/sdk-playback/vendor/phone_account)（GPL-3.0）的 `phone_account_following.py`、`phone_following_actions.py`、`phone_following_transport.py` 和 `phone_reservation.py`。Android 实现沿用本项目账号客户端、加密存储和本机追更列表。

## 批量 video_tab 取源

2026-12-16 集成 [jackotom/hongguo-drama v9.9.2](https://github.com/jackotom/hongguo-drama/tree/db3c1d1b94312e04f812cdfe00380e5c0498a5a3) 的批量取源模块（GPL-3.0-only）。本应用仅保留本地构造请求的入口，沿用应用自身的 HTTP 发送和播放校验。上游署名包括 327044572/hongguo-downloader、N3urda/hongguoTV 和 drpys。[构建脚本与修改说明](scripts/upstream-tab/README.md)随源码提供。buffer 6.0.3、base64-js 1.5.1 和 ieee754 1.2.1 的许可全文随资源一同分发。
