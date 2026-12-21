package dev.flacplayer.ui.wheel

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val LONG_PRESS_MS = 450L
private const val SEEK_REPEAT_MS = 200L

data class WheelColors(val ring: Color, val label: Color, val center: Color, val outline: Color, val inner: Color = ring)

/**
 * How the wheel is drawn; touch behaviour is the same for all.
 *
 * [segmented] splits the outer rim into four buttons around the scroll ring. [outline] uses hollow glyphs
 * and a grid icon for MENU.
 */
data class WheelStyle(val segmented: Boolean = false, val outline: Boolean = false)

/** Where the four buttons of a segmented wheel begin, as a fraction of the radius. */
private const val SEGMENT_INNER = 0.73f

interface WheelListener {
    /** [detents] is signed, clockwise positive; [multiplier] grows on fast spins. */
    fun onScroll(detents: Int, multiplier: Int)
    fun onPress(zone: WheelZone)

    /** Repeats while ⏮ or ⏭ is held. [direction] is -1 or 1. */
    fun onSeek(direction: Int)

    /** The centre held down; the press that follows its release is then not sent. */
    fun onHoldCenter() {}
}

@Composable
fun ClickWheel(
    listener: WheelListener,
    colors: WheelColors,
    style: WheelStyle,
    haptics: Boolean,
    clickSound: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val feedback = remember(context, view) { WheelFeedback(context, view) }
    DisposableEffect(feedback) { onDispose { feedback.release() } }

    val currentListener by rememberUpdatedState(listener)
    val hapticsOn by rememberUpdatedState(haptics)
    val soundOn by rememberUpdatedState(clickSound)
    var pressed by remember { mutableStateOf<WheelZone?>(null) }
    val measurer = rememberTextMeasurer()

    fun press(zone: WheelZone) {
        feedback.press(hapticsOn)
        currentListener.onPress(zone)
    }

    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val diameter = minOf(maxWidth, maxHeight)

        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(feedback) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val gesture = WheelGesture(minOf(cx, cy))
                        if (!gesture.down(down.position.x - cx, down.position.y - cy, down.uptimeMillis)) {
                            return@awaitEachGesture
                        }
                        down.consume()
                        val zone = gesture.downZone!!
                        pressed = zone
                        try {
                            var seeking = false
                            var held = false
                            val seekable = zone == WheelZone.Next || zone == WheelZone.Previous
                            val direction = if (zone == WheelZone.Next) 1 else -1
                            var deadline = down.uptimeMillis + LONG_PRESS_MS
                            var now = down.uptimeMillis
                            while (true) {
                                val change: PointerInputChange
                                if (zone == WheelZone.Center && !held && !gesture.rotating) {
                                    val next = nextChange(down, (deadline - now).coerceAtLeast(1))
                                    if (next == null) {
                                        held = true
                                        feedback.press(hapticsOn)
                                        currentListener.onHoldCenter()
                                        continue
                                    }
                                    change = next
                                } else if (seekable && !gesture.rotating) {
                                    val next = nextChange(down, (deadline - now).coerceAtLeast(1))
                                    if (next == null) {
                                        seeking = true
                                        now = deadline
                                        deadline += SEEK_REPEAT_MS
                                        feedback.press(hapticsOn)
                                        currentListener.onSeek(direction)
                                        continue
                                    }
                                    change = next
                                } else {
                                    change = nextChange(down) ?: break
                                }
                                now = change.uptimeMillis
                                change.consume()
                                if (!change.pressed) {
                                    if (!seeking && !held && !gesture.rotating &&
                                        zoneAt(change.position.x - cx, change.position.y - cy, minOf(cx, cy)) == zone
                                    ) {
                                        press(zone)
                                    }
                                    break
                                }
                                if (!seeking && !held) {
                                    val turn = gesture.move(change.position.x - cx, change.position.y - cy, now)
                                    if (gesture.rotating) pressed = null
                                    if (turn.detents != 0) {
                                        feedback.tick(hapticsOn, soundOn)
                                        currentListener.onScroll(turn.detents, turn.multiplier)
                                    }
                                }
                            }
                        } finally {
                            pressed = null
                        }
                    }
                },
        ) {
            val radius = size.minDimension / 2f
            // Buttons live on the outer rim of a segmented wheel, else in the middle of the ring.
            val bandStart = if (style.segmented) SEGMENT_INNER else CENTER_FRACTION
            if (style.segmented) {
                drawSegments(colors, radius)
            } else {
                drawCircle(colors.ring, radius)
                drawCircle(colors.outline, radius - 1f, style = Stroke(2f))
            }
            drawCircle(colors.center, radius * CENTER_FRACTION)
            drawCircle(colors.outline, radius * CENTER_FRACTION, style = Stroke(2f))

            pressed?.let { drawPressed(it, radius, bandStart, colors.label.copy(alpha = 0.15f)) }

            val labelRadius = radius * (1f + bandStart) / 2f
            val s = radius * if (style.segmented) 0.045f else 0.055f
            val menu = Offset(center.x, center.y - labelRadius)
            if (style.outline) {
                drawGrid(menu, s, colors.label)
            } else {
                val label = measurer.measure(
                    "MENU",
                    TextStyle(color = colors.label, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                )
                drawText(label, topLeft = Offset(menu.x - label.size.width / 2f, menu.y - label.size.height / 2f))
            }
            val glyph: DrawStyle = if (style.outline) Stroke(1.5.dp.toPx()) else Fill
            drawSkip(Offset(center.x + labelRadius, center.y), s, 1f, colors.label, glyph)
            drawSkip(Offset(center.x - labelRadius, center.y), s, -1f, colors.label, glyph)
            drawPlayPause(Offset(center.x, center.y + labelRadius), s, colors.label, glyph)
        }

        // Screen-reader targets. They have no pointer input, so touches still reach the canvas.
        val button = diameter * 0.22f
        val reach = diameter * (1f + if (style.segmented) SEGMENT_INNER else CENTER_FRACTION) / 4f
        WheelTarget("Menu", Modifier.align(Alignment.Center).offset(y = -reach).size(button)) { press(WheelZone.Menu) }
        WheelTarget("Next track", Modifier.align(Alignment.Center).offset(x = reach).size(button)) { press(WheelZone.Next) }
        WheelTarget("Play or pause", Modifier.align(Alignment.Center).offset(y = reach).size(button)) { press(WheelZone.PlayPause) }
        WheelTarget("Previous track", Modifier.align(Alignment.Center).offset(x = -reach).size(button)) { press(WheelZone.Previous) }
        WheelTarget(
            "Select",
            Modifier.align(Alignment.Center).size(diameter * CENTER_FRACTION),
            listOf(
                CustomAccessibilityAction("Scroll down") { currentListener.onScroll(1, 1); true },
                CustomAccessibilityAction("Scroll up") { currentListener.onScroll(-1, 1); true },
                CustomAccessibilityAction("Seek forward") { currentListener.onSeek(1); true },
                CustomAccessibilityAction("Seek backward") { currentListener.onSeek(-1); true },
                CustomAccessibilityAction("Toggle shuffle") { currentListener.onHoldCenter(); true },
            ),
        ) { press(WheelZone.Center) }
    }
}

/** The next event for the finger that started the gesture, or null if it vanished. */
private suspend fun AwaitPointerEventScope.nextChange(down: PointerInputChange): PointerInputChange? =
    awaitPointerEvent().changes.firstOrNull { it.id == down.id }

/** As above, but also returns null when nothing happens for [timeoutMs]. */
private suspend fun AwaitPointerEventScope.nextChange(down: PointerInputChange, timeoutMs: Long): PointerInputChange? =
    withTimeoutOrNull(timeoutMs) {
        var found: PointerInputChange? = null
        while (found == null) found = nextChange(down)
        found
    }

@Composable
private fun WheelTarget(
    name: String,
    modifier: Modifier,
    actions: List<CustomAccessibilityAction> = emptyList(),
    onPress: () -> Unit,
) {
    Box(
        modifier.semantics {
            contentDescription = name
            role = Role.Button
            onClick { onPress(); true }
            customActions = actions
        },
    )
}

private fun DrawScope.arc(color: Color, start: Float, sweep: Float, inner: Float, outer: Float) {
    val r = (inner + outer) / 2f
    drawArc(
        color,
        startAngle = start,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(center.x - r, center.y - r),
        size = Size(r * 2, r * 2),
        style = Stroke(outer - inner),
    )
}

/** Four separate buttons around a grooved scroll ring. */
private fun DrawScope.drawSegments(colors: WheelColors, radius: Float) {
    for (start in listOf(-135f, -45f, 45f, 135f)) {
        arc(colors.outline, start + 1f, 88f, radius * SEGMENT_INNER, radius)
        arc(colors.ring, start + 1.4f, 87.2f, radius * SEGMENT_INNER + 2f, radius - 2f)
    }
    val ring = radius * (SEGMENT_INNER - 0.035f)
    drawCircle(colors.inner, ring)
    drawCircle(colors.outline, ring, style = Stroke(2f))
    drawCircle(colors.outline.copy(alpha = colors.outline.alpha * 0.5f), ring * 0.82f, style = Stroke(1f))
}

private fun DrawScope.drawPressed(zone: WheelZone, radius: Float, bandStart: Float, shade: Color) {
    if (zone == WheelZone.Center) {
        drawCircle(shade, radius * CENTER_FRACTION)
        return
    }
    val start = when (zone) {
        WheelZone.Menu -> -135f
        WheelZone.Next -> -45f
        WheelZone.PlayPause -> 45f
        else -> 135f
    }
    arc(shade, start, 90f, radius * bandStart, radius)
}

private fun DrawScope.triangle(tip: Offset, s: Float, dir: Float, color: Color, style: DrawStyle) {
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(tip.x - dir * s * 1.4f, tip.y - s)
        lineTo(tip.x - dir * s * 1.4f, tip.y + s)
        close()
    }
    drawPath(path, color, style = style)
}

private fun DrawScope.drawSkip(c: Offset, s: Float, dir: Float, color: Color, style: DrawStyle) {
    triangle(Offset(c.x, c.y), s, dir, color, style)
    triangle(Offset(c.x + dir * s * 1.4f, c.y), s, dir, color, style)
    val barX = c.x + dir * s * 1.4f
    drawRect(color, Offset(barX - s * 0.2f, c.y - s), Size(s * 0.4f, s * 2))
}

private fun DrawScope.drawPlayPause(c: Offset, s: Float, color: Color, style: DrawStyle) {
    triangle(Offset(c.x - s * 0.2f, c.y), s, 1f, color, style)
    drawRect(color, Offset(c.x + s * 0.3f, c.y - s), Size(s * 0.4f, s * 2))
    drawRect(color, Offset(c.x + s * 1.1f, c.y - s), Size(s * 0.4f, s * 2))
}

/** Four small squares: the library grid. */
private fun DrawScope.drawGrid(c: Offset, s: Float, color: Color) {
    val cell = Size(s * 0.8f, s * 0.8f)
    for (dx in listOf(-s, s * 0.2f)) {
        for (dy in listOf(-s, s * 0.2f)) {
            drawRoundRect(color, Offset(c.x + dx, c.y + dy), cell, CornerRadius(s * 0.2f), Stroke(1.5.dp.toPx()))
        }
    }
}
