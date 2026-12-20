package dev.flacplayer.core.playback

/** How suddenly the bass and the treble are rising right now, each 0 to 1. */
data class Beat(val bass: Float = 0f, val treble: Float = 0f)

/**
 * The beat of what is being heard, for visuals. The service's audio sink fills it and the UI reads it,
 * both in this process. Nothing is analysed unless [enabled].
 */
object Spectrum {
    @Volatile var enabled = false

    private const val SIZE = 256
    private val times = LongArray(SIZE) { Long.MIN_VALUE }
    private val beats = Array(SIZE) { Beat() }
    private var next = 0
    private var position = Long.MIN_VALUE
    private var positionAt = 0L

    /** Audio is handed to the output well before it is heard, so each result waits for its time. */
    @Synchronized
    internal fun add(timeUs: Long, beat: Beat) {
        times[next] = timeUs
        beats[next] = beat
        next = (next + 1) % SIZE
    }

    @Synchronized
    internal fun played(positionUs: Long) {
        position = positionUs
        positionAt = System.nanoTime()
    }

    @Synchronized
    internal fun clear() {
        times.fill(Long.MIN_VALUE)
        position = Long.MIN_VALUE
    }

    /** What is audible now; silent if nothing has been heard in the last moment. */
    @Synchronized
    fun now(): Beat {
        val age = (System.nanoTime() - positionAt) / 1000
        if (position == Long.MIN_VALUE || age > 300_000) return Beat()
        val heard = position + age
        var best = -1
        for (i in 0 until SIZE) {
            if (times[i] <= heard && times[i] > heard - 200_000 && (best < 0 || times[i] > times[best])) best = i
        }
        return if (best < 0) Beat() else beats[best]
    }
}
