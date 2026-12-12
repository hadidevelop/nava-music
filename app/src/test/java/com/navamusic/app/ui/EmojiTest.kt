package com.navamusic.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EmojiTest {
    @Test fun findsTheHeartAndTheFlagAsOneRunAtTheEnd() {
        val text = "تقدیم با عشق ❤️ 🇮🇷"
        val runs = Emoji.runs(text)
        assertEquals(2, runs.size)
        assertEquals("❤️", text.substring(runs[0].first, runs[0].last + 1))
        assertEquals("🇮🇷", text.substring(runs[1].first, runs[1].last + 1))
    }

    @Test fun plainTextHasNoRuns() {
        assertTrue(Emoji.runs("ساخته شده Aviko Beat ۱۲۳").isEmpty())
    }

    // The no-emoji rule has one approved exception: the Settings dedication.
    @Test fun onlyTheDedicationHasEmoji() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val item = Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        val withEmoji = res.listFiles { f -> f.isDirectory && f.name.startsWith("values") }.orEmpty()
            .flatMap { d -> d.listFiles { f -> f.name.endsWith(".xml") }.orEmpty().toList() }
            .flatMap { f -> item.findAll(f.readText()).filter { Emoji.runs(it.groupValues[2]).isNotEmpty() }.map { it.groupValues[1] }.toList() }
            .toSet()
        assertEquals(setOf("footer_made_for_iran"), withEmoji)
    }
}
