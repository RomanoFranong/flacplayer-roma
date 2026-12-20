package dev.flacplayer.core.playback

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class BeatDetectorTest {
    private val rate = 44_100

    /** Quiet for two seconds, then a loud tone; returns the strongest result after the jump. */
    private fun jump(hz: Int): Beat {
        val detector = BeatDetector(rate)
        var bass = 0f
        var treble = 0f
        for (i in 0 until rate * 5 / 2) {
            val loud = i > rate * 2
            val beat = detector.add((if (loud) 0.8f else 0.02f) * sin(2 * PI * hz * i / rate).toFloat()) ?: continue
            if (loud) {
                bass = maxOf(bass, beat.bass)
                treble = maxOf(treble, beat.treble)
            }
        }
        return Beat(bass, treble)
    }

    @Test fun aKickIsBass() {
        val beat = jump(60)
        assertTrue("$beat", beat.bass > 0.8f && beat.treble < 0.2f)
    }

    @Test fun aCymbalIsTreble() {
        val beat = jump(9_000)
        assertTrue("$beat", beat.treble > 0.8f && beat.bass < 0.2f)
    }
}
