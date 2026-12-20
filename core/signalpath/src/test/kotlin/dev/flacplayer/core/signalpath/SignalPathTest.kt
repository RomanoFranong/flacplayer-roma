package dev.flacplayer.core.signalpath

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalPathTest {
    private val cd = Pcm(44_100, 16)
    private val aac = Output(OutputKind.Bluetooth, "Cans", 48_000, Codec("AAC", 44_100, 16, "stereo"))

    private fun verdicts(steps: List<Step>) = steps.map { it.name to it.verdict }

    @Test fun bluetoothShowsBothResamplingsAndTheLoss() {
        val steps = signalPath(cd, cd, aac)
        assertEquals(
            listOf(
                "Source" to Verdict.Lossless, "App output" to Verdict.Lossless,
                "Android mixer" to Verdict.Resampled, "Bluetooth" to Verdict.Lossy, "Device" to null,
            ),
            verdicts(steps),
        )
        assertEquals(
            "AAC · 44.1 kHz · 16-bit · stereo · about 256–320 kbps (resampled from 48 kHz)",
            steps[3].detail,
        )
    }

    @Test fun floatOutputKeeps24BitsButSixteenDoesNot() {
        val hiRes = Pcm(96_000, 24)
        val speaker = Output(OutputKind.Speaker, mixerRate = 48_000)
        assertEquals(Verdict.Lossless, signalPath(hiRes, Pcm(96_000, 32, true), speaker)[1].verdict)
        assertEquals(Verdict.Reduced, signalPath(hiRes, Pcm(96_000, 16), speaker)[1].verdict)
    }

    @Test fun unknownsAreNotGuessed() {
        val steps = signalPath(cd, null, Output(OutputKind.Bluetooth, "Cans", canPair = true))
        assertTrue(steps.drop(1).dropLast(1).all { it.verdict == Verdict.Unknown })
        val idle = signalPath(null, null, aac)
        assertEquals(listOf("Source", "Bluetooth", "Device"), idle.map { it.name })
        assertEquals("Nothing playing", idle[0].detail)
        assertEquals("AAC · 44.1 kHz · 16-bit · stereo · about 256–320 kbps", idle[1].detail)
    }

    @Test fun anMp3SourceIsMarkedLossy() {
        val first = signalPath(Pcm(44_100, 0), null, Output()).first()
        assertEquals("MP3 · 44.1 kHz", first.detail)
        assertEquals(Verdict.Lossy, first.verdict)
    }
}
