// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt

// Use the in-app theme, which can differ from Android's current appearance.
@Composable private fun darkGlass() = MiuixTheme.colorScheme.surface.luminance() < .45f

private val ink = Color(0xff163863)
private val ice = Color(0xff96ccff)
private val cobalt = Color(0xff175fce)

/** Light follows the finger. The small release glint also works on very short taps in a scroll view. */
@Composable
internal fun GlassButton(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val dark = darkGlass()
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressure by animateFloatAsState(
        if (pressed && enabled) 1f else 0f,
        spring(dampingRatio = if (pressed) .89f else .51f, stiffness = 590f), label = "Glass pressure"
    )
    val tint by animateFloatAsState(if (selected) 1f else 0f, tween(190), label = "Glass tint")
    val glint = remember { Animatable(0f) }
    var clicks by remember { mutableIntStateOf(0) }
    var touch by remember { mutableStateOf(Offset.Unspecified) }
    LaunchedEffect(clicks) {
        if (clicks > 0) {
            glint.snapTo(1f)
            glint.animateTo(0f, tween(350))
        }
    }
    Box(
        modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .graphicsLayer {
                scaleX = 1f - .037f * pressure
                scaleY = 1f - .078f * pressure
                alpha = if (enabled) 1f else .48f
            }
            .shadow(2.dp, CircleShape, clip = false, ambientColor = ink, spotColor = ink)
            .clip(CircleShape)
            .drawBehind {
                val point = if (touch == Offset.Unspecified) center else touch
                drawLens(dark, tint, point, pressure.coerceIn(0f, 1f), glint.value, focused)
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                // Observe positions only. The clickable and parent scroll own the gesture.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touch = down.position
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes
                            .firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        touch = change.position
                    }
                }
            }
            .semantics { if (selected) this.selected = true }
            .clickable(interactions, indication = null, enabled = enabled, role = Role.Button) {
                clicks++
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, color = if (selected || dark) Color.White else ink,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 15.sp, textAlign = TextAlign.Center
        )
    }
}

private fun DrawScope.drawLens(
    dark: Boolean, tint: Float, point: Offset, pressure: Float, glint: Float, focused: Boolean
) {
    if (size.minDimension <= 0f) return
    val radius = CornerRadius(size.minDimension / 2f)
    val top = if (dark) Color(0xc63a526e) else Color(0xc7f5fbff)
    val bottom = if (dark) Color(0xb4202e43) else Color(0xb8cddff8)
    drawRoundRect(
        Brush.verticalGradient(
            0f to lerp(top, Color(0xf53483e7), tint),
            .48f to lerp(bottom, Color(0xfa1358bc), tint),
            1f to lerp(top, Color(0xf21d6ce2), tint)
        ), cornerRadius = radius
    )
    // Two opposing caustics, plus a fine beveled perimeter. No background capture or blur permission.
    val light = Color.White.copy(alpha = if (dark) .19f else .48f - .27f * tint)
    drawRoundRect(Brush.radialGradient(listOf(light, Color.Transparent),
        Offset(size.width * .25f, -size.height * .3f), size.height * .85f), cornerRadius = radius)
    drawRoundRect(Brush.radialGradient(listOf(ice.copy(alpha = .32f), Color.Transparent),
        Offset(size.width * .84f, size.height * 1.4f), size.height), cornerRadius = radius)
    if (pressure > 0f || glint > 0f) {
        val center = Offset(point.x.coerceIn(0f, size.width), point.y.coerceIn(0f, size.height))
        val reach = size.height * 1.1f + size.width * (1f - glint) * .42f
        drawRoundRect(Brush.radialGradient(listOf(
            Color.White.copy(alpha = .16f * pressure + .12f * glint),
            ice.copy(alpha = .18f * maxOf(pressure, glint)), Color.Transparent
        ), center, reach), cornerRadius = radius)
    }
    val rim = if (focused) 2.dp.toPx() else 1.dp.toPx()
    if (size.minDimension > rim) {
        val edge = if (focused) { if (dark) ice else cobalt } else Color.White.copy(alpha = .89f)
        drawRoundRect(
            Brush.verticalGradient(listOf(edge, if (focused) edge else ice.copy(alpha = .32f),
                if (focused) edge else cobalt.copy(alpha = .25f))),
            topLeft = Offset(rim / 2, rim / 2), size = Size(size.width - rim, size.height - rim),
            cornerRadius = CornerRadius(radius.x - rim / 2), style = Stroke(rim)
        )
    }
}

@Composable
internal fun GlassSlider(
    label: String,
    value: Int,
    onValue: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onCommitted: () -> Unit = {}
) {
    val dark = darkGlass()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val current = value.coerceIn(0, 100)
    val change by rememberUpdatedState(onValue)
    val commit by rememberUpdatedState(onCommitted)
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    var dragging by remember { mutableStateOf(false) }
    val lift by animateFloatAsState(
        if (dragging || focused) 1f else 0f, spring(.62f, 530f), label = "Thumb lift"
    )
    val fraction by animateFloatAsState(
        current / 100f, if (dragging) snap() else spring(.86f, 350f), label = "Glass fill"
    )
    fun adjust(newValue: Int): Boolean {
        val next = newValue.coerceIn(0, 100)
        if (!enabled || next == current) return false
        change(next)
        commit()
        return true
    }
    Column(
        modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else .48f }
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = ProgressBarRangeInfo(current.toFloat(), 0f..100f, steps = 99)
                stateDescription = "$current%"
                if (!enabled) disabled() else setProgress { it.isFinite() && adjust(it.roundToInt()) }
            }
            .onKeyEvent {
                if (!enabled || it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.DirectionRight -> adjust(current + if (rtl) -1 else 1)
                    Key.DirectionLeft -> adjust(current + if (rtl) 1 else -1)
                    Key.MoveHome -> adjust(0)
                    Key.MoveEnd -> adjust(100)
                    else -> false
                }
            }
            .focusable(enabled, interactions)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 15.sp, color = MiuixTheme.colorScheme.onSurface)
            Spacer(Modifier.width(8.dp))
            Text("$current%", Modifier.clearAndSetSemantics {}, fontSize = 14.sp,
                fontWeight = FontWeight.Medium, color = if (dark) ice else cobalt)
        }
        Canvas(Modifier.fillMaxWidth().height(48.dp).pointerInput(enabled, rtl) {
            if (!enabled) return@pointerInput
            val inset = 18.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                val range = (size.width - inset * 2).coerceAtLeast(1f)
                var last = -1
                fun update(x: Float) {
                    val t = ((x - inset) / range).coerceIn(0f, 1f)
                    val next = ((if (rtl) 1f - t else t) * 100).roundToInt()
                    if (last != next) { last = next; change(next) }
                }
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val p = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (p.isConsumed || event.changes.size != 1) break
                        val delta = p.position - down.position
                        if (!dragging) {
                            // Leave vertical swipes entirely to the enclosing scrolling page.
                            if (abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) > abs(delta.x)) break
                            if (p.pressed && abs(delta.x) <= viewConfiguration.touchSlop) continue
                            dragging = true
                        }
                        p.consume()
                        update(p.position.x)
                        if (!p.pressed) break
                    }
                } finally {
                    dragging = false
                    if (last >= 0) commit()
                }
            }
        }) {
            val inset = 18.dp.toPx()
            val width = size.width - inset * 2
            if (width <= 0f) return@Canvas
            val y = center.y
            val amount = fraction.coerceIn(0f, 1f)
            val x = inset + width * if (rtl) 1f - amount else amount
            val height = 10.dp.toPx()
            val round = CornerRadius(height / 2)
            val top = y - height / 2
            val base = if (dark) Color(0xff354253) else Color(0xffdfebf9)
            drawRoundRect(Brush.verticalGradient(listOf(base, base.copy(alpha = .54f)), top, top + height),
                Offset(inset - round.x, top), Size(width + height, height), round)
            if (amount > 0f) {
                drawRoundRect(
                    Brush.horizontalGradient(listOf(cobalt, Color(0xff40b9fa)), inset, size.width - inset),
                    Offset((if (rtl) x else inset) - round.x, top), Size(width * amount + height, height), round
                )
            }
            val pos = Offset(x, y)
            val radius = 13.dp.toPx() + 3.dp.toPx() * lift
            val shade = pos + Offset(0f, 2.dp.toPx())
            drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .4f), Color.Transparent),
                shade, radius * 1.48f), radius * 1.48f, shade)
            drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xf1e2f6ff), Color(0xd68dc6ff)),
                pos - Offset(.23f * radius, .42f * radius), 1.42f * radius), radius, pos)
            drawCircle(if (focused) cobalt else Color.White, radius, pos,
                style = Stroke(if (focused) 2.dp.toPx() else 1.dp.toPx()))
            drawCircle(cobalt.copy(alpha = .78f), radius * .26f, pos)
        }
    }
}
