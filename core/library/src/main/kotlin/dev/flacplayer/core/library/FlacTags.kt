package dev.flacplayer.core.library

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

/** What the scanner needs from a FLAC file's metadata blocks. Comment keys are upper case. */
data class FlacInfo(
    val sampleRate: Int,
    val bits: Int,
    val channels: Int,
    val totalSamples: Long,
    val comments: Map<String, List<String>>,
    val hasPicture: Boolean,
) {
    val durationMs: Long get() = if (sampleRate > 0) totalSamples * 1000 / sampleRate else 0

    fun tag(name: String): String? = comments[name]?.firstOrNull { it.isNotBlank() }?.trim()

    /** Several values of one tag (e.g. two ARTIST lines) are shown together. */
    fun joined(name: String): String? =
        comments[name]?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }?.joinToString(", ")

    /** "3" or "3/12". */
    fun number(name: String): Int = tag(name)?.substringBefore('/')?.trim()?.toIntOrNull() ?: 0

    /** "-7.25 dB" */
    fun decibels(name: String): Float? = tag(name)?.removeSuffix("dB")?.removeSuffix("DB")?.trim()?.toFloatOrNull()
}

/**
 * Reads FLAC metadata blocks without touching the audio. Returns null for anything that is not a
 * well-formed FLAC header; sizes are capped so a damaged file cannot exhaust memory.
 */
object FlacTags {
    private const val STREAMINFO = 0
    private const val VORBIS_COMMENT = 4
    private const val PICTURE = 6
    private const val MAX_COMMENT = 4 shl 20
    private const val MAX_PICTURE = 16 shl 20
    private const val FRONT_COVER = 3

    fun read(input: InputStream): FlacInfo? {
        var rate = 0
        var bits = 0
        var channels = 0
        var samples = 0L
        var comments = emptyMap<String, List<String>>()
        var picture = false
        val ok = blocks(input) { type, length, stream ->
            when {
                type == STREAMINFO && length >= 34 -> {
                    val b = ByteArray(length).also(stream::readFully)
                    // Bytes 10..17: 20 bits rate, 3 bits channels-1, 5 bits depth-1, 36 bits samples.
                    var packed = 0L
                    for (i in 10..17) packed = (packed shl 8) or (b[i].toLong() and 0xff)
                    rate = (packed ushr 44).toInt()
                    channels = ((packed ushr 41).toInt() and 7) + 1
                    bits = ((packed ushr 36).toInt() and 31) + 1
                    samples = packed and 0xF_FFFF_FFFFL
                }
                type == VORBIS_COMMENT && length <= MAX_COMMENT ->
                    comments = parseComments(ByteArray(length).also(stream::readFully))
                else -> {
                    if (type == PICTURE) picture = true
                    stream.skipFully(length)
                }
            }
            true
        }
        return if (ok && rate > 0) FlacInfo(rate, bits, channels, samples, comments, picture) else null
    }

    /** The front cover if there is one, else the first embedded picture. */
    fun readPicture(input: InputStream): ByteArray? {
        var best: ByteArray? = null
        blocks(input) { type, length, stream ->
            if (type != PICTURE || length > MAX_PICTURE) {
                stream.skipFully(length)
                return@blocks true
            }
            val kind = stream.readInt()
            var left = length - 4
            repeat(2) { // MIME type, then description.
                val size = stream.readInt()
                require(size in 0..left)
                stream.skipFully(size)
                left -= 4 + size
            }
            stream.skipFully(16) // width, height, depth, colours
            val size = stream.readInt()
            left -= 20
            require(size in 0..left)
            val data = ByteArray(size).also(stream::readFully)
            stream.skipFully(left - size)
            if (best == null || kind == FRONT_COVER) best = data
            kind != FRONT_COVER
        }
        return best
    }

    /** Calls [block] for each metadata block until it returns false. */
    private fun blocks(input: InputStream, block: (Int, Int, DataInputStream) -> Boolean): Boolean = try {
        val stream = DataInputStream(input)
        var magic = ByteArray(4).also(stream::readFully)
        // Some taggers put an ID3v2 tag in front of the FLAC stream.
        if (String(magic, 0, 3, Charsets.ISO_8859_1) == "ID3") {
            val rest = ByteArray(6).also(stream::readFully)
            var size = 0
            for (i in 2..5) size = (size shl 7) or (rest[i].toInt() and 0x7f)
            stream.skipFully(size)
            magic = ByteArray(4).also(stream::readFully)
        }
        if (String(magic, Charsets.ISO_8859_1) != "fLaC") {
            false
        } else {
            do {
                val header = stream.readInt()
                val last = header < 0
                val more = block((header ushr 24) and 0x7f, header and 0xffffff, stream)
            } while (!last && more)
            true
        }
    } catch (e: java.io.IOException) {
        false
    } catch (e: IllegalArgumentException) {
        false
    }

    private fun DataInputStream.skipFully(count: Int) {
        var left = count
        while (left > 0) {
            val skipped = skip(left.toLong()).toInt()
            if (skipped > 0) {
                left -= skipped
            } else {
                if (read() < 0) throw EOFException()
                left--
            }
        }
    }

    private fun parseComments(b: ByteArray): Map<String, List<String>> {
        var at = 0
        fun length(): Int {
            if (at + 4 > b.size) return -1
            var v = 0
            for (i in 3 downTo 0) v = (v shl 8) or (b[at + i].toInt() and 0xff)
            at += 4
            return if (v >= 0 && v <= b.size - at) v else -1
        }
        val result = HashMap<String, MutableList<String>>()
        val vendor = length()
        if (vendor < 0) return result
        at += vendor
        if (at + 4 > b.size) return result
        var count = 0
        for (i in 3 downTo 0) count = (count shl 8) or (b[at + i].toInt() and 0xff)
        at += 4
        repeat(count.coerceIn(0, 10_000)) {
            val size = length()
            if (size < 0) return result
            val entry = String(b, at, size, Charsets.UTF_8)
            at += size
            val split = entry.indexOf('=')
            if (split > 0) {
                result.getOrPut(entry.substring(0, split).uppercase()) { mutableListOf() }.add(entry.substring(split + 1))
            }
        }
        return result
    }
}
