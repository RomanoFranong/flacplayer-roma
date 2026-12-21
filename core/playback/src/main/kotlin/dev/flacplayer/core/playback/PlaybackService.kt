package dev.flacplayer.core.playback

import android.app.PendingIntent
import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.flacplayer.core.playback.cast.CastBridge
import dev.flacplayer.core.playback.cast.Casting
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dev.flacplayer.core.library.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlin.random.Random

private const val ROOT = "root"

private const val FADE_MS = 30_000L

/** Owns the player and the media session: notification, lock screen, headset and car controls. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaLibrarySession? = null
    private var cast: CastBridge? = null

    override fun onCreate() {
        super.onCreate()
        EqualizerStore.load(this)
        // Without float output, 24-bit files are cut to 16 bits before they leave the app.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean,
            ) = super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams)
                ?.let { SpectrumSink(EqualizerSink(it)) }
        }.setEnableAudioFloatOutput(true)
        val player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(listener(player))
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) SleepTimer.set(0)
            }
        })
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioTrackInitialized(
                eventTime: AnalyticsListener.EventTime,
                audioTrackConfig: AudioSink.AudioTrackConfig,
            ) {
                val encoding = audioTrackConfig.encoding
                TrackFormat.mutable.value = TrackFormat(
                    audioTrackConfig.sampleRate,
                    Util.getByteDepth(encoding) * 8,
                    encoding == C.ENCODING_PCM_FLOAT,
                )
            }
        })

        val builder = MediaLibrarySession.Builder(this, player, Callback())
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setSessionActivity(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        session = builder.build()

        val bridge = CastBridge(this, player)
        cast = bridge
        scope.launch { Casting.state.map { it.target }.distinctUntilChanged().collect(bridge::follow) }

        scope.launch {
            SleepTimer.deadline.collectLatest { deadline ->
                if (deadline == null) return@collectLatest
                delay(deadline - SystemClock.elapsedRealtime() - FADE_MS)
                val volume = player.volume
                try {
                    // The music fades over the last half minute instead of cutting off.
                    while (true) {
                        val left = deadline - SystemClock.elapsedRealtime()
                        if (left <= 0) break
                        player.volume = volume * (left.toFloat() / FADE_MS).coerceAtMost(1f)
                        delay(minOf(left, 200))
                    }
                    player.pause()
                    SleepTimer.set(0)
                } finally {
                    // Also when the timer is changed during the fade.
                    player.volume = volume
                }
            }
        }
        scope.launch { SleepTimer.atTrackEnd.collect { player.pauseAtEndOfMediaItems = it } }
    }

    private fun listener(player: ExoPlayer) = object : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = shuffleFromCurrent()

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) shuffleFromCurrent()
        }

        /** A new shuffle starts at the current song, so the whole queue is still ahead. */
        private fun shuffleFromCurrent() {
            val timeline = player.currentTimeline
            val current = player.currentMediaItemIndex
            if (!player.shuffleModeEnabled || timeline.isEmpty) return
            if (timeline.getFirstWindowIndex(true) == current) return
            val rest = (0 until timeline.windowCount).filter { it != current }.shuffled()
            val order = (listOf(current) + rest).toIntArray()
            player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order, Random.nextLong()))
        }

        /** A file that vanished or cannot be decoded should not stop the queue. */
        override fun onPlayerError(error: PlaybackException) {
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onDestroy() {
        scope.cancel()
        TrackFormat.mutable.value = null
        cast?.release()
        cast = null
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private inner class Callback : MediaLibrarySession.Callback {
        private val repository get() = LibraryRepository.get(this@PlaybackService)

        /** Controllers only name songs; what gets played always comes from our own index. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = scope.future {
            repository.songs(mediaItems.map { it.mediaId }).map { it.toMediaItem() }
        }

        // A deliberately small browse tree: one folder with every song. Fuller car support comes later.
        private val root = MediaItem.Builder()
            .setMediaId(ROOT)
            .setMediaMetadata(MediaMetadata.Builder().setTitle("All songs").setIsBrowsable(true).setIsPlayable(false).build())
            .build()

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            if (mayBrowse(browser)) LibraryResult.ofItem(root, params)
            else LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED),
        )

        /** Song names are private: only this app and ones the system trusts (e.g. car hosts) may list them. */
        private fun mayBrowse(browser: MediaSession.ControllerInfo) =
            browser.packageName == packageName || browser.isTrusted

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            if (!mayBrowse(browser)) return@future LibraryResult.ofError(SessionError.ERROR_PERMISSION_DENIED)
            if (parentId != ROOT) return@future LibraryResult.ofItemList(ImmutableList.of(), params)
            val songs = repository.library.first { it.songs.isNotEmpty() || !repository.status.value.running }.songsByTitle
            val from = (page.toLong() * pageSize).coerceIn(0, songs.size.toLong()).toInt()
            val to = (from.toLong() + pageSize).coerceAtMost(songs.size.toLong()).toInt()
            LibraryResult.ofItemList(songs.subList(from, to).map { it.toMediaItem() }, params)
        }
    }
}
