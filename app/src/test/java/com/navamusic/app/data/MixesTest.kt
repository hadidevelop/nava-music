package com.navamusic.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MixesTest {
    private val day = Mixes.DAY_MS
    private val now = 1_800_000_000_000L

    private fun lib(): List<Song> = (1..60L).map { i ->
        val artist = when { i <= 12 -> "Artist A"; i <= 20 -> "Artist B"; i <= 23 -> "Artist C"; else -> "Other $i" }
        Song(
            id = i, title = "Song $i", artist = artist, album = "Album ${i % 7}", albumId = i % 7, durationMs = 180_000,
            genre = if (i % 2 == 0L) "Pop" else if (i % 3 == 0L) "Jazz" else "",
            dateAddedSec = now / 1000 - i * 24 * 3600,
        )
    }

    @Test fun emptyLibraryHasNoMixes() {
        assertTrue(Mixes.build(emptyList(), emptyMap(), emptySet(), now).isEmpty())
    }

    @Test fun sameDaySameMixesNextDayDifferent() {
        val a = Mixes.build(lib(), emptyMap(), emptySet(), now)
        val b = Mixes.build(lib(), emptyMap(), emptySet(), now + 1000)
        val c = Mixes.build(lib(), emptyMap(), emptySet(), now + day)
        assertEquals(a, b)
        assertNotEquals(a.first { it.kind == Mix.Kind.DAILY }.songs, c.first { it.kind == Mix.Kind.DAILY }.songs)
    }

    @Test fun artistMixesNeedFourSongsAndRankByPlays() {
        val stats = mapOf(15L to PlayStat(15, 50, now))
        val mixes = Mixes.artistMixes(lib(), stats, 1, 4)
        assertEquals("Artist B", mixes.first().subject)
        assertTrue(mixes.none { it.subject == "Artist C" })
        assertTrue(mixes.first().songs.all { it.artist == "Artist B" })
    }

    @Test fun onRepeatNeedsHistory() {
        assertNull(Mixes.onRepeat(lib(), emptyMap()))
        val stats = (1..5L).associateWith { PlayStat(it, it.toInt() + 1, now) }
        val m = Mixes.onRepeat(lib(), stats)
        assertNotNull(m)
        assertEquals(5L, m!!.songs.first().id)
    }

    @Test fun genreMixesBiggestFirst() {
        val g = Mixes.genreMixes(lib(), 1, 3)
        assertEquals("Pop", g.first().subject)
        assertTrue(g.first().songs.all { it.genre == "Pop" })
    }

    @Test fun freshPrefersLastMonth() {
        val f = Mixes.fresh(lib(), now)!!
        assertTrue(f.songs.all { now / 1000 - it.dateAddedSec <= 30 * 24 * 3600 })
        assertEquals(1L, f.songs.first().id)
    }

    @Test fun rediscoverSkipsRecentlyPlayed() {
        val stats = mapOf(61L to PlayStat(61, 3, now), 62L to PlayStat(62, 3, now - 40 * day))
        val songs = lib() + listOf(
            Song(61, "recent", "x", "y", 99, durationMs = 1, dateAddedSec = 0),
            Song(62, "old", "x", "y", 99, durationMs = 1, dateAddedSec = 0),
        ) + (63..67L).map { Song(it, "never $it", "x", "y", 99, durationMs = 1, dateAddedSec = 0) }
        val r = Mixes.rediscover(songs, stats, now, 1)!!
        assertFalse(r.songs.any { it.id == 61L })
        assertTrue(r.songs.any { it.id == 62L })
    }

    @Test fun dailyMixHasNoDuplicatesAndIsCapped() {
        val favs = setOf(1L, 2L, 3L)
        val d = Mixes.daily(lib(), emptyMap(), favs, 3)!!
        assertEquals(d.songs.size, d.songs.distinct().size)
        assertTrue(d.songs.size <= Mixes.MIX_SIZE)
        assertTrue(d.songs.take(6).any { it.id in favs })
    }

    @Test fun coverIdsDistinctAlbums() {
        val d = Mixes.daily(lib(), emptyMap(), emptySet(), 3)!!
        assertTrue(d.coverSongIds.size <= 4)
        assertEquals(d.coverSongIds.size, d.coverSongIds.map { id -> d.songs.first { it.id == id }.albumId }.distinct().size)
    }
}
