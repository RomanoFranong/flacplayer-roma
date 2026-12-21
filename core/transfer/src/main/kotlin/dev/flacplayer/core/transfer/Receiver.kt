package dev.flacplayer.core.transfer

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.security.SecureRandom

data class ReceiveStatus(
    val running: Boolean = false,
    val code: String = "",
    /** "192.168.1.20:8787", for typing into the computer if it does not find the phone by itself. */
    val address: String = "",
    val current: String? = null,
    val saved: Int = 0,
    val skipped: Int = 0,
    val error: String? = null,
)

private const val SERVICE = "_flacdrop._tcp"
private const val PORT = 8787

/** Listens for albums from the desktop app, and says so on the network, only between [start] and [stop]. */
class Receiver(context: Context, private val library: RemoteLibrary) {
    private val context = context.applicationContext
    private val state = MutableStateFlow(ReceiveStatus())
    val status: StateFlow<ReceiveStatus> = state.asStateFlow()

    private var server: TransferServer? = null
    private var registration: NsdManager.RegistrationListener? = null

    fun start() {
        if (server != null) return
        val code = "%06d".format(SecureRandom().nextInt(1_000_000))
        val name = Build.MODEL
        val listener = object : TransferListener {
            override fun receiving(name: String) = state.update { it.copy(current = name, error = null) }
            override fun received(name: String, skipped: Boolean) = state.update {
                if (skipped) it.copy(current = null, skipped = it.skipped + 1)
                else it.copy(current = null, saved = it.saved + 1)
            }
            override fun failed(why: String) = state.update { it.copy(current = null, error = why) }
        }
        try {
            val started = TransferServer(code, name, MusicSink(context), listener, library)
            val port = started.start(PORT)
            server = started
            state.value = ReceiveStatus(true, code, address()?.let { "$it:$port" }.orEmpty())
            announce(name, port)
        } catch (e: Exception) {
            state.value = ReceiveStatus(error = e.message ?: "Could not start")
        }
    }

    fun stop() {
        val running = server ?: return
        server = null
        running.stop()
        registration?.let { runCatching { nsd().unregisterService(it) } }
        registration = null
        state.update { ReceiveStatus(saved = it.saved, skipped = it.skipped) }
    }

    private fun nsd() = context.getSystemService(NsdManager::class.java)

    private fun announce(name: String, port: Int) {
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = SERVICE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) = Unit
        }
        // If this fails the computer can still be given the address by hand.
        runCatching { nsd().registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
            .onSuccess { registration = listener }
    }

    private fun address(): String? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        return connectivity.getLinkProperties(connectivity.activeNetwork)?.linkAddresses.orEmpty()
            .map { it.address }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    }
}

/** Puts albums in the phone's Music folder, where the library scan and other players see them. */
private class MusicSink(private val context: Context) : AlbumSink {
    private val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    private fun folder(path: List<String>) =
        (listOf(Environment.DIRECTORY_MUSIC) + path.dropLast(1)).joinToString("/") + "/"

    override fun exists(path: List<String>, size: Long): Boolean = context.contentResolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID),
        "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
            "${MediaStore.MediaColumns.SIZE}=?",
        arrayOf(folder(path), path.last(), size.toString()),
        null,
    )?.use { it.count > 0 } ?: false

    override fun save(path: List<String>, size: Long, body: InputStream) {
        if (Environment.getExternalStorageDirectory().usableSpace < size + 100_000_000) {
            throw IOException("Not enough space on the phone")
        }
        val mp3 = path.last().endsWith(".mp3", ignoreCase = true)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, path.last())
            put(MediaStore.MediaColumns.MIME_TYPE, if (mp3) "audio/mpeg" else "audio/flac")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder(path))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val target = checkNotNull(resolver.insert(collection, values)) { "Could not save to Music" }
        try {
            checkNotNull(resolver.openOutputStream(target)).use { out ->
                val buffer = ByteArray(64 * 1024)
                var left = size
                var first = true
                while (left > 0) {
                    var read = body.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                    if (read < 0) throw IOException("The file arrived incomplete")
                    if (first) {
                        while (read < 4) {
                            val more = body.read(buffer, read, 4 - read)
                            if (more < 0) throw IOException("The file arrived incomplete")
                            read += more
                        }
                        val start = String(buffer, 0, 4, Charsets.ISO_8859_1)
                        // An MP3 starts with an ID3 tag or straight away with a frame.
                        val frame = buffer[0] == 0xFF.toByte() && buffer[1].toInt() and 0xE0 == 0xE0
                        if (!start.startsWith("ID3") && !(if (mp3) frame else start == "fLaC")) {
                            throw IOException(if (mp3) "Not an MP3 file" else "Not a FLAC file")
                        }
                        first = false
                    }
                    out.write(buffer, 0, read)
                    left -= read
                }
            }
            resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            throw e
        }
    }
}
