package com.navamusic.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadIndexTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun song(id: String, title: String = id) = CatalogItem(
        id = id, title = title, artist = "Artist", album = "Album", coverUrl = "https://example.com/$id.jpg",
        audioUrl = "https://example.com/$id.mp3", durationSec = 200, year = 2024, lyricsSynced = true,
    )

    private fun put(dir: File, item: CatalogItem, at: Long?, fileTime: Long = 1_000L) {
        File(dir, DownloadIndex.safe(item.id) + ".audio").apply { writeBytes(ByteArray(10)); setLastModified(fileTime) }
        if (at != null) File(dir, DownloadIndex.safe(item.id) + ".json").writeText(DownloadIndex.toJson(item, at))
    }

    @Test fun detailsSurviveARoundTrip() {
        val item = song("ebi-kish", "Kish")
        val back = DownloadIndex.fromJson(DownloadIndex.toJson(item, 42L))!!
        assertEquals(item, back.item)
        assertEquals(42L, back.at)
    }

    @Test fun newestFirstAfterRestart() {
        val dir = tmp.newFolder("offline")
        put(dir, song("a"), 100L)
        put(dir, song("b"), 300L)
        put(dir, song("c"), 200L)
        val ids = DownloadIndex.list(dir) { null }.map { it.item.id }
        assertEquals(listOf("b", "c", "a"), ids)
    }

    @Test fun olderDownloadsAreNamedFromTheCatalog() {
        val dir = tmp.newFolder("offline")
        put(dir, song("new"), 5_000_000L)
        put(dir, song("old"), null, fileTime = 4_000_000L)
        put(dir, song("gone"), null, fileTime = 6_000_000L)
        val known = mapOf("old" to song("old"))
        val list = DownloadIndex.list(dir) { known[it] }
        assertEquals(listOf("new", "old"), list.map { it.item.id })
        assertEquals(4_000_000L, list[1].at)
    }

    @Test fun unfinishedAndBrokenFilesAreLeftOut() {
        val dir = tmp.newFolder("offline")
        File(dir, "x.part").writeBytes(ByteArray(10))
        File(dir, "y.audio").writeBytes(ByteArray(0))
        File(dir, "z.audio").writeBytes(ByteArray(10))
        File(dir, "z.json").writeText("not json")
        assertTrue(DownloadIndex.list(dir) { null }.isEmpty())
        assertNull(DownloadIndex.fromJson("{}"))
    }

    @Test fun onlyPicturesAreKeptAsCovers() {
        val jpeg = ByteArray(100).also { it[0] = 0xFF.toByte(); it[1] = 0xD8.toByte() }
        assertTrue(DownloadIndex.looksLikeImage(jpeg))
        assertFalse(DownloadIndex.looksLikeImage("<html></html>".padEnd(100).toByteArray()))
    }
}
