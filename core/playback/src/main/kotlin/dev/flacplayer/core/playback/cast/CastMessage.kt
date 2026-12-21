package dev.flacplayer.core.playback.cast

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream

/**
 * The one message of the Cast protocol: a small protocol buffer with a 4-byte length in front. Only
 * text payloads are used, so it is written by hand rather than pulling in a protobuf library.
 */
internal data class CastMessage(val source: String, val destination: String, val namespace: String, val payload: String) {

    fun write(out: OutputStream) {
        val body = ByteArrayOutputStream()
        fun varint(value: Int) {
            var v = value
            while (v and 0x7F.inv() != 0) {
                body.write((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            body.write(v)
        }
        fun text(field: Int, value: String) {
            val bytes = value.toByteArray()
            varint((field shl 3) or 2)
            varint(bytes.size)
            body.write(bytes)
        }
        varint(1 shl 3); varint(0) // protocol version 2.1.0
        text(2, source)
        text(3, destination)
        text(4, namespace)
        varint(5 shl 3); varint(0) // payload is a string
        text(6, payload)
        val size = body.size()
        out.write(byteArrayOf((size ushr 24).toByte(), (size ushr 16).toByte(), (size ushr 8).toByte(), size.toByte()))
        body.writeTo(out)
        out.flush()
    }

    companion object {
        private const val MAX_BYTES = 1 shl 20

        fun read(input: DataInputStream): CastMessage {
            val size = input.readInt()
            if (size !in 0..MAX_BYTES) throw IOException("Bad message length")
            val bytes = ByteArray(size).also(input::readFully)
            var at = 0
            fun varint(): Long {
                var result = 0L
                var shift = 0
                while (true) {
                    if (at >= size || shift > 63) throw IOException("Bad message")
                    val b = bytes[at++].toInt()
                    result = result or ((b and 0x7F).toLong() shl shift)
                    if (b and 0x80 == 0) return result
                    shift += 7
                }
            }
            val fields = HashMap<Int, String>()
            while (at < size) {
                val key = varint().toInt()
                when (key and 7) {
                    0 -> varint()
                    2 -> {
                        val length = varint()
                        if (length < 0 || length > size - at) throw IOException("Bad message")
                        fields[key ushr 3] = String(bytes, at, length.toInt())
                        at += length.toInt()
                    }
                    else -> throw IOException("Bad message")
                }
            }
            return CastMessage(fields[2].orEmpty(), fields[3].orEmpty(), fields[4].orEmpty(), fields[6].orEmpty())
        }
    }
}
