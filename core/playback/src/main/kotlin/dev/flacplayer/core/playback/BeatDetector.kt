package dev.flacplayer.core.playback

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Splits mono audio into bass (below about 180 Hz) and treble (above about 4 kHz) with two one-pole
 * filter stages each, which is far cheaper than a Fourier transform, and reports how far each jumps above its
 * own recent average.
 */
class BeatDetector(private val sampleRate: Int) {
    private val lowStep = step(180f)
    private val highStep = step(4_000f)
    private var low = 0f
    private var bass2 = 0f
    private var below = 0f
    private var below2 = 0f
    private var bassSum = 0f
    private var trebleSum = 0f
    private var count = 0
    private var bassAverage = 0f
    private var trebleAverage = 0f

    /** Samples per result, about 23 ms. */
    val window = sampleRate / 43

    /** Returns a result each time a window fills, else null. */
    fun add(sample: Float): Beat? {
        low += lowStep * (sample - low)
        below += highStep * (sample - below)
        // Twice over, so a loud kick does not register as treble, nor a cymbal as bass.
        bass2 += lowStep * (low - bass2)
        val once = sample - below
        below2 += highStep * (once - below2)
        val high = once - below2
        bassSum += bass2 * bass2
        trebleSum += high * high
        if (++count < window) return null
        val bass = sqrt(bassSum / count)
        val treble = sqrt(trebleSum / count)
        val beat = Beat(spike(bass, bassAverage), spike(treble, trebleAverage))
        // Roughly the last second.
        bassAverage += (bass - bassAverage) * 0.05f
        trebleAverage += (treble - trebleAverage) * 0.05f
        bassSum = 0f
        trebleSum = 0f
        count = 0
        return beat
    }

    private fun spike(level: Float, average: Float): Float =
        ((level - average * 1.25f) / (average + 0.02f)).coerceIn(0f, 1f)

    private fun step(cutoff: Float) = 1f - exp(-2f * PI.toFloat() * cutoff / sampleRate)
}
