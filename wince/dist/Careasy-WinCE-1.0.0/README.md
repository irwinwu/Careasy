# Careasy WinCE 接收端

本目录是 Careasy 的 ARM WinCE 6.0 接收端，当前版本 `1.0.0`。它通过 USB ADB 隧道接收 Android 手机 Careasy 的 CEBridge 视频/触控数据，在车机上解码显示并回传触摸与按键。

## 组成与安装

发布/运行至少需要以下两个文件，并且**必须放在同一目录**：

| 文件 | 作用 |
| --- | --- |
| `Careasy.exe` | 主程序：ADB Host、CEBridge、通道管理、解码/渲染、界面与设置 |
| `adb_driver.dll` | USB ADB 流驱动，提供 `ADB1:` 设备 |

可选文件：

- `GSFinder.exe`：随包附带的第三方 WinCE 文件管理器；无法直接打开程序目录时，用它进入目录并启动 `Careasy.exe`。仅作为浏览和启动辅助工具，不参与投屏链路；说明见 `licenses/GSFinder-NOTICE.txt`。
- `careasy.ini`：界面设置和兼容参数；不存在时按默认值运行。
- `careasy_font.ttf` / `careasy_font.ttc`：ROM 缺少中文字体时放入同目录。
- `careasy_boot.log`：运行时自动生成/追加的启动排障日志。

复制到车机后启动 `Careasy.exe`。程序会在需要时注册/接管 `ADB1:`，默认临时停用其它 ADB 驱动，正常退出时尽量恢复。

## 连接流程

1. 先启动车机端 `Careasy.exe`，等待待机页出现。
2. 手机与车机用支持数据的 USB 线连接；手机确认“允许 USB 调试”。
3. 在手机 Careasy 选择“有线连接”并点击“开始连接”，在厂商车联应用里按提示确认连接。
4. 握手成功后，车机从待机页切到手机画面；触摸和按键经 CEBridge 返回手机。

若驱动未接管手机，待机页会提示拔插。重新插线后 WinCE 会重新探测 ADB 并再次发起 `OPEN tcp:52888`；手机端可能需要再次点击连接。

## 界面

### 待机页

待机页显示 Careasy 标识、版本与时钟、手机互联状态、实际屏幕分辨率、可用/总内存、当前 FPS、连接提示、系统设置入口和红色“关闭 Careasy”按钮。

### 投屏态

投屏时画面全屏显示，没有侧栏、悬浮条或角落按钮。画面按屏幕比例 fit（留黑边），触控映射使用同一个 fit 矩形。

### 系统设置

点击“系统设置”进入独立绘制页，共 5 项：

1. 自适应最大帧率：20 / 30 / 45 / 60
2. 车机端播放手机声音（默认关，推荐走原车蓝牙 A2DP）
3. 硬件加速/视频解码开关（界面标注重启生效）
4. 全屏/窗口模式（界面标注重启生效）
5. 界面语言：中文 / English

修改后点击“保存并返回”，设置写入 EXE 同目录的 `careasy.ini`。部分项只在下一次连接或重启后生效，以设置页提示为准。

### 退出

点击“关闭 Careasy”后还需要在确认框选择“确认退出”。应用会提示即将断开手机并返回原车系统；外部 `WM_CLOSE` 不会直接关闭程序。正常退出时尽量恢复原车任务栏与临时停用的 ADB 驱动。

## 配置文件 `careasy.ini`

建议优先使用界面设置；确需手改时先备份。默认文件内容如下（节选，完整值见源码目录 `careasy.ini`）：

```ini
[Display]
Width=800
Height=480
MaxFPS=30
Fullscreen=1
AutoAdapt=1
HwDecode=1
TouchOffsetX=0
TouchOffsetY=0
Language=zh

[Memory]
VideoBufferKB=512
AudioBuffers=4
UseRGB565=1

[Transport]
PreferredMode=usb
WifiPort=52888
DiscoveryPort=52889
CarLifeCtrlPort=7240
CarLifeVideoPort=8240
CarLifeAudioPort=9240
CarLifeTouchPort=9340
UsbDevice=ADB1:
UsbBaudRate=921600
BtRfcommChannel=12
DeviceName=Careasy-WinCE6
DisableOtherAdbDrivers=1

[Protocol]
EnableCEBridge=1
EnableCarLife=1
EnableICCOA=1
IccoaMode=0

[Audio]
EnableAudio=0
SampleRate=44100
Channels=2
BitsPerSample=16
```

说明：

- `Display.AutoAdapt=1` 时按车机实际屏幕分辨率自动适配；`TouchOffsetX/Y` 用于触控坐标微调。
- `Memory.VideoBufferKB` 会根据物理内存给出较低默认值或在文件中覆盖。
- `Transport`、`Protocol` 中部分 WiFi/蓝牙/ICCOA 字段是兼容保留项；当前 LLVM 主构建以 USB ADB/CEBridge 为主。
- `Audio.EnableAudio=0` 是默认值：有线链路不发送 USB PCM，避免与原车蓝牙音频抢占。
- `Transport.DisableOtherAdbDrivers=1` 表示运行期间临时停用其它 ADB 驱动，正常退出时恢复。

| 段 | 常用键 | 作用 |
| --- | --- | --- |
| `[Display]` | `Width` / `Height`、`AutoAdapt`、`MaxFPS`、`Fullscreen`、`HwDecode`、`Language`、`TouchOffsetX/Y` | 屏幕尺寸、自适应、帧率、窗口/全屏、硬解、语言及触控偏移 |
| `[Memory]` | `VideoBufferKB`、`AudioBuffers`、`UseRGB565` | 视频缓冲、音频缓冲与 16 位 RGB565 输出 |
| `[Transport]` | `PreferredMode=usb`、`UsbDevice=ADB1:`、`DisableOtherAdbDrivers=1`、各 CarLife 端口 | USB/ADB 设备及兼容端口配置 |
| `[Protocol]` | `EnableCEBridge`、`EnableCarLife`、`EnableICCOA`、`IccoaMode` | 协议开关与兼容项 |
| `[Audio]` | `EnableAudio=0`、`SampleRate`、`Channels`、`BitsPerSample` | 车机本地音频开关与 PCM 参数；默认关闭 |

## 解码与显示策略

- 启动时探测硬件 H.264 解码器；只有就绪时才向 Android 公告 `0x80`，否则 Android 端改用手机解码后的 MJPEG。
- MJPEG 使用纯整型 Baseline JPEG 解码；显示端使用 16 位 RGB565 DIBSurface、局部脏区刷新，并保留 Tile-RLE 和软件回退路径。
- 画面缩放与触摸映射共享同一套 fit 计算，保证黑边存在时触摸位置仍对应视频坐标。
- 触摸 `MOVE` 约按 20ms 节流并设置 4px 死区，减少电阻屏抖动造成的队列压力。

更完整的协议、线程和故障恢复说明见 [`../docs/架构与实现原理.md`](../docs/架构与实现原理.md)。

## 日志

运行日志为 `careasy_boot.log`（与 EXE 同目录），记录启动阶段、ADB 驱动注册/认证、`OPEN`、解码器探测与渲染错误。日志可能包含设备名、路径或网络信息；分享前请脱敏。

## 兼容性与验证边界

- 目标环境：WinCE 6.0、ARMv5TE，PE32 GUI。
- 实机参考：vivo X200 Pro / Android 17 + 800×480 ARM WinCE 6.0。
- 该参考环境已验证 Careasy 有线/无线链路；其他车机、ROM、硬件解码器与蓝牙音频路由仍需单独验证。
- 无中文系统字体时界面会回退英文；可放置 `careasy_font.ttf`/`.ttc` 解决。
- 硬件 H.264、DirectShow/DMO 插件、任务栏恢复和音频路由均受 ROM 差异影响，不能假定所有 WinCE 设备一致。

## 相关文档

- [项目总览](../README.md)
- [使用说明](../docs/使用说明.md)
- [构建与发布说明](../docs/构建说明.md)
- [架构与实现原理](../docs/架构与实现原理.md)

## 许可

WinCE 接收端、CEBridge 与 USB ADB 驱动源码基于 EVOL-Z/ZCarlink 的 MIT 许可，完整文本见 [`../ZCARLINK-LICENSE`](../ZCARLINK-LICENSE)；第三方归属汇总见 [`../THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md)。
