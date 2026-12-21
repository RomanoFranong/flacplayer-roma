package dev.flacplayer.core.signalpath

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerTest {
    private fun eq(vararg bands: Band) = Equalizer(on = true, bands = bands.toList())

    @Test fun peakHasItsGainAtItsFrequencyAndNoneFarAway() {
        val e = eq(Band(FilterType.Peak, 1_000f, 6f, 2f))
        assertEquals(6.0, e.responseDb(1_000.0), 0.01)
        assertEquals(0.0, e.responseDb(30.0), 0.1)
        assertEquals(0.0, e.responseDb(18_000.0), 0.1)
    }

    @Test fun shelvesAndPassesActOnTheRightEnd() {
        assertEquals(5.0, eq(Band(FilterType.LowShelf, 200f, 5f, 0.7f)).responseDb(20.0), 0.2)
        assertEquals(-4.0, eq(Band(FilterType.HighShelf, 4_000f, -4f, 0.7f)).responseDb(20_000.0), 0.3)
        assertTrue(eq(Band(FilterType.LowPass, 500f, q = 0.71f)).responseDb(8_000.0) < -30)
        assertTrue(eq(Band(FilterType.HighPass, 500f, q = 0.71f)).responseDb(40.0) < -30)
    }

    @Test fun flatOrSwitchedOffLeavesTheSoundAlone() {
        assertFalse(Equalizer(on = true).changesSound)
        assertFalse(eq(Band(gainDb = 6f)).copy(on = false).changesSound)
        assertTrue(eq(Band(gainDb = 6f)).changesSound)
    }

    @Test fun safePreampCancelsTheLargestBoost() {
        assertEquals(-6f, eq(Band(FilterType.Peak, 1_000f, 6f, 1f)).safePreampDb(), 0.15f)
        assertEquals(0f, eq(Band(gainDb = -6f)).safePreampDb(), 0f)
    }

    @Test fun builtInPresetsDoNotClip() {
        EqPreset.BUILT_IN.forEach {
            val e = Equalizer(on = true, preampDb = it.preampDb, bands = it.bands)
            assertTrue(it.name, e.preampDb <= e.safePreampDb() + 0.11f)
        }
    }

    @Test fun textRoundTripsAndReadsAutoEqFiles() {
        val preset = EqPreset.BUILT_IN[1]
        assertEquals(preset, parsePreset(preset.name, presetText(preset.preampDb, preset.bands)))
        val read = parsePreset(
            "HD",
            "Preamp: -6.1 dB\nFilter 1: ON LSC Fc 105 Hz Gain 5.5 dB Q 0.70\nFilter 2: OFF PK Fc 2000 Hz Gain -3 dB Q 1.4",
        )!!
        assertEquals(-6.1f, read.preampDb)
        assertEquals(Band(FilterType.LowShelf, 105f, 5.5f, 0.7f), read.bands[0])
        assertFalse(read.bands[1].on)
        assertNull(parsePreset("x", "hello"))
    }
}
