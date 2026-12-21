package dev.flacplayer.core.playback.cast

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastTest {
    @Test fun messagesRoundTrip() {
        // Longer than 127 bytes, so the lengths need two varint bytes.
        val message = CastMessage("sender-0", "receiver-0", "urn:x-cast:test", "{\"name\":\"ü${"x".repeat(300)}\"}")
        val bytes = ByteArrayOutputStream().also(message::write).toByteArray()
        assertEquals(message, CastMessage.read(DataInputStream(ByteArrayInputStream(bytes))))
    }

    @Test fun ranges() {
        assertEquals(0L..99L, parseRange("bytes=0-", 100))
        assertEquals(10L..19L, parseRange("bytes=10-19", 100))
        assertEquals(90L..99L, parseRange("bytes=-10", 100))
        assertEquals(50L..99L, parseRange("bytes=50-500", 100))
        assertNull(parseRange("bytes=100-", 100))
        assertNull(parseRange("bytes=x-", 100))
    }
}
