package com.navamusic.app.playback

import java.util.Random

// Index arithmetic for the play queue, kept apart from the player so it is
// unit-tested. The player applies the same moves; the UI uses these to keep
// its copy of the queue in step while the user drags and swipes.
object QueueLogic {

    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (from == to || from !in list.indices || to !in list.indices) return list
        val m = list.toMutableList()
        val item = m.removeAt(from)
        m.add(to, item)
        return m
    }

    // Where the playing item ends up after moving the item at from to to.
    fun currentAfterMove(current: Int, from: Int, to: Int): Int = when {
        current == from -> to
        from < current && to >= current -> current - 1
        from > current && to <= current -> current + 1
        else -> current
    }

    // The playing index after removing removed; -1 when the playing item itself
    // went (the player then moves on to the item that took its place).
    fun currentAfterRemove(current: Int, removed: Int): Int = when {
        removed == current -> -1
        removed < current -> current - 1
        else -> current
    }

    // "Play next" goes right after what plays now; into an empty queue, first.
    fun playNextPosition(current: Int, size: Int): Int =
        if (size == 0 || current < 0) 0 else minOf(current + 1, size)

    // A shuffled order that starts with the chosen song.
    fun <T> shuffledStartingWith(list: List<T>, start: Int, seed: Long): List<T> {
        if (list.isEmpty()) return list
        val first = list.getOrNull(start) ?: list.first()
        val rest = list.toMutableList().also { it.removeAt(if (start in list.indices) start else 0) }
        rest.shuffle(Random(seed))
        return listOf(first) + rest
    }

    // Saved queue: "id,id,id|index|positionMs". Songs only; radio is not restored.
    data class Snapshot(val songIds: List<Long>, val index: Int, val positionMs: Long)

    fun encode(s: Snapshot): String =
        s.songIds.joinToString(",") + "|" + s.index + "|" + s.positionMs

    fun decode(raw: String?): Snapshot? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split('|')
        if (parts.size != 3) return null
        val ids = parts[0].split(',').mapNotNull { it.trim().toLongOrNull() }
        if (ids.isEmpty()) return null
        val index = parts[1].toIntOrNull()?.coerceIn(0, ids.size - 1) ?: 0
        val pos = parts[2].toLongOrNull()?.coerceAtLeast(0) ?: 0
        return Snapshot(ids, index, pos)
    }

    // After the library changed: keep the songs that still exist, and the
    // playing one's place when it is still there.
    fun restore(s: Snapshot, exists: (Long) -> Boolean): Snapshot? {
        val playing = s.songIds.getOrNull(s.index)
        val kept = s.songIds.filter(exists)
        if (kept.isEmpty()) return null
        val idx = if (playing != null && exists(playing)) {
            // Index of the same occurrence: count kept items before it.
            s.songIds.take(s.index).count(exists)
        } else 0
        return Snapshot(kept, idx.coerceIn(0, kept.size - 1), if (idx == 0 && playing != null && !exists(playing)) 0 else s.positionMs)
    }

    // "Next" at the end of the queue: the songs that follow the playing one
    // in its list (the catalog's order, or the library in its saved sort),
    // then from the top of that list, leaving out what is already queued.
    // Empty when the list has nothing else.
    fun <T> continuation(all: List<T>, current: T?, queued: Set<T>, max: Int = 20): List<T> {
        if (all.isEmpty() || max <= 0) return emptyList()
        val at = if (current == null) -1 else all.indexOf(current)
        val order = if (at < 0) all else all.subList(at + 1, all.size) + all.subList(0, at)
        return order.asSequence().filter { it != current && it !in queued }.distinct().take(max).toList()
    }
}
