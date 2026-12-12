package com.navamusic.app.playback

import org.junit.Assert.assertEquals
import org.junit.Test

// Next stays in the notification with one song queued or on the last song,
// and goes on with the rest of that song's list; the notification cover is
// kept small.
class SessionNextTest {
    @Test fun continuationFollowsTheListThenWraps() {
        val all = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("d", "e", "a", "b"), QueueLogic.continuation(all, "c", setOf("c")))
        // Already queued songs are not added twice.
        assertEquals(listOf("d", "a"), QueueLogic.continuation(all, "c", setOf("b", "c", "e")))
        assertEquals(listOf("d"), QueueLogic.continuation(all, "c", emptySet(), max = 1))
        // A song that left the list: from the top.
        assertEquals(listOf("a", "b"), QueueLogic.continuation(listOf("a", "b"), "z", setOf("z")))
        // Nothing else in the list: empty (the queue starts over instead).
        assertEquals(emptyList<String>(), QueueLogic.continuation(listOf("a"), "a", setOf("a")))
    }

    @Test fun notificationCoverIsAtMost512() {
        assertEquals(512 to 512, NotificationArt.target(1000, 1000))
        assertEquals(512 to 256, NotificationArt.target(2000, 1000))
        assertEquals(300 to 300, NotificationArt.target(300, 300))
        assertEquals(0 to 0, NotificationArt.target(0, 10))
    }
}
