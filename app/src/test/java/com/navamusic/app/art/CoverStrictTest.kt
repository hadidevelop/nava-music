package com.navamusic.app.art

import com.navamusic.app.data.CoverMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// A wrong cover is worse than none: everything that is not this exact song
// must be turned down, however close it looks.
class CoverStrictTest {
    private fun c(artist: String, title: String, url: String = "u", sec: Int = 0, album: String = "") =
        CoverMatch.Candidate(artist, title, url, sec, album)

    @Test fun acceptsTheSameSongInBothScripts() {
        assertEquals("u", CoverMatch.pick("محسن یگانه", "رگ خواب", listOf(c("Mohsen Yeganeh", "Rage Khab")))?.artUrl)
        assertEquals("u", CoverMatch.pick("Ebi", "Kish", listOf(c("ابی", "کیش")))?.artUrl)
        assertEquals("u", CoverMatch.pick("Sami Beigi", "Bala Ba Tohi", listOf(c("sami beigi", "bala ba tohi")))?.artUrl)
    }

    @Test fun rejectsRemixLiveAndOtherVersions() {
        for (t in listOf("Kish (Remix)", "Kish - Live", "Kish (Acoustic)", "Kish Instrumental", "Kish (Sped Up)", "کیش (ریمیکس)", "کیش اجرای زنده", "کیش بی کلام")) {
            assertNull(t, CoverMatch.pick("Ebi", "Kish", listOf(c("Ebi", t))))
        }
        // The other way round too: a remix on the phone does not take the original's cover.
        assertNull(CoverMatch.pick("Ebi", "Kish (Remix)", listOf(c("Ebi", "Kish"))))
    }

    @Test fun rejectsAnotherArtistOrAnotherSong() {
        assertNull(CoverMatch.pick("Ebi", "Kish", listOf(c("Googoosh", "Kish"))))
        assertNull(CoverMatch.pick("Ebi", "Kish", listOf(c("Ebi", "Khalij"))))
        assertNull(CoverMatch.pick("محسن یگانه", "رگ خواب", listOf(c("محسن چاوشی", "رگ خواب"))))
        assertNull(CoverMatch.pick("Ebi", "Kish", listOf(c("Ebi", "Kish Island"))))
    }

    @Test fun rejectsGenericArtistOrAlbumPictures() {
        // An artist photo or album page without the song title is not the song's cover.
        assertNull(CoverMatch.pick("Ebi", "Kish", listOf(c("Ebi", ""))))
        assertNull(CoverMatch.pick("Ebi", "Kish", listOf(c("Ebi", "Greatest Hits", album = "Kish"))))
        assertNull(CoverMatch.pick("Ebi", "Kish", listOf(CoverMatch.Candidate("", "", "u", combined = "دانلود آلبوم جدید ابی"))))
        // Without an artist on our side nothing is accepted.
        assertNull(CoverMatch.pick("<unknown>", "Kish", listOf(c("Ebi", "Kish"))))
    }

    @Test fun rejectsWhenLengthsDisagree() {
        assertNull(CoverMatch.pick("Ebi", "Kish", listOf(c("Ebi", "Kish", sec = 400)), durationSec = 240))
        assertTrue(CoverMatch.pick("Ebi", "Kish", listOf(c("Ebi", "Kish", sec = 242)), durationSec = 240) != null)
    }

    @Test fun pageTitlesMustNameExactlyThisSong() {
        val ok = CoverMatch.Candidate("", "", "u", combined = "دانلود آهنگ محسن یگانه رگ خواب")
        val other = CoverMatch.Candidate("", "", "v", combined = "دانلود آهنگ محسن یگانه رگ خواب ریمیکس")
        val more = CoverMatch.Candidate("", "", "w", combined = "دانلود آهنگ محسن یگانه رگ خواب و نفس")
        assertEquals("u", CoverMatch.pick("محسن یگانه", "رگ خواب", listOf(ok))?.artUrl)
        assertNull(CoverMatch.pick("محسن یگانه", "رگ خواب", listOf(other)))
        assertNull(CoverMatch.pick("محسن یگانه", "رگ خواب", listOf(more)))
    }

    @Test fun rejectsArtistPhotosLogosAndPlaceholders() {
        for (u in listOf(
            "https://e-cdns-images.dzcdn.net/images/artist/abc/500x500.jpg",
            "https://e-cdns-images.dzcdn.net/images/cover//500x500-000000-80-0-0.jpg",
            "https://example.ir/wp-content/uploads/logo.png",
            "https://example.ir/wp-content/themes/x/img/default-cover.jpg",
            "https://example.ir/img/no-image.jpg",
            "https://example.ir/artists/ebi.jpg",
        )) {
            assertNull(u, CoverMatch.pick("Ebi", "Kish", listOf(c("Ebi", "Kish", url = u))))
        }
        val real = "https://e-cdns-images.dzcdn.net/images/cover/2c1f2e/500x500-000000-80-0-0.jpg"
        assertEquals(real, CoverMatch.pick("Ebi", "Kish", listOf(c("Ebi", "Kish", url = real)))?.artUrl)
    }
}
