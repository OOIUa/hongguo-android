# 红果独立版 · COUI

**hongguo-android-COUI** 是 [hongguo-android](https://github.com/OOIUa/hongguo-android) 的 Android fork，基于上游 v0.8.7，使用 [COUI 2.1.0](https://github.com/suqi8/coui)。这个 fork 优先打磨日常找剧、切页、续播和横竖屏观看的体验，让控件、动效和视觉风格一致，再逐步加入适合日常使用的小功能。

## 目前的体验

- 提供「内容卡片」「暖白杂志」「沉浸暗场」三种页面布局，可搭配浅色、深色或跟随系统。新安装默认使用内容卡片布局，可在「我的 → 软件设置 → 外观设置」调整。
- 手机使用 COUI 悬浮底栏，列表可以从胶囊后面滚过；宽屏主页面使用 COUI 侧栏。顶栏在支持背景模糊的页面取样页面内容，回退时使用清晰的主题底色。
- 播放页统一控件圆角和图标比例，保留选集、清晰度、倍速、弹幕、横屏锁定和系统画中画。
- 后续功能包括可管理的搜索历史、片单整理、字幕和弹幕偏好、无障碍及大屏适配，详见[路线图](docs/ROADMAP.md)。

## 下载与本地构建

在 [本 fork 的 Releases](https://github.com/NHXXHNWAN/hongguo-android-COUI/releases) 查看已发布版本。手机、平板需要 Android 13（API 33）及以上；TV 界面随通用包构建，维持上游交互。

在 Windows 安装 JDK 21 和 Android SDK 37 后，从仓库根目录构建：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

APK 输出到 `app/build/outputs/apk/debug/`。COUI fork 的正式更新指向自己的发布仓库，见[发布流程](RELEASING.md)。[移植记录](PORTING_NOTES.md)保留历史实现和取舍；上游原版用法见 [v0.8.7 文档](https://github.com/OOIUa/hongguo-android/tree/v0.8.7)。

## Star History

<a href="https://www.star-history.com/#NHXXHNWAN/hongguo-android-COUI&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=NHXXHNWAN/hongguo-android-COUI&type=Date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=NHXXHNWAN/hongguo-android-COUI&type=Date" />
    <img alt="hongguo-android-COUI Star History" src="https://api.star-history.com/svg?repos=NHXXHNWAN/hongguo-android-COUI&type=Date" />
  </picture>
</a>

## 致谢与许可

感谢上游项目和 [COUI](https://github.com/suqi8/coui) 的维护者。源码按 [GPL-3.0-only](LICENSE) 提供；第三方许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
