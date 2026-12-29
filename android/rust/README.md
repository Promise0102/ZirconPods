# RosePods Rust 核心

RosePods 保留内部库名 `zircon-core`，编译为 Android 原生库 `libzircon_core.so`。Android 在进程内通过 JNI 调用它。运行时无需额外安装 Rust，无需联网。旧设备沿用已有偏好文件、预设 ID 和收藏，新增设备使用独立存储。

## 分工

| 源码 | Rust 负责 | Android 负责 |
| --- | --- | --- |
| [models.rs](src/models.rs) | 蓝牙名称与 BLE 厂商前缀识别、配置标识与协议族 | 扫描和广播关联、设备档案、控制选项及写入范围 |
| [protocol.rs](src/protocol.rs) | 收发帧格式、校验、分包拼包、电量与设置解析 | 配对、RFCOMM 套接字和读写线程 |
| [session.rs](src/session.rs) | 连接状态转换、过期连接识别、播放器会话选择、音效状态 | 连接与释放资源、广播、系统音频设备 |
| [eq.rs](src/eq.rs) | GraphicEQ 解析、十段曲线转换、余量和各频段参数计算 | 文件选择、DynamicsProcessing、参数回读 |
| [viper.rs](src/viper.rs) | 立体声 PCM16 七项音效、过渡平滑、旁通与限幅 | 文件解码、播放捕获、路由检查和输出 |
| [sound.rs](src/sound.rs) | 风格参数、原声、兼容音效十段曲线 | 自定义设置保存、系统压缩器和通知操作 |
| [presets.rs](src/presets.rs) | 预设序列化、筛选、收藏和曲线匹配 | SharedPreferences 落盘、编辑与展示 |
| [policy.rs](src/policy.rs) | 自动连接、模式切换、通知与弹窗条件、窗口和铰链布局规则 | Android 生命周期、通知、磁贴、Compose 与 Miuix 界面 |
| [device_eq.rs](src/device_eq.rs) | 旧耳机 EQ 数据格式及事务的兼容性测试 | 实验入口保持关闭 |

[RustCore.java](../app/src/main/java/local/roselink/lite/RustCore.java) 统一加载原生库。各模块的 Java 类声明 JNI 方法，例如 [ZirconProtocol.java](../app/src/main/java/local/roselink/lite/ZirconProtocol.java)、[SessionCore.java](../app/src/main/java/local/roselink/lite/SessionCore.java) 和 [PresetCore.java](../app/src/main/java/local/roselink/lite/PresetCore.java)。回调与字段名受 [R8 规则](../app/proguard-rules.pro) 保护。Rust 不跨调用保留 JVM 对象，只有音频处理流在原生端维护独立状态。调整 JNI 方法、回调或字段时请同时更新测试和 [打包检查](../verify-native.ps1)。

## 构建

本次验证使用 Windows、JDK 22、Rust 1.90.0、Android SDK 34、Build Tools 36.0.0 和 NDK r28c。安装 JDK、Android SDK 命令行工具和 Rust 工具链后，将 `sdkmanager`、`cargo` 和 `javac` 加入 PATH。使用 rustup 的开发环境可执行以下命令。

```powershell
sdkmanager "platforms;android-34" "build-tools;36.0.0" "ndk;28.2.13676358"
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android i686-linux-android
```

在仓库的 `android` 目录运行以下命令。Windows 上建议将 TEMP 指向纯英文路径。脚本会在临时目录完成编译，避免源代码路径中的中文影响链接器。

```powershell
.\test.ps1
.\build.ps1 -Online
```

依赖与 Gradle 分发包已缓存时，可以运行 `.\test.ps1 -Offline` 和 `.\build.ps1`。Gradle 按 Cargo.lock 交叉编译 ARM64、ARMv7、x86_64 和 x86 四套库，最低 Android API 26。若直接从 Android Studio 构建，请确保 Gradle 进程能访问 Cargo 和 NDK。

脚本将 APK 和 SHA-256 文件写入 `android/dist/`。首次构建会在 `android/.local/` 生成本机签名，请妥善保管并避免提交。使用新密钥自建的 APK 无法覆盖旧发布签名的版本。本地交付的 RosePods 0.17.0 沿用 0.16.0 原签名，versionCode 为 23。降级前请备份自定义预设，卸载会清除应用数据。

## 验证

`test.ps1` 先运行 Rust 单元测试，再用主机原生库和 JVM 的 `-Xcheck:jni` 执行 Java 回归测试。构建脚本会校验 APK 签名与 ZIP 对齐，并检查混淆后的 DEX、JNI 符号、回调和 ELF 段对齐。可从 `android` 目录独立复查。

```powershell
.\verify-native.ps1 -Apk .\dist\RosePods-android-v0.17.0.apk
.\tests\device-store\test.ps1
. .\rust-env.ps1
$env:CARGO_TARGET_DIR = Join-Path $env:TEMP "ZirconPods-lint"
cargo fmt --manifest-path rust/Cargo.toml --check
cargo clippy --manifest-path rust/Cargo.toml --locked --all-targets -- -D warnings
```

0.17.0 已通过 35 项 Rust 测试、4588 项 Java/JNI 检查和 192 项存储迁移检查。音效中心通过 `ViperDsp` 持有每条流的整数句柄，Rust 维护该流的滤波、混响和压缩状态，关闭时释放。参数与样本经 JNI 传入，不持有 JVM 指针。详见 [音效中心](../音效中心.md)。尚需在 OPPO Find N2 及不同型号的实机上验证以下操作。

1. 从 0.16.0 覆盖安装，检查旧的自定义预设、收藏和主题。添加第二副耳机并切换，逐台核对别名、配色、预设和控制范围，再重启应用复查。
2. 开盒连接，查看左右耳及盒子电量。断开后重连，检查手动断开的行为和前后台切换。
3. 分别从主页、通知和快捷磁贴切换声音模式，确认耳机实际切换，并核对各处显示。
4. 从通知选择收藏的 EQ，播放音乐并对比启用前后效果。导入、修改、保存和停用一条曲线，检查播放器切换后的效果。
5. 在 EQ 编辑页及通知弹窗展开和合上内屏，检查草稿、菜单触控、铰链避让和暗色模式。

手机端 EQ 需要 Android 9 及以上，实际效果取决于播放器和系统音频通路。固件 0.3.1 的现有日志只有普通确认，没有返回十段曲线。此版本未启用向耳机写入自定义 EQ。
