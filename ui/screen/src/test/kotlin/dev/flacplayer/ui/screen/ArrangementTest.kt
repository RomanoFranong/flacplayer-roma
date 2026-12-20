package dev.flacplayer.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Test

class ArrangementTest {
    @Test fun phonesStackAndWideWindowsSplit() {
        assertEquals(Placement(false), placement(380f, 800f, null))
        assertEquals(Placement(true), placement(800f, 380f, null))
        assertEquals(Placement(true), placement(768f, 1100f, null))
    }

    @Test fun aSeparatingFoldDecidesTheSplit() {
        val book = Fold(vertical = true, start = 410f, end = 430f, separating = true)
        assertEquals(Placement(true, 410f, 20f), placement(840f, 700f, book))
        val tabletop = Fold(vertical = false, start = 400f, end = 400f, separating = true)
        assertEquals(Placement(false, 400f, 16f), placement(700f, 800f, tabletop))
    }

    @Test fun flatCreasesAndFoldsNearAnEdgeAreIgnored() {
        assertEquals(Placement(true), placement(840f, 700f, Fold(false, 350f, 350f, separating = false)))
        assertEquals(Placement(false), placement(380f, 800f, Fold(false, 60f, 80f, separating = true)))
    }
}
