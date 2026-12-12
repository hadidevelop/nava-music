package com.navamusic.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundSearchTest {
    private fun same(fa: String, en: String) {
        assertEquals("$fa / $en", SoundSearch.words(fa), SoundSearch.words(en))
    }

    @Test fun persianAndFinglishMeet() {
        same("ابی", "Ebi")
        same("محسن یگانه", "Mohsen Yeganeh")
        same("شادمهر عقیلی", "Shadmehr Aghili")
        same("گوگوش", "Googoosh")
        same("داریوش", "Dariush")
        same("هایده", "Hayedeh")
        same("تقدیر", "Taghdir")
        same("آرش", "Arash")
        same("خواننده", "Khanande")
        same("کیش", "Kish")
        same("عشق", "Eshgh")
    }

    @Test fun eitherScriptFindsTheOther() {
        assertTrue(SoundSearch.matches("ابی", "Ebi"))
        assertTrue(SoundSearch.matches("Ebi", "ابی"))
        assertTrue(SoundSearch.matches("yegane", "محسن یگانه"))
        assertTrue(SoundSearch.matches("شادمهر", "Shadmehr Aghili"))
        // Word starts are enough while typing.
        assertTrue(SoundSearch.matches("shad", "شادمهر عقیلی"))
        assertTrue(SoundSearch.matches("گوگ", "Googoosh"))
    }

    @Test fun unrelatedNamesDoNotMatch() {
        assertFalse(SoundSearch.matches("Ebi", "داریوش"))
        assertFalse(SoundSearch.matches("ابی", "Mohsen Yeganeh"))
        assertFalse(SoundSearch.matches("hayedeh", "Googoosh"))
        // A word that starts with a vowel only finds words that do too.
        assertFalse(SoundSearch.matches("Ebi", "بی تو"))
    }

    @Test fun vowelOnlyQueriesMatchNothing() {
        assertFalse(SoundSearch.matches("a", "Arash"))
        assertFalse(SoundSearch.matches("  ", "Arash"))
    }

    @Test fun librarySearchUsesIt() {
        val songs = listOf(
            Song(1, "Kish", "Ebi", "Kish", 1, durationMs = 200_000),
            Song(2, "نفس", "محسن یگانه", "نفس", 2, durationMs = 200_000),
            Song(3, "Taghdir", "Shadmehr Aghili", "Taghdir", 3, durationMs = 200_000),
        )
        val albums = LibraryGrouping.albums(songs)
        val artists = LibraryGrouping.artists(songs)
        assertEquals(listOf(1L), LibraryGrouping.search("ابی", songs, albums, artists).songs.map { it.id })
        assertEquals(listOf(2L), LibraryGrouping.search("yeganeh", songs, albums, artists).songs.map { it.id })
        assertEquals(listOf(3L), LibraryGrouping.search("تقدیر", songs, albums, artists).songs.map { it.id })
        assertEquals(listOf("Ebi"), LibraryGrouping.search("ابی", songs, albums, artists).artists.map { it.name })
    }

    @Test fun directMatchesRankBeforeSoundAlike() {
        val songs = listOf(
            Song(1, "ابی", "X", "a", 1, durationMs = 200_000),
            Song(2, "Ebi", "X", "a", 1, durationMs = 200_000),
        )
        assertEquals(listOf(2L, 1L), LibraryGrouping.search("Ebi", songs, emptyList(), emptyList()).songs.map { it.id })
    }
}
