// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import android.content.Context
import android.content.ContextWrapper
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.icons.ArrowBack
import top.yukonga.miuix.kmp.icon.icons.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixPopupUtil.Companion.MiuixPopupHost
import java.text.DateFormat
import java.util.Date

private val summaryColor: Color @Composable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary
private fun suffix(address: String) = address.takeLast(8)
private tailrec fun hostingActivity(context: Context): ComponentActivity = when (context) {
    is ComponentActivity -> context
    is ContextWrapper -> hostingActivity(context.baseContext)
    else -> error("Device manager requires a ComponentActivity")
}
private fun capability(id: String) = when {
    !DeviceCapabilities.canConnect(id) -> "仅手机音效"
    !DeviceCapabilities.canWrite(id) -> "只读状态"
    id != "zircon" -> "实验控制 · 读取后开放"
    else -> "耳机控制"
}

@Composable
internal fun DeviceManagerPanel(
    device: DeviceState,
    records: List<BluetoothController.DeviceRecord>,
    saved: List<DeviceStore.Entry>,
    active: String,
    hint: String,
    onScan: () -> Unit,
    onBluetooth: () -> Unit,
    onSave: (BluetoothController.DeviceRecord) -> Unit,
    onSelect: (String) -> Unit,
    onConnect: (String) -> Unit,
    onDisconnect: () -> Unit,
    onEdit: (String, String, String, Boolean, Int) -> Unit,
    onForget: (String) -> Unit,
    onClose: () -> Unit
) {
    // Resolve the activity outside the dialog's own ContextThemeWrapper.
    val activity = hostingActivity(LocalContext.current)
    var adding by rememberSaveable { mutableStateOf(saved.isEmpty()) }
    var editing by rememberSaveable { mutableStateOf("") }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var forgetting by rememberSaveable { mutableStateOf(false) }
    val entry = saved.firstOrNull { it.address == editing }
    val nearby = remember(records, saved) {
        val existing = saved.map { it.address.uppercase() }.toHashSet()
        records.filter { it.address.isNotBlank() && it.address.uppercase() !in existing &&
            (!it.bleOnly || ModelCatalog.known(it.modelId)) }
            .sortedBy { it.bleOnly }
            .distinctBy { it.address.uppercase() }
            .map { it to (it.modelId ?: ModelCatalog.UNKNOWN) }
            .sortedWith(compareByDescending<Pair<BluetoothController.DeviceRecord, String>> { ModelCatalog.known(it.second) }
                .thenBy { it.first.bleOnly }.thenByDescending { it.first.bonded }.thenBy { it.first.name })
    }
    val back: () -> Unit = {
        when {
            choosing -> choosing = false
            forgetting -> forgetting = false
            entry != null -> editing = ""
            adding && saved.isNotEmpty() -> adding = false
            else -> onClose()
        }
    }
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        FoldAwareRegion(activity, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
                Card(Modifier.widthIn(max = 520.dp).fillMaxWidth(), cornerRadius = 25.dp,
                    color = MiuixTheme.colorScheme.background) {
                    if (entry != null) {
                        key(entry.address) {
                            EditProfile(entry, device, choosing, forgetting, back,
                                choose = { choosing = true }, confirm = { forgetting = true },
                                save = { name, id, auto, color ->
                                    onEdit(entry.address, name, id, auto, color)
                                    editing = ""
                                },
                                forget = {
                                    onForget(entry.address)
                                    forgetting = false
                                    editing = ""
                                    adding = saved.size <= 1
                                })
                        }
                    } else if (adding || saved.isEmpty()) {
                        key("nearby") {
                            AdaptiveModalContent(
                                title = { PanelHeader("添加设备", back) },
                                body = {
                                    if (hint.isNotBlank()) Detail(hint)
                                    AdaptiveActions(Modifier.fillMaxWidth()) { m ->
                                        GlassButton("扫描设备", m, selected = true, enabled = !device.connecting, onClick = onScan)
                                        GlassButton("系统蓝牙", m, onClick = onBluetooth)
                                    }
                                    if (nearby.isEmpty()) {
                                        Detail(if (records.isEmpty()) "打开耳机盒，再点「扫描设备」查找已配对和附近的耳机。"
                                            else "已发现的设备都已保存。")
                                    } else {
                                        val known = nearby.filter { ModelCatalog.known(it.second) }
                                        val other = nearby.filterNot { ModelCatalog.known(it.second) }
                                        var more by rememberSaveable { mutableStateOf(false) }
                                        val add: (BluetoothController.DeviceRecord) -> Unit = { record ->
                                            onSave(record)
                                            adding = false
                                        }
                                        if (known.isNotEmpty()) {
                                            PartTitle("已识别型号", known.size)
                                            known.forEach { (item, id) ->
                                                key(item.address) { DiscoveryCard(item, id, add, onBluetooth) }
                                            }
                                        }
                                        if (other.isNotEmpty()) {
                                            if (known.isNotEmpty()) GlassButton(
                                                if (more) "收起其他设备" else "其他设备（" + other.size + "）",
                                                Modifier.fillMaxWidth(), onClick = { more = !more })
                                            if (more || known.isEmpty()) {
                                                Detail("其他设备可保存手机端音效。添加后可在设备设置中校正型号。")
                                                other.forEach { (item, id) ->
                                                    key(item.address) { DiscoveryCard(item, id, add, onBluetooth) }
                                                }
                                            }
                                        }
                                    }
                                },
                                actions = {
                                    GlassButton(if (saved.isEmpty()) "返回主页" else "我的设备", Modifier.fillMaxWidth(), onClick = back)
                                }
                            )
                        }
                    } else {
                        key("saved") {
                            AdaptiveModalContent(
                                title = { PanelHeader("我的设备", onClose) },
                                body = {
                                    Detail("切换设备会断开原控制连接并停止音效。媒体输出请在系统蓝牙中切换。")
                                    if (device.status.isNotBlank() && device.status != "未连接" && !device.connected)
                                        Detail(device.status)
                                    if (hint.isNotBlank() && hint != device.status) Detail(hint)
                                    saved.forEach { item ->
                                        key(item.address) {
                                            SavedCard(item, device, item.address == active,
                                                edit = { editing = item.address },
                                                select = { onSelect(item.address) },
                                                connect = { onConnect(item.address) },
                                                disconnect = onDisconnect)
                                        }
                                    }
                                },
                                actions = {
                                    AdaptiveActions(Modifier.fillMaxWidth()) { m ->
                                        GlassButton("添加设备", m, onClick = { adding = true })
                                        GlassButton("完成", m, selected = true, onClick = onClose)
                                    }
                                }
                            )
                        }
                    }
                }
            }
            MiuixPopupHost()
        }
    }
}

@Composable private fun PanelHeader(title: String, back: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = back), contentAlignment = Alignment.Center) {
            Icon(MiuixIcons.ArrowBack, "返回", Modifier.size(24.dp))
        }
        Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 23.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable private fun PartTitle(title: String, size: Int) {
    Text(title + "  ·  " + size, Modifier.semantics { heading() }, fontSize = 15.sp, fontWeight = FontWeight.Medium)
}

@Composable private fun Detail(value: String) {
    Text(value, color = summaryColor, fontSize = 13.sp, lineHeight = 19.sp)
}

@Composable private fun DeviceCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), cornerRadius = 20.dp, color = MiuixTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable private fun DeviceThumb(modelId: String, color: Int) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < .45f
    val shades = if (dark) listOf(Color(0xff464643), Color(0xff31312f))
        else listOf(Color(0xfff6f5f1), Color(0xffe6e5e1))
    Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(shades)),
        contentAlignment = Alignment.Center) {
        if (modelId == "zircon") {
            val photo = when (color) {
                1 -> R.drawable.zircon_silver
                2 -> R.drawable.zircon_purple
                else -> R.drawable.zircon_black
            }
            val resources = LocalContext.current.resources
            val thumb = remember(photo, resources) {
                val opts = BitmapFactory.Options().apply { inSampleSize = 8; inScaled = false }
                BitmapFactory.decodeResource(resources, photo, opts)?.asImageBitmap()
            }
            if (thumb != null) Image(thumb, null, Modifier.size(48.dp))
            else DeviceArtwork(modelId, color, Modifier.size(48.dp))
        } else DeviceArtwork(modelId, color, Modifier.size(48.dp))
    }
}

@Composable private fun SavedCard(
    item: DeviceStore.Entry, device: DeviceState, selected: Boolean,
    edit: () -> Unit, select: () -> Unit, connect: () -> Unit, disconnect: () -> Unit
) {
    val inUse = device.address.equals(item.address, true)
    val connected = inUse && device.connected
    val connecting = inUse && device.connecting
    val supported = !item.audioOnly && DeviceCapabilities.canConnect(item.modelId)
    val name = item.displayName()
    DeviceCard {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = edit)
            .semantics { contentDescription = name + "，编辑设备" }, verticalAlignment = Alignment.CenterVertically) {
            DeviceThumb(item.modelId, item.color)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val model = ModelCatalog.label(item.modelId)
                Detail(if (name == model) suffix(item.address) else model + "  ·  " + suffix(item.address))
            }
            Icon(MiuixIcons.ArrowRight, null, Modifier.size(20.dp), tint = summaryColor)
        }
        val status = when {
            connected -> "控制已连接"
            connecting -> "连接中"
            supported -> "控制未连接"
            else -> "仅手机音效"
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (selected) Text("当前", Modifier.clip(CircleShape).background(MiuixTheme.colorScheme.primary)
                .padding(horizontal = 10.dp, vertical = 4.dp), fontSize = 12.sp, color = MiuixTheme.colorScheme.onPrimary)
            if (selected) Spacer(Modifier.width(10.dp))
            Text(status, Modifier.weight(1f), fontSize = 13.sp, color = if (connected) MiuixTheme.colorScheme.primary else summaryColor)
        }
        if (supported && !connected && !connecting && item.lastConnected > 0L)
            Detail("上次连接 " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(item.lastConnected)))
        if (supported && item.modelId != "zircon") Detail(capability(item.modelId))
        AdaptiveActions(Modifier.fillMaxWidth()) { m ->
            when {
                connected || connecting -> GlassButton(if (connecting) "取消连接" else "断开控制", m, onClick = disconnect)
                supported -> GlassButton(if (selected) "连接" else "切换并连接", m, selected = true,
                    enabled = !device.connecting, onClick = connect)
                !selected -> GlassButton("切换到此设备", m, selected = true, enabled = !device.connecting, onClick = select)
            }
            GlassButton("设备设置", m, onClick = edit)
        }
        if (supported && !selected && !connected && !connecting)
            GlassButton("只切换配置", Modifier.fillMaxWidth(), enabled = !device.connecting, onClick = select)
    }
}

@Composable private fun DiscoveryCard(
    item: BluetoothController.DeviceRecord, model: String,
    onAdd: (BluetoothController.DeviceRecord) -> Unit, onBluetooth: () -> Unit
) {
    DeviceCard {
        val name = item.name.orEmpty().ifBlank { ModelCatalog.label(model) }
        Text(name, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        if (item.bleOnly) {
            Detail(ModelCatalog.label(model) + "  ·  " + suffix(item.address))
            Detail("广播识别 · 请先在系统蓝牙配对同款耳机")
            GlassButton("前往系统蓝牙", Modifier.fillMaxWidth(), onClick = onBluetooth)
        } else {
            Detail((if (item.bonded) "已配对" else "附近设备") + "  ·  " + suffix(item.address))
            Detail((if (item.manufacturerMatch) "广播识别 · " else "") + ModelCatalog.label(model) + "  ·  " +
                if (item.audioOnly) "仅手机音效" else capability(model))
            GlassButton("添加设备", Modifier.fillMaxWidth().semantics { contentDescription = "添加 " + name },
                onClick = { onAdd(item) })
        }
    }
}

@Composable private fun ManagerField(value: String, hint: String, onChange: (String) -> Unit) {
    val ink = MiuixTheme.colorScheme.onSurface
    BasicTextField(value, onValueChange = {
        onChange(it.take(24).dropLastWhile { unit -> unit.isHighSurrogate() })
    }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(MiuixTheme.colorScheme.surfaceContainer).heightIn(min = 50.dp)
        .semantics { contentDescription = hint }.padding(horizontal = 14.dp, vertical = 12.dp),
        singleLine = true, cursorBrush = SolidColor(ink), textStyle = TextStyle(color = ink, fontSize = 16.sp),
        decorationBox = { input ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Detail(hint)
                input()
            }
        })
}

@Composable private fun EditProfile(
    entry: DeviceStore.Entry, device: DeviceState, choosing: Boolean, forgetting: Boolean, back: () -> Unit,
    choose: () -> Unit, confirm: () -> Unit, save: (String, String, Boolean, Int) -> Unit, forget: () -> Unit
) {
    var alias by rememberSaveable { mutableStateOf(entry.alias) }
    var manualId by rememberSaveable { mutableStateOf(entry.modelOverride) }
    var color by rememberSaveable { mutableIntStateOf(entry.color.coerceIn(0, 2)) }
    var auto by rememberSaveable { mutableStateOf(entry.autoConnect) }
    val automatic = entry.detectedId
    val id = manualId.ifEmpty { automatic }
    val conflicting = manualId.isNotBlank() && ((entry.manufacturerMatch && id != automatic) ||
        (!entry.migrated && ModelCatalog.known(automatic) && ModelCatalog.family(automatic) != ModelCatalog.family(id)))
    val canAuto = !entry.audioOnly && DeviceCapabilities.canConnect(id) && entry.confirmed && entry.modelId == id && !conflicting
    val linked = device.address == entry.address && (device.connected || device.connecting)
    when {
        forgetting -> key("forget") {
            AdaptiveModalContent(title = { PanelHeader("移除设备", back) }, body = {
                DeviceCard {
                    Text(entry.displayName(), fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    Detail("将删除这副耳机的本地设置、EQ 预设和收藏，系统蓝牙配对会保留。")
                    if (linked) Detail("同时断开当前控制连接。")
                }
            }, actions = {
                AdaptiveActions(Modifier.fillMaxWidth()) { m ->
                    GlassButton("取消", m, onClick = back)
                    GlassButton("确认移除", m, selected = true, onClick = forget)
                }
            })
        }
        choosing -> key("model") {
            var search by rememberSaveable { mutableStateOf("") }
            val models = remember { ModelCatalog.ids().toList() }
            val shown = remember(search, models) {
                val term = search.trim()
                val match = if (term.isEmpty()) "" else ModelCatalog.identify(term)
                models.filter { term.isEmpty() || ModelCatalog.label(it).contains(term, true) ||
                    it.contains(term, true) || match == it || (term.startsWith("琉璃") && it.startsWith("ceramics") &&
                    ModelCatalog.label(it).contains(term.removePrefix("琉璃").trim(), true)) }
            }
            AdaptiveModalContent(title = { PanelHeader("选择型号", back) }, body = {
                ManagerField(search, "搜索型号", onChange = { search = it })
                ModelOption(if (entry.manufacturerMatch) "自动识别 · 广播" else "自动识别",
                    ModelCatalog.label(automatic), manualId.isEmpty()) {
                    manualId = ""
                    back()
                }
                if (shown.isEmpty()) Detail("未找到匹配型号，建议使用自动识别。")
                shown.forEach { candidate ->
                    ModelOption(ModelCatalog.label(candidate), capability(candidate), manualId == candidate) {
                        manualId = candidate
                        back()
                    }
                }
            }, actions = { GlassButton("返回设备设置", Modifier.fillMaxWidth(), onClick = back) })
        }
        else -> key("edit") {
            AdaptiveModalContent(title = { PanelHeader("设备设置", back) }, body = {
                DeviceCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeviceThumb(id, color)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(entry.name, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            Detail(suffix(entry.address))
                        }
                    }
                    Text("设备备注", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    ManagerField(alias, "留空使用蓝牙名称", onChange = { alias = it })
                    Detail("备注仅在 RosePods 中显示，最多 24 个字符。")
                }
                DeviceCard {
                    ModelOption(when {
                        manualId.isNotEmpty() -> "手动指定"
                        entry.manufacturerMatch -> "广播识别"
                        entry.migrated -> "旧版设备"
                        else -> "名称识别"
                    }, ModelCatalog.label(id), false, choose)
                    if (conflicting) {
                        val warning = if (entry.manufacturerMatch)
                            "所选型号与广播识别的「" + ModelCatalog.label(automatic) + "」不符。请恢复自动识别。"
                        else "所选型号与自动识别的「" + ModelCatalog.label(automatic) +
                            "」使用不同协议。请恢复自动识别或选择同协议型号。"
                        Text(warning, fontSize = 13.sp,
                            lineHeight = 19.sp, fontWeight = FontWeight.Medium)
                        GlassButton("恢复自动识别", Modifier.fillMaxWidth()) { manualId = "" }
                    } else {
                        Detail(if (entry.audioOnly) "低功耗蓝牙设备 · 仅手机音效" else capability(id))
                        if (linked && id != entry.modelId) Detail("更改型号后需重新建立控制连接。")
                        Detail("只选择实际型号，选错可能导致控制异常。")
                    }
                }
                DeviceCard {
                    Text(if (id == "zircon") "耳机配色" else "图标配色", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    val labels = listOf("黑色", "银色", "紫色")
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (maxWidth >= (232 * LocalDensity.current.fontScale).dp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                labels.forEachIndexed { index, label ->
                                    GlassButton(label, Modifier.weight(1f), selected = color == index) { color = index }
                                }
                            }
                        else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            labels.forEachIndexed { index, label ->
                                GlassButton(label, Modifier.fillMaxWidth(), selected = color == index) { color = index }
                            }
                        }
                    }
                }
                DeviceCard {
                    SuperSwitch(title = "自动连接", checked = canAuto && auto, enabled = canAuto,
                        summary = when {
                            entry.audioOnly || !DeviceCapabilities.canConnect(id) -> "该设备暂未开放硬件控制"
                            !canAuto -> "首次手动连接成功后可设置"
                            else -> "空闲时，耳机连上手机也可触发重连"
                        }, insideMargin = DpSize(0.dp, 6.dp), onCheckedChange = { auto = it })
                }
                GlassButton("移除设备", Modifier.fillMaxWidth(), onClick = confirm)
            }, actions = {
                AdaptiveActions(Modifier.fillMaxWidth()) { m ->
                    GlassButton("取消", m, onClick = back)
                    GlassButton("保存", m, selected = true, enabled = !conflicting,
                        onClick = { save(alias.trim(), manualId, auto, color) })
                }
            })
        }
    }
}

@Composable private fun ModelOption(title: String, description: String, current: Boolean, select: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = select)
        .semantics { selected = current }.heightIn(min = 54.dp).padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Detail(description)
        }
        if (current) Text("✓", fontSize = 18.sp, color = MiuixTheme.colorScheme.primary)
        else Icon(MiuixIcons.ArrowRight, null, Modifier.size(19.dp), tint = summaryColor)
    }
}
