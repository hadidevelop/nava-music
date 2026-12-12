package com.navamusic.app.catalog

import androidx.compose.runtime.Immutable
import com.navamusic.app.data.SoundSearch
import com.navamusic.app.data.TextNorm

// Search looks only at Aviko Beat's own catalog: the songs the owner
// published. Phone files, online lookups and every other source are left
// out on purpose.
//
// Matching, for every word of the query, against the words of the title,
// artist, album and the owner's tags:
//  - the text is folded first (TextNorm): Arabic ي/ك to Persian ی/ک, the
//    half-space and other joiners to a space, diacritics dropped, Persian and
//    Arabic digits to 0-9, punctuation ignored, lower case;
//  - a word matches exactly, as a prefix, by sound in the other script
//    («مرتضی» and "Morteza", "baz mano" and «باز منو», SoundSearch), or with
//    a typo or two (edit distance, longer words allow more).
// Ranking: the whole title (or artist) typed exactly, then a title that
// starts with the query, then words that start with the query words, then
// sound-alikes, then typos. Artists whose name matched are grouped above.
object CatalogSearch {
    const val LIMIT = 50

    // Lower is better.
    enum class Tier { EXACT, PREFIX, WORD_PREFIX, SOUND, FUZZY }

    @Immutable
    data class Hit(
        val item: CatalogItem,
        val tier: Tier,
        val score: Int,
        // Ranges [start, end) of item.title and item.artist to highlight.
        val titleMarks: List<IntRange> = emptyList(),
        val artistMarks: List<IntRange> = emptyList(),
    )

    @Immutable
    data class ArtistHit(val name: String, val songs: List<CatalogItem>, val marks: List<IntRange>)

    @Immutable
    data class Result(val artists: List<ArtistHit>, val songs: List<Hit>) {
        val isEmpty get() = artists.isEmpty() && songs.isEmpty()
    }

    val EMPTY = Result(emptyList(), emptyList())

    // Kept for the callers that only want the songs.
    fun search(query: String, catalog: Catalog?, limit: Int = LIMIT): List<CatalogItem> =
        find(query, catalog, limit).songs.map { it.item }

    // ---- text ----

    // Folded text with, for every folded character, the index of the
    // original character it came from (for highlighting).
    class Folded(val text: String, val from: IntArray)

    fun fold(s: String): Folded {
        val sb = StringBuilder(s.length)
        val idx = ArrayList<Int>(s.length)
        var lastSpace = true
        for ((i, c) in s.withIndex()) {
            val f = TextNorm.fold(c.toString())
            for (d in f) {
                val word = d.isLetterOrDigit()
                if (!word) {
                    if (!lastSpace) { sb.append(' '); idx.add(i); lastSpace = true }
                } else {
                    sb.append(d); idx.add(i); lastSpace = false
                }
            }
        }
        while (sb.isNotEmpty() && sb[sb.length - 1] == ' ') { sb.setLength(sb.length - 1); idx.removeAt(idx.size - 1) }
        return Folded(sb.toString(), idx.toIntArray())
    }

    fun normalize(s: String): String = fold(s).text

    private class Word(val text: String, val start: Int, val sound: String)

    private fun words(f: Folded): List<Word> {
        val out = ArrayList<Word>()
        var i = 0
        val t = f.text
        while (i < t.length) {
            if (t[i] == ' ') { i++; continue }
            val s = i
            while (i < t.length && t[i] != ' ') i++
            val w = t.substring(s, i)
            out += Word(w, s, SoundSearch.word(w))
        }
        return out
    }

    // Damerau-Levenshtein (adjacent swaps count once), stopping early past max.
    fun distance(a: String, b: String, max: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > max) return max + 1
        val n = a.length
        val m = b.length
        var prev2 = IntArray(m + 1)
        var prev = IntArray(m + 1) { it }
        var cur = IntArray(m + 1)
        for (i in 1..n) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > max) return max + 1
            val t = prev2; prev2 = prev; prev = cur; cur = t
        }
        return prev[m]
    }

    // How many typos a query word may carry.
    fun typosAllowed(len: Int): Int = when {
        len >= 8 -> 2
        len >= 4 -> 1
        else -> 0
    }

    // ---- matching ----

    private class Field(val folded: Folded, val words: List<Word>, val weight: Int)

    private class Indexed(val item: CatalogItem, val title: Field, val artist: Field, val album: Field, val tags: Field)

    private fun field(s: String, weight: Int): Field { val f = fold(s); return Field(f, words(f), weight) }

    // Folded once per catalog (a new catalog object is a new index); every
    // key stroke then only compares.
    private class Cached(val catalog: Catalog, val list: List<Indexed>)
    @Volatile private var cached: Cached? = null

    private fun indexOf(c: Catalog): List<Indexed> {
        cached?.let { if (it.catalog === c) return it.list }
        val list = c.items.map { Indexed(it, field(it.title, 10), field(it.artist, 9), field(it.album, 5), field(it.tags.joinToString(" "), 4)) }
        cached = Cached(c, list)
        return list
    }

    private class WordMatch(val tier: Tier, val points: Int, val field: Field, val word: Word, val len: Int)

    // The best way one query word matches one field.
    private fun matchWord(q: Word, f: Field): WordMatch? {
        var best: WordMatch? = null
        fun offer(m: WordMatch) { if (best == null || m.tier < best!!.tier || (m.tier == best!!.tier && m.points > best!!.points)) best = m }
        val typos = typosAllowed(q.text.length)
        for (w in f.words) {
            when {
                w.text == q.text -> offer(WordMatch(Tier.EXACT, 100, f, w, w.text.length))
                w.text.startsWith(q.text) -> offer(WordMatch(Tier.WORD_PREFIX, 80, f, w, q.text.length))
                q.sound.any { it != '\'' } && w.sound.isNotEmpty() && w.sound == q.sound -> offer(WordMatch(Tier.SOUND, 70, f, w, w.text.length))
                q.sound.count { it != '\'' } >= 2 && w.sound.startsWith(q.sound) -> offer(WordMatch(Tier.SOUND, 60, f, w, w.text.length))
                typos > 0 -> {
                    // A typo in a word typed in full, or in the part typed so far.
                    val whole = distance(q.text, w.text, typos)
                    val head = if (w.text.length > q.text.length) distance(q.text, w.text.substring(0, q.text.length), typos) else typos + 1
                    val d = minOf(whole, head)
                    if (d <= typos) offer(WordMatch(Tier.FUZZY, 40 - d * 10, f, w, w.text.length))
                    else if (q.sound.length >= 4 && w.sound.length >= 4 && minOf(distance(q.sound, w.sound, 1), distance(q.sound, w.sound.take(q.sound.length), 1)) <= 1) {
                        offer(WordMatch(Tier.FUZZY, 20, f, w, w.text.length))
                    }
                }
            }
        }
        return best
    }

    private fun marks(f: Field, ms: List<WordMatch>): List<IntRange> =
        ms.filter { it.field === f }.map {
            val s = f.folded.from[it.word.start]
            val e = f.folded.from[(it.word.start + it.len - 1).coerceAtMost(f.folded.from.size - 1)]
            s..e
        }.sortedBy { it.first }.fold(ArrayList()) { acc, r ->
            val last = acc.lastOrNull()
            if (last != null && r.first <= last.last + 1) acc[acc.size - 1] = last.first..maxOf(last.last, r.last) else acc += r
            acc
        }

    private class Scored(val hit: Hit, val artistTier: Tier?, val artistMarks: List<IntRange>)

    private fun score(x: Indexed, qText: String, qWords: List<Word>): Scored? {
        val fields = listOf(x.title, x.artist, x.album, x.tags)
        val per = ArrayList<WordMatch>(qWords.size)
        for (q in qWords) {
            var best: WordMatch? = null
            for (f in fields) {
                val m = matchWord(q, f) ?: continue
                val b = best
                if (b == null || m.tier < b.tier || (m.tier == b.tier && m.points * m.field.weight > b.points * b.field.weight)) best = m
            }
            per += best ?: return null
        }
        val worst = per.maxOf { it.tier }
        val t = x.title.folded.text
        val a = x.artist.folded.text
        val tier = when {
            t == qText || a == qText -> Tier.EXACT
            t.startsWith(qText) || a.startsWith(qText) -> Tier.PREFIX
            worst <= Tier.WORD_PREFIX -> Tier.WORD_PREFIX
            else -> worst
        }
        val points = per.sumOf { it.points * it.field.weight } + (if (t.startsWith(qText)) 50 else 0)
        // The artist on its own: every query word in the artist's name.
        val artistOnly = qWords.map { matchWord(it, x.artist) }
        val artistTier = if (artistOnly.all { it != null && it.tier <= Tier.SOUND }) {
            if (a == qText) Tier.EXACT else if (a.startsWith(qText)) Tier.PREFIX else artistOnly.maxOf { it!!.tier }
        } else null
        val hit = Hit(x.item, tier, points, marks(x.title, per), marks(x.artist, per))
        return Scored(hit, artistTier, if (artistTier != null) marks(x.artist, artistOnly.filterNotNull()) else emptyList())
    }

    fun find(query: String, catalog: Catalog?, limit: Int = LIMIT): Result {
        if (catalog == null || query.isBlank()) return EMPTY
        val qf = fold(query)
        val qWords = words(qf).filter { it.text.isNotEmpty() }
        if (qWords.isEmpty()) return EMPTY
        val scored = indexOf(catalog).mapNotNull { score(it, qf.text, qWords) }
        val songs = scored.map { it.hit }
            .sortedWith(compareBy<Hit> { it.tier }.thenByDescending { it.score }.thenBy { TextNorm.sortKey(it.item.title) })
            .take(limit)
        // Artists whose own name matched (fuzzy names are left to the songs).
        val artists = scored.filter { it.artistTier != null && it.hit.item.artist.isNotBlank() }
            .groupBy { normalize(it.hit.item.artist) }
            .map { (_, l) ->
                val best = l.minBy { it.artistTier!! }
                Triple(best.artistTier!!, ArtistHit(best.hit.item.artist, l.map { it.hit.item }, best.artistMarks), l.size)
            }
            .sortedWith(compareBy<Triple<Tier, ArtistHit, Int>> { it.first }.thenByDescending { it.third })
            .take(5)
            .map { it.second }
        return Result(artists, songs)
    }
}
