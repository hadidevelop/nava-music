package com.navamusic.app.art

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

// One cover pipeline for every screen: a catalog song's cover is found by
// the song and the cover's path in the repo, so it is downloaded once and
// then comes from disk everywhere; each song keeps its own cover.
class CatalogCoversTest {
    private val jsd = "https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/media/a.jpg"
    private val fastly = "https://fastly.jsdelivr.net/gh/hadidevelop/nava-music@main/catalog/media/a.jpg"
    private val raw = "https://raw.githubusercontent.com/hadidevelop/nava-music/main/catalog/media/a.jpg"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun dir(): File = Files.createTempDirectory("covers").toFile()

    @Test fun sameSongSameKeyWhicheverMirror() {
        val a = CatalogCovers.songKey("song-1", jsd)
        assertNotNull(a)
        assertEquals(a, CatalogCovers.songKey("song-1", fastly))
        assertEquals(a, CatalogCovers.songKey("song-1", raw))
        assertNull(CatalogCovers.songKey("song-1", ""))
    }

    @Test fun differentSongsNeverShareACover() {
        val covers = CatalogCovers(dir(), { urls -> urls.first().toByteArray() })
        // Two songs whose catalog entries even point at the same picture.
        val a = CatalogCovers.songKey("song-1", jsd)!!
        val b = CatalogCovers.songKey("song-2", jsd)!!
        val c = CatalogCovers.songKey("song-3", jsd.replace("a.jpg", "c.jpg"))!!
        assertNotEquals(a, b)
        assertNotEquals(a.id, b.id)
        assertNotEquals(covers.file(a), covers.file(b))
        assertNotEquals(covers.file(a), covers.file(c))
        assertNotEquals(covers.file(a), covers.file(CatalogCovers.urlKey(jsd)!!))
        runBlocking {
            val fa = covers.get(a, listOf(jsd), scope)!!
            val fb = covers.get(b, listOf(jsd), scope)!!
            val fc = covers.get(c, listOf("C"), scope)!!
            assertNotEquals(fa, fb)
            assertArrayEquals("C".toByteArray(), fc.readBytes())
            assertNotEquals(fa.readText(), fc.readText())
        }
    }

    @Test fun loadedOnceThenFromDiskOnEveryScreen() = runBlocking {
        val calls = AtomicInteger()
        val covers = CatalogCovers(dir(), { calls.incrementAndGet(); byteArrayOf(1, 2, 3) })
        // Daily Mix (read from one mirror)...
        val first = covers.get(CatalogCovers.songKey("song-1", jsd)!!, listOf(jsd), scope)
        // ...then New and the player, after the catalog came from another.
        val second = covers.get(CatalogCovers.songKey("song-1", raw)!!, listOf(raw), scope)
        val third = covers.cached(CatalogCovers.songKey("song-1", fastly)!!)
        assertEquals(1, calls.get())
        assertEquals(first, second)
        assertEquals(first, third)
    }

    @Test fun requestsInFlightAreDeduped() = runBlocking {
        val calls = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val covers = CatalogCovers(dir(), {
            calls.incrementAndGet()
            gate.await()
            byteArrayOf(9, 9)
        })
        val k = CatalogCovers.songKey("song-1", jsd)!!
        // Five screens ask at once while the download is still running.
        val asks = (1..5).map { async(Dispatchers.IO) { covers.get(k, listOf(jsd), scope) } }
        withTimeout(5_000) { while (covers.inFlightCount() == 0) kotlinx.coroutines.delay(5) }
        gate.complete(Unit)
        val files = asks.awaitAll()
        assertEquals(1, calls.get())
        assertTrue(files.all { it != null && it == files.first() })
        assertEquals(0, covers.inFlightCount())
    }

    @Test fun failedDownloadIsNotSaved() = runBlocking {
        val calls = AtomicInteger()
        val covers = CatalogCovers(dir(), { calls.incrementAndGet(); null })
        val k = CatalogCovers.songKey("song-1", jsd)!!
        assertNull(covers.get(k, listOf(jsd), scope))
        assertNull(covers.cached(k))
        assertNull(covers.get(k, listOf(jsd), scope))
        assertEquals(2, calls.get())
    }

    @Test fun olderSavedPictureIsAdopted() {
        val d = dir()
        val covers = CatalogCovers(File(d, "catalog"), { error("no download") })
        val old = File(d, "logo").apply { writeBytes(byteArrayOf(4, 2)) }
        val k = CatalogCovers.songKey("song-1", jsd)!!
        val f = covers.adopt(k, old)
        assertNotNull(f)
        assertEquals(f, covers.cached(k))
    }

    @Test fun trimDropsLeastRecentlyUsed() {
        val d = dir()
        val covers = CatalogCovers(d, { null })
        val keys = (1..4).map { CatalogCovers.songKey("s$it", jsd)!! }
        keys.forEachIndexed { i, k ->
            covers.file(k).writeBytes(ByteArray(1000))
            covers.file(k).setLastModified(1_000_000L + i * 10_000L)
        }
        covers.trimTo(2500)
        assertNull(covers.cached(keys[0], 0))
        assertNotNull(covers.cached(keys[3], 0))
    }
}
