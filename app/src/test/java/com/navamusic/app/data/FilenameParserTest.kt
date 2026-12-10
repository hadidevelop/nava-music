package com.navamusic.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilenameParserTest {
    private fun check(file: String, title: String, artist: String) {
        val g = FilenameParser.parse(file)
        assertEquals("title of $file", title, g.title)
        assertEquals("artist of $file", artist, g.artist)
    }

    // The real sample file. Its own tags say title "Bala Ba Tohi", artist
    // "Sami Beigi" (see AudioTagsTest): "26" is a number glued to the first
    // word, and "b6a310_" the upload host's prefix.
    @Test fun realSample() = check("b6a310_26Bala-Ba-Tohi-Sami-Beigi.m4a", "Bala Ba Tohi", "Sami Beigi")

    @Test fun fromUrl() = check("https://uploadkon.ir/uploads/b6a310_26Bala-Ba-Tohi-Sami-Beigi.m4a", "Bala Ba Tohi", "Sami Beigi")

    @Test fun siteAndBitrate() = check("Nex1Music - Shadmehr Aghili - Taghdir (320).mp3", "Taghdir", "Shadmehr Aghili")

    @Test fun trackNumberAndDash() = check("05. Mohsen Yeganeh - Behet Ghol Midam.mp3", "Behet Ghol Midam", "Mohsen Yeganeh")

    @Test fun persianSpaced() = check("سالار عقیلی - پاییز طلایی.mp3", "پاییز طلایی", "سالار عقیلی")

    @Test fun underscores() = check("Ebi_-_Shabe_Eshgh_[www.site.com].mp3", "Shabe Eshgh", "Ebi")

    @Test fun twoWordSlug() = check("Googoosh-Talaghi.mp3", "Talaghi", "Googoosh")

    @Test fun plainName() = check("my recording.mp3", "my recording", "")

    @Test fun encodedUrl() = check("https://x.ir/a/Homayoun%20Shajarian%20-%20Iran.mp3", "Iran", "Homayoun Shajarian")

    @Test fun looksLikeFileName() {
        assertTrue(FilenameParser.looksLikeFileName("26Bala-Ba-Tohi-Sami-Beigi", "/sdcard/Music/26Bala-Ba-Tohi-Sami-Beigi.m4a"))
        assertFalse(FilenameParser.looksLikeFileName("Bala Ba Tohi", "/sdcard/Music/26Bala-Ba-Tohi-Sami-Beigi.m4a"))
    }
}
