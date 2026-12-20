package dev.flacplayer.core.playback

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Set by the UI, carried out by [PlaybackService] so it works with the app in the background. */
object SleepTimer {
    private val _deadline = MutableStateFlow<Long?>(null)

    /** On the [SystemClock.elapsedRealtime] clock. */
    val deadline = _deadline.asStateFlow()

    private val _atTrackEnd = MutableStateFlow(false)
    val atTrackEnd = _atTrackEnd.asStateFlow()

    /** [minutes] of 0 turns the timer off; below 0 stops when the current track ends. */
    fun set(minutes: Int) {
        _atTrackEnd.value = minutes < 0
        _deadline.value = if (minutes <= 0) null else SystemClock.elapsedRealtime() + minutes * 60_000L
    }

    fun remainingMs(): Long? = _deadline.value?.let { (it - SystemClock.elapsedRealtime()).coerceAtLeast(0) }
}
