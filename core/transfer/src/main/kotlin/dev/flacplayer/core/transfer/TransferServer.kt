package dev.flacplayer.core.transfer

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Where received files go. */
interface AlbumSink {
    fun exists(path: List<String>, size: Long): Boolean

    /** Must read exactly [size] bytes, and leave nothing behind if it cannot. */
    fun save(path: List<String>, size: Long, body: InputStream)
}

/** Lets the computer see and remove what is in the library. Both answer with JSON and may block. */
interface RemoteLibrary {
    fun listing(): String
    fun delete(ids: List<String>): String
}

interface TransferListener {
    fun receiving(name: String) {}
    fun received(name: String, skipped: Boolean) {}
    fun failed(why: String) {}
}

private const val MOST_BYTES = 2L * 1024 * 1024 * 1024
private const val MOST_WRONG_CODES = 10
private const val MOST_DELETE_BYTES = 1 shl 20

/**
 * The folders and name of an incoming file, or null if it may not be written. Only FLAC and MP3 files are
 * taken, at most an album folder with two levels inside, and nothing that could leave that folder.
 */
fun albumPath(raw: String): List<String>? {
    val parts = raw.split('/')
    if (parts.size !in 2..4) return null
    if (parts.any { it.isBlank() || it.startsWith('.') || it.length > 120 }) return null
    if (parts.any { part -> part.any { it < ' ' || it in "\\:*?\"<>|" } }) return null
    val name = parts.last().lowercase()
    if (!name.endsWith(".flac") && !name.endsWith(".mp3")) return null
    return parts
}

/** Only machines on the same local network may connect. */
fun isLocal(address: InetAddress): Boolean =
    address.isLoopbackAddress || address is Inet4Address && (address.isSiteLocalAddress || address.isLinkLocalAddress)

/**
 * A very small HTTP server: `GET /hello`, `PUT /file?path=Album/Track.flac`, `GET /library` and
 * `POST /delete` (one song id per line), all carrying the pairing [code] shown on the phone in an `X-Code`
 * header. One request per connection, not encrypted.
 */
class TransferServer(
    private val code: String,
    private val deviceName: String,
    private val sink: AlbumSink,
    private val listener: TransferListener,
    private val library: RemoteLibrary? = null,
) {
    private var socket: ServerSocket? = null
    private val workers = Executors.newFixedThreadPool(3)
    private var wrongCodes = 0

    /** Returns the port listened on: [preferred] if it is free. */
    fun start(preferred: Int): Int {
        fun bind(port: Int) = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
        }
        val server = runCatching { bind(preferred) }.getOrElse { bind(0) }
        socket = server
        thread(name = "transfer") {
            while (!server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: continue
                open.add(client)
                runCatching { workers.execute { serve(client) } }.onFailure { client.close() }
            }
        }
        return server.localPort
    }

    private val open = java.util.Collections.synchronizedSet(mutableSetOf<Socket>())

    fun stop() {
        socket?.close()
        synchronized(open) { open.forEach { runCatching { it.close() } } }
        workers.shutdown()
    }

    private fun serve(client: Socket) {
        try {
            client.use {
                if (!isLocal(it.inetAddress)) return
                it.soTimeout = 30_000
                handle(BufferedInputStream(it.getInputStream()), it.getOutputStream())
            }
        } catch (e: Exception) {
            if (socket?.isClosed == false) listener.failed(e.message ?: "The connection dropped")
        } finally {
            open.remove(client)
        }
    }

    private fun line(input: InputStream): String {
        val out = StringBuilder()
        while (true) {
            val byte = input.read()
            if (byte < 0 || byte == '\n'.code) return out.toString().trimEnd('\r')
            require(out.length < 4096) { "Request too long" }
            out.append(byte.toChar())
        }
    }

    private fun reply(output: OutputStream, status: Int, text: String) {
        val body = text.toByteArray()
        output.write(
            ("HTTP/1.1 $status ${if (status == 200) "OK" else "Error"}\r\nContent-Type: text/plain; charset=utf-8\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(),
        )
        output.write(body)
        output.flush()
    }

    private fun drain(input: InputStream, size: Long) {
        val buffer = ByteArray(64 * 1024)
        var left = size
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (read < 0) return
            left -= read
        }
    }

    @Synchronized
    private fun codeStatus(given: String): Int = when {
        wrongCodes >= MOST_WRONG_CODES -> 429
        MessageDigest.isEqual(given.toByteArray(), code.toByteArray()) -> 200
        else -> {
            wrongCodes++
            403
        }
    }

    private fun answer(output: OutputStream, work: () -> String) {
        val text = try {
            work()
        } catch (e: Exception) {
            return reply(output, 500, e.message ?: "The phone could not do that")
        }
        reply(output, 200, text)
    }

    private fun handle(input: InputStream, output: OutputStream) {
        val request = line(input).split(' ')
        if (request.size != 3) return
        val (method, target) = request
        val headers = mutableMapOf<String, String>()
        while (true) {
            val header = line(input)
            if (header.isEmpty()) break
            require(headers.size < 40) { "Too many headers" }
            headers[header.substringBefore(':').trim().lowercase()] = header.substringAfter(':').trim()
        }
        when (codeStatus(headers["x-code"].orEmpty())) {
            403 -> return reply(output, 403, "Wrong code")
            429 -> return reply(output, 429, "Too many wrong codes. Reopen Receive on the phone.")
        }
        if (method == "GET" && target == "/hello") return reply(output, 200, deviceName)
        if (library != null && method == "GET" && target == "/library") {
            return answer(output) { library.listing() }
        }
        if (library != null && method == "POST" && target == "/delete") {
            val length = headers["content-length"]?.toIntOrNull()
            if (length == null || length !in 1..MOST_DELETE_BYTES) return reply(output, 400, "Bad size")
            val body = ByteArray(length)
            DataInputStream(input).readFully(body)
            val ids = body.decodeToString().split('\n').filter { it.isNotBlank() }
            return answer(output) { library.delete(ids) }
        }
        if (method != "PUT" || !target.startsWith("/file?path=")) return reply(output, 404, "Unknown request")
        val path = runCatching { albumPath(URLDecoder.decode(target.substringAfter('='), "UTF-8")) }.getOrNull()
            ?: return reply(output, 400, "Not a FLAC or MP3 file in an album folder")
        val size = headers["content-length"]?.toLongOrNull()
        if (size == null || size !in 4..MOST_BYTES) return reply(output, 400, "Bad size")
        if (headers["expect"].equals("100-continue", ignoreCase = true)) {
            output.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray())
            output.flush()
        }
        val name = path.last()
        if (sink.exists(path, size)) {
            drain(input, size)
            listener.received(name, skipped = true)
            return reply(output, 200, "exists")
        }
        listener.receiving(name)
        try {
            sink.save(path, size, input)
        } catch (e: Exception) {
            val why = e.message ?: "Could not save"
            listener.failed("$name: $why")
            runCatching { reply(output, 500, why) }
            return
        }
        listener.received(name, skipped = false)
        reply(output, 200, "saved")
    }
}
