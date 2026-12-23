# Careasy Android 端

本目录是 Careasy 手机应用（当前 `1.0.6`，versionCode `7`）的 Android 源码与无 Gradle 构建链。应用标签为 `Careasy`，applicationId 为 `com.careasy.receiver`，minSdk 32、targetSdk 36；Kotlin 源码包名仍沿用 `com.taksssss.carone`。

Careasy 手机端衍生自 `taksssss/carone` 快照 `cbf7150`。它作为 CarLife+ 车机端（HU）主动连接本机厂商车联服务，再把画面和触控桥接到 WinCE 或浏览器；不会替代厂商应用激活，也不 hook 或 root 手机。

## 主要功能

- **CarLife+ 七通道**：连接 `127.0.0.1` 上 CMD 7240、VIDEO 8240、MEDIA 9240、TTS 9241、VR 9242、TOUCH 9340、DATA 9440。
- **手机侧视频与保活**：本地 `H264Decoder`（MediaCodec，默认）与 media3 / ExoPlayer 解码路线可切换，并支持前台保活与画中画。
- **交互与排障**：触摸/按键回注、投屏分辨率/帧率设置、七通道状态与日志导出。

## 有线 USB 桥接

- `CareasyUsbBridge.kt` 在 `127.0.0.1:52888` 监听，与 WinCE 经 ADB 隧道建立 CEBridge。
- 接收端声明 H.264 硬解就绪时自动直传 H.264；否则手机解码后发送 MJPEG。
- 可手动选“自动选择 / H.264 直传 / 手机转 MJPEG”，MJPEG 支持分辨率预设及 15/20/30 FPS 上限。
- 接收 WinCE 通过 CEBridge 发来的触摸和按键，再回注到 CarLife TOUCH 通道。

## 无线浏览器与兼容接口

- `WebBridge.kt` 默认开启 HTTPS `5679` 与 HTTP `5678`；浏览器页面经 `/ws` 接收视频/音频并发送触控。
- 页面按能力选择 WebCodecs、仅构建并运行时可用的原生 WebRTC，或 JPEG 图片降级；当前发布 APK 不保证内置原生 WebRTC 库。
- HTTP `5678` 提供 `/careasy/*` 兼容接口，供独立项目 JoviWinCE 0.7.4 等客户端轮询 JPEG/回传触控；该接口不传音频。

## 音频与日志

- CarLife MEDIA PCM 由 `AudioTrack` 输出；存在已连接蓝牙媒体输出时优先固定在车机蓝牙 A2DP/媒体设备，蓝牙离线才跟随系统或回退扬声器。
- 有线 USB 方案不通过 USB 向 WinCE 发 PCM；推荐手机到原车蓝牙媒体链路。
- `AppLog` 使用 logcat TAG `Careasy`，内存缓冲 2000 行；每次连接落盘一个日志，单文件上限约 1 MiB，磁盘保留最近 5 个会话。
- 调试面板可“导出”生成 `careasy-logs-YYYYMMDD-HHMMSS.zip`，包含本次运行、本次连接、历史会话、`info.txt`，存在崩溃时还有 `last-crash.txt`。导出前应留意设备名、局域网地址等隐私信息。

## 适合继续阅读

- [使用说明](../docs/使用说明.md)
- [架构与实现原理](../docs/架构与实现原理.md)
- [构建与发布说明](../docs/构建说明.md)
- [WinCE 接收端说明](../wince/README.md)

## 构建

工具要求：JDK 21+、Android SDK Platform 36（可回退 35）、Build Tools 35.0.0、Python 3、bash、curl/unzip。

```bash
cd mobile
bash fetch-deps.sh

CAREASY_KEYSTORE_PASSWORD='请替换为实际密码' \
VNAME=1.0.6 VCODE=7 \
bash build-native.sh
```

`fetch-deps.sh` 拉取 media3 `1.11.1` 与 Kotlin 编译器 `2.1.20` 到本地忽略目录；`build-native.sh` 依次执行 Kotlin 编译、R8、aapt2、zipalign 与 apksigner。完整环境变量、签名、校验和可选原生 RTC 边界见 [构建与发布说明](../docs/构建说明.md)。

注意：

- 覆盖升级必须沿用同一签名；`keystore/careasy.jks` 是发布密钥，禁止提交或上传，请离线备份。
- 密码只通过 `CAREASY_KEYSTORE_PASSWORD` 环境变量传入，不要写入脚本或仓库。
- `build.sh` 是旧 CarOne 发布入口，使用旧标签和旧密钥名，不能作为 Careasy 发布命令。
- `build-rtc.sh` / `native/rtc/` 是可选历史路线；不运行它也能得到当前 Careasy APK。

## 目录结构

| 路径 | 内容 |
| --- | --- |
| `app/src/main/kotlin/` | Android 源码，包名 `com.taksssss.carone` |
| `app/src/main/res/`、`AndroidManifest.xml` | 资源、应用名/包名与权限声明 |
| `dist/` | 已构建 APK（如 `Careasy-1.0.6.apk`） |
| 根目录 `*.sh` | 依赖拉取、构建与兼容脚本 |
| `keystore/` | 本地签名密钥，不进入发布包 |

## 许可

本目录 Android 源码来自 CarOne，遵循 GPL-3.0-or-later，完整文本见 [`LICENSE`](LICENSE)。合并分发还须保留 ZCarlink MIT 声明及第三方归属，详见 [`../THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md) 与 [`../ZCARLINK-LICENSE`](../ZCARLINK-LICENSE)。
