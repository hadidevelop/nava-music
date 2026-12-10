package com.navamusic.app.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {
    @Test fun parsesTimedLinesAndTags() {
        val l = LrcParser.parse(
            """
            [ti:Bala Ba Tohi]
            [ar:Sami Beigi]
            [00:12.50]خط اول
            [00:05.00]Line zero
            [01:02.3]Third
            """.trimIndent(),
        ) as Lyrics.Synced
        assertEquals("Bala Ba Tohi", l.title)
        assertEquals("Sami Beigi", l.artist)
        assertEquals(listOf(5_000L, 12_500L, 62_300L), l.lines.map { it.timeMs })
        assertEquals("خط اول", l.lines[1].text)
    }

    @Test fun repeatedStampsAndOffset() {
        val l = LrcParser.parse("[offset:+500]\n[00:10.00][00:30.00]Chorus\n[00:20.00]Verse") as Lyrics.Synced
        assertEquals(listOf(9_500L, 19_500L, 29_500L), l.lines.map { it.timeMs })
        assertEquals("Chorus", l.lines[2].text)
    }

    @Test fun indexAtFindsCurrentLine() {
        val l = LrcParser.parse("[00:01.00]a\n[00:02.00]b\n[00:03.00]c") as Lyrics.Synced
        assertEquals(-1, l.indexAt(500))
        assertEquals(0, l.indexAt(1000))
        assertEquals(1, l.indexAt(2999))
        assertEquals(2, l.indexAt(99_000))
        assertEquals(3000L, l.endOf(1))
    }

    @Test fun enhancedWordStamps() {
        val l = LrcParser.parse("[00:10.00]<00:10.00>Hello <00:10.50>big <00:11.20>world") as Lyrics.Synced
        val line = l.lines.single()
        assertEquals("Hello big world", line.text)
        assertEquals(listOf(10_000L, 10_500L, 11_200L), line.words.map { it.startMs })
    }

    @Test fun plainTextIsPlain() {
        val l = LrcParser.parse("first line\nsecond line")
        assertTrue(l is Lyrics.Plain)
        assertEquals("first line\nsecond line", (l as Lyrics.Plain).text)
    }

    @Test fun emptyAndBomAndCrlf() {
        assertNull(LrcParser.parse("   \n "))
        val l = LrcParser.parse("\uFEFF[00:01.00]x\r\n[00:02:50]y\r\n[00:03.00]") as Lyrics.Synced
        // Trailing empty break dropped; mm:ss:xx accepted.
        assertEquals(listOf(1_000L, 2_500L), l.lines.map { it.timeMs })
    }

    @Test fun threeDigitFraction() {
        val l = LrcParser.parse("[00:01.123]x") as Lyrics.Synced
        assertEquals(1_123L, l.lines.single().timeMs)
    }
}
