<p align="center">
  <img src="docs/images/rosepods.png" alt="RosePods · 弱水时砂耳机控制与调音 · Android v0.17.1" width="100%">
</p>

<p align="center">
  <strong><a href="https://github.com/Promise0102/ZirconPods/releases/download/v0.17.1/RosePods-android-v0.17.1.apk">下载 Android 安装包</a></strong>
  &nbsp; · &nbsp; <a href="https://github.com/Promise0102/ZirconPods/releases/tag/v0.17.1">正式版与校验文件</a>
  &nbsp; · &nbsp; <a href="android/设备兼容性.md">查我的型号</a>
  &nbsp; · &nbsp; <a href="CHANGELOG.md">更新日志</a>
  &nbsp; · &nbsp; <a href="https://github.com/Promise0102/ZirconPods/issues">反馈问题</a>
</p>

**RosePods**（原 ZirconPods）是一款为弱水时砂耳机开发的第三方 Android 应用。起初是为了解决官方应用连接异常时无法调节耳机的问题。现在可以在同一部手机上管理多副耳机，查看电量、切换降噪，为每副耳机保存自己的调音。

**Android 8.0 起支持安装 · 免 Root · 无联网权限 · 硬件功能因型号而异**

## 从 ZirconPods 升级

已安装 **v0.16.0** 或 **v0.17.0** 的用户可直接覆盖安装同签名的 v0.17.1，无需卸载。桌面名称会变成 RosePods，应用包名和 GitHub 仓库地址保持不变。升级后先打开左上角的「我的设备」，核对原来的锆势及收藏。若旧版没有保存设备地址，请先添加要继承旧预设的那副耳机。

| 版本 | 这次能用到的变化 |
| --- | --- |
| v0.16.0 | 原有的免 Root 音效中心、十段 EQ、收藏和通知快捷切换都保留。 |
| v0.17.0 | 新增「我的设备」、蓝牙型号识别和手动校正。每副耳机独立保存配色、自动重连、EQ 和「我的调音」。 |
| **v0.17.1** | 接入 RoseLink 与品牌官网产品图。切换设备后，首页、通知栏和流体云提示同步换图。应用空闲时还可跟随已保存设备的系统蓝牙媒体连接。 |

## 一副耳机，一套设置

![配置示例：夜黑锆势收藏人声增强，樱紫锆势收藏古典柔和，银色 EarFeel i7 收藏低音增强](docs/images/profiles.png)

同型号也能分开管理。图中两副锆势各有自己的蓝牙地址，可以分别取名「通勤」和「居家」，收藏不同的 EQ。图示为配置示例，配色和曲线都由你选择。

1. **配对**　先在系统蓝牙中配对。打开 RosePods，按提示允许「附近设备」。旧版 Android 扫描时可能需要位置权限。
2. **添加**　点左上角「我的设备」→「添加设备」→「扫描设备」，核对型号和地址末尾。遇到同名或不同芯片版本，可在「设备设置」中校正。
3. **切换**　点「切换并连接」可连接另一副耳机。若只想查看或编辑另一套设置，用首页设备标签切换配置。音乐播放到哪副耳机仍由 Android 的媒体输出决定。
4. **快捷操作**　允许通知后，点「切换声音模式」可以选降噪模式、EQ 收藏或音效预设。也可在系统控制中心添加「耳机模式」磁贴。

> 同一时间只保持一条硬件控制连接。手动切换设备会断开原控制通道，停止上一副耳机的手机音效和播放捕获。移除设备会清除它在本机的设置、EQ 和收藏，系统蓝牙配对仍保留。

## 我的型号能用哪些功能？

[设备兼容性表](android/设备兼容性.md) 按型号列出电量、降噪、触控、耳机 EQ 和音频编码。识别目录包含 **4 个协议族、46 份配置**，其中有同一型号的芯片变体，也有少量非耳机设备。

| 应用内标记 | 配置数 | 适用范围 |
| --- | ---: | --- |
| 耳机控制 | 1 | ROSE Zircon（锆势）。沿用原有控制逻辑，已有固件 0.3.1 的电量、固件和模式回包记录。 |
| 实验控制 | 28 | 包括 EarFeel i7、Ceramics MK2、Ceramics Ultra、Astro X 等。按机型和实际回包开放控制，仍需逐款实测。 |
| 仅手机音效 | 17 | 包括 EarFree i3 / i5、Ceramics X 等。可管理设备、使用手机端调音，暂不发送硬件控制指令。 |

**产品图覆盖 43 份配置，其中 35 份可选配色。** 181 张图片随 APK 离线提供，包括 97 张主图和 84 张左右耳图。KY01、Magician、OpenFeel L 暂以文字标识显示。有产品图的型号也可能只支持手机音效。

[浏览 43 份配置的产品图鉴](docs/images/devices.png) · [查看配色和图片来源](android/third_party/ProductPhotos/README.md) · [查看型号识别规则](android/型号识别.md)

## 怎么调音？

| 想做的事 | 在哪里操作 |
| --- | --- |
| 先听听效果 | 打开「音效中心」→「本地试听」，选择一首本地歌曲，在原声、均衡、人声、重低音、影院和现场之间切换。 |
| 自己调十段 EQ | 打开「自定义 EQ」，选择内置的九种风格或导入 GraphicEQ 文件。调整后点星标保存，再应用到手机。 |
| 让播放器使用音效 | Android 9 起可尝试系统兼容音效或十段 EQ。Android 10 起可对允许捕获的播放器使用完整处理，实际效果取决于系统及播放器。 |

手机端 EQ 与音效中心一次只能启用一种，均不写入耳机固件。硬件控制和本地试听不需要录音权限。只有主动开启「播放器完整处理」时才申请录音和系统共享授权，用于实时处理媒体声音，不采集麦克风或屏幕画面，也不保存捕获内容。

[音效中心用法](android/音效中心.md) · [EQ 文件导入](android/EQ文件与风格预设说明.md) · [收藏与筛选](android/EQ收藏说明.md) · [下载可选 EQ 文件包](https://github.com/Promise0102/ZirconPods/releases/download/v0.17.1/RosePods-EQ-styles-v0.17.1.zip)

## 常见问题

<details>
<summary><strong>手机已经连接耳机，为什么应用没有跟着切换？</strong></summary>

请确认这副耳机已经配对、保存在「我的设备」中，并开启了自动连接或跟随。应用空闲时按蓝牙地址匹配媒体连接。Android 13 及以上打开首页时，也会尝试核对唯一的蓝牙媒体输出。已有控制连接或音效正在使用时，可手动选择「切换并连接」。手动断开会暂停自动连接。

系统后台管理也会影响唤醒。强行停止应用后需重新打开。详见[自动连接与磁贴](android/自动连接与快捷磁贴说明.md)。

</details>

<details>
<summary><strong>为什么有的按钮没有出现，或流体云没有显示图片？</strong></summary>

不同机型能用的指令不同。尚未读到有效状态时，部分功能会隐藏或暂时不可用。没有降噪控制的机型点磁贴会打开设备管理。通知与流体云使用当前设备的产品图，最终样式和大图标显示由 Android、ColorOS 及通知权限决定。

[通知栏控制](android/通知栏控制说明.md) · [ColorOS 流体云](android/ColorOS流体云说明.md) · [折叠屏适配](android/折叠屏适配说明.md)

</details>

<details>
<summary><strong>如何反馈机型兼容性？</strong></summary>

请在 [Issues](https://github.com/Promise0102/ZirconPods/issues) 写明手机型号、系统版本、耳机型号、固件版本、应用内识别结果和复现步骤。附图或日志前请遮挡完整蓝牙地址和个人信息。

</details>

## 开发与验证

<details>
<summary><strong>从源码构建 Android 应用</strong></summary>

按 [Android 工程说明](android/README.md) 和 [Rust 构建指南](android/rust/README.md) 准备 JDK、Android SDK、NDK 28.2.13676358、Rust 及四个 Android 目标。以下命令适用于 Windows。

```powershell
cd android
.\test.ps1 -JavaHome $env:JAVA_HOME
.\tests\device-store\test.ps1
.\build.ps1 -Online -JavaHome $env:JAVA_HOME
```

构建脚本在临时目录编译并检查 APK 签名与对齐。首次本地构建会生成独立签名，无法直接覆盖正式版。其他平台可用 Gradle Wrapper 构建 debug 版。发布私钥不入库。

v0.17.1 通过 35 项 Rust 测试、5,883 项 Java/JNI 检查和 205 项设备存储与迁移检查。已校验四种架构的原生库和 16 KiB 对齐。本次未连接真机，蓝牙切换、各机型功能、播放器和 ColorOS 显示仍需实测。

</details>

[协议实现](android/rust/src/protocol.rs) · [Android 适配](android/app/src/main/java/local/roselink/lite/ZirconProtocol.java) · [逆向与验证记录](android/逆向与验证说明.md) · [实验室协议](android/实验室协议说明.md) · [界面设计](android/UI设计说明.md)

## 致谢与许可

界面使用 [Miuix](https://github.com/compose-miuix-ui/miuix)。音效中心移植了 [RootlessViPER4Android](https://github.com/alienware377/RootlessViPER4Android) 的七项效果，手机 EQ 和风格数据参考 [Equalizer314](https://github.com/bearinmindcat/Equalizer314) 与 [VLC](https://github.com/videolan/vlc/blob/master/modules/audio_filter/equalizer_presets.h)。感谢 HyperPods 和 OppoPods 提供的研究参考。

© 2026 Promise0102 · 原创代码按 [GPL-3.0](LICENSE) 发布。[第三方组件](android/third_party/) 沿用各自许可。产品图片来自 RoseLink 和弱水时砂官网，图片、商标与外观归各自权利人所有，未取得单独的图片再分发授权。详见[图片来源与权利说明](android/third_party/ProductPhotos/README.md)。
