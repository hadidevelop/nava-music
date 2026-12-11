package com.navamusic.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

// The now-playing cover swipe: right is the next song, left the previous one.
class CoverSwipeTest {
    @Test fun neighbours() {
        assertEquals(3, PlayerSheetState.neighbour(2, 5, false, 1))
        assertEquals(1, PlayerSheetState.neighbour(2, 5, false, -1))
        assertEquals(-1, PlayerSheetState.neighbour(4, 5, false, 1))
        assertEquals(-1, PlayerSheetState.neighbour(0, 5, false, -1))
        assertEquals(0, PlayerSheetState.neighbour(4, 5, true, 1))
        assertEquals(4, PlayerSheetState.neighbour(0, 5, true, -1))
        assertEquals(-1, PlayerSheetState.neighbour(0, 1, true, 1))
        assertEquals(-1, PlayerSheetState.neighbour(-1, 5, false, 1))
    }

    @Test fun direction() {
        val pitch = 600f
        assertEquals(1, PlayerSheetState.swipeDirection(250f, 0f, pitch))
        assertEquals(-1, PlayerSheetState.swipeDirection(-250f, 0f, pitch))
        // Short and slow: back to where it was.
        assertEquals(0, PlayerSheetState.swipeDirection(90f, 100f, pitch))
        // Short but a quick flick the same way.
        assertEquals(1, PlayerSheetState.swipeDirection(60f, 1500f, pitch))
        assertEquals(-1, PlayerSheetState.swipeDirection(-60f, -1500f, pitch))
        // A flick against the drag does not count.
        assertEquals(0, PlayerSheetState.swipeDirection(60f, -1500f, pitch))
    }
}
