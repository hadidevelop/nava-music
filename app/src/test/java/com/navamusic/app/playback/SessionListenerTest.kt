package com.navamusic.app.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

// The media session listens to the player through SessionPlayer. In 1.5.0
// the listener wrapper (`object : Player.Listener by listener`) passed on
// only onAvailableCommandsChanged: Kotlin does not forward Java default
// methods, and every Player.Listener method is one. The session never heard
// that the player was playing, so the position stood still, play and pause
// looked dead and there was no media notification.
class SessionListenerTest {
    private val methods: List<Method> = Player.Listener::class.java.methods
        .filter { it.declaringClass == Player.Listener::class.java }

    @Test fun everyListenerMethodIsWrittenOut() {
        assertTrue(methods.size >= 30)
        val missing = methods.filter { m ->
            runCatching { NextListener::class.java.getDeclaredMethod(m.name, *m.parameterTypes) }.isFailure
        }
        assertTrue("NextListener does not pass on: " + missing.joinToString { it.name }, missing.isEmpty())
    }

    @Test fun everyEventReachesTheInnerListener() {
        val heard = ArrayList<Pair<String, List<Any?>>>()
        // Written out (a java.lang.reflect.Proxy would load Player.Commands,
        // which needs Android).
        val inner = Recorder(heard)
        val w = NextListener(inner)
        // onAvailableCommandsChanged needs Player.Commands (Android classes):
        // covered by SessionCommandsTest under Robolectric.
        for (m in methods.filter { it.name != "onAvailableCommandsChanged" }) {
            val args = m.parameterTypes.mapIndexed { i, t -> sample(t, i) }
            heard.clear()
            m.invoke(w, *args.toTypedArray())
            assertEquals(m.name, listOf(m.name to args), heard)
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    private class Recorder(val heard: MutableList<Pair<String, List<Any?>>>) : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { heard += "onEvents" to listOf<Any?>(player, events) }
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { heard += "onTimelineChanged" to listOf<Any?>(timeline, reason) }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { heard += "onMediaItemTransition" to listOf<Any?>(mediaItem, reason) }
        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { heard += "onTracksChanged" to listOf<Any?>(tracks) }
        override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) { heard += "onMediaMetadataChanged" to listOf<Any?>(mediaMetadata) }
        override fun onPlaylistMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) { heard += "onPlaylistMetadataChanged" to listOf<Any?>(mediaMetadata) }
        override fun onIsLoadingChanged(isLoading: Boolean) { heard += "onIsLoadingChanged" to listOf<Any?>(isLoading) }
        override fun onLoadingChanged(isLoading: Boolean) { heard += "onLoadingChanged" to listOf<Any?>(isLoading) }
        override fun onTrackSelectionParametersChanged(parameters: androidx.media3.common.TrackSelectionParameters) { heard += "onTrackSelectionParametersChanged" to listOf<Any?>(parameters) }
        override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) { heard += "onPlayerStateChanged" to listOf<Any?>(playWhenReady, playbackState) }
        override fun onPlaybackStateChanged(playbackState: Int) { heard += "onPlaybackStateChanged" to listOf<Any?>(playbackState) }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { heard += "onPlayWhenReadyChanged" to listOf<Any?>(playWhenReady, reason) }
        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) { heard += "onPlaybackSuppressionReasonChanged" to listOf<Any?>(playbackSuppressionReason) }
        override fun onIsPlayingChanged(isPlaying: Boolean) { heard += "onIsPlayingChanged" to listOf<Any?>(isPlaying) }
        override fun onRepeatModeChanged(repeatMode: Int) { heard += "onRepeatModeChanged" to listOf<Any?>(repeatMode) }
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { heard += "onShuffleModeEnabledChanged" to listOf<Any?>(shuffleModeEnabled) }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) { heard += "onPlayerError" to listOf<Any?>(error) }
        override fun onPlayerErrorChanged(error: androidx.media3.common.PlaybackException?) { heard += "onPlayerErrorChanged" to listOf<Any?>(error) }
        override fun onPositionDiscontinuity(reason: Int) { heard += "onPositionDiscontinuity" to listOf<Any?>(reason) }
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) { heard += "onPositionDiscontinuity" to listOf<Any?>(oldPosition, newPosition, reason) }
        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) { heard += "onPlaybackParametersChanged" to listOf<Any?>(playbackParameters) }
        override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) { heard += "onSeekBackIncrementChanged" to listOf<Any?>(seekBackIncrementMs) }
        override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) { heard += "onSeekForwardIncrementChanged" to listOf<Any?>(seekForwardIncrementMs) }
        override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) { heard += "onMaxSeekToPreviousPositionChanged" to listOf<Any?>(maxSeekToPreviousPositionMs) }
        override fun onAudioSessionIdChanged(audioSessionId: Int) { heard += "onAudioSessionIdChanged" to listOf<Any?>(audioSessionId) }
        override fun onAudioAttributesChanged(audioAttributes: androidx.media3.common.AudioAttributes) { heard += "onAudioAttributesChanged" to listOf<Any?>(audioAttributes) }
        override fun onVolumeChanged(volume: Float) { heard += "onVolumeChanged" to listOf<Any?>(volume) }
        override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) { heard += "onSkipSilenceEnabledChanged" to listOf<Any?>(skipSilenceEnabled) }
        override fun onDeviceInfoChanged(deviceInfo: androidx.media3.common.DeviceInfo) { heard += "onDeviceInfoChanged" to listOf<Any?>(deviceInfo) }
        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) { heard += "onDeviceVolumeChanged" to listOf<Any?>(volume, muted) }
        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) { heard += "onVideoSizeChanged" to listOf<Any?>(videoSize) }
        override fun onSurfaceSizeChanged(width: Int, height: Int) { heard += "onSurfaceSizeChanged" to listOf<Any?>(width, height) }
        override fun onRenderedFirstFrame() { heard += "onRenderedFirstFrame" to listOf<Any?>() }
        override fun onCues(cues: MutableList<androidx.media3.common.text.Cue>) { heard += "onCues" to listOf<Any?>(cues) }
        override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) { heard += "onCues" to listOf<Any?>(cueGroup) }
        override fun onMetadata(metadata: androidx.media3.common.Metadata) { heard += "onMetadata" to listOf<Any?>(metadata) }
    }

    // A value of any type: numbers for primitives, a stub for an interface,
    // an instance made without its constructor otherwise (no Android needed).
    private fun sample(t: Class<*>, i: Int): Any? = when {
        t == Int::class.javaPrimitiveType -> 7 + i
        t == Long::class.javaPrimitiveType -> 70L + i
        t == Float::class.javaPrimitiveType -> 0.5f
        t == Boolean::class.javaPrimitiveType -> true
        t == Player::class.java -> unsafe.allocateInstance(SessionPlayer::class.java)
        t == java.util.List::class.java -> java.util.ArrayList<Any>()
        // An abstract class (Timeline): its own EMPTY-style constant.
        java.lang.reflect.Modifier.isAbstract(t.modifiers) -> (t.fields.firstOrNull { java.lang.reflect.Modifier.isStatic(it.modifiers) && t.isAssignableFrom(it.type) } ?: error("no constant for $t")).get(null)
        else -> unsafe.allocateInstance(t)
    }

    private val unsafe: sun.misc.Unsafe by lazy {
        val f = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        f.isAccessible = true
        f.get(null) as sun.misc.Unsafe
    }

    @Test fun wrapperEqualsWhatItWraps() {
        val a = object : Player.Listener {}
        assertEquals(NextListener(a), NextListener(a))
        assertEquals(NextListener(a).hashCode(), a.hashCode())
    }
}
