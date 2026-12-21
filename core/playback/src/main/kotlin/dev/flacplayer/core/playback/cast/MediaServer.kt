package dev.flacplayer.core.playback.cast

import android.content.Context
import android.net.Uri
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** The bytes a `Range: bytes=…` header asks for out of [length], or null if it cannot be met. */
internal fun parseRange(header: String, length: Long): LongRange? {
    val spec = header.trim().removePrefix("bytes=").substringBefore(',')
    val from = spec.substringBefore('-', "").trim()
    val to = spec.substringAfter('-', "").trim()
    val range = if (from.isEmpty()) {
        val last = to.toLongOrNull() ?: return null
        (length - last).coerceAtLeast(0)..length - 1
    } else {
        val start = from.toLongOrNull() ?: return null
        start..minOf(to.toLongOrNull() ?: (length - 1), length - 1)
    }
    return range.takeIf { !it.isEmpty() && it.first < length }
}

/**
 * Hands the TV the files it was told to play, and nothing else: only addresses given out by [offer],
 * which carry a random token, and only to the TV (or this phone). Plain HTTP.
 */
internal class MediaServer(private val context: Context, private val allowed: InetAddress) {
    private class Item(val type: String, val uri: Uri?, val bytes: ByteArray?)

    private val server = ServerSocket(0)
    private val workers = Executors.newCachedThreadPool()
    private val token = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private val items = ConcurrentHashMap<String, Item>()
    private var count = 0

    init {
        workers.execute {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                runCatching { workers.execute { serve(socket) } }
            }
        }
    }

    /** The path under which [uri] or [bytes] can now be fetched. Older offers are withdrawn. */
    fun offer(type: String, extension: String, uri: Uri? = null, bytes: ByteArray? = null): String {
        val number = ++count
        val path = "/$token/$number.$extension"
        items[path] = Item(type, uri, bytes)
        items.keys.removeAll { it.substringAfterLast('/').substringBefore('.').toInt() < number - 3 }
        return path
    }

    fun url(host: String, path: String) =
        "http://${if (':' in host) "[$host]" else host}:${server.localPort}$path"

    fun close() {
        runCatching { server.close() }
        workers.shutdownNow()
    }

    private fun serve(socket: Socket) {
        socket.use {
            runCatching {
                val peer = it.inetAddress
                if (peer != allowed && !peer.isLoopbackAddress) return
                it.soTimeout = 15_000
                val reader = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val request = reader.readLine()?.split(' ') ?: return
                var range: String? = null
                var lines = 0
                while (lines++ < 100) {
                    val line = reader.readLine() ?: return
                    if (line.isEmpty()) break
                    if (line.startsWith("Range:", ignoreCase = true)) range = line.substringAfter(':').trim()
                }
                val out = it.getOutputStream()
                val (method, path) = request.takeIf { r -> r.size >= 2 }?.let { r -> r[0] to r[1] } ?: return
                val item = items[path]
                if (item == null || (method != "GET" && method != "HEAD")) return respond(out, "404 Not Found", 0)
                send(item, range, method == "GET", out)
            }
        }
    }

    private fun send(item: Item, header: String?, body: Boolean, out: OutputStream) {
        val descriptor = item.uri?.let { context.contentResolver.openAssetFileDescriptor(it, "r") }
        descriptor.use { file ->
            val length = item.bytes?.size?.toLong()
                ?: file?.let { f -> f.length.takeIf { it >= 0 } ?: f.parcelFileDescriptor.statSize }
                ?: return respond(out, "404 Not Found", 0)
            val range = if (header == null) 0..length - 1 else parseRange(header, length)
                ?: return respond(out, "416 Range Not Satisfiable", 0, "Content-Range: bytes */$length")
            val size = range.last - range.first + 1
            val extra = buildList {
                add("Content-Type: ${item.type}")
                add("Accept-Ranges: bytes")
                add("Access-Control-Allow-Origin: *")
                if (header != null) add("Content-Range: bytes ${range.first}-${range.last}/$length")
            }
            respond(out, if (header == null) "200 OK" else "206 Partial Content", size, *extra.toTypedArray())
            if (!body) return
            val input: InputStream = item.bytes?.inputStream()?.also { it.skip(range.first) }
                ?: FileInputStream(file!!.fileDescriptor).also { it.channel.position(file.startOffset + range.first) }
            val buffer = ByteArray(64 * 1024)
            var left = size
            while (left > 0) {
                val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (read < 0) break
                out.write(buffer, 0, read)
                left -= read
            }
            out.flush()
        }
    }

    private fun respond(out: OutputStream, status: String, length: Long, vararg headers: String) {
        val text = buildString {
            append("HTTP/1.1 $status\r\nContent-Length: $length\r\nConnection: close\r\n")
            headers.forEach { append(it).append("\r\n") }
            append("\r\n")
        }
        out.write(text.toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }
}
