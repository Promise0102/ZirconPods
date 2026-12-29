package local.roselink.lite

import android.Manifest
import android.app.Activity
import android.app.StatusBarManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperDropdown
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.icons.ArrowBack
import top.yukonga.miuix.kmp.icon.icons.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Miuix owns the full UI; the bound foreground service continues to own Bluetooth. */
class MainActivity : ComponentActivity(), BluetoothController.Listener {
    private var device by mutableStateOf(DeviceState())
    private var records by mutableStateOf<List<BluetoothController.DeviceRecord>>(emptyList())
    private var logLines by mutableStateOf<List<String>>(emptyList())
    private var feedback by mutableStateOf("")
    private var scanHint by mutableStateOf("请先在系统蓝牙配对耳机，再扫描添加。")
    private var savedDevices by mutableStateOf<List<DeviceStore.Entry>>(emptyList())
    private var activeAddress by mutableStateOf("")
    private val activeEntry get() = savedDevices.firstOrNull { it.address == activeAddress }
    private val model get() = activeEntry?.controlModel() ?: ModelCatalog.UNKNOWN
    private var soundFileOwner: String? = null
    private var eqFileOwner: String? = null
    private var requestedOwner: String? = null
    private var grantOwnerProfile: String? = null
    private var connectOrigin: String? = null
    private var connectingFromPanel: String? = null
    private fun syncProfiles() {
        val next = DeviceStore.activeAddress(this)
        if (activeAddress != next) {
            activeAddress = next
            pendingPhoneEq = null; pendingAction = null; notificationAddress = null
            grantOwnerProfile = null; eqFileOwner = null; soundFileOwner = null
            ++eqImportGeneration
            eqImportHint = ""; importedCurve = null; feedback = ""; logLines = emptyList()
            if (page !in listOf("home","settings","sound","custom_eq","licenses")) page = "home"
        }
        savedDevices = DeviceStore.all(this)
        productColor = activeEntry?.color ?: 0
        autoEnabled = activeEntry?.autoConnect == true
        autoStatus = AutoConnection.status(this)
    }
    private fun chooseProfile(address: String) {
        connectingFromPanel = null
        client.select(address)
        pairing = false
    }
    private fun saveDiscovered(record: BluetoothController.DeviceRecord) {
        client.save(record)
        scanHint = "设备已保存。选择设备切换音效配置，点连接建立控制通道。"
    }
    private var pairing by mutableStateOf(false)
    private var page by mutableStateOf("home")
    private var productColor by mutableStateOf(0)
    private var cloudEnabled by mutableStateOf(true)
    private var cloudStatus by mutableStateOf("")
    private var autoEnabled by mutableStateOf(true)
    private var autoStatus by mutableStateOf("")
    private var tileStatus by mutableStateOf("点击后由系统确认添加；也可下拉控制中心，点铅笔添加“耳机模式”")
    private var autoTriedThisVisit = false
    private var pendingAction: (() -> Unit)? = null
    private var notificationAddress: String? = null
    private var destroyed = false
    private lateinit var client: BluetoothClient
    private lateinit var phoneEqClient: PhoneEqClient
    private var phoneEq by mutableStateOf(PhoneEqState())
    private var grantSession = 0
    private var grantOwner = ""
    private val soundPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        val owner = soundFileOwner
        soundFileOwner = null
        if (uri != null && owner == activeAddress) requestSoundNotification {
            phoneEqClient.startSound(SoundProfile.LOCAL, phoneEq.soundPreset, uri = uri, expectedProfile = owner)
        }
    }
    private val projectionPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { result ->
        val grant = result.data
        if (result.resultCode != Activity.RESULT_OK || grant == null) toast("已取消播放捕获")
        else if (!samePlayer()) toast("播放器会话已变化，请重试")
        else phoneEqClient.startSound(SoundProfile.CAPTURE, phoneEq.soundPreset, grant = grant,
            session = grantSession, owner = grantOwner)
        grantSession = 0
        grantOwner = ""
    }
    private val recordPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) requestPlaybackGrant() else toast("完整处理需要音频权限，仍可使用兼容模式或本地试听")
    }
    private fun samePlayer() = grantOwnerProfile == activeAddress && grantSession > 0 && phoneEq.soundSession == grantSession && phoneEq.soundOwner == grantOwner
    private fun requestPlaybackGrant() {
        if (!samePlayer()) { toast("请让一个兼容播放器重新开始播放"); return }
        safe {
            val manager = getSystemService(android.media.projection.MediaProjectionManager::class.java)
            projectionPicker.launch(manager.createScreenCaptureIntent())
        }
    }
    private fun capturePlayer() {
        if (Build.VERSION.SDK_INT < 29 || phoneEq.soundSession <= 0) return
        grantOwnerProfile = activeAddress
        grantSession = phoneEq.soundSession
        grantOwner = phoneEq.soundOwner
        requestSoundNotification {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) requestPlaybackGrant()
            else recordPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    private var pendingPhoneEq: (() -> Unit)? = null
    private var importedCurve by mutableStateOf<GraphicEqFile.Curve?>(null)
    private var eqImportHint by mutableStateOf("")
    private var eqImportGeneration = 0
    private val eqFilePicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (eqFileOwner == activeAddress) {
            if (uri != null) readEqFile(uri) else eqImportHint = "已取消文件选择"
        }
        eqFileOwner = null
    }
    private val specs = ZirconProtocol.controls().associateBy { it.key }
    private val accent: Color @Composable get() = MiuixTheme.colorScheme.primary
    private val background: Color @Composable get() = MiuixTheme.colorScheme.background
    private val muted: Color @Composable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary

    override fun onCreate(savedInstanceState: Bundle?) {
        applyAppearanceWindow()
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getString("current_page") ?: "home"
        pairing = savedInstanceState?.getBoolean("pairing_open") ?: false
        autoTriedThisVisit = savedInstanceState?.getBoolean("auto_tried") ?: false
        syncProfiles()
        cloudEnabled = getSharedPreferences(LiveConnectionNotification.PREFERENCES, MODE_PRIVATE)
            .getBoolean(LiveConnectionNotification.ENABLED, true)
        autoEnabled = AutoConnection.enabled(this)
        autoStatus = AutoConnection.status(this)
        client = BluetoothClient(this, this)
        phoneEqClient = PhoneEqClient(this) { next -> runOnUiThread { if (!destroyed) phoneEq = next.copy() } }
        if (savedInstanceState == null) {
            handlePhoneEqIntent(intent)
            if (intent.action == "local.roselink.lite.OPEN_PAIRING") pairing = true
        }
        setContent {
            ZirconTheme(this) { App() }
        }
    }

    @Composable private fun App() {
        val pageStates = key(activeAddress) { rememberSaveableStateHolder() }
        BackHandler(enabled = page != "home") { goBack() }
        Scaffold(containerColor = background) { padding ->
            FoldAwareRegion(this, Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).imePadding()) {
            Column(Modifier.fillMaxSize()) {
                Header()
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                pageStates.SaveableStateProvider("$activeAddress/$page") {
                    Column(Modifier.widthIn(max = if (page == "home") 1120.dp else 840.dp).fillMaxWidth()
                        .fillMaxHeight().verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (page) {
                            "home" -> Home()
                            "sound" -> SoundCenterScreen(phoneEq, phoneEqClient,
                                onFile = { soundFileOwner = activeAddress; safe { soundPicker.launch(arrayOf("audio/*")) } },
                                onCapture = ::capturePlayer,
                                onCompatible = { requestSoundNotification {
                                    phoneEqClient.startSound(SoundProfile.COMPAT, phoneEq.soundPreset.takeIf { it > 0 } ?: 1)
                                } },
                                onEq = { page = "custom_eq" })
                            "custom_eq" -> key(activeAddress) { CustomEqScreen(remember(activeAddress) { CustomEqPresets(this@MainActivity) },
                                phone = phoneEq, enablePhone = { gains, global -> enablePhoneEq(gains, global) },
                                disablePhone = { phoneEqClient.disable() }, retryPhone = { phoneEqClient.retry() },
                                copyPhoneDiagnostics = { copy("RosePods 手机 EQ 诊断", "RosePods ${BuildConfig.VERSION_NAME}\n手机：${Build.MANUFACTURER} ${Build.MODEL}\n${phoneEq.diagnostic}") },
                                importFile = { eqFileOwner = activeAddress; importedCurve = null; eqImportHint = "选择包含GraphicEQ曲线的文本文件"; ++eqImportGeneration; eqFilePicker.launch(arrayOf("*/*")) },
                                imported = importedCurve, importHint = eqImportHint,
                                consumeImport = { importedCurve = null; eqImportHint = "" }) }
                            "touch" -> TouchSettings()
                            "lab" -> Laboratory()
                            "cycle" -> AncCycle()
                            "find" -> FindDevice()
                            "settings" -> SettingsPage()
                            "info" -> Information()
                            "logs" -> Logs()
                            "licenses" -> OpenSourceLicenses()
                        }
                    }
                }
            }
            }
            }
            if (pairing) PairingPanel()
        }
    }

    @Composable private fun Header() {
        val title = when (page) {
            "home" -> activeEntry?.displayName() ?: "RosePods"
            "sound" -> "音效中心"
            "custom_eq" -> "自定义 EQ"
            "touch" -> "触控设置"
            "lab" -> "实验室功能"
            "cycle" -> "降噪触控设置"
            "find" -> "查找设备"
            "settings" -> "设置"
            "info" -> "设备信息"
            "licenses" -> "开源许可"
            else -> "诊断日志"
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (page == "home") ResourceButton(R.drawable.ic_pairing, "管理与添加设备") { pairing = true }
            else Box(Modifier.size(48.dp).clip(CircleShape).clickable { goBack() }, contentAlignment = Alignment.Center) {
                Icon(MiuixIcons.ArrowBack, "返回", Modifier.size(27.dp))
            }
            Text(title, Modifier.weight(1f).padding(start = 8.dp), fontSize = 23.sp, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (page == "home") {
                ResourceButton(R.drawable.ic_refresh, "刷新耳机状态", device.connected) { client.refresh() }
                ResourceButton(R.drawable.ic_settings, "设置") { page = "settings" }
            }
        }
    }

    @Composable private fun ResourceButton(resource: Int, label: String, enabled: Boolean = true, action: () -> Unit) {
        Box(Modifier.size(48.dp).clip(CircleShape).alpha(if (enabled) 1f else .35f)
            .clickable(enabled = enabled, onClick = action).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            Icon(painterResource(resource), label, Modifier.size(26.dp), tint = MiuixTheme.colorScheme.onSurface)
        }
    }

    @Composable private fun Home() {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val dual = AdaptiveLayoutPolicy.twoColumns(maxWidth.value, LocalDensity.current.fontScale)
            if (dual) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(.42f), verticalArrangement = Arrangement.spacedBy(12.dp)) { HomeProduct() }
                    Column(Modifier.weight(.58f), verticalArrangement = Arrangement.spacedBy(12.dp)) { HomeControls() }
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { HomeProduct(); HomeControls() }
        }
    }

    private fun supports(key: String) = DeviceCapabilities.supports(model, key)
    private fun ready(key: String) = device.address == activeAddress && device.modelId == model &&
        DeviceCapabilities.ready(device, key)

    @Composable private fun HomeProduct() {
        val item = activeEntry
        if (item == null) {
            Group {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("RosePods", fontSize = 29.sp, fontWeight = FontWeight.SemiBold)
                    Text("添加你的耳机", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                    Text("扫描已配对和附近的设备，自动识别型号。每副耳机单独保存调音和收藏。", color = muted, fontSize = 14.sp,
                        lineHeight = 21.sp, textAlign = TextAlign.Center)
                    GlassButton("添加设备", Modifier.fillMaxWidth(), selected = true) { pairing = true }
                }
            }
            return
        }
        if (savedDevices.size > 1) {
            Text("我的设备 · ${savedDevices.size}", Modifier.padding(start = 8.dp), fontSize = 13.sp, color = muted)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (other in savedDevices.sortedBy { it.address }) key(other.address) {
                    val current = other.address == activeAddress
                    val label = other.displayName().take(20).dropLastWhile { it.isHighSurrogate() } + if (savedDevices.count { it.displayName() == other.displayName() } > 1)
                        " · " + other.address.takeLast(5) else ""
                    GlassButton(label, Modifier.widthIn(max = 210.dp), selected = current) {
                        if (current) pairing = true else chooseProfile(other.address)
                    }
                }
            }
        }
        val shades = remember(item.modelId) { ProductCatalog.colors(item.modelId).toList() }
        if (shades.isNotEmpty()) DeviceArtwork(item.modelId,productColor,
            Modifier.fillMaxWidth().height(if (LocalAdaptiveViewport.current.height < 490.dp) 172.dp else 238.dp))
        Group {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ModelCatalog.label(item.modelId),Modifier.weight(1f),fontWeight = FontWeight.Medium,fontSize = 18.sp)
                    Text(if (device.connected && device.address == activeAddress) "已连接" else if (device.connecting) "连接中"
                        else if (DeviceCapabilities.canConnect(model)) "未连接" else "手机音效", color = muted,fontSize = 13.sp)
                }
                Text(when {
                    !DeviceCapabilities.canConnect(model) -> "可使用手机 EQ 和音效中心。该型号暂未接入耳机控制。"
                    device.connecting -> "正在连接耳机控制通道…"
                    device.connected -> device.status + if (DeviceCapabilities.experimental(model)) " · 实验适配" else ""
                    DeviceCapabilities.experimental(model) -> "实验适配 · 连接后按耳机回包开放控制"
                    else -> "在系统蓝牙中配对，再连接耳机控制通道。"
                },color = muted,fontSize = 13.sp,lineHeight = 19.sp)
                if (DeviceCapabilities.canConnect(model)) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),horizontalArrangement = Arrangement.SpaceEvenly) {
                        if (DeviceCapabilities.headset(model)) Battery("耳机",device.caseBattery,Modifier.weight(1f))
                        else {
                            Battery("左耳", device.leftBattery, Modifier.weight(1f))
                            Battery("右耳", device.rightBattery, Modifier.weight(1f))
                            if (DeviceCapabilities.hasCase(model)) Battery("充电盒", device.caseBattery, Modifier.weight(1f))
                        }
                    }
                }
                AdaptiveActions(Modifier.fillMaxWidth()) { m ->
                    if (DeviceCapabilities.canConnect(model)) GlassButton(
                        if (device.connecting) "取消连接" else if (device.connected) "断开控制" else "连接耳机",
                        m, selected = !device.connected && !device.connecting) {
                            if (device.connected || device.connecting) client.disconnect()
                            else withBluetooth { connectWithNotification(item.address) }
                        }
                    GlassButton("设备管理",m) { pairing = true }
                }
            }
            if (shades.size > 1) AdaptiveDropdown(title = "设备配色", items = shades, selectedIndex = productColor,
                onSelectedIndexChange = {
                    if (it in shades.indices) client.edit(item.address,item.alias,item.modelOverride,item.autoConnect,it)
                }, alwaysRight = true, insideMargin = DpSize(20.dp, 20.dp))
            else if (shades.isEmpty() && ModelCatalog.known(item.modelId))
                Text("此型号暂无可核实的官方产品图", Modifier.padding(start = 18.dp, bottom = 16.dp),
                    color = muted, fontSize = 12.sp)
        }
    }

    @Composable private fun HomeControls() {
        if (supports("noise")) Group {
            Text("噪声控制", Modifier.padding(start = 20.dp, top = 18.dp), fontSize = 17.sp)
            NoiseModeButtons(device, !ready("noise")) { send("noise", it) }
            if (device.values["noise"] == 6) Text("当前：极限降噪", Modifier.padding(start = 20.dp, bottom = 16.dp), color = accent, fontSize = 13.sp)
        }
        Group {
            if (supports("eq")) DeviceDropdown("eq", title = "超级大师调音")
            SoundLauncher(phoneEq) { page = "sound" }
            Entry("自定义 EQ", "十段调节 · 本地预设 · 独立收藏") { page = "custom_eq" }
        }
        if (supports("game") || supports("multipoint")) Group {
            Toggle("game", "游戏模式", "降低延迟，声音响应更快")
            Toggle("multipoint", "双设备连接", "允许耳机同时连接两个设备")
        }
        if (supports("codec")) Group { DeviceDropdown("codec", "音频编码") }
        if (DeviceCapabilities.canConnect(model)) Group {
            if (supports("touch")) Entry("触控设置", "自定义左右耳单击、双击、三击与长按") { page = "touch" }
            if (supports("find")) Entry("查找设备", "通过耳机提示音查找设备") { page = "find" }
            if (DeviceCapabilities.hasLab(model)) Entry("实验室功能") { page = "lab" }
        }
        if (feedback.isNotEmpty()) Text(feedback, Modifier.padding(horizontal = 12.dp), fontSize = 12.sp, color = accent)
        if (activeEntry != null && !device.connected) Text(device.status, Modifier.padding(horizontal = 12.dp),fontSize = 12.sp,color = muted)
    }

    @Composable private fun Battery(label: String, value: Int, modifier: Modifier = Modifier) {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            Text(battery(value), Modifier.padding(top = 6.dp), fontSize = 13.sp, color = muted)
            Box(Modifier.padding(top = 10.dp).width(44.dp).height(5.dp).clip(CircleShape).background(MiuixTheme.colorScheme.surfaceContainer)) {
                if (value in 0..100) Box(Modifier.fillMaxWidth(value / 100f).fillMaxHeight().background(if (value <= 20) Color(0xffed704c) else Color(0xff00b589)))
            }
        }
    }

    @Composable private fun Group(content: @Composable ColumnScope.() -> Unit) {
        Card(Modifier.fillMaxWidth(), cornerRadius = 20.dp, color = MiuixTheme.colorScheme.surface, content = content)
    }

    @Composable private fun Entry(title: String, subtitle: String? = null, enabled: Boolean = true, action: () -> Unit) {
        Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = action).padding(horizontal = 20.dp, vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                if (subtitle != null) Text(subtitle, Modifier.padding(top = 4.dp), fontSize = 13.sp, color = muted)
            }
            Icon(MiuixIcons.ArrowRight, null, Modifier.padding(start = 10.dp).size(20.dp), tint = Color(0xffa8a8a8))
        }
    }

    @Composable private fun DeviceDropdown(key: String, title: String? = null, subtitle: String? = null) {
        val spec = DeviceCapabilities.options(model,specs.getValue(key)) ?: return
        if (key == "eq") {
            val current = device.values[key]
            Picker(title ?: spec.title, subtitle, spec.labels.toList() + "自定义 EQ", if (current == 4) spec.values.size else spec.values.indexOf(current ?: -1), ready(key)) {
                if (it == spec.values.size) page = "custom_eq" else send(key, spec.values[it])
            }
            return
        }
        Picker(title ?: spec.title, subtitle, spec.labels.toList(), spec.values.indexOf(device.values[key] ?: -1), ready(key)) {
            send(key, spec.values[it])
        }
    }

    @Composable private fun Picker(title: String, subtitle: String?, options: List<String>, selected: Int, enabled: Boolean, choose: (Int) -> Unit) {
        // Miuix requires a valid index. An explicit unknown sentinel avoids inventing a selected device option.
        val choices = if (selected < 0) options + "未读取" else options
        AdaptiveDropdown(title = title, summary = subtitle, items = choices,
            selectedIndex = if (selected < 0) choices.lastIndex else selected,
            onSelectedIndexChange = { if (it in options.indices) choose(it) }, enabled = enabled,
            alwaysRight = true, insideMargin = DpSize(20.dp, 20.dp))
    }

    @Composable private fun Toggle(key: String, title: String, summary: String? = null) {
        if (!supports(key)) return
        val value = device.values[key]
        SuperSwitch(title = title, summary = summary ?: if (value == null) "未读取" else null,
            checked = value == 1, enabled = ready(key), insideMargin = DpSize(20.dp, 20.dp),
            onCheckedChange = { send(key, if (it) 1 else 0) })
    }

    @Composable private fun TouchSettings() {
        Text("自定义耳机触控操作", Modifier.padding(12.dp), color = muted, fontSize = 13.sp)
        Group { Toggle("touch", "耳机触控", "控制耳机是否响应触控操作") }
        for ((prefix, title) in listOf("left" to "左耳", "right" to "右耳")) {
            Text(title, Modifier.padding(start = 12.dp, top = 8.dp), color = muted, fontSize = 14.sp)
            Group {
                DeviceDropdown("${prefix}_single", "单击")
                DeviceDropdown("${prefix}_double", "双击")
                DeviceDropdown("${prefix}_triple", "三击")
                DeviceDropdown("${prefix}_long", "长按")
            }
        }
    }

    @Composable private fun Laboratory() {
        if (ProductCatalog.ear(model, productColor, true).isNotEmpty() &&
            ProductCatalog.ear(model, productColor, false).isNotEmpty())
            Row(Modifier.fillMaxWidth().height(164.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            EarBadge("L", "左耳")
            EarBadge("R", "右耳")
        } else if (ProductCatalog.asset(model, productColor).isNotEmpty())
            DeviceArtwork(model, productColor, Modifier.fillMaxWidth().height(150.dp))
        if (supports("wear")) Group { Toggle("wear", "入耳检测", "控制耳机是否响应入耳 / 出耳操作") }
        if (supports("prompt_volume")) Group {
            val value = device.values["prompt_volume"] ?: -1
            Picker("提示音等级", "调整设备提示音音量大小", (0..5).map { "$it 格" }, value, ready("prompt_volume")) { send("prompt_volume", it) }
        }
        if (supports("deep_anc")) Group { Toggle("deep_anc", "极限降噪", "关闭后切回普通模式") }
        if (supports("anc_cycle")) Group { Entry("降噪触控设置", "选择触控循环中的噪声控制模式") { page = "cycle" } }
        Text("所有选中态以耳机回包为准", Modifier.padding(horizontal = 12.dp), fontSize = 12.sp, color = muted)
    }

    @Composable private fun EarBadge(letter: String, label: String) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            DeviceArtwork(model, productColor, Modifier.size(108.dp), left = letter == "L")
            Text(letter, Modifier.padding(top = 8.dp).semantics { contentDescription = label }.clip(CircleShape)
                .background(accent).padding(horizontal = 9.dp, vertical = 3.dp), color = MiuixTheme.colorScheme.onPrimary, fontSize = 15.sp)
        }
    }

    @Composable private fun AncCycle() {
        val confirmed = device.values["anc_cycle"]
        Text("选择触控切换时依次使用的模式，至少保留两种。", Modifier.padding(12.dp), fontSize = 14.sp, color = muted)
        if (confirmed == null) Text("等待耳机返回循环设置，可点击刷新重试。", Modifier.padding(horizontal = 12.dp), fontSize = 13.sp, color = muted)
        Group {
            for ((mask, label) in listOf(1 to "降噪", 2 to "风噪", 4 to "普通", 8 to "通透")) {
                SuperSwitch(title = label, checked = confirmed != null && confirmed and mask != 0,
                    enabled = device.connected && confirmed != null, insideMargin = DpSize(20.dp, 20.dp),
                    onCheckedChange = { enabled ->
                        if (confirmed != null) {
                            val next = if (enabled) confirmed or mask else confirmed and mask.inv()
                            if (Integer.bitCount(next) < 2) toast("至少保留两种噪声控制模式") else send("anc_cycle", next)
                        }
                    })
            }
        }
        GlassButton(text = "刷新耳机设置", onClick = { client.refresh() }, enabled = device.connected, modifier = Modifier.padding(horizontal = 12.dp))
    }

    @Composable private fun FindDevice() {
        Text("请先取下耳机，再播放查找提示音。", Modifier.padding(12.dp), color = muted, fontSize = 14.sp)
        Group {
            for ((label, value) in listOf("查找左耳" to 1, "查找右耳" to 2, "查找双耳" to 3, "停止播放" to 4))
                Entry(label, enabled = ready("find")) { send("find", value) }
        }
    }

    @Composable private fun SettingsPage() {
        Group {
            Entry("设备管理", "已保存 ${savedDevices.size} 台 · 添加、切换或校正型号") { pairing = true }
            ThemeSetting()
        }
        Group {
            SuperSwitch(title = "当前设备自动连接", summary = "打开应用时连接所选耳机，空闲时可跟随已保存耳机的媒体连接",
                enabled = DeviceCapabilities.canConnect(model) && activeEntry?.confirmed == true,
                checked = autoEnabled && DeviceCapabilities.canConnect(model) && activeEntry?.confirmed == true,
                insideMargin = DpSize(20.dp, 20.dp), onCheckedChange = {
                    autoEnabled = it
                    AutoConnection.setEnabled(this@MainActivity, it)
                    autoStatus = AutoConnection.status(this@MainActivity)
                    if (it) withBluetooth { safe { client.connectSelected() } }
                })
            Text(autoStatus, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), fontSize = 12.sp, color = muted)
            Entry("后台运行设置", "若 ColorOS 限制自动连接，请允许 RosePods 后台运行") {
                safe { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
        }
        Group {
            Entry("添加耳机模式磁贴", if (supports("noise")) "循环切换这副耳机支持的噪声模式" else "当前型号无降噪控制，点击可管理设备") { addModeTile() }
            Text(tileStatus, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), fontSize = 12.sp, color = muted)
        }
        Group {
            Entry("设备信息") { page = "info" }
            Entry("诊断日志") { page = "logs" }
            Entry("开源许可", "Rust · RootlessViPER4Android · Equalizer314 · VLC") { page = "licenses" }
            Entry("通知栏控制设置") { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
            Entry("系统蓝牙设置") { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        }
        Group {
            SuperSwitch(title = "流体云连接提示", summary = "兼容测试 · 连接完成后显示耳机图与电量 10 秒",
                checked = cloudEnabled, enabled = LiveConnectionNotification.apiAvailable(),
                insideMargin = DpSize(20.dp, 20.dp), onCheckedChange = {
                    cloudEnabled = it
                    getSharedPreferences(LiveConnectionNotification.PREFERENCES, MODE_PRIVATE)
                        .edit().putBoolean(LiveConnectionNotification.ENABLED, it).apply()
                })
            Entry("系统实时更新权限", "允许后，断开并重新连接耳机进行测试") { openPromotionSettings() }
            Text(cloudStatus, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), fontSize = 12.sp, lineHeight = 19.sp, color = muted)
            GlassButton(text = "重新检查系统支持", onClick = { cloudStatus = LiveConnectionNotification.status(this@MainActivity) }, modifier = Modifier.padding(start = 20.dp, bottom = 18.dp))
        }
        Group {
            Text("RosePods ${BuildConfig.VERSION_NAME} · Rust 核心", Modifier.padding(start = 20.dp, top = 20.dp), fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text("弱水时砂 · 多设备管理与本地音效", Modifier.padding(20.dp), color = muted, fontSize = 14.sp)
        }
    }

    @Composable private fun Information() {
        val item = activeEntry
        val detected = item?.modelId ?: ModelCatalog.UNKNOWN
        val info = "设备名称  ${item?.displayName() ?: "未选择"}\n蓝牙名称  ${item?.name ?: "—"}\n识别型号  ${ModelCatalog.label(detected)}\n协议  ${ModelCatalog.family(detected)}\n识别方式  " +
            when { item == null -> "未选择"; item.modelOverride.isNotEmpty() -> "手动校正"; item.manufacturerMatch -> "厂商广播"; item.migrated -> "旧版迁移"; else -> "蓝牙名称" } +
            "\n地址末尾  ${activeAddress.takeLast(8).ifEmpty { "—" }}\n固件版本  ${device.firmware.ifEmpty { "未读取" }}\n连接状态  ${device.status}"
        Group { SelectionContainer { Text(info, Modifier.padding(20.dp), fontSize = 15.sp, lineHeight = 28.sp) } }
        GlassButton(text = "复制设备信息", onClick = { copy("RosePods 设备信息", info) }, modifier = Modifier.padding(horizontal = 12.dp))
    }

    @Composable private fun OpenSourceLicenses() {
        Group {
            Text("设备产品图\n\n图片来自 RoseLink 的设备图库及弱水时砂中英文官网，按型号离线展示。图片、商标及产品外观归各自权利人所有。RosePods 为独立第三方应用。\n\nhttps://www.roseselsa.com/\nhttps://global.roseselsa.com/",
                Modifier.padding(20.dp), fontSize = 13.sp)
        }
        val license = remember { assets.open("licenses/Equalizer314-GPL-3.0.txt").bufferedReader().use { it.readText() } }
        val vlcLicense = remember { assets.open("licenses/VLC-presets-LGPL-2.1.txt").bufferedReader().use { it.readText() } }
        val rustLicense = remember {
            listOf("Rust-NOTICES.txt", "Miuix-LICENSE.txt").joinToString("\n") {
                assets.open("licenses/$it").bufferedReader().use { reader -> reader.readText() }
            }
        }
        Group { SelectionContainer { Text(remember {
            assets.open("licenses/ViPER-NOTICE.txt").bufferedReader().use { it.readText() }
        }, Modifier.padding(20.dp), fontSize = 13.sp) } }
        Group {
            Text("手机端 EQ 部分移植自 Equalizer314（bearinmindcat 与贡献者），GPL-3.0。\n固定版本：90dd51a8f3e1333b7ffcfedba4e167ab3f250034\nhttps://github.com/bearinmindcat/Equalizer314\n\nRosePods 对引擎频带、余量、服务与界面做了修改。",
                Modifier.padding(20.dp), fontSize = 13.sp)
        }
        Group { SelectionContainer { Text(license, Modifier.padding(16.dp), fontSize = 10.sp) } }
        Group { Text("部分风格数据改编自 VLC equalizer_presets.h\nCopyright (C) 2004 VLC authors and VideoLAN; Laurent Aimar\nLGPL-2.1-or-later，已转换为十段参考曲线。\nhttps://github.com/videolan/vlc",
            Modifier.padding(20.dp), fontSize = 13.sp) }
        Group { SelectionContainer { Text(vlcLicense, Modifier.padding(16.dp), fontSize = 10.sp) } }
        Group { Text("Rust 核心依赖与 Apache 2.0 许可", Modifier.padding(20.dp), fontSize = 13.sp) }
        Group { SelectionContainer { Text(rustLicense, Modifier.padding(16.dp), fontSize = 10.sp) } }
    }

    @Composable private fun Logs() {
        val text = logLines.joinToString("\n").ifEmpty { "暂无通信记录" }
        GlassButton(text = "复制日志", onClick = { copy("RosePods 诊断日志", text) }, modifier = Modifier.padding(horizontal = 12.dp))
        Group { SelectionContainer { Text(text, Modifier.padding(16.dp), fontSize = 11.sp, lineHeight = 17.sp) } }
    }

    @Composable private fun PairingPanel() {
        DeviceManagerPanel(device,records,savedDevices,activeAddress,scanHint,
            onScan = { withBluetooth { safe { scanHint = "正在扫描，列表将自动更新。"; client.scan() } } },
            onBluetooth = { safe { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } },
            onSave = ::saveDiscovered, onSelect = ::chooseProfile,
            onConnect = { address -> withBluetooth { connectingFromPanel = address; connectWithNotification(address) } },
            onDisconnect = { connectingFromPanel = null; client.disconnect() },
            onEdit = { address,alias,id,auto,color ->
                client.edit(address,alias,id,auto,color)
                scanHint = "设备设置已保存"
            },
            onForget = { address -> client.forget(address); scanHint = "已从 RosePods 移除，系统蓝牙配对保持不变" },
            onClose = { connectingFromPanel = null; pairing = false })
    }

    private fun send(key: String, value: Int) {
        if (!device.connected) { toast("请先连接耳机"); return }
        if (!DeviceCapabilities.allows(device,key,value)) { toast("请先刷新并等待耳机返回该设置"); return }
        safe { client.command(key, value, device); feedback = "已提交设置，等待耳机确认" }
    }
    override fun onResume() {
        super.onResume()
        syncProfiles()
        cloudStatus = LiveConnectionNotification.status(this)
        autoStatus = AutoConnection.status(this)
        if (!pairing && page == "home" && !autoTriedThisVisit && AutoConnection.permitted(this) && ::client.isInitialized) {
            autoTriedThisVisit = true
            safe { client.autoConnect() }
        }
    }
    override fun onStop() {
        super.onStop()
        autoTriedThisVisit = false
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePhoneEqIntent(intent)
        if (intent.action == LiveConnectionNotification.ACTION_OPEN_CONTROLS) {
            page = "home"
            pairing = false
        }
        if (intent.action == "local.roselink.lite.OPEN_PAIRING") { page = "home"; pairing = true }
    }
    private fun addModeTile() {
        if (Build.VERSION.SDK_INT < 33) {
            tileStatus = "下拉控制中心 → 编辑（铅笔）→ 添加“耳机模式”"
            toast(tileStatus)
            return
        }
        safe {
            getSystemService(StatusBarManager::class.java).requestAddTileService(
                ComponentName(this, EarphoneModeTile::class.java), "耳机模式",
                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_mode_tile), mainExecutor) { result ->
                if (!destroyed) tileStatus = when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "已添加，下拉控制中心即可使用"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "磁贴已在控制中心，可通过铅笔调整位置"
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "尚未添加，可稍后重试或在控制中心通过铅笔添加"
                    else -> "系统未完成添加（$result），请通过控制中心铅笔手动添加"
                }
            }
        }
    }
    private fun openPromotionSettings() {
        try {
            startActivity(Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS")
                .setData(android.net.Uri.parse("package:$packageName"))
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        } catch (error: android.content.ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            toast("该系统未提供独立入口，请检查应用通知中的实时更新设置")
        }
    }
    private fun goBack() { page = when (page) { "cycle" -> "lab"; "info", "logs", "licenses" -> "settings"; else -> "home" } }
    private fun handlePhoneEqIntent(intent: Intent) {
        if (intent.action == SoundEngine.OPEN) { page = "sound"; pairing = false; return }
        if (intent.action == PhoneEqEngine.OPEN || intent.action == android.media.audiofx.AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL) {
            page = "custom_eq"
            phoneEqClient.offerSession(intent.getIntExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, -1),
                intent.getStringExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME).orEmpty())
        }
    }
    private fun enablePhoneEq(gains: IntArray, global: Boolean) {
        val snapshot = gains.clone()
        requestSoundNotification { phoneEqClient.enable(snapshot, global) }
    }
    private fun requestSoundNotification(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && !getPreferences(MODE_PRIVATE).getBoolean("phone_eq_notification_asked", false)) {
            requestedOwner = activeAddress
            pendingPhoneEq = action
            getPreferences(MODE_PRIVATE).edit().putBoolean("phone_eq_notification_asked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 44)
        } else action()
    }
    private fun readEqFile(uri: android.net.Uri) {
        val generation = ++eqImportGeneration
        eqImportHint = "正在读取并预览文件…"
        Thread({
            try {
                var filename = "导入音效"
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) filename = cursor.getString(0).orEmpty().take(100)
                }
                val bytes = contentResolver.openInputStream(uri)?.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(4096)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size() + count <= GraphicEqFile.MAX_BYTES) { "文件超过128KiB" }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: error("无法打开该文件")
                val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                val text = decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                val curve = GraphicEqFile.parse(text, filename.substringBeforeLast('.'))
                runOnUiThread { if (!destroyed && generation == eqImportGeneration) { importedCurve = curve; eqImportHint = "读取成功，确认预览后载入" } }
            } catch (error: Exception) {
                runOnUiThread { if (!destroyed && generation == eqImportGeneration) { importedCurve = null; eqImportHint = "导入失败：${error.message ?: "请使用UTF-8 GraphicEQ文本"}" } }
            }
        }, "eq-file-import").apply { isDaemon = true; start() }
    }
    private fun withBluetooth(action: () -> Unit) {
        pendingAction = action
        val permissions = if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 41) else continueBluetoothAction()
    }
    private fun continueBluetoothAction() {
        safe {
            val adapter = getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null) { pendingAction = null; toast("这台设备不支持蓝牙"); return@safe }
            if (!adapter.isEnabled) {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), 42)
                return@safe
            }
            val action = pendingAction; pendingAction = null; action?.invoke()
        }
    }
    private fun connectWithNotification(address: String) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && !getPreferences(MODE_PRIVATE).getBoolean("notification_permission_asked", false)) {
            connectOrigin = activeAddress
            notificationAddress = address
            getPreferences(MODE_PRIVATE).edit().putBoolean("notification_permission_asked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 43)
        } else safe { client.connect(address) }
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 44) {
            val action = pendingPhoneEq; pendingPhoneEq = null
            if (!destroyed && activeAddress == requestedOwner) action?.invoke()
        } else if (requestCode == 43) {
            val address = notificationAddress; notificationAddress = null
            if (grantResults.isEmpty() || grantResults[0] != PackageManager.PERMISSION_GRANTED) toast("可从设置中开启通知栏控制")
            if (address != null && !destroyed && activeAddress == connectOrigin) safe { client.connect(address) }
        } else if (requestCode == 41) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) continueBluetoothAction()
            else { pendingAction = null; scanHint = "需要附近设备权限才能扫描和连接耳机。" }
        }
    }
    @Deprecated("Uses the platform Bluetooth enable dialog")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42 && resultCode == Activity.RESULT_OK) continueBluetoothAction()
        else if (requestCode == 42) pendingAction = null
    }
    override fun onState(next: DeviceState) = runOnUiThread {
        if (!destroyed) {
            val newlyConnected = !device.connected && next.connected
            val oldModel = model
            syncProfiles()
            if (oldModel != model && page in listOf("touch","find","lab","cycle")) page = "home"
            device = if (next.address == activeAddress) next.copy() else DeviceState().also {
                it.address = activeAddress; it.modelId = model; it.name = activeEntry?.displayName() ?: "RosePods"
            }
            if (next.status.startsWith("扫描结束") || next.status.startsWith("系统未开始") || next.status.startsWith("需要附近")) scanHint = next.status
            autoStatus = AutoConnection.status(this)
            if (newlyConnected && next.address == connectingFromPanel) {
                pairing = false
                connectingFromPanel = null
            } else if (next.address == connectingFromPanel && !next.connected && !next.connecting &&
                (next.status.contains("失败") || next.status.contains("超时") || next.status.contains("中断") ||
                 next.status.contains("不符"))) connectingFromPanel = null
            if (!next.connected) feedback = ""
        }
    }
    override fun onDevices(devices: MutableList<BluetoothController.DeviceRecord>) = runOnUiThread {
        if (!destroyed) { records = devices.toList(); syncProfiles() }
    }
    override fun onLog(line: String) = runOnUiThread {
        if (line.startsWith("扫描结束") || line.startsWith("系统未开始扫描")) scanHint = line
        if (!destroyed) logLines = (logLines + "${SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(Date())}  ${line.take(1200)}").takeLast(100)
    }
    private fun safe(action: () -> Unit) {
        try { action() }
        catch (error: SecurityException) { toast("需要蓝牙权限，请在系统设置中允许附近设备"); onLog(error.toString()) }
        catch (error: RuntimeException) { toast("操作未完成，请查看诊断日志"); onLog(error.toString()) }
    }
    private fun battery(value: Int) = if (value in 0..100) "$value%" else "—"
    private fun toast(message: String) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    private fun copy(title: String, text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(title, text)); toast("已复制")
    }
    override fun onDestroy() {
        destroyed = true; pendingAction = null; notificationAddress = null; pendingPhoneEq = null
        ++eqImportGeneration
        if (::phoneEqClient.isInitialized) phoneEqClient.close()
        if (::client.isInitialized) client.close()
        super.onDestroy()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("current_page", page)
        outState.putBoolean("pairing_open", pairing)
        outState.putBoolean("auto_tried", autoTriedThisVisit)
        super.onSaveInstanceState(outState)
    }
}
