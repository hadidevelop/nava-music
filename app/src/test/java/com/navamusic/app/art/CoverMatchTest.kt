package com.navamusic.app.art

import com.navamusic.app.data.CoverMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Fixtures are real answers (2026-12-10) for "Sami Beigi Bala Ba Tohi".
class CoverMatchTest {
    private fun fixture(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    @Test fun itunesHasOnlyWrongSongs() {
        val c = CoverSearchJson.itunes(fixture("itunes_bala_ba_tohi.json"))
        assertEquals(2, c.size)
        // "Tohi - Ba Man Miraghsi (feat. Sami Beigi)" must not be taken.
        assertNull(CoverMatch.pick("Sami Beigi", "Bala Ba Tohi", c))
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/Music69/v4/ec/04/3d/ec043d06-396e-3f36-cd8f-22550cdd1020/859716039619_cover.jpg/600x600bb.jpg", c[0].artUrl)
    }

    @Test fun deezerFallbackFindsIt() {
        val c = CoverSearchJson.deezer(fixture("deezer_bala_ba_tohi.json"))
        val pick = CoverMatch.pick("Sami Beigi", "Bala Ba Tohi", c)!!
        assertEquals("Bala Ba Tohi", pick.title)
        assertEquals("Sami Beigi", pick.artist)
        assertEquals(true, pick.artUrl.startsWith("https://"))
    }

    @Test fun titleVariantsMatch() {
        val c = listOf(CoverMatch.Candidate("Ebi", "Shabe Eshgh (Remastered)", "u"))
        assertEquals("u", CoverMatch.pick("ebi", "Shabe Eshgh", c)?.artUrl)
        assertNull(CoverMatch.pick("Ebi", "Kish", c))
    }

    @Test fun upscale() {
        assertEquals("https://a/b/600x600bb.jpg", CoverSearchJson.upscaleItunes("https://a/b/100x100bb.jpg"))
    }
}
