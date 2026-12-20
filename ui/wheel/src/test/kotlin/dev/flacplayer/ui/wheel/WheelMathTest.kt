package dev.flacplayer.ui.wheel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class WheelMathTest {
    private val radius = 100f

    private fun point(degrees: Float, r: Float = 70f): Pair<Float, Float> {
        val rad = Math.toRadians(degrees.toDouble())
        return (r * cos(rad)).toFloat() to (r * sin(rad)).toFloat()
    }

    /** Sweeps from [from] to [to] in 3 degree moves, one every [stepMs]; returns total detents and rows. */
    private fun sweep(from: Float, to: Float, stepMs: Long = 50): Pair<Int, Int> {
        val gesture = WheelGesture(radius)
        val start = point(from)
        gesture.down(start.first, start.second, 0)
        var detents = 0
        var rows = 0
        var angle = from
        var time = 0L
        val dir = if (to > from) 3f else -3f
        while (angle != to) {
            angle += dir
            time += stepMs
            val (x, y) = point(angle)
            val turn = gesture.move(x, y, time)
            detents += turn.detents
            rows += turn.detents * turn.multiplier
        }
        return detents to rows
    }

    @Test fun zones() {
        assertEquals(WheelZone.Center, zoneAt(0f, 0f, radius))
        assertEquals(WheelZone.Menu, zoneAt(0f, -70f, radius))
        assertEquals(WheelZone.Next, zoneAt(70f, 0f, radius))
        assertEquals(WheelZone.PlayPause, zoneAt(0f, 70f, radius))
        assertEquals(WheelZone.Previous, zoneAt(-70f, 0f, radius))
        assertNull(zoneAt(90f, 90f, radius))
    }

    @Test fun deltaWrapsAcrossTheSeam() {
        assertEquals(20f, angleDelta(170f, -170f), 0.001f)
        assertEquals(-20f, angleDelta(-170f, 170f), 0.001f)
    }

    @Test fun oneDetentPerFifteenDegrees() {
        assertEquals(6, sweep(0f, 93f).first)
        assertEquals(-6, sweep(0f, -93f).first)
        // Across the ±180° seam.
        assertEquals(4, sweep(150f, 213f).first)
    }

    @Test fun fastSpinsAccelerate() {
        val (slow, slowRows) = sweep(0f, 180f, stepMs = 50)
        assertEquals(slow, slowRows)
        val (fast, fastRows) = sweep(0f, 180f, stepMs = 2)
        assertEquals(slow, fast)
        assert(fastRows > fast * 4)
    }

    @Test fun smallWobbleIsStillATap() {
        val gesture = WheelGesture(radius)
        val (x, y) = point(-90f)
        gesture.down(x, y, 0)
        val (x2, y2) = point(-85f)
        assertEquals(0, gesture.move(x2, y2, 10).detents)
        assertFalse(gesture.rotating)
    }

    @Test fun crossingTheCentreDoesNotScroll() {
        val gesture = WheelGesture(radius)
        gesture.down(-70f, 0f, 0)
        assertEquals(0, gesture.move(0f, 0f, 10).detents)
        assertEquals(0, gesture.move(70f, 0f, 20).detents)
    }

    @Test fun centrePressNeverRotates() {
        val gesture = WheelGesture(radius)
        gesture.down(0f, 0f, 0)
        assertEquals(0, gesture.move(70f, 0f, 10).detents)
        assertEquals(0, gesture.move(0f, 70f, 20).detents)
        assertFalse(gesture.rotating)
    }
}
