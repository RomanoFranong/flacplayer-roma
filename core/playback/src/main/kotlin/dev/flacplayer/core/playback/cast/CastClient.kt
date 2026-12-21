package dev.flacplayer.core.playback.cast

import android.annotation.SuppressLint
import android.util.Log
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "Cast"
/** Google's own "Default Media Receiver", which needs no registration. */
private const val RECEIVER_APP = "CC1AD845"
private const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
private const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
private const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
private const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
private const val SENDER = "sender-0"
private const val PLATFORM = "receiver-0"

/** What the TV reports about the song it was given. [state] is PLAYING, PAUSED, BUFFERING or IDLE. */
internal data class CastMedia(val state: String, val seconds: Double, val idleReason: String)

internal class CastTrack(
    val url: String,
    val type: String,
    val title: String,
    val artist: String,
    val album: String,
    val artUrl: String?,
)

/**
 * One connection to a Cast device. Callbacks arrive on a background thread; commands may be given
 * from any thread.
 */
internal class CastClient(private val host: String, private val port: Int, private val listener: Listener) {
    interface Listener {
        /** The player on the TV is up. [localAddress] is how the TV can reach this phone. */
        fun ready(localAddress: String)
        fun media(media: CastMedia)
        fun volume(level: Float)
        fun closed(reason: String?)
    }

    private val writer = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var socket: SSLSocket? = null
    @Volatile private var closed = false

    // Read and written on the reader thread, or before it matters.
    private var transport: String? = null
    private var session: String? = null
    @Volatile private var mediaSession = 0
    /** Reports about songs before the latest load are stale. */
    @Volatile private var stale = 0
    private var requests = 0

    fun start() {
        Thread({ run() }, "cast").start()
    }

    private fun run() {
        var reason: String? = null
        try {
            val context = SSLContext.getInstance("TLS")
            context.init(null, arrayOf(anyCertificate), SecureRandom())
            val tls = context.socketFactory.createSocket() as SSLSocket
            socket = tls
            tls.connect(InetSocketAddress(host, port), 6_000)
            tls.soTimeout = 20_000
            tls.startHandshake()
            val input = DataInputStream(tls.inputStream.buffered())
            send(PLATFORM, NS_CONNECTION, JSONObject().put("type", "CONNECT"))
            send(PLATFORM, NS_RECEIVER, request("LAUNCH").put("appId", RECEIVER_APP))
            writer.scheduleWithFixedDelay(::beat, 5, 5, TimeUnit.SECONDS)
            while (!closed) {
                val message = CastMessage.read(input)
                if (!handle(message, tls.localAddress.hostAddress.orEmpty())) break
            }
        } catch (e: Exception) {
            if (!closed) {
                Log.w(TAG, "Connection lost", e)
                reason = "Lost the connection to the TV"
            }
        } finally {
            val told = closed
            close()
            if (!told) listener.closed(reason)
        }
    }

    private fun handle(message: CastMessage, localAddress: String): Boolean {
        val json = JSONObject(message.payload)
        when (json.optString("type")) {
            "PING" -> send(message.source, NS_HEARTBEAT, JSONObject().put("type", "PONG"))
            "CLOSE" -> {
                listener.closed("The TV ended the session")
                closed = true
                return false
            }
            "LAUNCH_ERROR" -> {
                listener.closed("The TV could not start its player")
                closed = true
                return false
            }
            "RECEIVER_STATUS" -> return receiver(json.optJSONObject("status"), localAddress)
            "MEDIA_STATUS" -> media(json.optJSONArray("status"))
            "LOAD_FAILED", "LOAD_CANCELLED" -> listener.media(CastMedia("IDLE", 0.0, "ERROR"))
        }
        return true
    }

    private fun receiver(status: JSONObject?, localAddress: String): Boolean {
        status?.optJSONObject("volume")?.let { if (it.has("level")) listener.volume(it.getDouble("level").toFloat()) }
        val apps = status?.optJSONArray("applications")
        val ours = (0 until (apps?.length() ?: 0)).map { apps!!.getJSONObject(it) }
            .firstOrNull { it.optString("appId") == RECEIVER_APP }
        if (ours != null && transport == null) {
            transport = ours.getString("transportId")
            session = ours.getString("sessionId")
            send(transport!!, NS_CONNECTION, JSONObject().put("type", "CONNECT"))
            listener.ready(localAddress)
        } else if (ours == null && transport != null) {
            // Someone else started something on the TV.
            listener.closed("The TV started something else")
            closed = true
            return false
        }
        return true
    }

    private fun media(status: JSONArray?) {
        val item = status?.optJSONObject(0) ?: return
        val id = item.optInt("mediaSessionId")
        if (id <= stale) return
        mediaSession = id
        listener.media(CastMedia(item.optString("playerState"), item.optDouble("currentTime", 0.0), item.optString("idleReason")))
    }

    private fun beat() {
        write(PLATFORM, NS_HEARTBEAT, JSONObject().put("type", "PING"))
        // The TV only announces changes, so ask where it is.
        transport?.let { write(it, NS_MEDIA, request("GET_STATUS")) }
    }

    fun load(track: CastTrack, seconds: Double, autoplay: Boolean) {
        val to = transport ?: return
        stale = maxOf(stale, mediaSession)
        mediaSession = 0
        val metadata = JSONObject()
            .put("metadataType", 3)
            .put("title", track.title)
            .put("artist", track.artist)
            .put("albumName", track.album)
        track.artUrl?.let { metadata.put("images", JSONArray().put(JSONObject().put("url", it))) }
        val media = JSONObject()
            .put("contentId", track.url)
            .put("contentType", track.type)
            .put("streamType", "BUFFERED")
            .put("metadata", metadata)
        send(to, NS_MEDIA, request("LOAD").put("media", media).put("autoplay", autoplay).put("currentTime", seconds))
    }

    fun play() = control("PLAY")
    fun pause() = control("PAUSE")
    fun seek(seconds: Double) = control("SEEK") { put("currentTime", seconds) }

    private fun control(type: String, extra: JSONObject.() -> Unit = {}) {
        val to = transport ?: return
        val id = mediaSession.takeIf { it != 0 } ?: return
        send(to, NS_MEDIA, request(type).put("mediaSessionId", id).apply(extra))
    }

    fun setVolume(level: Float) = send(
        PLATFORM, NS_RECEIVER,
        request("SET_VOLUME").put("volume", JSONObject().put("level", level.coerceIn(0f, 1f).toDouble())),
    )

    /** Ends the TV's player as well as the connection. */
    fun stop() {
        session?.let { send(PLATFORM, NS_RECEIVER, request("STOP").put("sessionId", it)) }
        close()
    }

    @Synchronized
    private fun request(type: String) = JSONObject().put("type", type).put("requestId", ++requests)

    private fun send(to: String, namespace: String, payload: JSONObject) {
        try {
            writer.execute { write(to, namespace, payload) }
        } catch (_: RejectedExecutionException) {
            // Already closing.
        }
    }

    /** Writer thread only. */
    private fun write(to: String, namespace: String, payload: JSONObject) {
        try {
            val out = socket?.outputStream ?: return
            CastMessage(SENDER, to, namespace, payload.toString()).write(out)
        } catch (e: Exception) {
            Log.w(TAG, "Send failed", e)
            runCatching { socket?.close() }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        try {
            // After anything already queued, such as STOP.
            writer.execute { runCatching { socket?.close() } }
        } catch (_: RejectedExecutionException) {
            runCatching { socket?.close() }
        }
        writer.shutdown()
    }

    /**
     * Cast devices present certificates of their own that no authority on the phone vouches for. The
     * connection is to an address on the local network and carries nothing secret beyond the one-time
     * address of the song being played.
     */
    private val anyCertificate = @SuppressLint("CustomX509TrustManager") object : X509TrustManager {
        @SuppressLint("TrustAllX509TrustManager")
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        @SuppressLint("TrustAllX509TrustManager")
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
