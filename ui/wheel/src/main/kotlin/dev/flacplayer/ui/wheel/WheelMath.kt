package dev.flacplayer.ui.wheel

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

enum class WheelZone { Center, Menu, Next, PlayPause, Previous }

/** Degrees of rotation per scroll step. */
const val DETENT_DEGREES = 15f

/** Centre button radius as a fraction of the wheel radius. Rotation is ignored inside it. */
const val CENTER_FRACTION = 0.38f

/** Movement needed before a touch on the ring counts as rotation rather than a tap. */
private const val ROTATION_SLOP_DEGREES = 8f

/** Screen-coordinate angle in degrees: 0 = right, 90 = down, -90 = up. */
fun angleOf(dx: Float, dy: Float): Float = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()

/** Shortest signed difference between two angles, in (-180, 180]. */
fun angleDelta(from: Float, to: Float): Float {
    var d = (to - from) % 360f
    if (d > 180f) d -= 360f
    if (d <= -180f) d += 360f
    return d
}

/** Which button a point (relative to the wheel centre) belongs to, or null if outside the wheel. */
fun zoneAt(dx: Float, dy: Float, radius: Float): WheelZone? {
    val r = hypot(dx, dy)
    if (r > radius) return null
    if (r <= radius * CENTER_FRACTION) return WheelZone.Center
    val a = angleOf(dx, dy)
    return when {
        a >= -135f && a < -45f -> WheelZone.Menu
        a >= -45f && a < 45f -> WheelZone.Next
        a >= 45f && a < 135f -> WheelZone.PlayPause
        else -> WheelZone.Previous
    }
}

/** How many rows one detent moves, given how long the previous detent took. */
fun accelerationFor(msPerDetent: Long): Int = when {
    msPerDetent < 12 -> 8
    msPerDetent < 22 -> 4
    msPerDetent < 40 -> 2
    else -> 1
}

/** [detents] is signed (clockwise positive); [multiplier] is the fast-spin speed-up. */
data class Rotation(val detents: Int, val multiplier: Int)

/** Tracks one finger on the wheel, from touch down to lift. Coordinates are relative to the centre. */
class WheelGesture(private val radius: Float) {
    private var lastAngle = 0f
    private var lastInRing = false
    private var accumulated = 0f
    private var lastDetentAt = 0L

    var downZone: WheelZone? = null
        private set
    var rotating = false
        private set

    /** Returns false if the touch starts outside the wheel. */
    fun down(dx: Float, dy: Float, timeMs: Long): Boolean {
        downZone = zoneAt(dx, dy, radius) ?: return false
        lastAngle = angleOf(dx, dy)
        lastInRing = downZone != WheelZone.Center
        accumulated = 0f
        lastDetentAt = timeMs
        rotating = false
        return true
    }

    fun move(dx: Float, dy: Float, timeMs: Long): Rotation {
        // A press that began on the centre button never turns into rotation.
        if (downZone == WheelZone.Center) return Rotation(0, 1)
        if (hypot(dx, dy) <= radius * CENTER_FRACTION) {
            // Crossing the dead zone must not register as a half turn.
            lastInRing = false
            return Rotation(0, 1)
        }
        val angle = angleOf(dx, dy)
        if (!lastInRing) {
            lastInRing = true
            lastAngle = angle
            return Rotation(0, 1)
        }
        accumulated += angleDelta(lastAngle, angle)
        lastAngle = angle
        if (!rotating) {
            if (abs(accumulated) < ROTATION_SLOP_DEGREES) return Rotation(0, 1)
            rotating = true
        }
        val detents = (accumulated / DETENT_DEGREES).toInt()
        if (detents == 0) return Rotation(0, 1)
        accumulated -= detents * DETENT_DEGREES
        val perDetent = (timeMs - lastDetentAt) / abs(detents)
        lastDetentAt = timeMs
        return Rotation(detents, accelerationFor(perDetent))
    }
}
