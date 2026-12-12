package com.navamusic.app.catalog

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Our own mirrors in the order that works on this network.
class NetResilienceTest {
    @After fun reset() = MirrorHealth.reset()

    private val names = listOf("cdn", "fastly", "gcore", "raw", "github")

    @Test fun lastWorkingFirstJustFailedLast() {
        MirrorHealth.reset(enable = true)
        assertEquals(names, MirrorHealth.order(names, 0))
        MirrorHealth.ok("gcore")
        MirrorHealth.failed("cdn", now = 1_000)
        assertEquals(listOf("gcore", "fastly", "raw", "github", "cdn"), MirrorHealth.order(names, 2_000))
        // A few minutes later the failed one is back in its place.
        assertEquals(listOf("gcore", "cdn", "fastly", "raw", "github"), MirrorHealth.order(names, 1_000 + MirrorHealth.FAILED_FOR_MS + 1))
        MirrorHealth.networkChanged()
        assertEquals(names, MirrorHealth.order(names, 3_000))
    }

    @Test fun offInTests() {
        MirrorHealth.reset(enable = false)
        MirrorHealth.ok("raw")
        assertEquals(names, MirrorHealth.order(names, 0))
    }

    @Test fun mirrorNames() {
        assertEquals("gcore", MirrorHealth.nameOf("https://gcore.jsdelivr.net/gh/o/r@main/catalog/catalog.json"))
        assertEquals("raw", MirrorHealth.nameOf("https://raw.githubusercontent.com/o/r/main/x"))
        assertEquals("github", MirrorHealth.nameOf("https://github.com/o/r/raw/main/x"))
        assertEquals("local", MirrorHealth.nameOf("https://m.example/x", "https://m.example/"))
        assertNull(MirrorHealth.nameOf("https://api.deezer.com/search"))
    }
}
