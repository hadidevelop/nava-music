package com.navamusic.app.library

import com.navamusic.app.catalog.CatalogItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The heart for phone songs and Aviko Beat catalog songs (1.5.1: catalog
// songs could not be liked at all).
class LikesTest {
    @Test fun keysForBothKinds() {
        assertEquals("song:42", Likes.songKey(42))
        assertEquals("cat:morteza-baz-mano-kashti", Likes.catalogKey("morteza-baz-mano-kashti"))
        assertEquals(42L, Likes.songId("song:42"))
        assertNull(Likes.songId("cat:42"))
        assertEquals("a-b", Likes.catalogId("cat:a-b"))
        assertNull(Likes.catalogId("song:1"))
        assertEquals(setOf("song:1", "cat:x"), Likes.keys(listOf(1L), listOf("x")))
    }

    @Test fun heartFillsOnTheTapBeforeTheDatabase() {
        val saved = setOf("song:1")
        val tap = mapOf("cat:x" to true)
        assertTrue("cat:x" in Likes.shown(saved, tap))
        // Un-liking shows at once too.
        assertTrue("song:1" !in Likes.shown(saved, mapOf("song:1" to false)))
        // Once the database agrees the override goes.
        assertEquals(emptyMap<String, Boolean>(), Likes.settle(setOf("song:1", "cat:x"), tap))
        assertEquals(tap, Likes.settle(saved, tap))
    }

    @Test fun likedSongThatLeftTheCatalogStillPlays() {
        val item = CatalogItem(id = "x", title = "Baz Mano Kashti", artist = "Morteza", audioUrl = "https://h/media/x.m4a", durationSec = 291, coverUrl = "https://h/x.jpg")
        val e = Likes.entity(item, 1000)
        assertEquals(item.copy(), Likes.item(e) { null }!!.copy(album = item.album))
        val fresh = item.copy(title = "Baz Mano Kashti (new)")
        assertEquals(fresh, Likes.item(e) { fresh })
    }
}
