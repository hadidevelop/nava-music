package com.navamusic.app.data

import java.text.Collator
import java.util.Locale

// Turns the flat list of songs into albums, artists and folders, and searches
// it. Pure: no Android here, so it is unit-tested.
object LibraryGrouping {

    // MediaStore writes "<unknown>" when a tag is missing.
    const val UNKNOWN = "<unknown>"

    fun isUnknown(s: String) = s.isBlank() || s == UNKNOWN

    private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("fa")).apply {
        strength = Collator.PRIMARY
    }

    // Collation keys are made once per distinct string: comparing two keys
    // is a byte compare, while collator.compare on normalized text (regex,
    // NFD) for every comparison made sorting a few thousand songs slow.
    private val keys = java.util.concurrent.ConcurrentHashMap<String, java.text.CollationKey>()

    fun collationKey(s: String): java.text.CollationKey {
        keys[s]?.let { return it }
        if (keys.size > 50_000) keys.clear()
        val k = synchronized(collator) { collator.getCollationKey(TextNorm.sortKey(s)) }
        keys[s] = k
        return k
    }

    // Sort key that ignores case, Arabic/Persian letter variants and diacritics.
    val byTitle: Comparator<String> = Comparator { a, b -> collationKey(a).compareTo(collationKey(b)) }

    fun albums(songs: List<Song>): List<Album> =
        songs.groupBy { it.albumId }
            .map { (id, list) ->
                val sorted = list.sortedWith(compareBy<Song>({ it.disc }, { it.trackInDisc }).thenBy(byTitle) { it.title })
                val first = sorted.first()
                // The album artist when tagged; otherwise the artist most songs share.
                val artist = sorted.map { it.albumArtist }.firstOrNull { !isUnknown(it) }
                    ?: sorted.groupingBy { it.artist }.eachCount().maxByOrNull { it.value }!!.key
                Album(
                    id = id,
                    title = first.album,
                    artist = artist,
                    year = sorted.maxOf { it.year },
                    songs = sorted,
                )
            }
            .sortedWith(compareBy(byTitle) { it.title })

    // Songs by "A feat. B" or "A & B" count under A: the first named artist.
    fun primaryArtist(artist: String): String {
        if (isUnknown(artist)) return artist
        val separators = listOf(" feat. ", " ft. ", " featuring ", " Feat. ", " Ft. ", " FEAT. ", " x ", " & ", ", ", "، ", " و ", ";", " / ")
        var cut = artist.length
        for (sep in separators) {
            val i = artist.indexOf(sep)
            if (i > 0 && i < cut) cut = i
        }
        return artist.substring(0, cut).trim().ifEmpty { artist }
    }

    fun artists(songs: List<Song>): List<Artist> =
        songs.groupBy { TextNorm.sortKey(primaryArtist(it.artist)) }
            .map { (_, list) ->
                // The spelling most songs use names the artist.
                val name = list.groupingBy { primaryArtist(it.artist) }.eachCount().maxByOrNull { it.value }!!.key
                val sorted = list.sortedWith(compareBy<Song, String>(byTitle) { it.album }.thenBy { it.track })
                Artist(name = name, songs = sorted, albumCount = list.map { it.albumId }.distinct().size)
            }
            .sortedWith(compareBy<Artist> { isUnknown(it.name) }.thenBy(byTitle) { it.name })

    fun folders(songs: List<Song>): List<Folder> =
        songs.filter { it.folder.isNotEmpty() }
            .groupBy { it.folder }
            .map { (path, list) -> Folder(path, list.sortedWith(compareBy(byTitle) { it.title })) }
            .sortedWith(compareBy(byTitle) { it.name })

    fun genres(songs: List<Song>): Map<String, List<Song>> =
        songs.filter { !isUnknown(it.genre) }
            .groupBy { it.genre.trim() }

    enum class SongSort { TITLE, ARTIST, ALBUM, DATE_ADDED, DURATION }

    fun sortSongs(songs: List<Song>, sort: SongSort): List<Song> = when (sort) {
        SongSort.TITLE -> songs.sortedWith(compareBy(byTitle) { it.title })
        SongSort.ARTIST -> songs.sortedWith(compareBy(byTitle) { it: Song -> it.artist }.thenBy(byTitle) { it.title })
        SongSort.ALBUM -> songs.sortedWith(compareBy(byTitle) { it: Song -> it.album }.thenBy { it.track })
        SongSort.DATE_ADDED -> songs.sortedByDescending { it.dateAddedSec }
        SongSort.DURATION -> songs.sortedByDescending { it.durationMs }
    }

    data class SearchResult(
        val songs: List<Song>,
        val albums: List<Album>,
        val artists: List<Artist>,
    ) {
        val isEmpty get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty()
    }

    // Every word of the query must appear in the title, artist or album,
    // or sound like it in the other script (SoundSearch: «ابی» finds "Ebi").
    // Titles that start with the query rank first; matches only by sound last.
    fun search(query: String, songs: List<Song>, albums: List<Album>, artists: List<Artist>, limit: Int = 50): SearchResult {
        val q = TextNorm.searchKey(query)
        if (q.isEmpty()) return SearchResult(emptyList(), emptyList(), emptyList())
        val m = Matcher(query)
        return SearchResult(
            songs = songs.filter { m.matches(it.title, it.artist, it.album) }.sortedBy { m.rank(it.title, it.artist, it.album) }.take(limit),
            albums = albums.filter { m.matches(it.title, it.artist) }.sortedBy { m.rank(it.title, it.artist) }.take(limit / 2),
            artists = artists.filter { m.matches(it.name) }.sortedBy { m.rank(it.name) }.take(limit / 2),
        )
    }

    // One query, matched against many items (the library, the Nava catalog).
    class Matcher(query: String) {
        private val raw = query
        private val q = TextNorm.searchKey(query)
        private val words = q.split(' ').filter { it.isNotEmpty() }
        val isEmpty get() = words.isEmpty()

        private fun direct(fields: Array<out String>): Boolean {
            val hay = fields.joinToString(" ") { TextNorm.searchKey(it) }
            return words.all { hay.contains(it) }
        }

        fun matches(vararg fields: String): Boolean =
            words.isNotEmpty() && (direct(fields) || SoundSearch.matches(raw, *fields))

        // 0 best. The first field is the name shown (title).
        fun rank(vararg fields: String): Int {
            if (!direct(fields)) return 4
            val k = TextNorm.searchKey(fields.first())
            return when {
                k == q -> 0
                k.startsWith(q) -> 1
                k.split(' ').any { it.startsWith(words.first()) } -> 2
                else -> 3
            }
        }
    }
}

// Persian text arrives in several spellings: Arabic yeh/kaf, diacritics,
// zero-width non-joiners, Persian or Arabic digits. Searching and sorting
// fold them together.
object TextNorm {
    private val map: Map<Char, Char> = mapOf(
        'ي' to 'ی', 'ى' to 'ی', 'ئ' to 'ی',
        'ك' to 'ک',
        'ة' to 'ه', 'ۀ' to 'ه',
        'أ' to 'ا', 'إ' to 'ا', 'آ' to 'ا', 'ٱ' to 'ا',
        'ؤ' to 'و',
        '۰' to '0', '۱' to '1', '۲' to '2', '۳' to '3', '۴' to '4',
        '۵' to '5', '۶' to '6', '۷' to '7', '۸' to '8', '۹' to '9',
        '٠' to '0', '١' to '1', '٢' to '2', '٣' to '3', '٤' to '4',
        '٥' to '5', '٦' to '6', '٧' to '7', '٨' to '8', '٩' to '9',
    )

    private fun isMark(c: Char): Boolean =
        c in '\u064B'..'\u065F' || c == '\u0670' || c == '\u0640' || // harakat, superscript alef, tatweel
            Character.getType(c) == Character.NON_SPACING_MARK.toInt()

    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        val decomposed = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
        for (c in decomposed) {
            if (isMark(c)) continue
            when (c) {
                '\u200C', '\u200D', '\u200E', '\u200F' -> sb.append(' ')
                else -> sb.append(map[c] ?: c.lowercaseChar())
            }
        }
        return sb.toString()
    }

    private val nonWord = Regex("[^\\p{L}\\p{N}]+")
    private val searchKeys = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun searchKey(s: String): String {
        searchKeys[s]?.let { return it }
        val k = fold(s).replace(nonWord, " ").trim()
        if (searchKeys.size > 50_000) searchKeys.clear()
        searchKeys[s] = k
        return k
    }

    // Leading "the " and punctuation do not decide the order.
    fun sortKey(s: String): String {
        val k = searchKey(s)
        return if (k.startsWith("the ")) k.substring(4) else k
    }
}
