package com.navamusic.app.playback

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class SleepState(
    // Wall-clock time (elapsedRealtime) the music stops; 0 = no timer.
    val endsAtElapsed: Long = 0,
    // Stop when the current song ends instead.
    val endOfTrack: Boolean = false,
) {
    val active get() = endsAtElapsed > 0 || endOfTrack
}

// Set from the player screen, carried out by PlaybackService.
object SleepTimer {
    private val state = MutableStateFlow(SleepState())
    val flow: StateFlow<SleepState> = state.asStateFlow()
    val value get() = state.value

    fun start(minutes: Int, nowElapsed: Long) {
        state.value = SleepState(endsAtElapsed = nowElapsed + minutes * 60_000L)
    }

    fun endOfTrack() {
        state.value = SleepState(endOfTrack = true)
    }

    fun cancel() {
        state.value = SleepState()
    }
}
