package com.navamusic.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class CatalogTest {
    private val json = """
    {"version": 1, "updated": "2026-12-01",
     "items": [
       {"id": "a1", "title": "شب", "artist": "آوا", "album": "x", "coverUrl": "media/a1.jpg", "audioUrl": "media/a1.mp3", "durationSec": 201, "genre": "Pop"},
       {"id": "a2", "title": "Rain", "artist": "Lumen", "coverUrl": "https://github.com/hadidevelop/nava-music/releases/download/catalog/a2.jpg",
        "audioUrl": "https://github.com/hadidevelop/nava-music/releases/download/catalog/a2.mp3", "lyricsUrl": "media/a2.lrc"},
       {"id": "", "title": "no id", "audioUrl": "x.mp3"},
       {"id": "a3", "title": "no audio"},
       {"id": "a1", "title": "duplicate", "audioUrl": "dup.mp3"}
     ],
     "playlists": [{"id": "p1", "title": "شبانه", "titleEn": "Night", "items": ["a1", "zz", "a2"]}, {"id": "p2", "title": "empty", "items": ["zz"]}],
     "sections": [
       {"id": "f", "title": "ویژه", "kind": "featured", "items": ["a2", "a1", "missing"]},
       {"id": "pl", "title": "پلی‌لیست‌ها", "kind": "playlists", "playlists": ["p1", "p2"]},
       {"id": "dead", "title": "nothing", "items": ["missing"]}
     ]}
    """.trimIndent()

    private val base = "https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/catalog.json"

    @Test fun parsesAndCleans() {
        val c = CatalogJson.parse(json, base)
        assertEquals(listOf("a1", "a2"), c.items.map { it.id })
        val a1 = c.byId.getValue("a1")
        assertEquals("https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/media/a1.mp3", a1.audioUrl)
        assertEquals("https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/media/a1.jpg", a1.coverUrl)
        assertEquals(201, a1.durationSec)
        assertEquals("https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/media/a2.lrc", c.byId.getValue("a2").lyricsUrl)
        assertEquals(listOf("p1"), c.playlists.map { it.id })
        assertEquals(listOf("a1", "a2"), c.playlists[0].itemIds)
        assertEquals(listOf("f", "pl"), c.sections.map { it.id })
        assertEquals(listOf("a2", "a1"), c.sections[0].itemIds)
        assertEquals(listOf("p1"), c.sections[1].playlistIds)
    }

    @Test fun relativeUrlsFollowTheMirrorThatWorked() {
        val raw = "https://raw.githubusercontent.com/hadidevelop/nava-music/main/catalog/catalog.json"
        val c = CatalogJson.parse(json, raw)
        assertEquals("https://raw.githubusercontent.com/hadidevelop/nava-music/main/catalog/media/a1.mp3", c.byId.getValue("a1").audioUrl)
    }

    @Test fun shippedCatalogIsEmptyAndValid() {
        val f = listOf(File("../catalog/catalog.json"), File("catalog/catalog.json")).first { it.exists() }
        val c = CatalogJson.parse(f.readText())
        assertTrue(c.isEmpty)
        val idx = listOf(File("../catalog/covers-index.json"), File("catalog/covers-index.json")).first { it.exists() }
        assertTrue(com.navamusic.app.art.CoverSearchJson.coverIndex(idx.readText()).isEmpty())
    }

    @Test fun mirrorFallback() {
        val tried = ArrayList<String>()
        val r = Mirrors.firstWorking(Mirrors.CATALOG_URLS, { url ->
            tried += url
            if (url.contains("jsdelivr")) throw IOException("filtered")
            json
        }) { t, u -> CatalogJson.parse(t, u) }!!
        assertEquals(4, tried.size)
        assertTrue(r.second.startsWith("https://raw.githubusercontent.com/"))
        assertEquals(2, r.first.items.size)
        // Garbage from a captive portal counts as a failure too.
        val none = Mirrors.firstWorking(Mirrors.CATALOG_URLS, { "<html>login</html>" }) { t, u -> CatalogJson.parse(t, u) }
        assertNull(none)
    }

    @Test fun alternatives() {
        val jsd = "https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/media/a1.mp3"
        val alts = Mirrors.alternatives(jsd)
        assertEquals(5, alts.size)
        assertEquals(jsd, alts[0])
        assertTrue(alts.any { it == "https://gcore.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/media/a1.mp3" })
        assertTrue(alts.any { it == "https://raw.githubusercontent.com/hadidevelop/nava-music/main/catalog/media/a1.mp3" })
        assertEquals(listOf("https://example.com/x.mp3"), Mirrors.alternatives("https://example.com/x.mp3"))
    }

    // A mirror that hangs does not hold the answer: the race takes the first
    // mirror that answers well.
    @Test fun raceSkipsHangingMirror() = kotlinx.coroutines.runBlocking {
        val t0 = System.currentTimeMillis()
        val r = Mirrors.race(Mirrors.CATALOG_URLS, 5000, { url ->
            if (url.contains("cdn.jsdelivr")) { Thread.sleep(4000); throw IOException("timeout") }
            if (url.contains("gcore")) "<html>login</html>" else json
        }) { t, u -> CatalogJson.parse(t, u) }
        assertTrue(r != null)
        assertTrue(r!!.second.contains("fastly") || r.second.contains("raw.githubusercontent") || r.second.contains("github.com"))
        assertTrue(System.currentTimeMillis() - t0 < 3000)
        val none = Mirrors.race(Mirrors.CATALOG_URLS, 2000, { throw IOException("down") }) { t, u -> CatalogJson.parse(t, u) }
        assertNull(none)
    }
}
