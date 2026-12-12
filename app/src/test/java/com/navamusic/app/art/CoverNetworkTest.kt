package com.navamusic.app.art

import com.navamusic.app.art.CoverRetryPolicy.Miss
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

// Covers with and without a VPN: which sources are asked, what counts as
// "not found" (kept for hours) and what is only a network failure (asked
// again soon), and when the background fill may use the network.
class CoverNetworkTest {
    @get:Rule val tmp = TemporaryFolder()
    private val t0 = 1_000_000_000L

    @Test fun iranianAndGlobalSourcesAreAlwaysAskedTogether() {
        val all = CoverFinder.sourceNames()
        val on = CoverFinder.activeSources(all, { true }, spotifyApi = true)
        assertEquals(all, on)
        for (n in listOf("catalog", "index", "mytehranmusic.com", "upmusics.com", "melovaz.ir", "spotify", "spotify-link", "musicbrainz", "itunes", "deezer")) {
            assertTrue(n, n in on)
        }
    }

    @Test fun spotifySearchWithoutCredentialsIsNotASource() {
        val on = CoverFinder.activeSources(CoverFinder.sourceNames(), { true }, spotifyApi = false)
        assertFalse("spotify" in on)
        assertTrue("spotify-link" in on)
        assertTrue("itunes" in on && "mytehranmusic.com" in on)
    }

    @Test fun remoteConfigCanTurnGroupsOffButNotTheCatalog() {
        val on = CoverFinder.activeSources(CoverFinder.sourceNames(), { it != "wordpress" && it != "catalog" }, spotifyApi = true)
        assertTrue("catalog" in on)
        assertFalse(on.any { it in CoverSearchJson.wordpressSites })
        assertTrue("deezer" in on)
    }

    @Test fun blockPageIsNotAWordpressAnswer() {
        assertEquals("[]", CoverSearchJson.wordpressAnswer("[]"))
        assertEquals(" [{}]", CoverSearchJson.wordpressAnswer(" [{}]"))
        for (page in listOf("<html><body>Access denied</body></html>", "", "{\"code\":\"rest_no_route\"}")) {
            try {
                CoverSearchJson.wordpressAnswer(page)
                throw AssertionError("accepted: $page")
            } catch (_: IOException) {
            }
        }
    }

    @Test fun vpnChangeRetriesNotFoundOnceItIsOldEnough() {
        val m = Miss(1, t0, allAnswered = true)
        // VPN flipped 10 s after the miss: too soon, waits.
        assertFalse(CoverRetryPolicy.shouldTry(m, t0 + 60_000, 0, t0 + 10_000))
        // Two minutes on: asked again through the new route.
        assertTrue(CoverRetryPolicy.shouldTry(m, t0 + CoverRetryPolicy.ROUTE_RETRY_MIN_MS, 0, t0 + 10_000))
        // A route change before the miss does not count.
        assertFalse(CoverRetryPolicy.shouldTry(m, t0 + 3600_000L, 0, t0 - 1))
    }

    @Test fun unreachableSourcesAreAShortMissNotNotFound() = runTest {
        val store = CoverStore(tmp.newFolder("c1"))
        val r = store.resolve("id:1", t0, 0, { CoverStore.Found(emptyList(), allAnswered = false) }, { throw IOException() })
        assertNull(r.file)
        assertFalse(r.miss!!.allAnswered)
        assertEquals(30_000L, CoverRetryPolicy.delayMs(r.miss!!))
        // A network change (a VPN came on) asks again at once.
        var asked = false
        store.resolve("id:1", t0 + 1000, t0 + 500, { asked = true; CoverStore.Found(emptyList(), true) }, { ByteArray(0) })
        assertTrue(asked)
    }

    @Test fun matchesThatCouldNotBeDownloadedAreAShortMiss() = runTest {
        val store = CoverStore(tmp.newFolder("c2"))
        val r = store.resolve("id:2", t0, 0, { CoverStore.Found(listOf("https://ir.example/a.jpg"), allAnswered = true) }, { throw IOException("timeout") })
        assertNull(r.file)
        assertFalse(r.miss!!.allAnswered)
    }

    @Test fun switchingFromFailureToNotFoundStartsTheBackoffOver() = runTest {
        val store = CoverStore(tmp.newFolder("c3"))
        repeat(3) { i ->
            store.resolve("id:3", t0 + i * 3_000_000L, 0, { CoverStore.Found(emptyList(), false) }, { ByteArray(0) })
        }
        assertEquals(3, store.miss("id:3")!!.attempts)
        store.resolve("id:3", t0 + 20_000_000L, 0, { CoverStore.Found(emptyList(), true) }, { ByteArray(0) })
        val m = store.miss("id:3")!!
        assertTrue(m.allAnswered)
        assertEquals(1, m.attempts)
        assertEquals(6 * 3600_000L, CoverRetryPolicy.delayMs(m))
    }

    @Test fun backgroundFillUsesWifiEvenUnderAVpn() {
        val wifi = FillNetwork.Net(vpn = false, wifi = true, cellular = false, notMetered = true)
        val cell = FillNetwork.Net(vpn = false, wifi = false, cellular = true, notMetered = false)
        // Android reports the VPN as metered.
        val vpn = FillNetwork.Net(vpn = true, wifi = false, cellular = false, notMetered = false)
        assertTrue(FillNetwork.allowed(wifi, listOf(wifi)))
        assertFalse(FillNetwork.allowed(cell, listOf(cell)))
        assertTrue(FillNetwork.allowed(vpn, listOf(vpn, wifi)))
        assertFalse(FillNetwork.allowed(vpn, listOf(vpn, cell)))
        assertFalse(FillNetwork.allowed(null, emptyList()))
    }
}
