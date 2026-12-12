package com.navamusic.app.catalog

import com.navamusic.app.net.Http
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogPagesTest {
    private val base = "https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/catalog.json"
    private val page1 = """{"items":[{"id":"a","title":"A","audioUrl":"media/a.mp3"},{"id":"b","title":"B","audioUrl":"media/b.mp3"}]}"""
    private val page2 = """{"items":[{"id":"c","title":"C","audioUrl":"media/c.mp3"}]}"""
    private val index = """{"version":1,"serial":7,"items":[],
        "pages":[{"path":"pages/${CatalogJson.sha1(page1)}.json","sha1":"${CatalogJson.sha1(page1)}"},
                 {"path":"/pages/two.json","sha1":"${CatalogJson.sha1(page2).uppercase()}"},
                 {"path":"../secret.json"},{"path":""}],
        "playlists":[{"id":"p","title":"P","items":["c","a"]}]}"""

    @Test fun readsPageRefs() {
        val refs = CatalogJson.pageRefs(index)
        assertEquals(listOf("pages/${CatalogJson.sha1(page1)}.json", "pages/two.json"), refs.map { it.path })
        assertEquals(CatalogJson.sha1(page2), refs[1].sha1)
        assertTrue(CatalogJson.pageRefs("""{"items":[]}""").isEmpty())
    }

    @Test fun mergedPagesMakeOneCatalog() {
        val c = CatalogJson.parse(CatalogJson.merge(index, listOf(page1, page2)), base)
        assertEquals(listOf("a", "b", "c"), c.items.map { it.id })
        assertEquals(7, c.serial)
        // Playlists in the index see songs from the pages.
        assertEquals(listOf("c", "a"), c.playlists.single().itemIds)
        assertEquals("https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/media/c.mp3", c.byId.getValue("c").audioUrl)
    }

    @Test fun singleFileCatalogIsUnchanged() {
        val one = """{"version":1,"serial":2,"items":[{"id":"a","title":"A","audioUrl":"media/a.mp3"}]}"""
        assertEquals(one, CatalogJson.merge(one, emptyList()))
    }

    // A mirror that answers 304 stands for the copy on disk; a newer copy
    // from another mirror still wins, and the 304 alone keeps the saved one.
    @Test fun notModifiedTakesPartInTheRace() = kotlinx.coroutines.runBlocking {
        val kept = CatalogJson.parse("""{"version":1,"serial":5,"items":[{"id":"a","title":"A","audioUrl":"media/a.mp3"}]}""", base)
        val newer = """{"version":1,"serial":6,"items":[{"id":"a","title":"A","audioUrl":"media/a.mp3"}]}"""
        fun parse(got: Http.Conditional, url: String): Catalog = if (got.notModified) kept else CatalogJson.parse(got.text!!, url)
        val r = Mirrors.raceBest<Http.Conditional, Catalog>(
            Mirrors.CATALOG_URLS, 5000, 1500,
            { url -> if (url.contains("raw.githubusercontent")) Http.Conditional(newer, "\"e6\"") else Http.Conditional(null, "\"e5\"") },
            ::parse,
        ) { a, b -> CatalogRepository.newer(a, b) }
        assertEquals(6, r!!.first.serial)
        val same = Mirrors.raceBest<Http.Conditional, Catalog>(Mirrors.CATALOG_URLS, 3000, 500, { Http.Conditional(null, "\"e5\"") }, ::parse) { a, b -> CatalogRepository.newer(a, b) }
        assertEquals(5, same!!.first.serial)
        val none = Mirrors.raceBest<Http.Conditional, Catalog>(Mirrors.CATALOG_URLS, 1000, 200, { throw java.io.IOException("down") }, ::parse) { a, b -> CatalogRepository.newer(a, b) }
        assertNull(none)
    }
}
