package com.navamusic.app.data

import androidx.compose.runtime.Immutable
import java.util.Random

// Mixes made from the user's own library and listening, on the device.
// The same day gives the same mixes; a new day reshuffles them.
@Immutable
data class Mix(
    val id: String,
    val kind: Kind,
    // The artist or genre a mix is about; "" for the others.
    val subject: String,
    val songs: List<Song>,
) {
    enum class Kind { DAILY, ON_REPEAT, ARTIST, GENRE, FRESH, REDISCOVER }

    // Up to four distinct covers for the collage.
    val coverSongIds: List<Long>
        get() = songs.distinctBy { it.albumId }.take(4).map { it.id }
}

object Mixes {
    const val DAY_MS = 24L * 60 * 60 * 1000
    const val MIX_SIZE = 40

    fun daySeed(nowMs: Long): Long = nowMs / DAY_MS

    fun build(
        songs: List<Song>,
        stats: Map<Long, PlayStat>,
        favorites: Set<Long>,
        nowMs: Long,
        maxArtistMixes: Int = 4,
        maxGenreMixes: Int = 3,
    ): List<Mix> {
        if (songs.isEmpty()) return emptyList()
        val seed = daySeed(nowMs)
        // The whole day gives the same mixes.
        @Suppress("NAME_SHADOWING") val nowMs = seed * DAY_MS
        val out = ArrayList<Mix>()

        daily(songs, stats, favorites, seed)?.let(out::add)
        onRepeat(songs, stats)?.let(out::add)
        out += artistMixes(songs, stats, seed, maxArtistMixes)
        out += genreMixes(songs, seed, maxGenreMixes)
        fresh(songs, nowMs)?.let(out::add)
        rediscover(songs, stats, nowMs, seed)?.let(out::add)
        return out
    }

    // Favorites and most-played first, then the rest, shuffled by the day.
    fun daily(songs: List<Song>, stats: Map<Long, PlayStat>, favorites: Set<Long>, seed: Long): Mix? {
        if (songs.size < 5) return null
        val rnd = Random(seed * 31 + 7)
        val loved = songs.filter { it.id in favorites || (stats[it.id]?.playCount ?: 0) >= 2 }.shuffled(rnd)
        val rest = songs.filter { it !in loved }.shuffled(rnd)
        // About half loved, half discovery, interleaved.
        val picked = interleave(loved.take(MIX_SIZE / 2), rest).take(MIX_SIZE)
        return Mix("daily", Mix.Kind.DAILY, "", picked)
    }

    fun onRepeat(songs: List<Song>, stats: Map<Long, PlayStat>): Mix? {
        val top = songs.filter { (stats[it.id]?.playCount ?: 0) >= 2 }
            .sortedWith(compareByDescending<Song> { stats[it.id]!!.playCount }.thenByDescending { stats[it.id]!!.lastPlayedMs })
            .take(30)
        if (top.size < 3) return null
        return Mix("repeat", Mix.Kind.ON_REPEAT, "", top)
    }

    fun artistMixes(songs: List<Song>, stats: Map<Long, PlayStat>, seed: Long, max: Int): List<Mix> {
        val artists = LibraryGrouping.artists(songs).filter { !LibraryGrouping.isUnknown(it.name) && it.songs.size >= 4 }
        // Most listened artists first; with no history, the biggest ones.
        val ranked = artists.sortedWith(
            compareByDescending<Artist> { a -> a.songs.sumOf { stats[it.id]?.playCount ?: 0 } }
                .thenByDescending { it.songs.size }
                .thenBy(LibraryGrouping.byTitle) { it.name },
        )
        return ranked.take(max).map { a ->
            val rnd = Random(seed * 131 + a.name.hashCode())
            Mix("artist:${a.name}", Mix.Kind.ARTIST, a.name, a.songs.shuffled(rnd).take(MIX_SIZE))
        }
    }

    fun genreMixes(songs: List<Song>, seed: Long, max: Int): List<Mix> =
        LibraryGrouping.genres(songs)
            .filter { it.value.size >= 5 }
            .entries.sortedWith(compareByDescending<Map.Entry<String, List<Song>>> { it.value.size }.thenBy { it.key })
            .take(max)
            .map { (genre, list) ->
                val rnd = Random(seed * 17 + genre.hashCode())
                Mix("genre:$genre", Mix.Kind.GENRE, genre, list.shuffled(rnd).take(MIX_SIZE))
            }

    // Added in the last 30 days; when nothing is that new, the newest 20.
    fun fresh(songs: List<Song>, nowMs: Long): Mix? {
        if (songs.size < 5) return null
        val nowSec = nowMs / 1000
        val newest = songs.sortedByDescending { it.dateAddedSec }
        val recent = newest.filter { nowSec - it.dateAddedSec <= 30 * 24 * 3600 }
        val picked = (if (recent.size >= 3) recent else newest).take(if (recent.size >= 3) 30 else 20)
        return Mix("fresh", Mix.Kind.FRESH, "", picked)
    }

    // Played before but not in a month, or never played and in the library
    // for two months.
    fun rediscover(songs: List<Song>, stats: Map<Long, PlayStat>, nowMs: Long, seed: Long): Mix? {
        val month = 30 * DAY_MS
        val nowSec = nowMs / 1000
        val picked = songs.filter { s ->
            val st = stats[s.id]
            if (st != null && st.playCount > 0) nowMs - st.lastPlayedMs > month
            else nowSec - s.dateAddedSec > 60 * 24 * 3600
        }
        if (picked.size < 5) return null
        return Mix("rediscover", Mix.Kind.REDISCOVER, "", picked.shuffled(Random(seed * 7 + 3)).take(30))
    }

    fun <T> interleave(a: List<T>, b: List<T>): List<T> {
        val out = ArrayList<T>(a.size + b.size)
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            if (i < a.size) out += a[i]
            if (i < b.size) out += b[i]
        }
        return out
    }
}
