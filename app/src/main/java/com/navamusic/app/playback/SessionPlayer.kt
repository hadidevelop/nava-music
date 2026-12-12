@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.navamusic.app.playback

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player

// The player the media session (notification, lock screen, Now Bar,
// Bluetooth) sees. Next is always offered: with one song queued, or on the
// last song, the system dropped the Next button (only Previous and Play
// were left). Next at the end of the queue goes on with the songs that
// follow in the same list (QueueLogic.continuation); when there is nothing
// else it starts the queue over.
class SessionPlayer(player: Player, private val more: (Player) -> List<MediaItem>) : ForwardingPlayer(player) {

    override fun getAvailableCommands(): Player.Commands = withNext(super.getAvailableCommands())

    override fun isCommandAvailable(command: Int): Boolean =
        command in NEXT || super.isCommandAvailable(command)

    override fun seekToNext() {
        if (!continueAtEnd()) super.seekToNext()
    }

    override fun seekToNextMediaItem() {
        if (!continueAtEnd()) super.seekToNextMediaItem()
    }

    // True when this handled Next (the player had no next item of its own).
    private fun continueAtEnd(): Boolean {
        val p = wrappedPlayer
        if (p.mediaItemCount == 0 || p.hasNextMediaItem()) return false
        val extra = runCatching { more(p) }.getOrDefault(emptyList())
        if (extra.isNotEmpty()) {
            p.addMediaItems(extra)
            p.seekToNextMediaItem()
        } else {
            p.seekToDefaultPosition(0)
        }
        p.playWhenReady = true
        return true
    }

    // Listeners hear the commands with Next in them too (the session builds
    // the system's media controls from this event). The wrapper must pass on
    // every other event as well: see NextListener.
    private val wrapped = HashMap<Player.Listener, Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        val w = NextListener(listener)
        synchronized(wrapped) { wrapped[listener] = w }
        super.addListener(w)
    }

    override fun removeListener(listener: Player.Listener) {
        val w = synchronized(wrapped) { wrapped.remove(listener) } ?: listener
        super.removeListener(w)
    }

    companion object {
        val NEXT = intArrayOf(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)

        fun withNext(c: Player.Commands): Player.Commands =
            c.buildUpon().addAll(*NEXT).build()
    }
}

// Passes every Player.Listener event on to `inner`, with Next added to the
// available commands.
//
// Written out by hand on purpose. Player.Listener is a Java interface whose
// methods all have default bodies, and Kotlin's `object : Player.Listener by
// inner` does not forward those: only the one overridden method reached the
// session. In 1.5.0 that cut the media session off from the player (no
// playing state, no position, no media notification; play and pause looked
// dead). SessionListenerTest checks that every method of Player.Listener is
// declared here and reaches `inner`, so a new Media3 method can not be
// dropped silently either.
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class NextListener(val inner: Player.Listener) : Player.Listener {
    override fun onAvailableCommandsChanged(availableCommands: Player.Commands) =
        inner.onAvailableCommandsChanged(SessionPlayer.withNext(availableCommands))


    override fun onEvents(player: Player, events: Player.Events) = inner.onEvents(player, events)
    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = inner.onTimelineChanged(timeline, reason)
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = inner.onMediaItemTransition(mediaItem, reason)
    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) = inner.onTracksChanged(tracks)
    override fun onMediaMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) = inner.onMediaMetadataChanged(mediaMetadata)
    override fun onPlaylistMetadataChanged(mediaMetadata: androidx.media3.common.MediaMetadata) = inner.onPlaylistMetadataChanged(mediaMetadata)
    override fun onIsLoadingChanged(isLoading: Boolean) = inner.onIsLoadingChanged(isLoading)
    override fun onLoadingChanged(isLoading: Boolean) = inner.onLoadingChanged(isLoading)
    override fun onTrackSelectionParametersChanged(parameters: androidx.media3.common.TrackSelectionParameters) = inner.onTrackSelectionParametersChanged(parameters)
    override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) = inner.onPlayerStateChanged(playWhenReady, playbackState)
    override fun onPlaybackStateChanged(playbackState: Int) = inner.onPlaybackStateChanged(playbackState)
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = inner.onPlayWhenReadyChanged(playWhenReady, reason)
    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) = inner.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)
    override fun onIsPlayingChanged(isPlaying: Boolean) = inner.onIsPlayingChanged(isPlaying)
    override fun onRepeatModeChanged(repeatMode: Int) = inner.onRepeatModeChanged(repeatMode)
    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = inner.onShuffleModeEnabledChanged(shuffleModeEnabled)
    override fun onPlayerError(error: androidx.media3.common.PlaybackException) = inner.onPlayerError(error)
    override fun onPlayerErrorChanged(error: androidx.media3.common.PlaybackException?) = inner.onPlayerErrorChanged(error)
    override fun onPositionDiscontinuity(reason: Int) = inner.onPositionDiscontinuity(reason)
    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = inner.onPositionDiscontinuity(oldPosition, newPosition, reason)
    override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) = inner.onPlaybackParametersChanged(playbackParameters)
    override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) = inner.onSeekBackIncrementChanged(seekBackIncrementMs)
    override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) = inner.onSeekForwardIncrementChanged(seekForwardIncrementMs)
    override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) = inner.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)
    override fun onAudioSessionIdChanged(audioSessionId: Int) = inner.onAudioSessionIdChanged(audioSessionId)
    override fun onAudioAttributesChanged(audioAttributes: androidx.media3.common.AudioAttributes) = inner.onAudioAttributesChanged(audioAttributes)
    override fun onVolumeChanged(volume: Float) = inner.onVolumeChanged(volume)
    override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) = inner.onSkipSilenceEnabledChanged(skipSilenceEnabled)
    override fun onDeviceInfoChanged(deviceInfo: androidx.media3.common.DeviceInfo) = inner.onDeviceInfoChanged(deviceInfo)
    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) = inner.onDeviceVolumeChanged(volume, muted)
    override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) = inner.onVideoSizeChanged(videoSize)
    override fun onSurfaceSizeChanged(width: Int, height: Int) = inner.onSurfaceSizeChanged(width, height)
    override fun onRenderedFirstFrame() = inner.onRenderedFirstFrame()
    override fun onCues(cues: MutableList<androidx.media3.common.text.Cue>) = inner.onCues(cues)
    override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) = inner.onCues(cueGroup)
    override fun onMetadata(metadata: androidx.media3.common.Metadata) = inner.onMetadata(metadata)

    // Same identity as the listener it wraps, so removing works through
    // either one (Media3 removes by equals).
    override fun equals(other: Any?): Boolean =
        this === other || (other is NextListener && other.inner == inner)

    override fun hashCode(): Int = inner.hashCode()
}
