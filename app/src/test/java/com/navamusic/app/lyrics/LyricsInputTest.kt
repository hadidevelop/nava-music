package com.navamusic.app.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Lyrics the user pastes or picks (.lrc / .txt), for any song.
class LyricsInputTest {
    private val utf8: (ByteArray) -> String = { String(it, Charsets.UTF_8) }

    @Test fun lrcIsSyncedPlainIsPlain() {
        val lrc = "[00:12.00]یکی دیگه داشتی رفتی\n[00:18.50]دروغ نگم به جز من"
        assertTrue(LyricsInput.isSynced(LyricsInput.clean(lrc)!!))
        val plain = "باز منو کشتی\nتنها گذاشتی رفتی"
        val c = LyricsInput.clean(plain)!!
        assertFalse(LyricsInput.isSynced(c))
        assertTrue(LrcParser.parse(c) is Lyrics.Plain)
    }

    @Test fun pastedTextIsTidied() {
        assertEquals("a\nb", LyricsInput.clean("\uFEFF  \r\na  \r\nb\n\n"))
        assertNull(LyricsInput.clean("   \n  "))
        assertNull(LyricsInput.clean("x".repeat(LyricsInput.MAX_CHARS + 1)))
    }

    @Test fun pickedFileMustBeText() {
        assertEquals("[00:01.00]hi", LyricsInput.text("[00:01.00]hi".toByteArray(), utf8))
        // An audio file picked by mistake.
        assertNull(LyricsInput.text(byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00, 0x00, 0x10, 0x01), utf8))
        assertNull(LyricsInput.text(ByteArray(0), utf8))
        assertNull(LyricsInput.text(ByteArray(LyricsInput.MAX_BYTES + 1) { 'a'.code.toByte() }, utf8))
    }

    @Test fun targets() {
        assertEquals(LyricsTarget(songId = 5), LyricsTarget(5, null))
        assertEquals("x", LyricsTarget(catalogId = "x").catalogId)
    }
}
