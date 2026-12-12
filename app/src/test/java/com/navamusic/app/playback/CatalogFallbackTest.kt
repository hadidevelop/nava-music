package com.navamusic.app.playback

import com.navamusic.app.art.CatalogCovers
import com.navamusic.app.catalog.Mirrors
import org.junit.Assert.assertEquals
import org.junit.Test

// A catalog song the player no longer has in memory is rebuilt from its
// queued item, and its cover is found under the same key Home uses.
class CatalogFallbackTest {
    private val home = "https://cdn.jsdelivr.net/gh/${Mirrors.REPO}@a5430551071ac84dbc5829d12970433bf5605be0/catalog/media/sijal-mehrad-hidden-sepehr-khalse-nakhla.jpg"
    private val other = "https://raw.githubusercontent.com/${Mirrors.REPO}/a5430551071ac84dbc5829d12970433bf5605be0/catalog/media/sijal-mehrad-hidden-sepehr-khalse-nakhla.jpg"

    @Test fun sameCoverKeyAsHomeWhicheverMirror() {
        val id = "sijal-mehrad-hidden-sepehr-khalse-nakhla"
        val item = CatalogFallback.item(id, "\u200cNakhla", "Sijal, Mehrad Hidden & Sepehr Khalse", "\u200cNakhla", other, "https://x/a.m4a")
        assertEquals("Sijal, Mehrad Hidden & Sepehr Khalse", item.artist)
        assertEquals(CatalogCovers.songKey(id, home), CatalogCovers.songKey(item.id, item.coverUrl))
    }

    @Test fun localOrMissingArtworkIsNoCatalogCover() {
        assertEquals("", CatalogFallback.item("a", "t", null, null, "file:///data/x.jpg", null).coverUrl)
        assertEquals("", CatalogFallback.item("a", null, null, null, null, null).coverUrl)
    }
}
