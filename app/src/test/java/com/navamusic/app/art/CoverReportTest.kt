package com.navamusic.app.art

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// A cover reported as wrong: its source is kept, the track shows the
// placeholder, and that source (or the same picture from another url) is
// never taken for the track again. Other tracks keep the picture.
class CoverReportTest {
    @get:Rule val tmp = TemporaryFolder()

    private val wrong = "https://example.com/wrong.jpg"
    private val mirrorOfWrong = "https://mirror.example.com/wrong-copy.jpg"
    private val right = "https://example.com/right.jpg"
    private val pictures = mapOf(wrong to byteArrayOf(1, 1, 1), mirrorOfWrong to byteArrayOf(1, 1, 1), right to byteArrayOf(2, 2, 2))
    private val fetch: (String) -> ByteArray = { pictures.getValue(it) }

    @Test fun reportedCoverIsBlockedForThatTrack() = runTest {
        val store = CoverStore(tmp.newFolder("covers"))
        val first = store.resolve("id:1", 1_000, 0, { CoverStore.Found(listOf(wrong), true) }, fetch)
        assertEquals(store.imageFor(wrong), first.file)
        store.resolve("id:2", 1_000, 0, { CoverStore.Found(listOf(wrong), true) }, fetch)

        assertEquals(wrong, store.report("id:1", 2_000))
        // Placeholder now; the record says when to look again.
        assertNull(store.cached("id:1"))
        assertTrue(wrong in store.blocked("id:1"))
        // The other track still has it, and its file is still on disk.
        assertEquals(store.imageFor(wrong), store.cached("id:2"))

        // The next lookup skips the blocked url and the same picture elsewhere.
        val again = store.resolve("id:1", 3_000_000, 0, { CoverStore.Found(listOf(wrong, mirrorOfWrong, right), true) }, fetch)
        assertEquals(store.imageFor(right), again.file)
        assertEquals(right, store.source("id:1"))
    }

    @Test fun nothingToReportWithoutAnOnlineCover() {
        val store = CoverStore(tmp.newFolder("covers"))
        assertNull(store.report("id:9", 1_000))
        assertTrue(store.blocked("id:9").isEmpty())
    }

    @Test fun trimDropsLeastRecentlyUsedFirst() {
        val store = CoverStore(tmp.newFolder("covers"))
        val urls = (1..5).map { "https://example.com/$it.jpg" }
        urls.forEachIndexed { i, u ->
            val f = store.saveImage(u, { ByteArray(1000) }, { it })
            f.setLastModified(1_000_000L + i * 10_000L)
        }
        assertEquals(5000L, store.usedBytes())
        assertEquals(0, store.trimTo(10_000))
        // Over the cap: the oldest go until nine tenths of it is left.
        assertEquals(3, store.trimTo(3000))
        assertFalse(store.imageFor(urls[0]).exists())
        assertFalse(store.imageFor(urls[2]).exists())
        assertTrue(store.imageFor(urls[3]).exists())
        assertTrue(store.imageFor(urls[4]).exists())
        store.clear()
        assertEquals(0L, store.usedBytes())
    }
}
