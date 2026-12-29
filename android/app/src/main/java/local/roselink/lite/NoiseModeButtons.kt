package local.roselink.lite

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun NoiseModeButtons(device: DeviceState, pending: Boolean = false, choose: (Int) -> Unit) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val night = MiuixTheme.colorScheme.surface.luminance() < .45f
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= (288 * scale).dp) 4 else 2
        Column(Modifier.fillMaxWidth()) {
            listOf(1 to 0, 4 to 3, 3 to 2, 2 to 1)
                .filter { DeviceCapabilities.validValue(device.modelId,"noise",it.first) }
                .chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { (mode, kind) ->
                        val confirmed = device.connected && (device.values["noise"] == mode ||
                            (mode == 1 && device.values["noise"] == 6))
                        val interaction = remember { MutableInteractionSource() }
                        val touch = rememberLensTouch()
                        val active by animateFloatAsState(if (confirmed) 1f else 0f,
                            tween(140, easing = LinearOutSlowInEasing), label = "Mode selection")
                        val icons = remember(kind, night) {
                            List(2) { index ->
                                Bitmap.createBitmap(104, 104, Bitmap.Config.ARGB_8888).also {
                                    NoiseModeDrawable(kind, index == 1, 2f, night).apply {
                                        setBounds(0, 0, 104, 104)
                                        draw(android.graphics.Canvas(it))
                                    }
                                }.asImageBitmap()
                            }
                        }
                        Column(Modifier.weight(1f).heightIn(min = 48.dp)
                            .alpha(if (DeviceCapabilities.ready(device,"noise")) 1f else .4f)
                            .then(touch.input(device.connected && !pending))
                            .clickable(interaction, indication = null, enabled = device.connected && !pending,
                                role = Role.RadioButton) { choose(mode) }
                            .semantics { selected = confirmed; contentDescription = NoiseModeSelection.label(mode) }
                            .padding(horizontal = 4.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(48.dp).graphicsLayer {
                                val depth = touch.depth
                                scaleX = 1f - .035f * depth
                                scaleY = scaleX
                                translationY = .8.dp.toPx() * depth
                            }) {
                                Image(icons[0], null, Modifier.matchParentSize())
                                Image(icons[1], null, Modifier.matchParentSize().graphicsLayer { alpha = active })
                            }
                            Text(NoiseModeSelection.label(mode), Modifier.padding(top = 4.dp), fontSize = 14.sp,
                                fontWeight = if (confirmed) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (confirmed) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}
