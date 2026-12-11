package com.navamusic.app.library

import com.navamusic.app.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class LibraryCacheTest {
    @Test fun roundTrip() {
        val f = File.createTempFile("lib", ".bin")
        val songs = (1..500L).map {
            Song(it, "نفس $it", "محسن یگانه", "آلبوم", it % 7, "", 200_000 + it, track = it.toInt(), year = 2020, genre = "Pop",
                path = "/sdcard/Music/$it.mp3", dateAddedSec = 1_700_000_000 + it, sizeBytes = 4_000_000, mimeType = "audio/mpeg")
        }
        LibraryCache.write(f, songs)
        assertEquals(songs, LibraryCache.read(f))
        f.writeText("junk")
        assertNull(LibraryCache.read(f))
        f.delete()
        assertNull(LibraryCache.read(f))
    }
}
