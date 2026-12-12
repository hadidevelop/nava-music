package com.navamusic.app.catalog

import androidx.compose.runtime.Immutable
import com.navamusic.app.mood.Mood

// Hashtags the owner writes in a song's Telegram caption (#شاد,
// #میکس_رانندگی). The bot saves them as the song's "tags", with "_" turned
// into spaces; the app never shows a hashtag inside a title or a name.
object Hashtags {
    // A letter is needed, so "#1" in a title stays.
    private val tag = Regex("#[\\p{L}\\p{N}_\\u200c]*\\p{L}[\\p{L}\\p{N}_\\u200c]*")

    // Text with any hashtag taken out (spaces tidied).
    fun strip(text: String): String =
        if ('#' !in text) text else text.replace(tag, " ").split(' ').filter { it.isNotBlank() }.joinToString(" ")

    // How a tag is compared: case, Arabic yeh/kaf, ZWNJ and "_" do not matter.
    fun key(name: String): String =
        name.replace('_', ' ').replace('\u200c', ' ').replace('ي', 'ی').replace('ك', 'ک')
            .lowercase().split(' ').filter { it.isNotEmpty() }.joinToString(" ")

    // The name a mix shows: "_" as a space, no "#".
    fun title(name: String): String =
        name.removePrefix("#").replace('_', ' ').split(' ').filter { it.isNotEmpty() }.joinToString(" ")
}

// One mix per hashtag, made only of Aviko Beat catalog songs.
@Immutable
data class TagMix(val key: String, val title: String, val items: List<CatalogItem>)

// The mood mixes, from catalog songs only.
@Immutable
data class MoodMix(val mood: Mood, val items: List<CatalogItem>, val fromTags: Boolean) {
    val size get() = items.size
}

// Every mix in the app is built here (none while Categorization is off), from the catalog alone: no phone
// songs, no other source. A song is in a hashtag's mix when its catalog
// entry carries that tag; built-in mixes (the moods, the daily mix) follow
// their hashtag when any song carries it, and their own rule otherwise.
object CatalogMixes {
    // Hashtags that name the daily mix.
    val DAILY_NAMES: Set<String> = setOf("میکس روزانه", "روزانه", "daily", "daily mix").map(Hashtags::key).toSet()

    private fun isBuiltIn(key: String) = key in DAILY_NAMES || Mood.parse(key) != null

    // The catalog lists songs in the order they were added: newest first is
    // that order turned round.
    private fun newestFirst(items: List<CatalogItem>) = items.asReversed()

    fun tagged(items: List<CatalogItem>, accept: (String) -> Boolean): List<CatalogItem> =
        newestFirst(items).filter { i -> i.tags.any { accept(Hashtags.key(it)) } }

    // One mix per hashtag that is not a built-in mix's name, newest song
    // first; mixes in the order their newest song was added.
    fun tagMixes(items: List<CatalogItem>): List<TagMix> {
        if (!Categorization.enabled) return emptyList()
        val out = LinkedHashMap<String, Pair<String, MutableList<CatalogItem>>>()
        for (i in newestFirst(items)) {
            for (t in i.tags) {
                val k = Hashtags.key(t)
                if (k.isEmpty() || isBuiltIn(k)) continue
                val e = out.getOrPut(k) { Hashtags.title(t) to ArrayList() }
                if (e.second.none { it.id == i.id }) e.second += i
            }
        }
        return out.map { (k, v) -> TagMix(k, v.first, v.second) }
    }

    fun tagMix(items: List<CatalogItem>, key: String): TagMix? = tagMixes(items).firstOrNull { it.key == key }

    // Each mood: the songs tagged with its name when there are any (newest
    // first), otherwise the songs the app judges to have that mood.
    fun moodMixes(items: List<CatalogItem>, moodOf: (CatalogItem) -> Mood?): List<MoodMix> {
        if (!Categorization.enabled) return emptyList()
        val byGuess by lazy { items.groupBy(moodOf) }
        return Mood.entries.map { m ->
            val tagged = tagged(items) { Mood.parse(it) == m }
            if (tagged.isNotEmpty()) MoodMix(m, tagged, true) else MoodMix(m, byGuess[m].orEmpty(), false)
        }.filter { it.size > 0 }
    }

    // Today's mix: from the songs tagged #میکس_روزانه when there are any,
    // otherwise from the whole catalog; a new order each day either way.
    fun daily(items: List<CatalogItem>, day: Long, size: Int = 20): List<CatalogItem> {
        if (!Categorization.enabled) return emptyList()
        val tagged = tagged(items) { it in DAILY_NAMES }
        return NavaHome.dailyMix(tagged.ifEmpty { items }, day, size)
    }
}
