package com.navamusic.app.catalog

import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.TextNorm

// What Home shows from the Nava songs (the songs the owner publishes):
// a daily mix, the most played ones and the newest ones.
object NavaHome {
    data class Plays(val count: Int, val lastMs: Long)

    // Today's mix: the same all day, a new order the next day, and the same
    // artist never twice in a row when another artist is left.
    fun dailyMix(items: List<CatalogItem>, day: Long, size: Int = 20): List<CatalogItem> {
        if (items.isEmpty()) return emptyList()
        // Shuffled from a fixed base order, so a reordered catalog file does
        // not change the day's mix.
        val base = items.distinctBy { it.id }.sortedBy { it.id }
        val shuffled = base.shuffled(java.util.Random(day * 1_000_003L + 7919L))
        val left = ArrayList(shuffled)
        val out = ArrayList<CatalogItem>()
        var lastArtist: String? = null
        while (left.isNotEmpty() && out.size < size) {
            val i = left.indexOfFirst { artistKey(it) != lastArtist }.takeIf { it >= 0 } ?: 0
            val pick = left.removeAt(i)
            out += pick
            lastArtist = artistKey(pick)
        }
        return out
    }

    // Home's "most played" shelf shows at most this many songs.
    const val MOST_PLAYED_MAX = 5

    // Played most first (then played last first); with no plays at all, the
    // newest songs instead. Never more than MOST_PLAYED_MAX.
    fun mostPlayed(items: List<CatalogItem>, plays: Map<String, Plays>, size: Int = MOST_PLAYED_MAX): List<CatalogItem> {
        val size = size.coerceAtMost(MOST_PLAYED_MAX)
        val played = items.filter { (plays[it.id]?.count ?: 0) > 0 }
            .sortedWith(compareByDescending<CatalogItem> { plays.getValue(it.id).count }.thenByDescending { plays.getValue(it.id).lastMs })
        return if (played.isEmpty()) recentlyAdded(items, size) else played.take(size)
    }

    // The catalog lists songs in the order they were added.
    fun recentlyAdded(items: List<CatalogItem>, size: Int = 15): List<CatalogItem> = items.asReversed().take(size)

    // Today's number in the phone's own time zone.
    fun today(nowMs: Long = System.currentTimeMillis(), zone: java.util.TimeZone = java.util.TimeZone.getDefault()): Long =
        Math.floorDiv(nowMs + zone.getOffset(nowMs), 86_400_000L)

    private fun artistKey(i: CatalogItem) = TextNorm.searchKey(LibraryGrouping.primaryArtist(i.artist))
}
