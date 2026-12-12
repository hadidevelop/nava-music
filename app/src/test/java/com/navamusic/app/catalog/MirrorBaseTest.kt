package com.navamusic.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// The optional Iranian mirror (NAVA_MIRROR_BASE): only https is taken, and
// when set it is tried before every other source, for files at main and at
// a fixed commit alike.
class MirrorBaseTest {
    @Test fun onlyHttpsIsTaken() {
        assertEquals("https://s3.example.ir/nava/", Mirrors.localBase(" https://s3.example.ir/nava "))
        assertEquals("https://s3.example.ir/nava/", Mirrors.localBase("https://s3.example.ir/nava/"))
        assertNull(Mirrors.localBase(""))
        assertNull(Mirrors.localBase("http://s3.example.ir/nava"))
        assertNull(Mirrors.localBase("https://"))
    }

    @Test fun mirrorComesFirst() {
        val local = Mirrors.localBase("https://s3.example.ir/nava")
        val main = Mirrors.basesFor(local, "main")
        assertEquals("https://s3.example.ir/nava/", main.first())
        assertEquals("https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/", main[1])
        assertEquals("https://s3.example.ir/nava/", Mirrors.basesFor(local, "0a65c58").first())
        // Without one the list starts at jsDelivr.
        assertEquals("https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@main/", Mirrors.basesFor(null, "main").first())
        assertEquals(Mirrors.basesFor(null, "main").size + 1, main.size)
    }

    // The catalog and release repos come from the build; anything that is
    // not "owner/name" falls back to the default.
    @Test fun repoNames() {
        assertEquals("hadidevelop/nava-music", Mirrors.repoOr(""))
        assertEquals("beato/catalog", Mirrors.repoOr(" beato/catalog "))
        assertEquals("hadidevelop/nava-music", Mirrors.repoOr("https://github.com/x/y"))
        assertEquals("hadidevelop/nava-music", Mirrors.REPO)
    }
}
