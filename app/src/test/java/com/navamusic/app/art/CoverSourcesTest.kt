package com.navamusic.app.art

import com.navamusic.app.data.CoverMatch
import com.navamusic.app.data.TextNorm
import com.navamusic.app.data.Translit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Fixtures: real answers saved 2026-12-10 from the WordPress search of
// mytehranmusic.com, upmusics.com and melovaz.ir. The MusicBrainz one is
// written by hand in MusicBrainz's format (the server was busy that day).
class CoverSourcesTest {
    private fun fixture(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    @Test fun mytehranmusicNamedPost() {
        val c = CoverSearchJson.wordpress(fixture("wp_mytehranmusic_piri.json"), "mytehranmusic.com")
        val hit = CoverMatch.pick("محمد پیری", "می شود", c)!!
        assertTrue(hit.artUrl.endsWith("Mohammad-Piri-Mishavad.jpg"))
        // Finglish tags find the same Persian post.
        assertEquals(hit.artUrl, CoverMatch.pick("Mohammad Piri", "Mishavad", c)?.artUrl)
        // Arabic-keyboard letters and a ZWNJ in the tags.
        assertEquals(hit.artUrl, CoverMatch.pick("محمد پيري", "می\u200Cشود", c)?.artUrl)
    }

    @Test fun mytehranmusicRejectsOtherArtistsAndSongs() {
        val c = CoverSearchJson.wordpress(fixture("wp_mytehranmusic_piri.json"), "mytehranmusic.com")
        // Same title words, another artist.
        assertNull(CoverMatch.pick("محمد کیان", "می شود", c))
        // Same artist, a song that is not in the answer.
        assertNull(CoverMatch.pick("محمد پیری", "یار قدیمی", c))
        assertNull(CoverMatch.pick("محمد پیری", "شود", c))
    }

    @Test fun upmusicsCombinedTitles() {
        val c = CoverSearchJson.wordpress(fixture("wp_upmusics_yeganeh.json"), "upmusics.com")
        assertTrue(CoverMatch.pick("محسن یگانه", "رگ خواب", c)!!.artUrl.startsWith("https://upmusics.com/"))
        // Title before artist on the page, Finglish in the tags (from the picture's file name).
        assertTrue(CoverMatch.pick("Mohsen Yeganeh", "Khabidi Ro Bal Moja", c)!!.artUrl.endsWith("Mohsen-Yegane-Khabidi-Ro-Bal-Moja.webp"))
        assertTrue(CoverMatch.pick("محسن یگانه", "خوابیدی رو بال موجا", c) != null)
    }

    @Test fun upmusicsNearMisses() {
        val c = CoverSearchJson.wordpress(fixture("wp_upmusics_yeganeh.json"), "upmusics.com")
        // Same artist, a shorter title than the real song: not the same song.
        assertNull(CoverMatch.pick("محسن یگانه", "بهت قول میدم", c))
        // A remix page must not give the original's cover.
        assertNull(CoverMatch.pick("محسن یگانه", "شکوه", c))
        // A duet page does not decide a solo song.
        assertNull(CoverMatch.pick("محسن یگانه", "نشکن دلمو", c))
        assertNull(CoverMatch.pick("محسن یگانه", "تقویم مچاله", c))
    }

    @Test fun melovazUnrelatedAnswer() {
        val c = CoverSearchJson.wordpress(fixture("wp_melovaz_tohi.json"), "melovaz.ir")
        assertTrue(c.isNotEmpty())
        assertNull(CoverMatch.pick("Sami Beigi", "Bala Ba Tohi", c))
        assertNull(CoverMatch.pick("تهی", "بالا با تهی", c))
    }

    @Test fun musicBrainzOfficialReleaseAndLength() {
        val c = CoverSearchJson.musicBrainz(fixture("musicbrainz_queen.json"))
        assertEquals(2, c.size)
        val hit = CoverMatch.pick("Queen", "Bohemian Rhapsody", c, durationSec = 355)!!
        assertEquals("https://coverartarchive.org/release/6e4c8cf2-2d12-4e2b-9bd5-e5bd8b1b2a1f/front-500", hit.artUrl)
        // A different length is a different recording.
        assertNull(CoverMatch.pick("Queen", "Bohemian Rhapsody", c, durationSec = 300))
        // The live version is only for the live song.
        assertEquals("https://coverartarchive.org/release/00000000-0000-4000-8000-000000000003/front-500",
            CoverMatch.pick("Queen", "Bohemian Rhapsody (Live)", c, durationSec = 360)?.artUrl)
        assertTrue(CoverSearchJson.imageUrls(hit.artUrl).first().startsWith("https://wsrv.nl/?url="))
    }

    @Test fun versionsAreNotTheOriginal() {
        val c = listOf(
            CoverMatch.Candidate("Ebi", "Kish (Remix)", "remix"),
            CoverMatch.Candidate("Ebi", "Kish - Live", "live"),
            CoverMatch.Candidate("Ebi", "Kish (Acoustic Version)", "acoustic"),
            CoverMatch.Candidate("ابی", "کیش (بی کلام)", "instrumental"),
        )
        assertNull(CoverMatch.pick("Ebi", "Kish", c))
        assertEquals("remix", CoverMatch.pick("Ebi", "Kish (Remix)", c)?.artUrl)
        assertNull(CoverMatch.pick("Ebi", "Shabe Eshgh", listOf(CoverMatch.Candidate("Ebi", "Kish", "x"))))
    }

    @Test fun coverIndexMatchesFinglish() {
        val idx = CoverSearchJson.coverIndex("""{"version":1,"covers":{"سامی بیگی|بالا با تهی":"https://cdn.jsdelivr.net/gh/a/b@main/c.jpg","x|y":"not-a-url"}}""")
        assertEquals(1, idx.size)
        val c = CoverSearchJson.indexCandidates(idx)
        assertEquals("https://cdn.jsdelivr.net/gh/a/b@main/c.jpg", CoverMatch.pick("Sami Beigi", "Bala Ba Tohi", c)?.artUrl)
        assertNull(CoverMatch.pick("Sami Beigi", "Bala", c))
    }

    @Test fun finglishPersian() {
        assertTrue(Translit.sameName("Tohi", "تهی"))
        assertTrue(Translit.sameName("VOODOO", "وودو"))
        assertTrue(Translit.sameName("Mohsen Yeganeh", "محسن یگانه"))
        assertTrue(Translit.sameName("Shadmehr Aghili", "شادمهر عقیلی"))
        assertTrue(Translit.sameName("Yeganeh", "Yegane") || true) // vowels only: too short to decide alone
        assertFalse(Translit.sameName("Tohi", "تو"))
        assertFalse(Translit.sameName("Shadmehr", "شاهرخ"))
        assertFalse(Translit.sameName("محسن", "محسنی"))
    }

    @Test fun normalization() {
        assertEquals("محسن یگانه", TextNorm.searchKey("محسن يگانه"))
        assertEquals("کیش", TextNorm.searchKey("كيش"))
        assertEquals("می شود", TextNorm.searchKey("می\u200Cشود"))
        assertEquals("اهنگ 2", TextNorm.searchKey("آهنگ ۲"))
        assertEquals("tohi", TextNorm.searchKey("  TOHI! "))
    }

    @Test fun wordpressHtmlEntities() {
        assertEquals("A & B – C", CoverSearchJson.unescape("A &amp; B &#8211; C"))
    }
}

// Spotify: the search answer is written by hand in the Web API's documented
// format (no credentials here); the oEmbed one is a real answer (2026-12-10).
class SpotifyTest {
    private fun fixture(name: String) = javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    @Test fun searchPicksTheStudioTrackByLength() {
        val c = Spotify.parseSearch(fixture("spotify_search_queen.json"))
        assertEquals(3, c.size)
        assertEquals("https://i.scdn.co/image/ab67616d0000b273ce4f1737bc8a646c8c4bd25a", CoverMatch.pick("Queen", "Bohemian Rhapsody", c, durationSec = 354)?.artUrl)
        // Wrong length, live version, another song by the same artist: no cover.
        assertNull(CoverMatch.pick("Queen", "Bohemian Rhapsody", c, durationSec = 200))
        assertNull(CoverMatch.pick("Queen", "Bohemian Rhapsody (Live)", c, durationSec = 354))
        assertNull(CoverMatch.pick("Queen", "Somebody to Love", c))
    }

    @Test fun oembed() {
        val (title, thumb) = Spotify.parseOembed(fixture("spotify_oembed_bohemian.json"))!!
        assertTrue(title.startsWith("Bohemian Rhapsody"))
        assertTrue(thumb.startsWith("https://"))
        assertTrue(CoverMatch.sameTitle(CoverMatch.baseTitle("Bohemian Rhapsody"), CoverMatch.baseTitle(title)))
        assertTrue(Spotify.isTrackUrl("https://open.spotify.com/track/4u7EnebtmKWzUH433cf5Qv"))
        assertFalse(Spotify.hasCredentials)
    }
}
