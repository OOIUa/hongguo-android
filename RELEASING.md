# COUI fork 发布与在线更新

发布仓库是 [NHXXHNWAN/hongguo-android-COUI](https://github.com/NHXXHNWAN/hongguo-android-COUI)。客户端从该仓库正式 Release 的 `latest/download/update.json` 获取清单。上游的 Release、更新清单和签名记录属于原项目。

## 构建前

- 应用 ID 为 `com.hongguo.android`，最低 API 33，构建需要 JDK 21 和 Android SDK 37。
- 分配高于此前已发布 fork 版本的 `versionCode`，并为 `versionName` 与 Git tag 使用同一个版本（例如 `0.8.7-COUI` 对应 `v0.8.7-COUI`）。构建时可用 `-PappVersionCode=…`、`-PappVersionName=…` 传入。
- 用 fork 发布机器上的正式签名签名 APK。每次升级沿用 fork 的同一签名；不同签名的同包名 APK 无法覆盖安装。私钥留在发布机器上，仓库里的 `release-signing.sha256` 仅保留上游公开指纹作为历史记录。
- 在实机检查手势导航与三键导航、页面转场、账号栏滚动、播放页横竖屏与画中画，并确认 APK 与对应源码一致。

## 打包

提交匹配的源码，将 `ANDROID_HOME` 指向安装了 Build Tools 36.0.0 的 SDK。向脚本提供最终签名 APK、fork 签名证书的 SHA-256 文件，以及实际的版本说明文件：

```powershell
pwsh -File scripts/prepare-release.ps1 `
  -Apk 'path/to/signed.apk' `
  -SigningFingerprintFile 'path/to/fork-signing.sha256' `
  -ReleaseNotesFile 'path/to/release-notes.md'
```

脚本会验证签名和 Git 工作区，导出 APK、该提交的源码 ZIP、`update.json` 和 SHA-256 校验文件。清单的 APK 地址固定到对应 tag 下的真实文件，且记录该文件的字节数、哈希、最低 API 与版本。签名或 APK 内容改动后须重新生成资产。调试包用于测试，不用于正式更新。

## 验证发布

先在 fork 仓库创建与源码提交对应的 tag，将 APK、源码 ZIP、`update.json`、校验文件上传至同一个 Release。草稿和预发布不会成为客户端的正式更新入口。正式发布后匿名请求清单，检查重定向、文件名、大小和 SHA-256，并从同签名旧版实机验证更新、系统安装和数据保留。应用只接受更高的 `versionCode`；下载和系统安装需用户确认，应用不会静默安装。
