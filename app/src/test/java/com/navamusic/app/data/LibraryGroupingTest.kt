package com.navamusic.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryGroupingTest {
    private fun song(id: Long, title: String, artist: String, album: String, albumId: Long, track: Int = 0, path: String = "/music/$album/$title.mp3", genre: String = "", albumArtist: String = "") =
        Song(id, title, artist, album, albumId, albumArtist, 200_000, track, 2020, genre, path, id, 0, "audio/mpeg")

    private val songs = listOf(
        song(1, "Behet Ghol Midam", "Mohsen Yeganeh", "Behet Ghol Midam", 10, 1),
        song(2, "Nafas", "Mohsen Yeganeh", "Nafas", 11, 2),
        song(3, "Rage Khab", "Mohsen Yeganeh", "Nafas", 11, 1),
        song(4, "Taghdir", "Shadmehr Aghili feat. X", "Taghdir", 12),
        song(5, "Mosafer", "Shadmehr Aghili", "Taghdir", 12),
        song(6, "پاییز طلایی", "سالار عقیلی", "آلبوم", 13, path = "/sdcard/Persian/پاییز.mp3"),
        song(7, "Untitled", "<unknown>", "<unknown>", 14),
    )

    @Test fun albumsGroupAndSortByTrack() {
        val albums = LibraryGrouping.albums(songs)
        val nafas = albums.first { it.id == 11L }
        assertEquals(listOf("Rage Khab", "Nafas"), nafas.songs.map { it.title })
        assertEquals("Mohsen Yeganeh", nafas.artist)
        assertEquals(5, albums.size)
    }

    @Test fun albumArtistWins() {
        val list = listOf(song(1, "a", "X", "Comp", 1, albumArtist = "Various"), song(2, "b", "Y", "Comp", 1, albumArtist = "Various"))
        assertEquals("Various", LibraryGrouping.albums(list).single().artist)
    }

    @Test fun artistsMergeFeaturing() {
        val artists = LibraryGrouping.artists(songs)
        val shad = artists.first { it.name == "Shadmehr Aghili" }
        assertEquals(2, shad.songs.size)
        assertEquals(1, shad.albumCount)
        // Unknown artist goes last.
        assertEquals("<unknown>", artists.last().name)
    }

    @Test fun primaryArtistSeparators() {
        assertEquals("A", LibraryGrouping.primaryArtist("A & B"))
        assertEquals("A", LibraryGrouping.primaryArtist("A ft. B"))
        assertEquals("ابی", LibraryGrouping.primaryArtist("ابی و شادمهر"))
        assertEquals("Solo", LibraryGrouping.primaryArtist("Solo"))
    }

    @Test fun foldersGroupByDirectory() {
        val folders = LibraryGrouping.folders(songs)
        assertTrue(folders.any { it.path == "/sdcard/Persian" && it.name == "Persian" })
        assertEquals(2, folders.first { it.path == "/music/Nafas" }.songs.size)
    }

    @Test fun searchFoldsPersianVariants() {
        val albums = LibraryGrouping.albums(songs)
        val artists = LibraryGrouping.artists(songs)
        // Arabic yeh and kaf in the query still find Persian text.
        val r = LibraryGrouping.search("پاييز", songs, albums, artists)
        assertEquals(listOf(6L), r.songs.map { it.id })
        val r2 = LibraryGrouping.search("yeganeh naf", songs, albums, artists)
        assertEquals(setOf(2L, 3L), r2.songs.map { it.id }.toSet())
        assertTrue(LibraryGrouping.search("  ", songs, albums, artists).isEmpty)
    }

    @Test fun searchRanksPrefixFirst() {
        val list = listOf(song(1, "Love Me", "Z", "a", 1), song(2, "I Love", "Z", "a", 1), song(3, "love", "Z", "a", 1))
        val r = LibraryGrouping.search("love", list, emptyList(), emptyList())
        assertEquals(3L, r.songs.first().id)
        assertEquals(2L, r.songs.last().id)
    }

    @Test fun textNormFolds() {
        assertEquals("کتاب", TextNorm.searchKey("كتاب"))
        assertEquals("می خواهم", TextNorm.searchKey("می\u200Cخواهم"))
        assertEquals("123", TextNorm.searchKey("۱۲۳"))
        assertEquals("beatles", TextNorm.sortKey("The Beatles"))
        assertEquals("cafe", TextNorm.searchKey("Café"))
    }

    @Test fun sortByDateAdded() {
        val sorted = LibraryGrouping.sortSongs(songs, LibraryGrouping.SongSort.DATE_ADDED)
        assertEquals(7L, sorted.first().id)
    }
}
