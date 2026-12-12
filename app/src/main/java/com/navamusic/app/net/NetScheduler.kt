package com.navamusic.app.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// What the app downloads, most important first.
enum class NetPriority {
    // The song the user just started: never waits for anything else.
    AUDIO,
    // Covers of what is on screen (small, list-sized first).
    COVER,
    // The next song in the queue, read ahead into the cache, one at a time.
    PREFETCH,
}

// One gate for the app's downloads, so a slow or unstable connection is not
// split between everything at once (1.5.2). Rules:
//  - at most maxAudio AUDIO, maxCovers COVER and maxPrefetch PREFETCH jobs
//    run at the same time;
//  - waiting jobs start by priority, then in the order they asked;
//  - while the playing song is buffering (audioBusy), covers wait (at most
//    coverHoldMs each, then one at a time) and prefetch waits completely;
//  - prefetch also waits while any cover is running or waiting;
//  - a job cancelled while waiting (a cover that scrolled off screen) just
//    leaves the queue.
// Plain coroutines, no Android: NetSchedulerTest drives it on virtual time.
class NetScheduler(
    private val maxAudio: Int = 1,
    private val maxCovers: Int = 2,
    private val maxPrefetch: Int = 1,
    private val coverHoldMs: Long = 6_000,
) {
    private class Waiter(val p: NetPriority, val seq: Long, val gate: CompletableDeferred<Unit>, var held: Boolean = false)

    private val lock = Any()
    private val waiting = ArrayList<Waiter>()
    private val running = IntArray(NetPriority.entries.size)
    private var seq = 0L
    private var busy = false

    private val busyState = MutableStateFlow(false)
    // True while the playing song is buffering from the network.
    val audioBusy: StateFlow<Boolean> = busyState.asStateFlow()

    fun setAudioBusy(value: Boolean) {
        synchronized(lock) {
            busy = value
            busyState.value = value
            dispatch()
        }
    }

    fun running(p: NetPriority): Int = synchronized(lock) { running[p.ordinal] }
    fun waitingCount(): Int = synchronized(lock) { waiting.size }

    suspend fun <T> run(p: NetPriority, block: suspend () -> T): T {
        acquire(p)
        try {
            return block()
        } finally {
            release(p)
        }
    }

    private suspend fun acquire(p: NetPriority) {
        val w = synchronized(lock) {
            val w = Waiter(p, seq++, CompletableDeferred())
            waiting += w
            dispatch()
            w
        }
        try {
            if (p == NetPriority.COVER) {
                // A cover held back by a buffering song waits only so long.
                if (withTimeoutOrNull(coverHoldMs) { w.gate.await() } == null) {
                    synchronized(lock) {
                        if (!w.gate.isCompleted) { w.held = true; dispatch() }
                    }
                    w.gate.await()
                }
            } else {
                w.gate.await()
            }
        } catch (e: CancellationException) {
            synchronized(lock) {
                if (!waiting.remove(w)) {
                    // Started just as it was cancelled: give the slot back.
                    running[p.ordinal]--
                    dispatch()
                }
            }
            throw e
        }
    }

    private fun release(p: NetPriority) {
        synchronized(lock) {
            running[p.ordinal]--
            dispatch()
        }
    }

    private fun allowed(w: Waiter): Boolean {
        val r = running
        return when (w.p) {
            NetPriority.AUDIO -> r[NetPriority.AUDIO.ordinal] < maxAudio
            NetPriority.COVER -> when {
                !busy -> r[NetPriority.COVER.ordinal] < maxCovers
                // Buffering: only covers that waited their time, one at a time.
                w.held -> r[NetPriority.COVER.ordinal] < 1
                else -> false
            }
            NetPriority.PREFETCH -> !busy &&
                r[NetPriority.AUDIO.ordinal] == 0 &&
                r[NetPriority.COVER.ordinal] == 0 &&
                waiting.none { it.p != NetPriority.PREFETCH } &&
                r[NetPriority.PREFETCH.ordinal] < maxPrefetch
        }
    }

    // Starts every waiting job the rules allow, best first. Called with lock held.
    private fun dispatch() {
        var started = true
        while (started) {
            started = false
            val next = waiting.sortedWith(compareBy<Waiter>({ it.p.ordinal }, { it.seq })).firstOrNull { allowed(it) } ?: break
            waiting.remove(next)
            running[next.p.ordinal]++
            next.gate.complete(Unit)
            started = true
        }
    }
}

// The app's one scheduler.
object Net {
    val scheduler = NetScheduler()
}
