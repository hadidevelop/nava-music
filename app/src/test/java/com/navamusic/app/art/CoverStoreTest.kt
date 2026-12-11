package com.navamusic.app.art

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// Online covers live on disk: a second lookup, also after a restart (a new
// store on the same folder), is answered from disk without any network call.
class CoverStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val url = "https://example.com/cover/kish.jpg"
    private val picture = byteArrayOf(1, 2, 3, 4)
    private var finds = 0
    private var fetches = 0
    private val find: suspend () -> CoverStore.Found = { finds++; CoverStore.Found(listOf(url), true) }
    private val fetch: (String) -> ByteArray = { fetches++; picture }

    @Test fun secondLookupHitsDiskWithoutNetwork() = runTest {
        val dir = tmp.newFolder("covers")
        val first = CoverStore(dir).resolve("id:7", 1_000, 0, find, fetch)
        assertNotNull(first.file)
        assertEquals(1, finds)
        assertEquals(1, fetches)

        // A new store on the same folder, as after an app restart.
        val again = CoverStore(dir).resolve("id:7", 2_000, 0, find, fetch)
        assertEquals(first.file, again.file)
        assertArrayEquals(picture, again.file!!.readBytes())
        assertEquals(1, finds)
        assertEquals(1, fetches)
    }

    @Test fun samePictureForAnotherTrackIsNotDownloadedAgain() = runTest {
        val store = CoverStore(tmp.newFolder("covers"))
        store.resolve("id:1", 1_000, 0, find, fetch)
        val other = store.resolve("id:2", 1_000, 0, find, fetch)
        assertNotNull(other.file)
        assertEquals(1, fetches)
    }

    @Test fun missIsRememberedUntilItsRetryTime() = runTest {
        val dir = tmp.newFolder("covers")
        var asked = 0
        val none: suspend () -> CoverStore.Found = { asked++; CoverStore.Found(emptyList(), true) }
        val r = CoverStore(dir).resolve("id:9", 1_000, 0, none, fetch)
        assertNull(r.file)
        assertEquals(1, asked)
        // Within the retry time: no network, even from a new store.
        assertNull(CoverStore(dir).resolve("id:9", 1_000 + 60_000, 0, none, fetch).file)
        assertEquals(1, asked)
        // After it: asked again.
        CoverStore(dir).resolve("id:9", 1_000 + 7 * 3600_000L, 0, none, fetch)
        assertEquals(2, asked)
        assertEquals(0, fetches)
    }
}
