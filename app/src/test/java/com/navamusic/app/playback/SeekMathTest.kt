package com.navamusic.app.playback

import androidx.media3.common.C
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// The numbers behind the seek line (1.5.1 bug: a line stuck empty or full).
class SeekMathTest {
    @Test fun durationFallsBackToTheSongsOwnLength() {
        assertEquals(291_000L, SeekMath.duration(291_000L, 290_000L))
        // A stream that does not know its length yet: the catalog's durationSec.
        assertEquals(291_000L, SeekMath.duration(C.TIME_UNSET, 291_000L))
        assertEquals(0L, SeekMath.duration(C.TIME_UNSET, null))
        assertEquals(0L, SeekMath.duration(0, 0))
    }

    @Test fun fractionIsAlwaysARealNumberInRange() {
        assertEquals(0f, SeekMath.fraction(5_000, 0), 0f)
        assertEquals(0f, SeekMath.fraction(5_000, C.TIME_UNSET), 0f)
        assertEquals(0.5f, SeekMath.fraction(50_000, 100_000), 1e-6f)
        assertEquals(1f, SeekMath.fraction(120_000, 100_000), 0f)
        assertEquals(0f, SeekMath.fraction(-3, 100_000), 0f)
        assertEquals(0f, SeekMath.fraction(C.TIME_UNSET, 100_000), 0f)
    }

    @Test fun labels() {
        // Screenshot of the bug: 4:50 and -0:00 on a 4:51 song.
        assertEquals(290_000L, SeekMath.elapsed(290_000, 291_000))
        assertEquals(1_000L, SeekMath.remaining(290_000, 291_000))
        assertEquals(291_000L, SeekMath.elapsed(300_000, 291_000))
        assertEquals(0L, SeekMath.remaining(300_000, 291_000))
        // Unknown length: no false "-0:00".
        assertNull(SeekMath.remaining(10_000, 0))
        assertEquals(10_000L, SeekMath.elapsed(10_000, 0))
    }
}
