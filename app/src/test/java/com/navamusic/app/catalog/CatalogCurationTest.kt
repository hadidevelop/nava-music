package com.navamusic.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogCurationTest {
    private val base = "https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/catalog.json"
    private val rev = "0a65c58704921fb8d5e22240b39d979dc9996da7"

    private val json = """
    {"version": 1, "serial": 12,
     "items": [
       {"id": "a1", "title": "One", "artist": "A", "audioUrl": "media/a1.mp3", "lyricsUrl": "media/a1-1.lrc", "lyricsSynced": true, "rev": "$rev", "year": 2024},
       {"id": "a2", "title": "Two", "artist": "A", "audioUrl": "media/a2.mp3", "explicit": true, "year": 99999},
       {"id": "b1", "title": "Three", "artist": "B", "audioUrl": "media/b1.mp3"}
     ],
     "hiddenItems": [{"id": "h1", "title": "Hidden", "artist": "A", "audioUrl": "media/h1.mp3"}],
     "scheduled": [{"id": "s1", "title": "Later", "artist": "A", "audioUrl": "media/s1.mp3", "publishAt": "2030-01-01T10:00+03:30"}],
     "playlists": [{"id": "p1", "title": "Mix", "items": ["a2", "b1"]}],
     "sections": [
       {"id": "today", "title": "پیشنهاد امروز", "kind": "featured", "items": ["a2"]},
       {"id": "pinned", "title": "پیشنهاد نوا", "kind": "row", "items": ["b1", "a2"]},
       {"id": "top", "title": "Top", "kind": "list", "items": ["a1", "a2"]}
     ],
     "pinned": ["b1", "a2", "h1", "b1"],
     "featured": {"songId": "a2", "artist": "A", "date": "2026-12-12"},
     "artists": [{"name": "A", "bio": "Singer", "photoUrl": "media/artist-a.jpg", "rev": "$rev"}, {"name": ""}]}
    """.trimIndent()

    @Test fun parsesCuration() {
        val c = CatalogJson.parse(json, base)
        assertEquals(listOf("a1", "a2", "b1"), c.items.map { it.id })
        assertEquals(listOf("b1", "a2"), c.pinned)
        assertEquals(CatalogFeatured("a2", "A", "2026-12-12"), c.featured)
        assertEquals(listOf("top"), c.ownSections.map { it.id })
        val a1 = c.byId.getValue("a1")
        assertEquals(2024, a1.year)
        assertTrue(a1.lyricsSynced)
        assertTrue(a1.lyricsUrl!!.contains("@$rev/catalog/media/a1-1.lrc"))
        assertNull(c.byId.getValue("a2").year)
        assertTrue(c.byId.getValue("a2").explicit)
        val artist = c.artistByName.getValue("A")
        assertEquals("Singer", artist.bio)
        assertTrue(artist.photoUrl.contains("@$rev/catalog/media/artist-a.jpg"))
        assertEquals(1, c.artists.size)
        assertEquals(listOf("a1", "a2"), c.itemsByArtist("A").map { it.id })
    }

    @Test fun featuredSongMustExist() {
        val c = CatalogJson.parse("""{"items": [{"id": "x", "title": "X", "audioUrl": "media/x.mp3"}], "featured": {"songId": "gone"}}""", base)
        assertNull(c.featured)
    }

    @Test fun withoutExplicit() {
        val c = CatalogJson.parse(json, base)
        val clean = c.withoutExplicit()
        assertEquals(listOf("a1", "b1"), clean.items.map { it.id })
        assertEquals(listOf("b1"), clean.pinned)
        assertNull(clean.featured!!.songId)
        assertEquals("A", clean.featured!!.artist)
        assertEquals(listOf("b1"), clean.playlistById.getValue("p1").itemIds)
        assertFalse(clean.sections.any { "a2" in it.itemIds })
        val none = CatalogJson.parse("""{"items": [{"id": "x", "title": "X", "audioUrl": "media/x.mp3"}]}""", base)
        assertSame(none, none.withoutExplicit())
    }
}
