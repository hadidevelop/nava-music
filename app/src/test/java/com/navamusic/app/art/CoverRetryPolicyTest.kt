package com.navamusic.app.art

import com.navamusic.app.art.CoverRetryPolicy.Miss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverRetryPolicyTest {
    private val t0 = 1_000_000_000L

    @Test fun firstTimeAlwaysTries() = assertTrue(CoverRetryPolicy.shouldTry(null, t0, 0))

    @Test fun unreachableRetriesSoonWithBackoff() {
        val m1 = Miss(1, t0, allAnswered = false)
        assertFalse(CoverRetryPolicy.shouldTry(m1, t0 + 10_000, 0))
        assertTrue(CoverRetryPolicy.shouldTry(m1, t0 + 31_000, 0))
        val m3 = Miss(3, t0, allAnswered = false)
        assertFalse(CoverRetryPolicy.shouldTry(m3, t0 + 5 * 60_000, 0))
        assertTrue(CoverRetryPolicy.shouldTry(m3, t0 + 11 * 60_000, 0))
        // Never more than two hours apart, however many failures.
        assertEquals(2 * 3600_000L, CoverRetryPolicy.delayMs(Miss(40, t0, false)))
    }

    @Test fun networkChangeRetriesAFailureAtOnce() {
        val m = Miss(5, t0, allAnswered = false)
        assertFalse(CoverRetryPolicy.shouldTry(m, t0 + 1000, t0 - 1))
        // A VPN came on after the failed try.
        assertTrue(CoverRetryPolicy.shouldTry(m, t0 + 1000, t0 + 500))
    }

    @Test fun notFoundWaitsLongerButNotForever() {
        val m = Miss(1, t0, allAnswered = true)
        assertFalse(CoverRetryPolicy.shouldTry(m, t0 + 3600_000L, t0 + 10))
        assertTrue(CoverRetryPolicy.shouldTry(m, t0 + 7 * 3600_000L, 0))
        assertEquals(7 * 24 * 3600_000L, CoverRetryPolicy.delayMs(Miss(9, t0, true)))
    }

    @Test fun encodeDecode() {
        val m = Miss(3, 123456789L, true)
        assertEquals(m, CoverRetryPolicy.decode(CoverRetryPolicy.encode(m)))
        assertEquals(null, CoverRetryPolicy.decode("garbage"))
        assertEquals(null, CoverRetryPolicy.decode(""))
    }
}
