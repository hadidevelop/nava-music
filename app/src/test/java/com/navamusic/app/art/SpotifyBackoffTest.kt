package com.navamusic.app.art

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Spotify's 403 ("Active premium subscription required for the owner of the
// app") and 429 leave the Spotify search alone for hours, quietly; the other
// cover sources carry on.
class SpotifyBackoffTest {
    @After fun reset() = Spotify.resetBackoff()

    @Test fun pauses() {
        assertEquals(Spotify.Backoff.FORBIDDEN_MS, Spotify.Backoff.pause(403, null))
        assertTrue(Spotify.Backoff.FORBIDDEN_MS >= 3 * 3600_000L)
        assertEquals(Spotify.Backoff.AUTH_MS, Spotify.Backoff.pause(401, null, forToken = true))
        assertEquals(0L, Spotify.Backoff.pause(401, null)) // an old token: fetched again
        assertEquals(120_000L, Spotify.Backoff.pause(429, 120))
        assertEquals(Spotify.Backoff.RATE_DEFAULT_MS, Spotify.Backoff.pause(429, null))
        assertEquals(Spotify.Backoff.MAX_MS, Spotify.Backoff.pause(429, 10L * 24 * 3600))
        assertEquals(Spotify.Backoff.SERVER_MS, Spotify.Backoff.pause(503, null))
        assertEquals(0L, Spotify.Backoff.pause(404, null))
    }

    @Test fun backedOffSourceIsLeftOut() {
        val now = 1_000_000L
        Spotify.resetBackoff()
        assertFalse(Spotify.backedOff(now))
        Spotify.backOff(Spotify.Backoff.pause(403, null), now)
        assertTrue(Spotify.backedOff(now + 3600_000L))
        assertFalse(Spotify.searchAvailable(now + 3600_000L))
        assertFalse(CoverFinder.available("spotify", now + 3600_000L))
        // Every other source is untouched.
        assertTrue(CoverFinder.available("itunes", now + 3600_000L))
        assertTrue(CoverFinder.available("spotify-link", now + 3600_000L))
        assertFalse(Spotify.backedOff(now + Spotify.Backoff.FORBIDDEN_MS + 1))
    }

    @Test fun searchWithoutCredentialsOrBackedOffAsksNothing() {
        Spotify.backOff(Spotify.Backoff.FORBIDDEN_MS)
        // Returns at once without a network call.
        assertEquals(emptyList<Any>(), Spotify.search("Morteza", "Baz Mano Kashti"))
    }
}
