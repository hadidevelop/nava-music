package com.navamusic.app.playback

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

// The play button at the end of the queue starts the song again in one tap.
class PlayToggleTest {
    private class Fake(val state: Int, val playWhenReady: Boolean) {
        val calls = ArrayList<String>()
        val player: Player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, m, args ->
            when (m.name) {
                "getPlaybackState" -> state
                "getPlayWhenReady" -> playWhenReady
                "getCurrentMediaItemIndex" -> 2
                else -> {
                    calls += m.name + (args?.joinToString(",", "(", ")") ?: "")
                    null
                }
            }
        } as Player
    }

    @Test fun endedStartsOverAndPlays() {
        val f = Fake(Player.STATE_ENDED, playWhenReady = true)
        PlayToggle.apply(f.player)
        assertEquals(listOf("seekTo(2,0)", "play"), f.calls)
    }

    @Test fun idlePreparesAndPlays() {
        val f = Fake(Player.STATE_IDLE, playWhenReady = false)
        PlayToggle.apply(f.player)
        assertEquals(listOf("prepare", "play"), f.calls)
    }

    @Test fun readyToggles() {
        assertEquals(listOf("pause"), Fake(Player.STATE_READY, true).also { PlayToggle.apply(it.player) }.calls)
        assertEquals(listOf("play"), Fake(Player.STATE_READY, false).also { PlayToggle.apply(it.player) }.calls)
    }
}
