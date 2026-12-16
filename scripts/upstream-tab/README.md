# 批量 video_tab 资源

Android 和 iOS 使用同一个打包脚本。本目录只用于维护随应用分发的资源。平时编译、安装和播放使用已提交的文件，不需要手机安装 Node 或连接电脑。

依赖版本固定为 [jackotom/hongguo-drama v9.9.2](https://github.com/jackotom/hongguo-drama/tree/db3c1d1b94312e04f812cdfe00380e5c0498a5a3)，使用 GPL-3.0-only。构建时核对 5 个上游文件的 SHA-256。脚本只导出一个分集的批量 video_tab 请求入口。它没有设备注册、账号、文件、网络或远程脚本加载能力。原生端提供受限的随机数和摘要函数，并在发送前验证请求目标、分集、会话和请求头。

## 离线测试

在本目录用 Node.js 22 或 24 运行 `node verify.cjs`。测试使用合成数据，在缺少网络 API 的独立环境中检查已打包的两端通用接口。测试不记录会话标识、请求地址或签名值。

## 复现构建

将上游对应提交检出到独立目录，保持上游文件的原始字节和换行格式。进入本目录，将环境变量 `HONGGUO_DRAMA_DIR` 指向该目录，运行以下命令。

```sh
npm ci --ignore-scripts --no-audit --no-fund
npm run build -- --check
npm test
```

`--check` 仅核对生成结果。更新时先审核上游变更和依赖许可证，再运行 `npm run build` 生成资源并执行测试。Android 资源在 `app/src/main/assets/UpstreamVideoTab.js`，iOS 资源在 `Sources/Networking/UpstreamVideoTab.js`。升级时在两个项目中分别检查相同输入是否生成相同内容。

## 来源和修改

2026-12-16 加入本机集成。构建器将上游入口收窄为 `buildRaceRequest` 以便删除未使用的代码，排除桌面网络、设备注册及账号相关依赖。保留上游请求构造和 V5 计算代码。原版 Android 的 `globals.js` 在这里保留一份用于构建时注入，并校验其内容与固定版本相同。运行时的 URL 支持限于固定服务地址。依赖 buffer、base64-js、ieee754 的许可与署名保留在生成文件开头。
