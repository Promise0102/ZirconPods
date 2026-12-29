// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Original family silhouettes, used where no verified product cutout is available. */
@Composable
internal fun DeviceArtwork(modelId: String, color: Int, modifier: Modifier = Modifier) {
    val dark = MiuixTheme.colorScheme.background.luminance() < .42f
    val overEar = when (modelId) {
        "headfree", "swift", "swift2", "magician", "speakfree", "speakfeel2", "moka", "cambrian", "first_angel" -> true
        else -> false
    }
    val open = modelId.startsWith("open") || modelId.startsWith("sport")
    val metal = when (color) {
        1 -> listOf(Color(0xff999996), Color(0xfff6f5f3), Color(0xffc4c4c2), Color(0xff838381))
        2 -> listOf(Color(0xff78677f), Color(0xffe6d6ea), Color(0xffbea9c6), Color(0xff67536e))
        else -> listOf(Color(0xff242422), Color(0xff585854), Color(0xff272726), Color(0xff101010))
    }
    val trim = if (color == 0 && dark) Color(0xff92918c) else metal.last()
    val recess = Color(0xff1b1b1b)
    Canvas(modifier) {
        if (size.minDimension <= 0f) return@Canvas
        val factor = minOf(size.width / 220f, size.height / 164f)
        withTransform({
            translate((size.width - 220f * factor) / 2, (size.height - 164f * factor) / 2)
            scale(factor, factor, Offset.Zero)
        }) {
            val shell = Brush.horizontalGradient(metal, 30f, 104f)
            val rim = Stroke(1.5f)
            drawOval(Color.Black.copy(alpha = if (dark) .2f else .055f), Offset(37f, 141f), Size(146f, 11f))
            if (overEar) {
                val arc = Path().apply {
                    moveTo(36f, 95f)
                    cubicTo(24f, -12f, 196f, -12f, 184f, 95f)
                }
                drawPath(arc, trim, style = Stroke(17f, cap = StrokeCap.Round))
                drawPath(arc, Brush.verticalGradient(metal, 7f, 100f), style = Stroke(14f, cap = StrokeCap.Round))
            }
            for (side in listOf(1f, -1f)) {
                withTransform({ scale(side, 1f, Offset(110f, 80f)) }) {
                    when {
                        overEar -> {
                            withTransform({ rotate(-12f, Offset(54f, 106f)) }) {
                                drawRoundRect(recess, Offset(47f, 70f), Size(34f, 73f), CornerRadius(16f))
                                drawRoundRect(shell, Offset(26f, 71f), Size(37f, 70f), CornerRadius(18f))
                                drawRoundRect(trim, Offset(26f, 71f), Size(37f, 70f), CornerRadius(18f), style = rim)
                                drawLine(Color.White.copy(.46f), Offset(35f, 89f), Offset(35f, 117f),
                                    2f, StrokeCap.Round)
                            }
                        }
                        open -> {
                            val hook = Path().apply {
                                moveTo(44f, 116f)
                                cubicTo(-25f, 30f, 85f, -6f, 80f, 74f)
                            }
                            drawPath(hook, trim, style = Stroke(16f, cap = StrokeCap.Round))
                            drawPath(hook, Brush.verticalGradient(metal, 12f, 118f),
                                style = Stroke(13f, cap = StrokeCap.Round))
                            drawRoundRect(shell, Offset(25f, 88f), Size(31f, 47f), CornerRadius(15f))
                            drawRoundRect(shell, Offset(51f, 61f), Size(50f, 36f), CornerRadius(18f))
                            drawRoundRect(trim, Offset(51f, 61f), Size(50f, 36f), CornerRadius(18f), style = rim)
                            drawCircle(recess, 6f, Offset(88f, 79f))
                        }
                        else -> {
                            withTransform({ rotate(-13f, Offset(59f, 78f)) }) {
                                drawRoundRect(recess, Offset(77f, 45f), Size(25f, 37f), CornerRadius(11f))
                                drawRoundRect(shell, Offset(32f, 51f), Size(33f, 89f), CornerRadius(16f))
                                drawRoundRect(trim, Offset(32f, 51f), Size(33f, 89f), CornerRadius(16f), style = rim)
                                drawOval(shell, Offset(24f, 24f), Size(69f, 68f))
                                drawOval(trim, Offset(24f, 24f), Size(69f, 68f), style = rim)
                                drawArc(Color.White.copy(.55f), 196f, 85f, false, Offset(30f, 30f),
                                    Size(57f, 55f), style = Stroke(2f, cap = StrokeCap.Round))
                                drawRoundRect(recess, Offset(43f, 53f), Size(25f, 8f), CornerRadius(4f))
                                drawCircle(recess, 3f, Offset(48f, 126f))
                            }
                        }
                    }
                }
            }
        }
    }
}
