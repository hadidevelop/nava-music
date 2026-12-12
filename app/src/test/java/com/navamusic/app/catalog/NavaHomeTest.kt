package com.navamusic.app.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavaHomeTest {
    private fun item(id: String, artist: String) = CatalogItem(id, "Song $id", artist, audioUrl = "media/$id.mp3")

    private val items = (1..24).map { i -> item("s$i", listOf("Ebi", "Mohsen Yeganeh", "Sami Beigi", "Tohi")[i % 4]) }

    @Test fun dailyMixIsTheSameAllDayAndChangesNextDay() {
        val today = NavaHome.dailyMix(items, 20_000)
        assertEquals(today.map { it.id }, NavaHome.dailyMix(items, 20_000).map { it.id })
        // The catalog file's order does not matter.
        assertEquals(today.map { it.id }, NavaHome.dailyMix(items.reversed(), 20_000).map { it.id })
        assertNotEquals(today.map { it.id }, NavaHome.dailyMix(items, 20_001).map { it.id })
        assertEquals(20, today.size)
        assertEquals(today.size, today.map { it.id }.toSet().size)
    }

    @Test fun dailyMixNeverPutsTheSameArtistTwiceInARowWhenItCanAvoidIt() {
        for (day in 0L..40L) {
            val mix = NavaHome.dailyMix(items, day)
            for (i in 1 until mix.size) assertNotEquals("day $day at $i", mix[i - 1].artist, mix[i].artist)
        }
    }

    @Test fun mostPlayedOrdersByCountThenLastPlayed() {
        val plays = mapOf(
            "s3" to NavaHome.Plays(2, 100),
            "s5" to NavaHome.Plays(7, 50),
            "s9" to NavaHome.Plays(2, 300),
            "s1" to NavaHome.Plays(0, 999),
        )
        assertEquals(listOf("s5", "s9", "s3"), NavaHome.mostPlayed(items, plays).map { it.id })
    }

    @Test fun mostPlayedFallsBackToNewestWithoutHistory() {
        val list = NavaHome.mostPlayed(items, emptyMap(), size = 3)
        assertEquals(listOf("s24", "s23", "s22"), list.map { it.id })
        assertTrue(NavaHome.mostPlayed(emptyList(), emptyMap()).isEmpty())
    }

    @Test fun todayFollowsTheLocalDay() {
        val tehran = java.util.TimeZone.getTimeZone("Asia/Tehran")
        // 2026-12-11 21:00 UTC is already 2026-12-12 in Tehran.
        val utcEvening = java.time.Instant.parse("2026-12-11T21:00:00Z").toEpochMilli()
        val utcMorning = java.time.Instant.parse("2026-12-11T09:00:00Z").toEpochMilli()
        assertEquals(NavaHome.today(utcMorning, tehran) + 1, NavaHome.today(utcEvening, tehran))
    }

    @Test fun mostPlayedShowsAtMostFive() {
        val many = (1..12).map { CatalogItem(id = "m$it", title = "T$it", artist = "A$it", audioUrl = "https://x/$it.mp3") }
        val plays = many.associate { it.id to NavaHome.Plays(it.id.drop(1).toInt(), 1000L) }
        val top = NavaHome.mostPlayed(many, plays)
        assertEquals(listOf("m12", "m11", "m10", "m9", "m8"), top.map { it.id })
        // A bigger size asked for is still capped; with no plays, the newest five.
        assertEquals(5, NavaHome.mostPlayed(many, plays, size = 50).size)
        assertEquals(5, NavaHome.mostPlayed(many, emptyMap(), size = 50).size)
        assertEquals(2, NavaHome.mostPlayed(many, plays, size = 2).size)
    }
}
