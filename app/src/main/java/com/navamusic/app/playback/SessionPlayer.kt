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
    // the system's media controls from this event).
    private val wrapped = HashMap<Player.Listener, Player.Listener>()

    override fun addListener(listener: Player.Listener) {
        val w = object : Player.Listener by listener {
            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) =
                listener.onAvailableCommandsChanged(withNext(availableCommands))
        }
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
