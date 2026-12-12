package com.navamusic.app.catalog

import com.navamusic.app.mood.Mood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

// Every mix is made of Aviko Beat catalog songs only; hashtags from the
// bot ("tags") make one mix each and win over the built-in rules.
// Categories are off by default since 1.5.2 (Categorization); the mix rules
// are tested with them turned on, and the default is tested on its own.
class CatalogMixesTest {
    @Before fun categoriesOn() { Categorization.override = true }
    @After fun reset() { Categorization.override = null }

    @Test fun categoriesAreOffByDefault() {
        Categorization.override = null
        assertTrue(!Categorization.DEFAULT)
        assertTrue(!Categorization.enabled)
        val tagged = items + item("6", "میکس روزانه", "شاد")
        assertTrue(CatalogMixes.tagMixes(tagged).isEmpty())
        assertTrue(CatalogMixes.moodMixes(tagged) { Mood.HAPPY }.isEmpty())
        assertTrue(CatalogMixes.daily(tagged, 100).isEmpty())
        // The tags themselves are kept (the bot and the catalog are unchanged).
        assertEquals(listOf("میکس روزانه", "شاد"), tagged.last().tags)
        // No mix section on Home either.
        assertTrue("mix" !in RemoteConfig.Default.visibleHome())
    }

    @Test fun remoteConfigCanBringThemBack() {
        Categorization.override = null
        Categorization.remoteFlag = { true }
        try {
            assertTrue(Categorization.enabled)
            assertTrue(CatalogMixes.tagMixes(items).isNotEmpty())
        } finally {
            Categorization.remoteFlag = null
        }
    }
    private fun item(id: String, vararg tags: String, title: String = "T$id", genre: String? = null) =
        CatalogItem(id = id, title = title, artist = "A$id", audioUrl = "https://x/$id.mp3", tags = tags.toList(), genre = genre)

    // Catalog order is the order songs were added (oldest first).
    private val items = listOf(
        item("1", "میکس رانندگی"),
        item("2", "شاد"),
        item("3", "میکس رانندگی", "Chill Night"),
        item("4"),
        item("5", "میکس_رانندگی"),
    )

    @Test fun oneMixPerHashtagNewestFirst() {
        val mixes = CatalogMixes.tagMixes(items)
        // "شاد" is a mood's name: it fills that mood's mix instead.
        assertEquals(listOf("میکس رانندگی", "Chill Night"), mixes.map { it.title })
        assertEquals(listOf("5", "3", "1"), mixes[0].items.map { it.id })
        assertEquals(listOf("3"), mixes[1].items.map { it.id })
        assertEquals(mixes[0], CatalogMixes.tagMix(items, Hashtags.key("میکس_رانندگی")))
    }

    @Test fun moodHashtagWinsOverTheGuess() {
        val guess: (CatalogItem) -> Mood? = { if (it.id == "4") Mood.HAPPY else if (it.id == "1") Mood.SAD else null }
        val moods = CatalogMixes.moodMixes(items, guess)
        val happy = moods.first { it.mood == Mood.HAPPY }
        assertEquals(listOf("2"), happy.items.map { it.id })
        assertTrue(happy.fromTags)
        // No #غمگین anywhere: the app's own rule, catalog songs only.
        val sad = moods.first { it.mood == Mood.SAD }
        assertEquals(listOf("1"), sad.items.map { it.id })
        assertTrue(!sad.fromTags)
        assertTrue(moods.none { it.mood == Mood.CALM })
    }

    @Test fun dailyMixFollowsItsHashtag() {
        val withDaily = items + item("6", "میکس روزانه") + item("7", "Daily")
        assertEquals(setOf("6", "7"), CatalogMixes.daily(withDaily, 100).map { it.id }.toSet())
        // Without the tag: the whole catalog, as before.
        assertEquals(items.map { it.id }.toSet(), CatalogMixes.daily(items, 100).map { it.id }.toSet())
    }

    @Test fun noTagsNoMixes() {
        assertTrue(CatalogMixes.tagMixes(listOf(item("a"), item("b"))).isEmpty())
        assertTrue(CatalogMixes.tagMixes(emptyList()).isEmpty())
    }

    @Test fun hashtagsNeverShowInNames() {
        assertEquals("Gole Sang", Hashtags.strip("Gole Sang #شاد #میکس_رانندگی"))
        assertEquals("Track #1", Hashtags.strip("Track #1"))
        assertEquals("C# Minor", Hashtags.strip("C# Minor"))
        assertEquals("میکس رانندگی", Hashtags.title("#میکس_رانندگی"))
        assertEquals(Hashtags.key("پاييز"), Hashtags.key("پاییز"))
    }

    @Test fun catalogFileTagsAreReadAndOlderFilesStillWork() {
        val json = """{"version":1,"items":[
            {"id":"a","title":"Kish #شاد","artist":"Ebi","audioUrl":"media/a.mp3","tags":["میکس_رانندگی","شاد","شاد"]},
            {"id":"b","title":"B","artist":"X","audioUrl":"media/b.mp3"}]}"""
        val c = CatalogJson.parse(json, "https://cdn.jsdelivr.net/gh/o/r@main/catalog/catalog.json")
        assertEquals("Kish", c.items[0].title)
        assertEquals(listOf("میکس رانندگی", "شاد"), c.items[0].tags)
        assertEquals(emptyList<String>(), c.items[1].tags)
    }

    @Test fun theLiveCatalogStillParses() {
        val f = listOf(java.io.File("../catalog/catalog.json"), java.io.File("catalog/catalog.json")).firstOrNull { it.isFile } ?: return
        val c = CatalogJson.parse(f.readText())
        assertTrue(c.items.isNotEmpty())
        assertTrue(c.items.all { '#' !in it.title || Hashtags.strip(it.title) == it.title })
    }
}
