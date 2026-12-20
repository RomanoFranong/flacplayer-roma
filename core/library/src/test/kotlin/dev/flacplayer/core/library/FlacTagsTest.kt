package dev.flacplayer.core.library

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class FlacTagsTest {
    private fun bytes(block: DataOutputStream.() -> Unit): ByteArray =
        ByteArrayOutputStream().also { DataOutputStream(it).block() }.toByteArray()

    private fun streamInfo(rate: Int, channels: Int, bits: Int, samples: Long) = bytes {
        write(ByteArray(10))
        writeLong((rate.toLong() shl 44) or ((channels - 1L) shl 41) or ((bits - 1L) shl 36) or samples)
        write(ByteArray(16))
    }

    private fun DataOutputStream.writeLittle(value: Int) = writeInt(Integer.reverseBytes(value))

    private fun comments(vararg entries: String) = bytes {
        writeLittle(4); writeBytes("test")
        writeLittle(entries.size)
        for (e in entries) {
            val b = e.toByteArray()
            writeLittle(b.size); write(b)
        }
    }

    private fun picture(kind: Int, data: ByteArray) = bytes {
        writeInt(kind)
        writeInt(9); writeBytes("image/png")
        writeInt(0)
        repeat(4) { writeInt(1) }
        writeInt(data.size); write(data)
    }

    private fun flac(vararg blocks: Pair<Int, ByteArray>) = bytes {
        writeBytes("fLaC")
        blocks.forEachIndexed { i, (type, data) ->
            val last = if (i == blocks.lastIndex) 0x80 else 0
            writeByte(type or last)
            writeByte(data.size shr 16); writeShort(data.size and 0xffff)
            write(data)
        }
    }

    private val info = 0 to streamInfo(96_000, 2, 24, 960_000)

    @Test fun readsFormatAndTags() {
        val file = flac(info, 1 to ByteArray(40), 4 to comments("title=Frost", "ARTIST=Vela", "Artist=Moreau", "TRACKNUMBER=3/12", "REPLAYGAIN_TRACK_GAIN=-7.25 dB"))
        val tags = FlacTags.read(file.inputStream())!!
        assertEquals(96_000, tags.sampleRate)
        assertEquals(24, tags.bits)
        assertEquals(2, tags.channels)
        assertEquals(10_000, tags.durationMs)
        assertEquals("Frost", tags.tag("TITLE"))
        assertEquals("Vela, Moreau", tags.joined("ARTIST"))
        assertEquals(3, tags.number("TRACKNUMBER"))
        assertEquals(-7.25f, tags.decibels("REPLAYGAIN_TRACK_GAIN"))
    }

    @Test fun prefersTheFrontCover() {
        val file = flac(info, 6 to picture(4, byteArrayOf(1)), 6 to picture(3, byteArrayOf(2, 3)))
        assertTrue(FlacTags.read(file.inputStream())!!.hasPicture)
        assertArrayEquals(byteArrayOf(2, 3), FlacTags.readPicture(file.inputStream()))
    }

    @Test fun skipsALeadingId3Tag() {
        val id3 = bytes { writeBytes("ID3"); write(byteArrayOf(4, 0, 0, 0, 0, 0, 5)); write(ByteArray(5)) }
        assertEquals(96_000, FlacTags.read((id3 + flac(info)).inputStream())!!.sampleRate)
    }

    @Test fun rejectsDamagedFiles() {
        assertNull(FlacTags.read("RIFFxxxxWAVE".toByteArray().inputStream()))
        val whole = flac(info, 4 to comments("TITLE=x"))
        assertNull(FlacTags.read(whole.copyOf(whole.size - 3).inputStream()))
        assertNull(FlacTags.readPicture(flac(info, 6 to bytes { writeInt(3); writeInt(Int.MAX_VALUE) }).inputStream()))
    }

    @Test fun survivesLyingCommentLengths() {
        val bad = bytes { writeLittle(4); writeBytes("test"); writeLittle(1000); writeLittle(Int.MAX_VALUE) }
        assertTrue(FlacTags.read(flac(info, 4 to bad).inputStream())!!.comments.isEmpty())
    }
}
