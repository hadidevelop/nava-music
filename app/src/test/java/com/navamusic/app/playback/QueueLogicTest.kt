package com.navamusic.app.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueLogicTest {
    @Test fun moveList() {
        assertEquals(listOf("b", "c", "a", "d"), QueueLogic.move(listOf("a", "b", "c", "d"), 0, 2))
        assertEquals(listOf("d", "a", "b", "c"), QueueLogic.move(listOf("a", "b", "c", "d"), 3, 0))
        assertEquals(listOf("a"), QueueLogic.move(listOf("a"), 0, 5))
    }

    @Test fun currentFollowsMoves() {
        // Moving the playing item itself.
        assertEquals(3, QueueLogic.currentAfterMove(1, 1, 3))
        // An item from before the current moved after it.
        assertEquals(1, QueueLogic.currentAfterMove(2, 0, 4))
        // An item from after moved before it.
        assertEquals(3, QueueLogic.currentAfterMove(2, 4, 0))
        // Unrelated move.
        assertEquals(2, QueueLogic.currentAfterMove(2, 3, 5))
    }

    @Test fun currentMatchesActualMove() {
        val list = (0 until 6).toList()
        for (cur in list) for (from in list) for (to in list) {
            val moved = QueueLogic.move(list, from, to)
            assertEquals("cur=$cur from=$from to=$to", moved.indexOf(cur), QueueLogic.currentAfterMove(cur, from, to))
        }
    }

    @Test fun currentAfterRemove() {
        assertEquals(-1, QueueLogic.currentAfterRemove(2, 2))
        assertEquals(1, QueueLogic.currentAfterRemove(2, 0))
        assertEquals(2, QueueLogic.currentAfterRemove(2, 5))
    }

    @Test fun playNext() {
        assertEquals(0, QueueLogic.playNextPosition(-1, 0))
        assertEquals(3, QueueLogic.playNextPosition(2, 10))
        assertEquals(5, QueueLogic.playNextPosition(4, 5))
    }

    @Test fun shuffleKeepsChosenFirstAndAllItems() {
        val list = (1..30).toList()
        val s = QueueLogic.shuffledStartingWith(list, 7, 42)
        assertEquals(8, s.first())
        assertEquals(list.toSet(), s.toSet())
        assertEquals(list.size, s.size)
        assertEquals(s, QueueLogic.shuffledStartingWith(list, 7, 42))
    }

    @Test fun snapshotRoundTrip() {
        val s = QueueLogic.Snapshot(listOf(5, 9, 2), 1, 12_345)
        assertEquals(s, QueueLogic.decode(QueueLogic.encode(s)))
        assertNull(QueueLogic.decode("garbage"))
        assertNull(QueueLogic.decode(""))
        assertEquals(2, QueueLogic.decode("1,2,3|9|0")!!.index)
    }

    @Test fun restoreDropsMissingSongs() {
        val s = QueueLogic.Snapshot(listOf(1, 2, 3, 4), 2, 5000)
        val r = QueueLogic.restore(s) { it != 1L }!!
        assertEquals(listOf(2L, 3L, 4L), r.songIds)
        assertEquals(1, r.index)
        assertEquals(5000, r.positionMs)
        // The playing song itself is gone: start at the top.
        val r2 = QueueLogic.restore(s) { it != 3L }!!
        assertEquals(0, r2.index)
        assertEquals(0, r2.positionMs)
        assertNull(QueueLogic.restore(s) { false })
    }
}
