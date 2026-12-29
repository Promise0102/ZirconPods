// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.roselink.lite.SoundProfile.*
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.sin

private val muted: Color @Composable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary
private val night: Boolean @Composable get() = MiuixTheme.colorScheme.surface.luminance() < .45f

/** A drawing of the selected settings. It only moves as the mix changes, never polls audio. */
@Composable private fun Ribbon(levels: IntArray, compact: Boolean = false) {
    val morph = tween<Float>(230, easing = LinearOutSlowInEasing)
    val low by animateFloatAsState(levels[0] / 100f, morph, label = "Bass ribbon")
    val high by animateFloatAsState((levels[1] + levels[6]) / 200f, morph, label = "Treble ribbon")
    val field by animateFloatAsState((levels[3] + levels[5]) / 200f, morph, label = "Space ribbon")
    val dark = night
    Canvas(Modifier.fillMaxWidth().height(if (compact) 35.dp else 74.dp)) {
        val w = size.width
        val h = size.height
        val colors = if (dark) listOf(Color(0xffbcbab5), Color(0xffffdab0), Color(0xfff6f4ed))
            else listOf(Color(0xff393837), Color(0xffab794e), Color(0xff66605b))
        val gradient = Brush.horizontalGradient(colors)
        val trace = Path()
        val lines = if (compact) 11 else 23
        for (j in 0 until lines) {
            val t = j.toFloat() / (lines - 1)
            trace.reset()
            for (i in 0..80) {
                val x = i / 80.0
                val amp = sin(x * PI) * (0.18 + .22 * low + .1 * field)
                val y = .5 + amp * sin(PI * (x * (2.45 + high) + t * (.63 + field) + low)) +
                    .08 * sin(PI * (x * 5 - t + high)) * sin(PI * x)
                if (i == 0) trace.moveTo(0f, h * .5f) else trace.lineTo((w * x).toFloat(), (h * y).toFloat())
            }
            drawPath(trace, gradient, alpha = .2f + .62f * t, style = Stroke((.7f + .48f * t).dp.toPx()))
        }
    }
}

@Composable private fun Frosted(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val dark = night
    val shades = if (dark) listOf(Color(0xff252524), Color(0xff383634), Color(0xff222221))
        else listOf(Color(0xffebeae7), Color(0xfff7f5f0), Color(0xffe4e3e0))
    Column(modifier.clip(RoundedCornerShape(23.dp)).background(Brush.linearGradient(shades))
        .padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable internal fun SoundLauncher(phone: PhoneEqState, open: () -> Unit) {
    Frosted(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("音效中心", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(if (phone.soundRoute != OFF) "蝰蛇 · " + title(phone.soundPreset)
                    else if (phone.enabled) "手机 EQ 已开启" else "蝰蛇音效 · 七项调节",
                    fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurface.copy(.75f))
            }
            GlassButton("调音", Modifier.widthIn(min = 86.dp), selected = true, onClick = open)
        }
        Ribbon(phone.soundLevels, true)
    }
}

@Composable internal fun SoundChoices(phone: PhoneEqState, pick: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = if (maxWidth < (288 * LocalDensity.current.fontScale).dp) 2 else 3
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (0..5).chunked(cols).forEach { group ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.forEach { id ->
                        GlassButton(title(id), Modifier.weight(1f), selected = phone.soundPreset == id,
                            enabled = phone.loaded) { pick(id) }
                    }
                }
            }
            GlassButton("我的调音", Modifier.fillMaxWidth(), selected = phone.soundPreset == CUSTOM,
                enabled = phone.loaded) { pick(CUSTOM) }
        }
    }
}

@Composable private fun Section(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), cornerRadius = 22.dp, color = MiuixTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable private fun Subtitle(label: String) {
    Text(label, fontSize = 13.sp, lineHeight = 19.sp, color = muted)
}

@Composable private fun Heading(label: String, modifier: Modifier = Modifier) {
    Text(label, modifier, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
}

@Composable internal fun SoundCenterScreen(
    phone: PhoneEqState, client: PhoneEqClient, onFile: () -> Unit,
    onCapture: () -> Unit, onCompatible: () -> Unit, onEq: () -> Unit
) {
    val route = phone.soundRoute
    val active = route != OFF
    val summary = when (route) {
        LOCAL -> "本地试听"
        CAPTURE -> "播放器 · 完整处理"
        COMPAT -> "系统兼容"
        else -> if (phone.enabled) "手机 EQ 运行中" else "未开启"
    }
    val profilePanel = @Composable {
        Frosted(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("蝰蛇音效", fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        color = if (night) Color(0xffddd9d4) else Color(0xff56534f))
                    Text(title(phone.soundPreset), fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(summary, fontSize = 13.sp, modifier = Modifier.widthIn(max = 138.dp))
            }
            Ribbon(phone.soundLevels)
            SoundChoices(phone) { client.selectSound(it) }
            if (phone.soundStatus.isNotEmpty()) Text(phone.soundStatus, fontSize = 13.sp, lineHeight = 18.sp)
            if (route == CAPTURE && phone.soundPreset == 0)
                Text("原声对比中，播放捕获仍在运行。点击结束捕获可完全退出。", fontSize = 13.sp)
            if (active || phone.enabled) GlassButton(
                when (route) { LOCAL -> "停止试听"; CAPTURE -> "结束捕获"; COMPAT -> "关闭兼容音效"; else -> "停用手机 EQ" },
                Modifier.fillMaxWidth(), onClick = client::disable)
            else Text("选择下方音源开始处理，切换预设可实时对比。", fontSize = 13.sp)
        }
    }
    val inputs = @Composable {
        Section {
            Heading("选择音源")
            Subtitle("启用新音源会停止当前音效。请先将媒体输出切换到耳机。")
            GlassButton(if (route == LOCAL) "更换本地文件" else "本地试听", Modifier.fillMaxWidth(),
                selected = route == LOCAL, enabled = phone.loaded, onClick = onFile)
            Subtitle("选择一首本地音乐，直接试听全部七项效果。无需录音权限。")
            GlassButton(when { route == COMPAT -> "重新应用兼容音效"; phone.soundPreset == 0 -> "以均衡开启兼容音效"; else -> "开启兼容音效" }, Modifier.fillMaxWidth(),
                selected = route == COMPAT, enabled = phone.loaded && Build.VERSION.SDK_INT >= 28, onClick = onCompatible)
            Subtitle(if (Build.VERSION.SDK_INT < 28) "兼容音效需要 Android 9 及以上。"
                else "无需录音授权。通过系统音效调节低音、清晰度和动态压缩，部分播放器可能跳过。")
        }
        Section {
            Heading("播放器完整处理")
            Subtitle(when {
                Build.VERSION.SDK_INT < 29 -> "播放捕获需要 Android 10 及以上。"
                phone.announcedSessions > 1 -> "发现多个播放会话。请关闭其他播放器，仅保留一个音乐播放会话。"
                phone.soundSession == 0 -> "请保持本应用开启，重新播放音乐。若识别不到播放器，可改用兼容音效或本地试听。"
                else -> "当前播放器  " + phone.soundOwner
            })
            if (Build.VERSION.SDK_INT >= 29) {
                Subtitle("仅处理允许捕获的媒体音频。系统会请求录音和屏幕共享授权，本应用不采集麦克风或画面，不保存音频。播放可能有延迟。")
                GlassButton(if (route == CAPTURE) "结束捕获" else "授权并处理播放器音频",
                    Modifier.fillMaxWidth(), selected = route == CAPTURE, enabled = phone.loaded && phone.soundSession > 0,
                    onClick = if (route == CAPTURE) client::disable else onCapture)
            }
        }
    }
    val mix = @Composable {
        Section {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heading("效果强度", Modifier.weight(1f))
                GlassButton("恢复均衡", enabled = phone.loaded) { client.selectSound(1) }
            }
            Subtitle(if (route == COMPAT) "兼容模式仅处理前三项。其他四项可在完整处理或本地试听中调节。"
                else "调节后自动存入「我的调音」。选择「原声」可临时旁通全部效果。")
            var draft by remember { mutableStateOf(phone.soundLevels.clone()) }
            var editing by remember { mutableStateOf(false) }
            LaunchedEffect(phone.soundLevels.toList(), editing) { if (!editing) draft = phone.soundLevels.clone() }
            CONTROLS.forEachIndexed { i, name ->
                GlassSlider(name, draft[i], onValue = { level ->
                    editing = true
                    draft = draft.clone().apply { this[i] = level }
                    if (route == CAPTURE || route == LOCAL) client.previewMix(draft, phone.profileAddress)
                }, enabled = phone.loaded && (route != COMPAT || i < 3), onCommitted = {
                    client.selectSound(CUSTOM, draft, phone.profileAddress)
                    editing = false
                })
            }
        }
        Section {
            Heading("十段均衡器")
            Subtitle("原有预设、收藏与 GraphicEQ 文件都在这里。应用 EQ 时会停止蝰蛇处理。")
            GlassButton("打开自定义 EQ", Modifier.fillMaxWidth(), onClick = onEq)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val dual = AdaptiveLayoutPolicy.twoColumns(maxWidth.value, LocalDensity.current.fontScale)
        if (dual) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { profilePanel(); inputs() }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) { mix() }
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            profilePanel()
            inputs()
            mix()
        }
    }
}
