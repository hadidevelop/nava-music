package com.navamusic.app.catalog

import com.navamusic.app.art.CoverSearchJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Every remote file (catalog, app-config, covers, songs) is asked for at its
// first address and, when that fails or times out, at the next mirror, in a
// fixed order: the build's own mirror if it has one, jsDelivr's front doors,
// then GitHub. Nothing depends on the kind of network (Wi-Fi, mobile data,
// VPN): requests follow the phone's default route.
class MirrorFallbackTest {
    private val repo = Mirrors.REPO

    @Test fun fixedOrderJsDelivrThenGitHub() {
        assertEquals(
            listOf(
                "https://cdn.jsdelivr.net/gh/$repo@main/",
                "https://fastly.jsdelivr.net/gh/$repo@main/",
                "https://gcore.jsdelivr.net/gh/$repo@main/",
                "https://testingcf.jsdelivr.net/gh/$repo@main/",
                "https://quantil.jsdelivr.net/gh/$repo@main/",
                "https://raw.githubusercontent.com/$repo/main/",
                "https://github.com/$repo/raw/main/",
            ),
            Mirrors.basesFor(null, "main"),
        )
        // The build's own mirror goes first when there is one.
        assertEquals("https://m.example/", Mirrors.basesFor("https://m.example/", "main").first())
    }

    @Test fun firstAddressThenTheNextOnFailure() {
        val urls = listOf("https://a/x", "https://b/x", "https://c/x")
        val asked = ArrayList<String>()
        val r = Mirrors.firstWorking(urls, { u -> asked += u; if (u.startsWith("https://a")) throw java.io.IOException("timeout") else "ok:$u" }) { t, _ -> t }
        assertEquals("ok:https://b/x" to "https://b/x", r)
        assertEquals(listOf("https://a/x", "https://b/x"), asked)
        // The first one answering: no other address is asked.
        asked.clear()
        Mirrors.firstWorking(urls, { u -> asked += u; "ok" }) { t, _ -> t }
        assertEquals(listOf("https://a/x"), asked)
        assertNull(Mirrors.firstWorking(urls, { throw java.io.IOException("down") }) { t: String, _ -> t })
    }

    @Test fun aCoverOnOneMirrorHasTheOthersAsFallbacks() {
        val url = "https://cdn.jsdelivr.net/gh/$repo@abc1234/catalog/media/x.jpg"
        val alts = CoverSearchJson.imageUrls(url, proxy = false)
        assertEquals(url, alts.first())
        assertEquals("https://fastly.jsdelivr.net/gh/$repo@abc1234/catalog/media/x.jpg", alts[1])
        assertEquals("https://github.com/$repo/raw/abc1234/catalog/media/x.jpg", alts.last())
        // An outside picture: itself first, the image proxy only after it.
        val other = CoverSearchJson.imageUrls("https://example.org/c.jpg", proxy = true)
        assertEquals("https://example.org/c.jpg", other.first())
        assertEquals(2, other.size)
    }
}
