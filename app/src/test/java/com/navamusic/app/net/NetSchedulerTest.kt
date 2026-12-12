package com.navamusic.app.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

// The download gate for slow networks: the playing song first, then covers
// on screen (two at a time), then the next song, one at a time.
@OptIn(ExperimentalCoroutinesApi::class)
class NetSchedulerTest {
    @Test fun atMostTwoCoversAtATime() = runTest {
        val s = NetScheduler()
        val release = CompletableDeferred<Unit>()
        val started = ArrayList<Int>()
        repeat(5) { i -> launch { s.run(NetPriority.COVER) { started += i; release.await() } } }
        runCurrent()
        assertEquals(listOf(0, 1), started)
        assertEquals(2, s.running(NetPriority.COVER))
        assertEquals(3, s.waitingCount())
        release.complete(Unit)
        runCurrent()
        assertEquals(listOf(0, 1, 2, 3, 4), started)
    }

    @Test fun audioNeverWaitsForCovers() = runTest {
        val s = NetScheduler()
        val hold = CompletableDeferred<Unit>()
        val order = ArrayList<String>()
        repeat(2) { launch { s.run(NetPriority.COVER) { order += "cover"; hold.await() } } }
        runCurrent()
        launch { s.run(NetPriority.AUDIO) { order += "audio" } }
        runCurrent()
        assertEquals(listOf("cover", "cover", "audio"), order)
        hold.complete(Unit)
    }

    @Test fun prefetchWaitsUntilEverythingElseIsDone() = runTest {
        val s = NetScheduler()
        val hold = CompletableDeferred<Unit>()
        val order = ArrayList<String>()
        launch { s.run(NetPriority.COVER) { order += "cover1"; hold.await() } }
        runCurrent()
        launch { s.run(NetPriority.PREFETCH) { order += "next song" } }
        launch { s.run(NetPriority.COVER) { order += "cover2" } }
        runCurrent()
        // cover2 asked after the prefetch but goes first.
        assertEquals(listOf("cover1", "cover2"), order)
        hold.complete(Unit)
        runCurrent()
        assertEquals(listOf("cover1", "cover2", "next song"), order)
    }

    @Test fun onlyOnePrefetchAtATime() = runTest {
        val s = NetScheduler()
        val hold = CompletableDeferred<Unit>()
        val order = ArrayList<Int>()
        repeat(3) { i -> launch { s.run(NetPriority.PREFETCH) { order += i; hold.await() } } }
        runCurrent()
        assertEquals(listOf(0), order)
        hold.complete(Unit)
        runCurrent()
        assertEquals(listOf(0, 1, 2), order)
    }

    @Test fun bufferingSongHoldsCoversThenLetsOneThrough() = runTest {
        val s = NetScheduler(coverHoldMs = 6_000)
        s.setAudioBusy(true)
        val order = ArrayList<String>()
        val hold = CompletableDeferred<Unit>()
        launch { s.run(NetPriority.COVER) { order += "a"; hold.await() } }
        launch { s.run(NetPriority.COVER) { order += "b"; hold.await() } }
        launch { s.run(NetPriority.PREFETCH) { order += "next" } }
        runCurrent()
        assertEquals(emptyList<String>(), order)
        advanceTimeBy(6_001)
        runCurrent()
        // Waited their time: one at a time while the song still buffers.
        assertEquals(listOf("a"), order)
        // The song plays: the rest go, the prefetch last.
        s.setAudioBusy(false)
        runCurrent()
        assertEquals(listOf("a", "b"), order)
        hold.complete(Unit)
        runCurrent()
        assertEquals(listOf("a", "b", "next"), order)
    }

    @Test fun coverThatLeftTheScreenLeavesTheQueue() = runTest {
        val s = NetScheduler()
        val hold = CompletableDeferred<Unit>()
        val order = ArrayList<String>()
        repeat(2) { launch { s.run(NetPriority.COVER) { hold.await() } } }
        val offScreen = launch { s.run(NetPriority.COVER) { order += "off" } }
        launch { s.run(NetPriority.COVER) { order += "on" } }
        runCurrent()
        offScreen.cancel()
        runCurrent()
        assertEquals(1, s.waitingCount())
        hold.complete(Unit)
        runCurrent()
        assertEquals(listOf("on"), order)
        assertEquals(0, s.running(NetPriority.COVER))
    }
}
