package com.navamusic.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Search shows Aviko Beat catalog songs only.
class CatalogSearchTest {
    private fun item(id: String, title: String, artist: String) = CatalogItem(id = id, title = title, artist = artist, audioUrl = "https://x/$id.mp3")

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
        assertTrue(src.contains("CatalogSearch.search("))
        for (other in listOf("vm.library", "LibraryGrouping.search", "CoverFinder", "Spotify", "SongRow(", "lib.songs")) {
            assertTrue("SearchScreen must not use $other", !src.contains(other))
        }
    }
}
