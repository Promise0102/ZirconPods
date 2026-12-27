// SPDX-License-Identifier: GPL-3.0-only
package local.roselink.lite

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.isSpecified
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlin.math.hypot
import kotlin.math.roundToInt

// Use the in-app theme, which can differ from Android's current appearance.
@Composable private fun darkGlass() = MiuixTheme.colorScheme.surface.luminance() < .45f

private val ink = Color(0xff252524)
private val pearl = Color(0xffefeeeb)

/** Touch-down feedback is independent of the scrollable parent's delayed click.
 * All changes are visual only. The clickable keeps the original hit area.
 * A short tap finishes its down stroke before returning. A scroll cancels it.
 */
@Stable
internal class LensTouch(private val scope: kotlinx.coroutines.CoroutineScope) {
    private val amount = Animatable(0f)
    private var movement: Job? = null
    var contact by mutableStateOf(Offset.Unspecified)
        private set
    val depth get() = amount.value

    private fun press(position: Offset) {
        contact = position
        movement?.cancel()
        movement = scope.launch {
            amount.animateTo(1f, tween(72, easing = LinearOutSlowInEasing))
        }
    }
    private fun release(cancelled: Boolean) {
        val down = movement
        if (cancelled) down?.cancel()
        movement = scope.launch {
            down?.join()
            amount.animateTo(0f, tween(if (cancelled) 80 else 135, easing = LinearOutSlowInEasing))
        }
    }
    fun input(enabled: Boolean) = Modifier.pointerInput(enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            press(down.position)
            var cancelled = true
            try {
                // clickable consumes the down during Main. Only subsequent moves
                // indicate that the parent has taken over a scrolling gesture.
                awaitPointerEvent(PointerEventPass.Final)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val p = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!p.pressed) { cancelled = false; break }
                    if (p.isConsumed || event.changes.size != 1 ||
                        p.position.x !in 0f..size.width.toFloat() ||
                        p.position.y !in 0f..size.height.toFloat()) break
                    contact = p.position
                }
            } finally {
                release(cancelled)
            }
        }
    }
}

@Composable
internal fun rememberLensTouch(): LensTouch {
    val scope = rememberCoroutineScope()
    return remember(scope) { LensTouch(scope) }
}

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
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val keyPress by animateFloatAsState(if (focused && pressed) 1f else 0f, tween(85), label = "Key press")
    val touch = rememberLensTouch()
    val fill by animateFloatAsState(if (selected) 1f else 0f,
        tween(if (selected) 185 else 135, easing = FastOutSlowInEasing), label = "Glass selection")
    // The two text layers share geometry. Each always has its own contrasting
    // background, including midway through the reveal. Only one is announced.
    val mask = remember { Path() }
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    val labelInset = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
    Box(
        modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .then(touch.input(enabled))
            .semantics { if (selected) this.selected = true }
            .clickable(interactions, indication = null, enabled = enabled, role = Role.Button) {
                origin = touch.contact
                onClick()
            }
            .graphicsLayer {
                val depth = maxOf(touch.depth, keyPress)
                translationY = .9.dp.toPx() * depth
                // Uniform scale with a fixed upper bound on the edge displacement.
                val scale = 1f - minOf(.024f, 3.2.dp.toPx() / size.width.coerceAtLeast(1f)) * depth
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else .45f
            }
            .shadow(1.dp, CircleShape, clip = false, ambientColor = ink, spotColor = ink)
            .clip(CircleShape)
            .drawBehind { drawLens(dark, false, touch.contact, maxOf(touch.depth, keyPress), focused) },
        contentAlignment = Alignment.Center
    ) {
        Text(text, modifier = labelInset, color = if (dark) pearl else ink,
            fontWeight = FontWeight.Medium, fontSize = 15.sp, textAlign = TextAlign.Center)
        Box(Modifier.matchParentSize().clearAndSetSemantics {}
            .drawWithContent {
                val progress = fill
                if (progress >= 1f) drawContent()
                else if (progress > 0f && size.minDimension > 0f) {
                    val o = if (origin.isSpecified) origin else center
                    val extent = hypot(maxOf(o.x, size.width - o.x), maxOf(o.y, size.height - o.y))
                    mask.reset()
                    mask.addOval(Rect(o, (extent + 1f) * progress))
                    clipPath(mask) { this@drawWithContent.drawContent() }
                }
            }
            .drawBehind { drawLens(dark, true, touch.contact, maxOf(touch.depth, keyPress), focused) },
            contentAlignment = Alignment.Center
        ) {
            Text(text, modifier = labelInset, color = if (dark) ink else Color.White,
                fontWeight = FontWeight.Medium, fontSize = 15.sp, textAlign = TextAlign.Center)
        }
    }
}

private fun DrawScope.drawLens(
    dark: Boolean, active: Boolean, contact: Offset, depth: Float, focused: Boolean
) {
    if (size.minDimension <= 0f) return
    val radius = CornerRadius(size.minDimension / 2f)
    val charcoal = dark != active
    val tone = when {
        charcoal && active -> listOf(Color(0xff434341), Color(0xff252524), Color(0xff333331))
        charcoal -> listOf(Color(0xe0494947), Color(0xd6373736), Color(0xe03d3d3b))
        active -> listOf(Color.White, Color(0xffe6e5e1), Color(0xfff2f1ef))
        else -> listOf(Color(0xfaffffff), Color(0xdbededea), Color(0xeae5e5e2))
    }
    drawRoundRect(Brush.verticalGradient(tone), cornerRadius = radius)
    val x = if (contact.isSpecified) contact.x.coerceIn(0f, size.width) else center.x
    val y = if (contact.isSpecified) contact.y.coerceIn(0f, size.height) else center.y
    if (depth > 0f) {
        drawRoundRect((if (charcoal) Color.Black else ink).copy(alpha = .075f * depth), cornerRadius = radius)
        // Local reflection tracks the press. No release flash or idle shimmer.
        drawRoundRect(Brush.radialGradient(listOf(Color.White.copy(alpha = depth * if (charcoal) .12f else .42f),
            Color.White.copy(alpha = 0f)), Offset(x, y * .6f), size.height * 1.24f), cornerRadius = radius)
    }
    val rim = if (focused) 2.dp.toPx() else 1.dp.toPx()
    if (size.minDimension <= rim) return
    val edge = if (focused) {
        val c = if (charcoal) pearl else ink
        Brush.verticalGradient(listOf(c, c))
    } else {
        Brush.verticalGradient(listOf(
            Color.White.copy(alpha = if (charcoal) .26f else .95f),
            (if (charcoal) Color.White else ink).copy(alpha = .085f),
            (if (charcoal) Color.White else ink).copy(alpha = .15f)))
    }
    drawRoundRect(edge, topLeft = Offset(rim / 2, rim / 2),
        size = Size(size.width - rim, size.height - rim),
        cornerRadius = CornerRadius(radius.x - rim / 2), style = Stroke(rim))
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
        if (dragging || focused) 1f else 0f, tween(115, easing = LinearOutSlowInEasing), label = "Thumb lift"
    )
    val fraction by animateFloatAsState(
        current / 100f, if (dragging) snap() else tween(175, easing = LinearOutSlowInEasing), label = "Glass fill"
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
                fontWeight = FontWeight.Medium, color = if (dark) pearl else ink)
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
            val base = if (dark) Color(0xff494947) else Color(0xffdfdfdc)
            drawRoundRect(Brush.verticalGradient(listOf(base, base.copy(alpha = .54f)), top, top + height),
                Offset(inset - round.x, top), Size(width + height, height), round)
            if (amount > 0f) {
                drawRoundRect(
                    Brush.horizontalGradient(if (dark) listOf(Color(0xffb0afaa), pearl) else listOf(ink, Color(0xff64645f)), inset, size.width - inset),
                    Offset((if (rtl) x else inset) - round.x, top), Size(width * amount + height, height), round
                )
            }
            val pos = Offset(x, y)
            val radius = 13.dp.toPx() + 1.5.dp.toPx() * lift
            val shade = pos + Offset(0f, 2.dp.toPx())
            drawCircle(Brush.radialGradient(listOf(ink.copy(alpha = .4f), Color.Transparent),
                shade, radius * 1.48f), radius * 1.48f, shade)
            drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xfff7f7f5), Color(0xffc4c4be)),
                pos - Offset(.23f * radius, .42f * radius), 1.42f * radius), radius, pos)
            drawCircle(if (focused) ink else Color.White, radius, pos,
                style = Stroke(if (focused) 2.dp.toPx() else 1.dp.toPx()))
            drawCircle(ink.copy(alpha = .78f), radius * .26f, pos)
        }
    }
}
