package dev.flacplayer.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverMaskTest {
    private val blue = 0xFF204080.toInt()
    private val red = 0xFFE03020.toInt()
    private fun red(pixel: Int) = (pixel shr 16) and 0xFF

    @Test fun aPatchIsMaskedWhereItSitsWithASoftEdge() {
        // A red square in the top left of a blue cover.
        val mask = coverMask(IntArray(96 * 96) { if (it % 96 < 40 && it / 96 < 40) red else blue }, 96)
        assertEquals(blue, mask.background)
        assertEquals(red, mask.accents[0])
        assertEquals(255, red(mask.pixels[10 * 96 + 10]))
        assertEquals(0, red(mask.pixels[80 * 96 + 80]))
        assertTrue(red(mask.pixels[10 * 96 + 40]) in 60..200)
    }

    @Test fun aPlainCoverBorrowsItsOneColour() {
        val mask = coverMask(IntArray(96 * 96) { blue }, 96)
        assertTrue(mask.accents.all { it == blue })
    }
}
