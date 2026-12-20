package dev.flacplayer.core.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The PCM the player is handing to Android, as reported when the service opened its audio track. */
data class TrackFormat(val sampleRate: Int, val bits: Int, val float: Boolean) {
    companion object {
        internal val mutable = MutableStateFlow<TrackFormat?>(null)
        val current = mutable.asStateFlow()
    }
}
