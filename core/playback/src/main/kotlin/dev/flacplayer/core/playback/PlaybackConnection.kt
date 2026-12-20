package dev.flacplayer.core.playback

import android.content.ComponentName
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import dev.flacplayer.core.library.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Repeat { Off, All, One }

/** What the player is doing. [position] is the place in play order, so shuffle reads "1 of n". */
data class PlaybackSnapshot(
    val songId: String? = null,
    val position: Int = 0,
    val count: Int = 0,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Repeat = Repeat.Off,
)

/** The UI's handle on [PlaybackService]. Commands given before it connects run once it has. Main thread only. */
@OptIn(UnstableApi::class)
class PlaybackConnection(context: Context) {
    private val future = MediaController.Builder(
        context,
        SessionToken(context, ComponentName(context, PlaybackService::class.java)),
    ).buildAsync()
    private var controller: MediaController? = null
    private val waiting = ArrayList<(MediaController) -> Unit>()
    private var order = 0

    private val _state = MutableStateFlow<PlaybackSnapshot?>(null)
    /** Null until connected. */
    val state = _state.asStateFlow()

    init {
        future.addListener({
            if (future.isCancelled) return@addListener
            val connected = future.get()
            controller = connected
            connected.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    val moved = events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    )
                    if (moved) order = playOrderIndex(player)
                    refresh()
                }
            })
            order = playOrderIndex(connected)
            waiting.forEach { it(connected) }
            waiting.clear()
            refresh()
        }, MoreExecutors.directExecutor())
    }

    /** Re-reads the player; call it on a timer while playing to advance the progress bar. */
    fun refresh() {
        val c = controller ?: return
        _state.value = PlaybackSnapshot(
            songId = c.currentMediaItem?.mediaId,
            position = order,
            count = c.mediaItemCount,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it != C.TIME_UNSET } ?: 0,
            playing = !Util.shouldShowPlayButton(c),
            shuffle = c.shuffleModeEnabled,
            repeat = when (c.repeatMode) {
                Player.REPEAT_MODE_ALL -> Repeat.All
                Player.REPEAT_MODE_ONE -> Repeat.One
                else -> Repeat.Off
            },
        )
    }

    private fun playOrderIndex(player: Player): Int {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return 0
        val target = player.currentMediaItemIndex
        var window = timeline.getFirstWindowIndex(player.shuffleModeEnabled)
        var steps = 0
        while (window != target && window != C.INDEX_UNSET) {
            window = timeline.getNextWindowIndex(window, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
            steps++
        }
        return steps
    }

    private fun run(block: (MediaController) -> Unit) {
        controller?.let(block) ?: waiting.add(block)
    }

    fun play(songs: List<Song>, index: Int, shuffle: Boolean) = run {
        it.shuffleModeEnabled = shuffle
        it.setMediaItems(songs.map { song -> song.toMediaItem() }, index, 0)
        it.prepare()
        it.play()
    }

    fun togglePlay() = run { Util.handlePlayPauseButtonAction(it) }
    fun next() = run { it.seekToNext() }

    /** Restarts the song if it is more than a few seconds in. */
    fun previous() = run { it.seekToPrevious() }

    fun seekBy(deltaMs: Long) = run {
        val end = it.duration.takeIf { d -> d != C.TIME_UNSET } ?: Long.MAX_VALUE
        it.seekTo((it.currentPosition + deltaMs).coerceIn(0, end))
    }

    /** Saved preferences for a new player. One that already has a queue keeps its own modes. */
    fun applyDefaults(shuffle: Boolean, repeat: Repeat) = run {
        if (it.mediaItemCount == 0) {
            it.shuffleModeEnabled = shuffle
            it.repeatMode = repeat.toMediaRepeat()
        }
    }

    fun setShuffle(on: Boolean) = run { it.shuffleModeEnabled = on }

    fun setRepeat(repeat: Repeat) = run {
        it.repeatMode = repeat.toMediaRepeat()
    }

    private fun Repeat.toMediaRepeat() = when (this) {
        Repeat.All -> Player.REPEAT_MODE_ALL
        Repeat.One -> Player.REPEAT_MODE_ONE
        Repeat.Off -> Player.REPEAT_MODE_OFF
    }

    fun release() {
        MediaController.releaseFuture(future)
        controller = null
    }
}
