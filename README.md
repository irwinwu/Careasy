# Careasy

Careasy 用于把 Android 手机上的 CarLife+ 能力（joviincar、car+、carwith等）投到 ARM WinCE 6.0 车机：手机端以车机端（HU）身份连接厂商车联应用暴露的 CarLife+ 本机通道，再把画面经 USB ADB 或有线局域网无线模式送到车机，并回传触控/按键。
<img width="1440" height="1080" alt="IMG_20261223_110954" src="https://github.com/user-attachments/assets/b3ae4607-9ba7-478d-8b4c-6d31f1999a21" />

它不替代厂商车联应用的启动与激活，不 hook、不依赖 root，也不是 CarPlay 或其它私有协议的转换器。手机端仍需安装并能正常使用 Jovi InCar 或其它兼容 CarLife+ 的应用。

> **实机验证边界**：参考环境 vivo X200 Pro / Android 17 + 800×480 ARM WinCE 6.0 已验证 Careasy 有线与无线链路；其他车机、ROM、硬件解码与蓝牙音频行为仍需按设备单独验证。

## 版本与产物

| 组件 | 当前版本 | 位置 |
| --- | --- | --- |
| 一键整合包 | `1.0.6` + `1.0.0` | GitHub Releases：`Careasy-1.0.6-All-In-One.zip`（由 `scripts/package_all_in_one.py` 生成） |
| Android 手机应用 | `1.0.6` | `mobile/dist/Careasy-1.0.6.apk` |
| WinCE 接收端 | `1.0.0` | `wince/dist/Careasy-WinCE-1.0.0/Careasy.exe`、`wince/dist/Careasy-WinCE-1.0.0/adb_driver.dll` |
| WinCE 发布包 | `1.0.0` | `wince/dist/Careasy-WinCE-1.0.0-wince-arm.zip`（已随仓库提供，可直接解压） |
| JoviWinCE | `0.7.4` | [独立项目](https://github.com/irwinwu/JoviWinCE)，不在本仓库；Careasy 仅保留兼容接口 |

Android 应用标签为 `Careasy`，applicationId 为 `com.careasy.receiver`，minSdk 32、targetSdk 36；源码包名沿用 `com.taksssss.carone`。WinCE 端 `Careasy.exe` 与 `adb_driver.dll` 必须放在同一目录。

## 功能概览

- **CarLife+ 本机接收**：连接 `127.0.0.1` 上 CMD、VIDEO、MEDIA、TTS、VR、TOUCH、DATA 七个通道，不替代厂商手机端服务。
- **双输出链路**：
  - **有线 USB**：WinCE 经 USB ADB 打开手机 `127.0.0.1:52888`，使用 CEBridge 传输；接收端硬解就绪时直传 H.264，否则手机解码后发送 MJPEG。
  - **无线浏览器**：同一局域网内打开手机 `https://<IP>:5679`，通过 HTTPS/WebSocket 看画面、回传触控；页面按能力选 WebCodecs、可用原生 WebRTC 或 JPEG 图片降级。
- **交互与显示**：支持触摸/按键回注、画面等比适配、WinCE 待机/设置/全屏投屏，以及 Android 前台保活、画中画和日志导出。
- **音频**：优先走手机到车机的蓝牙 A2DP 媒体链路；有线 USB 不发 PCM。无线连接页面可在用户手势后播放 WebSocket PCM，`/careasy/*` 兼容接口不传音频。
- **兼容接口**：手机 HTTP `5678` 提供 `/careasy/*`，供独立项目 JoviWinCE 等旧式客户端轮询 JPEG 与上传触控。

## 链路结构

```text
手机厂商车联 App（Jovi InCar 等）或兼容 CarLife+ 手机端服务
                           │
                           │ CarLife+ 本机七通道（127.0.0.1）
                           ▼
                  Careasy Android 1.0.6
          ┌────────────────┴────────────────┐
          │ 有线 USB                        │ 无线局域网
          ▼                                 ▼
  CEBridge over USB ADB            HTTPS / WSS 浏览器页面
  WinCE 1.0.0                        车机浏览器
  ├─ adb_driver.dll (ADB1:)
  └─ Careasy.exe
```

有线情况下，WinCE 侧负责发送 `CNXN`、完成 RSA AUTH、执行 `OPEN tcp:52888`，随后解析 CEBridge 的 12 字节小端包头，解码并绘制画面；触摸坐标反向经 CEBridge → Android → CarLife TOUCH 回注。

无线情况下，Careasy 开启 HTTPS `5679` 与 HTTP `5678`，浏览器经 WebSocket 接收视频/音频并发送触控。HTTPS 使用内置自签证书，仅适合可信局域网调试。

## 文档导航

| 文档 | 内容 |
| --- | --- |
| [使用说明](docs/使用说明.md) | 安装、有线/无线连接、音频边界、日志隐私与常见问题 |
| [构建说明](docs/构建说明.md) | Android 构建、签名、WinCE LLVM 构建、发布打包与校验 |
| [架构与实现原理](docs/架构与实现原理.md) | 七通道、CEBridge、ADB、浏览器、编解码、线程恢复与音频策略 |
| [Android 端说明](mobile/README.md) | 手机端结构、功能、构建与许可 |
| [WinCE 端说明](wince/README.md) | 接收端文件、界面设置、配置项、日志与兼容边界 |

## 立即下载

**[下载 Careasy 1.0.6 一键整合包（手机 APK + WinCE 车机端）](https://github.com/irwinwu/Careasy/releases/download/v1.0.6/Careasy-1.0.6-All-In-One.zip)**

解压 `Careasy-1.0.6-All-In-One.zip` 后进入 `Careasy-1.0.6/` 文件夹，即可直接使用：

1. 手机安装 `Careasy-1.0.6.apk`。
2. 将 `Careasy` 文件夹里的全部文件复制到车机同一个目录（包含 `Careasy.exe`、`adb_driver.dll` 和 `GSFinder.exe`；`Careasy.exe` 与 `adb_driver.dll` 必须放在一起），在车机上运行 `Careasy.exe`。
3. 如果车机无法直接打开程序目录，先运行同目录的 `GSFinder.exe`，用它找到并启动 `Careasy.exe`。`GSFinder.exe` 是第三方 WinCE 文件管理器，仅作为浏览和启动辅助工具，不参与投屏链路。
4. 先看包内的 `使用说明.txt`，按步骤完成 USB 有线或无线连接。

整合包内的车机端目录叫 `Careasy/`；如果你同时下载了 JoviWinCE 整合包，它的车机端目录叫 `JoviWinCE/`，两者不要混放。

也可以进入 [Releases 页面](https://github.com/irwinwu/Careasy/releases/latest) 分别下载 `Careasy-1.0.6.apk`、`Careasy-WinCE-1.0.0-wince-arm.zip` 和 `SHA256SUMS.txt`；单独车机端包内同样附带 `GSFinder.exe`。

## 快速开始

1. 在 Android 手机安装 `Careasy-1.0.6.apk`，开启 USB 调试并确认厂商车联应用可正常工作。
2. 将 WinCE 发布包中的 `Careasy.exe` 和 `adb_driver.dll` 放到车机同一目录并启动。
<img width="4080" height="3072" alt="IMG_20261223_102117" src="https://github.com/user-attachments/assets/db4d7b7f-5143-42fc-a2fa-699774608420" />
3. **有线**：手机连接 USB，首次允许 USB 调试；在手机 Careasy 选择“有线连接”并点击“开始连接”，按厂商车联界面提示确认连接。
<img width="7240" height="1800" alt="IMG_20261223_175752" src="https://github.com/user-attachments/assets/d1924d7b-b377-4e73-aefb-73d9407a6360" />
投屏效果
<img width="4080" height="3072" alt="IMG_20261223_103612" src="https://github.com/user-attachments/assets/5e895caf-2480-49b7-8c84-c39ed7b50122" />


4. **无线**：手机与车机的Joviwince程序接入同一局域网/手机热点；手机 Careasy 选择“无线连接”，车机Joviwince打开首页显示的 `https://<手机IP>:5679`。（详细使用见[Joviwince仓库](https://github.com/irwinwu/JoviWinCE)说明）
5. 详细步骤、首次测试参数和排障见 [使用说明](docs/使用说明.md)。

## 源码布局

- `mobile/`：Android 手机端源码、构建脚本与 APK 产物。
- `wince/`：WinCE 接收端、ADB Host/驱动、CEBridge、解码/渲染与打包脚本。
- `docs/`：使用、构建和原理文档。
- `THIRD_PARTY_NOTICES.md`、`ZCARLINK-LICENSE`：第三方归属与许可文本。

## 参考来源与许可边界

- Android 手机端衍生自 [`taksssss/carone`](https://github.com/taksssss/carone)（快照 `cbf7150`），遵循 GPL-3.0-or-later；完整许可见 `mobile/LICENSE`。
- WinCE 接收端源码、CEBridge 实现与 USB ADB 驱动源码基于 [`EVOL-Z/ZCarlink`](https://github.com/EVOL-Z/ZCarlink)，遵循 MIT；完整许可见 `ZCARLINK-LICENSE`。
- 合并分发时需同时满足相应许可并保留 `THIRD_PARTY_NOTICES.md`、`mobile/LICENSE`、`ZCARLINK-LICENSE` 及归属声明。请勿把整个仓库误标为单一 GPL 或单一 MIT。

## 如果能帮助到你的车机实现车载投屏互联，能请我喝一杯咖啡吗？
<img width="652" height="888" alt="IMG_20261223_095743" src="https://github.com/user-attachments/assets/384f76f6-ae15-4aba-922e-041bee7502d3" />

