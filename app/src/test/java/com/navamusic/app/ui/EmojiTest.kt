package com.navamusic.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EmojiTest {
    @Test fun findsTheHeartInTheDedication() {
        val text = "ساخته شده با ❤️ برای مردم ایران زمین"
        val runs = Emoji.runs(text)
        assertEquals(1, runs.size)
        assertEquals("❤️", text.substring(runs[0].first, runs[0].last + 1))
        // The flag is still found as one run (two regional indicators).
        assertEquals(listOf("🇮🇷"), Emoji.runs("a 🇮🇷").map { "a 🇮🇷".substring(it.first, it.last + 1) })
    }

    // The dedication is exactly this text: the heart is its only emoji.
    @Test fun theDedicationText() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val s = Regex("<string name=\"footer_made_for_iran\"[^>]*>(.*?)</string>").find(File(res, "values/strings.xml").readText())!!.groupValues[1]
        assertEquals("ساخته شده با ❤️ برای مردم ایران زمین", s)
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
