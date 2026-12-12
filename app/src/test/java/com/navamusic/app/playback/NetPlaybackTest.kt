package com.navamusic.app.playback

import androidx.media3.common.PlaybackException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Playback on slow networks: back-off, which errors are network errors, buffer.
class NetPlaybackTest {
    @Test fun loadRetriesBackOff() {
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 16000L, 20000L, 20000L), (1..7).map { NetPlayback.loadRetryDelayMs(it) })
    }

    @Test fun songRestartsAfterGrowingPausesThenGivesUp() {
        assertEquals(listOf(2000L, 4000L, 8000L, 16000L, 30000L, 30000L), (1..6).map { NetPlayback.retryDelayMs(it) })
        assertNull(NetPlayback.retryDelayMs(7))
    }

    @Test fun networkErrorsOnly() {
        assertTrue(NetPlayback.isNetworkError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED))
        assertTrue(NetPlayback.isNetworkError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT))
        assertTrue(NetPlayback.isNetworkError(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertFalse(NetPlayback.isNetworkError(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
        assertFalse(NetPlayback.isNetworkError(PlaybackException.ERROR_CODE_DECODING_FAILED))
        assertFalse(NetPlayback.isNetworkError(null))
    }

    @Test fun biggerBufferThanTheDefaults() {
        assertTrue(NetPlayback.MAX_BUFFER_MS > 50_000)
        assertTrue(NetPlayback.AFTER_STALL_MS > 5_000)
    }
}
