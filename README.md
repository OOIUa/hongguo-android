# 红果独立版 · COUI 版

本分支基于官方 [hongguo-android v0.8.7](https://github.com/OOIUa/hongguo-android/releases/tag/v0.8.7)，界面采用 [COUI 2.1.0](https://github.com/suqi8/coui)。手机和平板需要 Android 13（API 33）及以上；TV 功能随官方通用包源码编译。

初次安装默认使用内容卡片首页和经典底栏。已安装用户保存的外观设置会继续生效；可在「我的 → 软件设置 → 外观设置」调整。

构建需要 JDK 21 和 Android SDK 37.0。在 Windows 运行：

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

COUI 版的更新清单来自 [NHXXHNWAN/hongguo-android-COUI](https://github.com/NHXXHNWAN/hongguo-android-COUI/releases)。上游版本的功能和使用说明见[官方 README](https://github.com/OOIUa/hongguo-android/tree/v0.8.7)。历史移植过程见 [PORTING_NOTES.md](PORTING_NOTES.md)。
