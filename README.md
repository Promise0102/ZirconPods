# ZirconPods

![Version](https://img.shields.io/badge/version-0.15.0-blue) ![License](https://img.shields.io/badge/license-GPL--3.0-blue)

为弱水时砂锆势（ROSE Zircon）耳机提供简洁的 Android 本地蓝牙控制，用于缓解官方应用连接异常带来的控制困难。最新正式版为 **0.15.0 Rust 核心重写**。应用支持 Android 8.0 及以上，手机端 EQ 需要 Android 9 及以上。

[下载 0.15.0 正式版 APK](https://github.com/Promise0102/ZirconPods/releases/download/v0.15.0/ZirconPods-android-v0.15.0.apk) · [更新说明与 EQ 文件](https://github.com/Promise0102/ZirconPods/releases/tag/v0.15.0) · [更新日志](CHANGELOG.md) · [Android 项目与构建](android/README.md)

## 0.16.0-beta.1 音效中心（本地测试）

在首页点「音效中心 → 调音」。本地试听和兼容播放器的播放捕获使用 Rust 处理低音、清晰度、动态压缩、立体环绕、电子管暖音、空间混响和频谱扩展。兼容音效由 Android 处理前三项。展开通知可以选择风格、轮换预设或停止音效。详见 [使用说明及权限范围](android/音效中心.md)。

本分支包含 [RootlessViPER4Android 的部分算法移植](android/third_party/RootlessViPER4Android/UPSTREAM.md)。使用 Android 的播放捕获需要本人授权，部分播放器不允许捕获。免 Root，无专有驱动。本机测试包沿用 0.15.0 发布签名，未发布到 GitHub。

## 0.15.0 Rust 核心重写

蓝牙协议、连接状态、手机端 EQ 参数计算、预设与收藏、通知操作和折叠屏布局规则已迁入 [Rust 核心](android/rust/README.md)。Android 界面和系统服务沿用 Kotlin 与 Java，通过 JNI 调用 Rust。旧连接延迟返回的刷新任务不会再改变新连接的刷新状态。

可从同签名的 0.14.0 或 0.15.0-rust.1 直接覆盖安装，沿用旧预设和收藏的存储格式，无新增权限。九种风格已内置，日常使用只需下载 APK。本版尚未完成手机与耳机实机联调。

## 0.14.0 EQ 收藏

自定义EQ可收藏本地预设、风格曲线及导入后编辑的曲线，通知面板收藏置顶并支持“仅显示收藏”。收藏本身不启用音效，旧预设继续保留。2026-10-24首次公开，2026-11-01转为正式版，包含此前未单独发布的0.12～0.14改动，使用和验证范围见 [EQ收藏说明](android/EQ收藏说明.md)。

### 0.13.0 折叠屏与窗口适配

根据实际窗口和字体大小调整布局，宽窗口支持主页双栏；接入WindowManager避让系统报告的分隔铰链，保存当前页面和EQ草稿。EQ滑杆、通知面板与配对列表支持窄/矮窗口滚动和按钮重排。已包含在0.14.0正式版中，实机验证范围见 [折叠屏适配说明](android/折叠屏适配说明.md)。

### 0.12.x 通知与外观

移除耳机内置EQ实验诊断入口，保留手机EQ、风格文件和本地预设；耳机与音效共用一张前台通知，不再显示独立EQ卡片。通知“切换声音模式”面板可直接选择EQ预设或停用音效，设置中新增跟随系统/浅色/暗色外观。0.12.1补上通知弹窗漏接的Miuix菜单显示容器，修复点按EQ预设没有选项的问题。已包含在0.14.0正式版中，验证范围见 [通知预设与暗色模式说明](android/通知预设与暗色模式说明.md)。

## 0.11.0 风格文件与导入（公开测试）

内置9种有来源声明的人声、低音及音乐风格文件，并支持通过系统文件选择器导入GraphicEQ文本。先预览十段适配/缩放说明再载入，不自动改变音效，不覆盖旧本地预设。数据来源与格式边界见 [EQ文件与风格预设说明](android/EQ文件与风格预设说明.md)。

## 0.10.0 手机端 EQ（开发测试）

移植GPL-3.0项目Equalizer314的音效与会话路由部分，提供手机侧十段处理、播放器会话和全局兼容两种方式。手机EQ需要Android9+；独立前台服务保留音效，通知可停用，真实听感和播放器覆盖尚待实测。详见 [手机端 EQ 说明](android/手机端EQ说明.md)。这些改动统一包含在 v0.11.0 公开测试版中。

## 0.9.0 自定义 EQ（开发测试）

按用户提供的 i7 截图新增十段均衡器、本地预设保存与管理。锆势固件0.3.1的反馈尚未出现有效十段曲线，不能确认耳机内置自定义EQ支持；当时的实验诊断入口已于0.12.0移除。当前使用手机端EQ，离线保存不代表耳机DSP生效。历史验证见 [自定义 EQ 说明](android/自定义EQ说明.md)。

## 0.8.1 毛玻璃背景修复

移除自绘通知的白色卡片与不透明分组底色，按钮改为半透明，透出 ColorOS 原有通知毛玻璃。左侧应用图标和顶部应用名属于系统强制模板，普通 APK 无法删除；详见 [修复说明](android/毛玻璃通知修复说明.md)。

## 0.8.0 通知更新

折叠通知采用耳机图、电量及两个操作按钮；展开为三路电量、四模式和降噪等级。流体云去掉操作按钮，共用设备图和电量，成功连接后显示 10 秒。设计与限制见 [截图通知说明](android/截图通知说明.md)。0.8.0 未单独发布到 GitHub，其变化包含在 v0.8.1 中。

## 功能

- Miuix 主题与黑、银、紫三种产品展示配色。
- 左右耳、充电盒电量；降噪、风噪、通透、普通四种噪声模式。
- HiFi/流行/摇滚音效，游戏模式、双设备连接与音频编码设置。
- 手机端十段自定义EQ、本地预设管理、9种风格文件和GraphicEQ文本导入（公开测试）。
- EQ收藏与通知收藏筛选；跟随系统/浅色/暗色外观；折叠屏和分屏窗口布局适配（公开测试）。
- 单独的触控设置页：左右耳单击、双击、三击、长按。
- 实验室：入耳检测、提示音等级、极限降噪、降噪触控循环。
- 通知栏四模式按钮、系统快捷设置“耳机模式”循环磁贴。
- 记住上次成功连接的耳机，打开应用或蓝牙连接恢复时尝试自动建立控制连接。
- Android 16 实时更新连接提示兼容测试，设置中可查看实际系统支持情况。

## 安装与使用

1. 从 [v0.15.0 正式版](https://github.com/Promise0102/ZirconPods/releases/tag/v0.15.0) 下载签名 APK，直接覆盖安装。卸载会清除本地数据。历史版本见 [v0.14.0](https://github.com/Promise0102/ZirconPods/releases/tag/v0.14.0) 和 [全部发布](https://github.com/Promise0102/ZirconPods/releases)。
2. 手机系统蓝牙先配对耳机；打开应用，允许附近设备和通知权限。
3. 点击左上角设备面板，扫描并手动连接成功一次；此后可使用自动连接。
4. 在设置中选择“添加耳机模式磁贴”，或下拉控制中心、点击铅笔后添加“耳机模式”。
5. 磁贴按“降噪 → 风噪 → 通透 → 普通”循环。手动断开会暂停自动连接。
6. 体验手机EQ：进入“自定义 EQ”选择风格文件库或导入GraphicEQ，点击“应用曲线并启用手机 EQ”，再重新打开播放器播放。文件包仅用于额外导入或分享，9种风格已经内置。
7. 在EQ页点击星标收藏曲线；通知“切换声音模式”面板将收藏置顶，可开启“仅显示收藏”。外观在设置中切换。

所有模式、开关和电量以耳机真实回包为准；未读取时不会假定已开启。离线点击磁贴先尝试连接，不会排队发送旧模式。

## 构建与测试

完整工程位于 [`android/`](android/)。依赖固定为 Gradle 8.9、AGP 8.5.2、Kotlin 2.0.21、Compose 1.7.0、Miuix 0.2.9、WindowManager 1.3.0，compileSdk/targetSdk 34，minSdk 26。请先按 [Rust 构建指南](android/rust/README.md) 安装 Rust、四个 Android 目标和 NDK 28.2.13676358。

```powershell
cd android
.\test.ps1 -JavaHome $env:JAVA_HOME
.\build.ps1 -Online -JavaHome $env:JAVA_HOME
```

Windows 构建脚本在 ASCII 临时目录编译，并验证 APK 签名和对齐；首次构建会生成自己的本地签名。原发布私钥不入库，自建签名 APK 无法覆盖原发布签名安装包。其他平台可使用 Gradle wrapper 构建 debug 版本。

0.15.0 通过 **22 项 Rust 单元测试和 549 项 Java/JNI 检查**。构建脚本核对 APK 中的 JNI 方法、回调、四种架构的原生库与 16 KiB 对齐。Android 存储、蓝牙重连、折叠事件、菜单触控、后台生命周期及真实音效链仍需实机验证。

## 协议与文档

控制通道为经典蓝牙 RFCOMM，服务 UUID 为 `0cf12d31-fac3-4553-bd80-d6832e7b3931`。帧封装、校验与命令映射见 [`protocol.rs`](android/rust/src/protocol.rs)，Android 适配入口见 [`ZirconProtocol.java`](android/app/src/main/java/local/roselink/lite/ZirconProtocol.java)。

- [逆向方法与静态证据](android/逆向与验证说明.md)
- [实验室协议](android/实验室协议说明.md)
- [通知栏控制](android/通知栏控制说明.md)
- [自动连接与系统磁贴](android/自动连接与快捷磁贴说明.md)
- [ColorOS 实时更新兼容测试](android/ColorOS流体云说明.md)
- [UI 与产品图片来源](android/UI设计说明.md)

仓库早期规划与研究资料保留作为历史记录；其中的推测和旧版实现说明不等同于当前版本行为，请以当前 Android 工程与上述文档为准。

## 已知限制

ColorOS 后台管理和 Android 前台服务启动限制可能影响自动唤醒。被用户强行停止的应用需重新打开；蓝牙音频配对、音频路由仍由系统管理。原生流体云/胶囊是否显示由实际 Android API、通知授权和系统策略决定。具体耳机固件兼容性尚待实机确认。

应用无网络权限。0.16.0-beta.1 仅在用户请求播放器完整处理时申请录音及系统共享授权，用于实时处理媒体音频，不读取麦克风或屏幕画面，不保存捕获内容。未分发官方 RoseLink/Padlink 安装包、原始反编译输出或分析工具。产品图片由用户截图经生成式背景提取得到，相关说明见 UI 文档。商标与产品外观归相应权利人。

## 致谢与许可证

界面使用 [Miuix](https://github.com/compose-miuix-ui/miuix)。手机EQ部分改编自 [Equalizer314](https://github.com/bearinmindcat/Equalizer314)（GPL-3.0）；风格文件另使用 [VLC](https://github.com/videolan/vlc/blob/master/modules/audio_filter/equalizer_presets.h) 的预设数组（LGPL-2.1-or-later）。固定来源版本、修改说明及许可保留于 [third_party/](android/third_party/) 和应用内开源许可。历史研究参考了 HyperPods 和 OppoPods，当前实现与验证范围见上述文档。

项目原创代码按 [GPL-3.0](LICENSE) 许可，Copyright (C) 2026 Promise0102。第三方依赖保持各自许可；产品图片、商标与产品外观的权利不因本项目代码许可而转移。
