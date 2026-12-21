package dev.flacplayer.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.flacplayer.core.signalpath.Band
import dev.flacplayer.core.signalpath.Biquad
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private const val RANGE_DB = 16f
private const val POINTS = 96

private fun xOf(hz: Float, width: Float) = ln(hz / Band.MIN_HZ) / ln(Band.MAX_HZ / Band.MIN_HZ) * width
private fun hzAt(x: Float, width: Float) = Band.MIN_HZ * (Band.MAX_HZ / Band.MIN_HZ).pow((x / width).coerceIn(0f, 1f))
private fun yOf(db: Float, height: Float) = height / 2 - db / RANGE_DB * height / 2
private fun dbAt(y: Float, height: Float) = (height / 2 - y) / (height / 2) * RANGE_DB

/** The curve and its band points, as part of the LCD. Points can be dragged. */
@Composable
internal fun EqualizerGraph(eq: EqState, theme: PlayerTheme, onEvent: (Event) -> Unit, modifier: Modifier) {
    val now by rememberUpdatedState(eq)
    val send by rememberUpdatedState(onEvent)
    val measurer = rememberTextMeasurer()
    // The shape alone, so the points sit with it; worked out again only when the bands change.
    val curve = remember(eq.equalizer.bands) {
        val filters = eq.equalizer.bands.filter { it.active }.map { Biquad.of(it, 48_000) }
        FloatArray(POINTS + 1) { i ->
            val hz = hzAt(i.toFloat(), POINTS.toFloat()).toDouble()
            filters.sumOf { it.gainDb(hz, 48_000) }.toFloat().coerceIn(-RANGE_DB, RANGE_DB)
        }
    }
    Canvas(
        modifier
            .semantics { contentDescription = "Frequency response. The rows below change each band." }
            .pointerInput(Unit) {
                var held: Int? = null
                detectDragGestures(
                    onDragStart = { at ->
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        held = now.equalizer.bands.mapIndexed { i, band ->
                            val dot = Offset(xOf(band.frequency, w), yOf(if (band.type.hasGain) band.gainDb else 0f, h))
                            i to (dot - at).getDistance()
                        }.filter { it.second <= 40.dp.toPx() }.minByOrNull { it.second }?.first
                    },
                    onDragEnd = { held = null },
                    onDragCancel = { held = null },
                ) { change, _ ->
                    val i = held ?: return@detectDragGestures
                    val band = now.equalizer.bands.getOrNull(i) ?: return@detectDragGestures
                    change.consume()
                    send(
                        Event.EqBand(
                            i,
                            band.copy(
                                frequency = hzAt(change.position.x, size.width.toFloat()).roundToInt().toFloat(),
                                gainDb = if (!band.type.hasGain) band.gainDb
                                else (dbAt(change.position.y, size.height.toFloat()) * 2).roundToInt() / 2f,
                            ),
                        ),
                    )
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val grid = theme.lcdDim.copy(alpha = 0.22f)
        val label = TextStyle(theme.lcdDim, 9.sp, fontFamily = theme.menuFont)
        for ((hz, name) in listOf(100f to "100", 1_000f to "1k", 10_000f to "10k")) {
            drawLine(grid, Offset(xOf(hz, w), 0f), Offset(xOf(hz, w), h))
            drawText(measurer, name, Offset(xOf(hz, w) + 3.dp.toPx(), h - 13.dp.toPx()), label)
        }
        for (db in listOf(-8f, 0f, 8f)) {
            drawLine(if (db == 0f) theme.lcdDim.copy(alpha = 0.55f) else grid, Offset(0f, yOf(db, h)), Offset(w, yOf(db, h)))
        }
        val line = Path()
        val area = Path().apply { moveTo(0f, h / 2) }
        curve.forEachIndexed { i, db ->
            val x = w * i / POINTS
            val y = yOf(db, h)
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
            area.lineTo(x, y)
        }
        area.lineTo(w, h / 2)
        area.close()
        // Faded while off: it shows what would be heard.
        val strength = if (eq.equalizer.on) 1f else 0.35f
        drawPath(area, theme.accent.copy(alpha = 0.16f * strength))
        drawPath(line, theme.accent.copy(alpha = strength), style = Stroke(2.dp.toPx()))
        eq.equalizer.bands.forEachIndexed { i, band ->
            val dot = Offset(xOf(band.frequency, w), yOf(if (band.type.hasGain) band.gainDb else 0f, h))
            val alpha = if (band.on) 1f else 0.4f
            val chosen = i == eq.index
            drawCircle((if (chosen) theme.accent else theme.lcdBackground).copy(alpha = alpha), 7.dp.toPx(), dot)
            drawCircle(theme.accent.copy(alpha = alpha), 7.dp.toPx(), dot, style = Stroke(1.5.dp.toPx()))
            val number = measurer.measure("${i + 1}", label.copy(color = if (chosen) theme.lcdBackground else theme.lcdText))
            drawText(number, topLeft = dot - Offset(number.size.width / 2f, number.size.height / 2f))
        }
    }
}
