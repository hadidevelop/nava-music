package com.navamusic.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Search shows Aviko Beat catalog songs only.
class CatalogSearchTest {

    private val catalog = Catalog(
        1, "", listOf(
            item("a", "Gole Sang", "Anoushirvan Rohani"),
            item("b", "گل سنگ", "انوشیروان روحانی"),
            item("c", "Baroon", "Ebi"),
        ),
    )

    @Test fun findsOnlyCatalogItems() {
        // The Persian spelling sounds the same, so it comes second.
        val r = CatalogSearch.search("gole sang", catalog)
        assertEquals(listOf("a", "b"), r.map { it.id })
    }

    @Test fun soundAlikeAcrossScripts() {
        // «ابی» finds "Ebi" (SoundSearch), still inside the catalog.
        assertEquals(listOf("c"), CatalogSearch.search("ابی", catalog).map { it.id })
    }

    @Test fun noCatalogMeansNoResults() {
        assertTrue(CatalogSearch.search("baroon", null).isEmpty())
        assertTrue(CatalogSearch.search("  ", catalog).isEmpty())
    }

    @Test fun resultsAreAlwaysCatalogEntries() {
        val ids = catalog.items.map { it.id }.toSet()
        for (q in listOf("a", "گل", "rohani", "ebi")) {
            assertTrue(CatalogSearch.search(q, catalog).all { it.id in ids && catalog.byId[it.id] === it })
        }
    }

    // The search page has no other source: it reads CatalogSearch and
    // nothing from the phone library or the online lookups.
    @Test fun searchScreenUsesNoOtherSource() {
        val f = listOf(java.io.File("src/main/java"), java.io.File("app/src/main/java")).first { it.isDirectory }
            .resolve("com/navamusic/app/ui/SearchScreen.kt")
        val src = f.readText()
        assertTrue(src.contains("CatalogSearch.find(") || src.contains("CatalogSearch.search("))
        for (other in listOf("vm.library", "LibraryGrouping.search", "CoverFinder", "Spotify", "SongRow(", "lib.songs")) {
            assertTrue("SearchScreen must not use $other", !src.contains(other))
        }
    }

    // ---- 1.5.2: better matching and ranking ----

    private fun item(id: String, title: String, artist: String, album: String = "", tags: List<String> = emptyList()) =
        CatalogItem(id = id, title = title, artist = artist, album = album, audioUrl = "https://x/$id.mp3", tags = tags)

    private val live = Catalog(
        1, "", listOf(
            item("kashti", "Baz Mano Kashti", "Morteza", album = "Gol Agha"),
            item("bashe", "Bashe Boro", "Hoomaan"),
            item("fa", "باز منو کشتی", "مرتضی"),
            item("yeki", "یکی دیگه", "Hoomaan", tags = listOf("میکس رانندگی")),
            item("baran", "Baran", "Ebi"),
            item("baz", "Baz", "Shadmehr Aghili"),
            item("baz2", "Bazam Baz", "Shadmehr Aghili"),
        ),
    )

    private fun ids(q: String) = CatalogSearch.search(q, live).map { it.id }

    @Test fun normalization() {
        assertEquals(CatalogSearch.normalize("يكي ديگه"), CatalogSearch.normalize("یکی دیگه"))
        assertEquals("می خواهم", CatalogSearch.normalize("می\u200Cخواهم"))
        assertEquals("باز", CatalogSearch.normalize("بَاز"))
        assertEquals("track 12", CatalogSearch.normalize("Track ۱۲!"))
        assertEquals("track 12", CatalogSearch.normalize("track ١٢"))
        assertEquals("rock n roll", CatalogSearch.normalize("Rock 'n' Roll"))
        assertEquals("cafe", CatalogSearch.normalize("Café"))
    }

    @Test fun persianFindsFinglishAndBack() {
        // «مرتضی» finds Morteza, "baz mano" finds «باز منو».
        assertTrue("kashti" in ids("مرتضی"))
        assertTrue("fa" in ids("baz mano"))
        assertTrue("kashti" in ids("باز منو کشتی"))
        assertTrue("fa" in ids("morteza"))
    }

    @Test fun ranking() {
        // Exact title first, then a title that starts with it, then words.
        val r = CatalogSearch.find("baz", live).songs
        assertEquals("baz", r[0].item.id)
        assertEquals(CatalogSearch.Tier.EXACT, r[0].tier)
        // Then titles that start with it.
        assertEquals(setOf("baz2", "kashti"), r.subList(1, 3).map { it.item.id }.toSet())
        assertTrue(r.subList(1, 3).all { it.tier == CatalogSearch.Tier.PREFIX })
        // The Persian spelling sounds the same and comes after.
        assertTrue(r.indexOfFirst { it.item.id == "fa" } > 2)
        // Fuzzy after everything that matched properly.
        val tiers = r.map { it.tier }
        assertEquals(tiers.sorted(), tiers)
    }

    @Test fun typos() {
        assertTrue("kashti" in ids("mortza"))
        assertTrue("kashti" in ids("kahsti"))
        assertTrue("bashe" in ids("Hooman"))
        assertEquals(CatalogSearch.Tier.FUZZY, CatalogSearch.find("kahsti", live).songs.first { it.item.id == "kashti" }.tier)
        // A dropped vowel still sounds the same.
        assertTrue(CatalogSearch.find("mortza", live).songs.first { it.item.id == "kashti" }.tier >= CatalogSearch.Tier.SOUND)
        // Short words are not guessed at.
        assertTrue("baran" !in ids("bar x"))
    }

    @Test fun albumAndTags() {
        assertEquals("kashti", ids("gol agha").first())
        assertTrue("yeki" in ids("رانندگی"))
    }

    @Test fun artistsGrouped() {
        val r = CatalogSearch.find("hoomaan", live)
        assertEquals(listOf("Hoomaan"), r.artists.map { it.name })
        assertEquals(setOf("bashe", "yeki"), r.artists[0].songs.map { it.id }.toSet())
        val s = CatalogSearch.find("shadmehr", live)
        assertEquals(1, s.artists.size)
        assertEquals(2, s.artists[0].songs.size)
        // A title word does not make an artist.
        assertTrue(CatalogSearch.find("boro", live).artists.isEmpty())
    }

    @Test fun highlightsPointAtTheOriginalText() {
        val h = CatalogSearch.find("mano", live).songs.first { it.item.id == "kashti" }
        val t = h.item.title
        assertEquals("Mano", h.titleMarks.single().let { t.substring(it.first, it.last + 1) })
        val p = CatalogSearch.find("کشتی", live).songs.first { it.item.id == "fa" }
        assertEquals("کشتی", p.titleMarks.single().let { p.item.title.substring(it.first, it.last + 1) })
        // A prefix marks only what was typed.
        val pre = CatalogSearch.find("kash", live).songs.first { it.item.id == "kashti" }
        assertEquals("Kash", pre.titleMarks.single().let { pre.item.title.substring(it.first, it.last + 1) })
    }

    @Test fun editDistance() {
        assertEquals(0, CatalogSearch.distance("abc", "abc", 2))
        assertEquals(1, CatalogSearch.distance("kashti", "kahsti", 2))
        assertEquals(1, CatalogSearch.distance("mortza", "morteza", 2))
        assertEquals(3, CatalogSearch.distance("a", "abcd", 2))
    }

    @Test fun bigCatalogIsFast() {
        val many = Catalog(1, "", (0 until 5000).map { item("i$it", "Song number $it", "Artist ${it % 300}") })
        CatalogSearch.find("warm", many)
        val t0 = System.nanoTime()
        for (q in listOf("song", "artist 12", "sogn nmber", "آهنگ")) CatalogSearch.find(q, many)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("4 searches over 5000 songs took $ms ms", ms < 4000)
    }
}
