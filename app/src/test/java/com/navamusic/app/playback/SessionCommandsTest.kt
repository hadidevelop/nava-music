package com.navamusic.app.playback

import androidx.media3.common.Player
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Player.Commands needs Android classes (Robolectric).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SessionCommandsTest {
    @Test fun nextIsAlwaysAvailable() {
        val c = SessionPlayer.withNext(Player.Commands.Builder().add(Player.COMMAND_PLAY_PAUSE).build())
        assertTrue(c.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(c.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertTrue(c.contains(Player.COMMAND_PLAY_PAUSE))
    }
}
