package com.navamusic.app.playback

import androidx.media3.common.Player

// The play/pause button. At the end of the queue the player keeps
// playWhenReady on, so a plain toggle paused it again after going back to
// the start and the button needed a second tap (PlayToggleTest).
object PlayToggle {
    fun apply(c: Player) {
        when (c.playbackState) {
            Player.STATE_ENDED -> {
                c.seekTo(c.currentMediaItemIndex.coerceAtLeast(0), 0)
                c.play()
            }
            Player.STATE_IDLE -> {
                c.prepare()
                c.play()
            }
            else -> if (c.playWhenReady) c.pause() else c.play()
        }
    }
}
