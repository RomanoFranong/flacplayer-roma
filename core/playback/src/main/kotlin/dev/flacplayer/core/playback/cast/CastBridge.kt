package dev.flacplayer.core.playback.cast

import android.content.Context
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlinx.coroutines.flow.update

/** How long after a command the TV's reports may still describe the time before it. */
private const val SETTLE_MS = 3_000L
private const val DRIFT_MS = 1_500L

/**
 * Makes the TV follow the player. The player stays in charge of the queue, so every control and the
 * notification keep working; it runs on in silence, and is nudged to wherever the TV really is.
 */
@OptIn(UnstableApi::class)
internal class CastBridge(private val context: Context, private val player: ExoPlayer) : Player.Listener {
    private val main = Handler(Looper.getMainLooper())
    private val files = Executors.newSingleThreadExecutor()
    private var client: CastClient? = null
    private var server: MediaServer? = null
    private var device: CastDevice? = null
    private var address = ""
    private var casting = false
    private var synced = false
    private var correcting = false
    private var commandedAt = 0L
    private var loads = 0

    private val attributes =
        AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()

    fun follow(target: CastDevice?) {
        if (target == device) return
        end()
        device = target ?: return
        var mine: CastClient? = null
        // Reports from a connection that has been replaced are ignored.
        fun post(block: () -> Unit) {
            main.post { if (client === mine) block() }
        }
        mine = CastClient(target.host, target.port, object : CastClient.Listener {
            override fun ready(localAddress: String) = post { start(localAddress) }
            override fun media(media: CastMedia) = post { report(media) }
            override fun volume(level: Float) = post { Casting.mutable.update { it.copy(volume = level) } }
            override fun closed(reason: String?) = post { fail(reason) }
        })
        client = mine
        Casting.setVolume = { mine.setVolume(it) }
        mine.start()
    }

    private fun start(localAddress: String) {
        val tv = device ?: return
        files.execute {
            val server = runCatching { MediaServer(context, InetAddress.getByName(tv.host)) }.getOrNull()
            main.post {
                if (device !== tv || server == null) {
                    server?.close()
                    if (device === tv) fail("Could not share the music with the TV")
                    return@post
                }
                this.server = server
                address = localAddress
                casting = true
                // The phone plays on in silence, so it must not react to what happens around it.
                player.volume = 0f
                player.setAudioAttributes(attributes, false)
                player.setHandleAudioBecomingNoisy(false)
                player.setWakeMode(C.WAKE_MODE_NETWORK)
                player.addListener(this)
                Casting.mutable.update { it.copy(phase = CastPhase.Casting) }
                load()
            }
        }
    }

    private fun load() {
        val item = player.currentMediaItem ?: return
        val server = server ?: return
        val uri = item.localConfiguration?.uri ?: return
        val number = ++loads
        synced = false
        commandedAt = SystemClock.elapsedRealtime()
        // Reading the picture out of a file is too slow for the main thread.
        files.execute {
            val art = picture(item)
            main.post {
                if (number != loads || this.server !== server) return@post
                val meta = item.mediaMetadata
                val mp3 = item.localConfiguration?.mimeType == MimeTypes.AUDIO_MPEG
                val path = server.offer(if (mp3) "audio/mpeg" else "audio/flac", if (mp3) "mp3" else "flac", uri)
                val artUrl = art?.let { server.url(address, server.offer("image/jpeg", "jpg", bytes = it)) }
                client?.load(
                    CastTrack(
                        server.url(address, path),
                        if (mp3) "audio/mpeg" else "audio/flac",
                        meta.title?.toString().orEmpty(),
                        meta.artist?.toString().orEmpty(),
                        meta.albumTitle?.toString().orEmpty(),
                        artUrl,
                    ),
                    player.currentPosition.coerceAtLeast(0) / 1000.0,
                    player.playWhenReady,
                )
            }
        }
    }

    private fun picture(item: MediaItem): ByteArray? = runCatching {
        item.mediaMetadata.artworkUri?.let { art ->
            context.contentResolver.openInputStream(art)?.use { it.readBytes() }
        } ?: MediaMetadataRetriever().use {
            it.setDataSource(context, item.localConfiguration!!.uri)
            it.embeddedPicture
        }
    }.getOrNull()

    private fun report(media: CastMedia) {
        if (!casting) return
        val settled = SystemClock.elapsedRealtime() - commandedAt > SETTLE_MS
        val there = (media.seconds * 1000).toLong()
        when (media.state) {
            "PLAYING" -> {
                // The first report after a load says how long the TV took to start.
                if (player.playWhenReady && (!synced || abs(there - player.currentPosition) > DRIFT_MS)) {
                    if (synced && !settled) return
                    synced = true
                    correcting = true
                    player.seekTo(there)
                    correcting = false
                } else if (!player.playWhenReady && settled) {
                    player.play()
                }
            }
            // Paused with the TV's own remote.
            "PAUSED" -> if (player.playWhenReady && settled) player.pause()
            "IDLE" -> if (media.idleReason == "ERROR") {
                Casting.mutable.update { it.copy(error = "The TV could not play this song") }
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        Casting.mutable.update { it.copy(error = null) }
        load()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        commandedAt = SystemClock.elapsedRealtime()
        if (playWhenReady) client?.play() else client?.pause()
    }

    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        if (correcting || reason != Player.DISCONTINUITY_REASON_SEEK || old.mediaItemIndex != new.mediaItemIndex) return
        commandedAt = SystemClock.elapsedRealtime()
        client?.seek(new.positionMs / 1000.0)
    }

    private fun fail(reason: String?) {
        end()
        device = null
        Casting.mutable.update { it.copy(target = null, phase = CastPhase.Off, error = reason) }
    }

    /** Back to playing on the phone, paused: the sound should not suddenly come out of it. */
    private fun end() {
        client?.stop()
        client = null
        Casting.setVolume = null
        server?.close()
        server = null
        device = null
        if (casting) {
            casting = false
            player.removeListener(this)
            player.pause()
            player.volume = 1f
            player.setAudioAttributes(attributes, true)
            player.setHandleAudioBecomingNoisy(true)
            player.setWakeMode(C.WAKE_MODE_LOCAL)
        }
    }

    fun release() {
        end()
        files.shutdown()
        Casting.disconnect()
    }
}
