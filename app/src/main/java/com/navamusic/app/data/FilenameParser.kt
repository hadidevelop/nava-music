package com.navamusic.app.data

import java.net.URLDecoder

// Guesses title and artist from a file name when the file has no tags, the
// way Iranian download sites name files:
//   "b6a310_26Bala-Ba-Tohi-Sami-Beigi.m4a"  -> "Bala Ba Tohi" / "Sami Beigi"
//   "Nex1Music - Shadmehr Aghili - Taghdir (320).mp3" -> "Taghdir" / "Shadmehr Aghili"
//   "05. Mohsen Yeganeh - Behet Ghol Midam.mp3" -> "Behet Ghol Midam" / "Mohsen Yeganeh"
// Rules: drop the upload-host hash ("b6a310_"), site names, bitrate and
// bracketed tags, and a leading track number (also when glued to the first
// word: "26Bala"). "A - B" reads as artist - title. A dash-joined slug of
// three words or more reads as title words then a two-word artist name.
object FilenameParser {
    data class Guess(val title: String, val artist: String)

    // Site names that prefix or suffix downloaded files (compared without spaces/dashes, lowercased).
    private val sites = setOf(
        "nex1music", "nexmusic", "musicdel", "musicfa", "upmusic", "ahangify", "radiojavan", "rj",
        "mihanmusic", "avangmusic", "bia2music", "bia2", "ganja2music", "ganja2", "melovaz", "tehranmelody",
        "ahangestan", "popmusic", "irmusic", "musicir", "tarafdari", "mybia2music", "remixfa", "navahang",
        "musicema", "behmelody", "golsarmusic", "nicmusic", "panjtone", "irmp3", "ahangha", "uploadkon",
        "musico", "mp3", "320", "128", "64", "kbps", "hq", "lq", "320kbps", "128kbps",
    )

    private val hashPrefix = Regex("^(?=[0-9a-fA-F]*\\d)[0-9a-fA-F]{4,12}_")
    private val brackets = Regex("[\\[({【][^\\])}】]*[\\])}】]")
    private val domain = Regex("(?i)\\b(?:www\\.)?[a-z0-9-]+\\.(?:com|ir|net|org|info|me|co|io|fm)\\b")
    private val leadingNumber = Regex("^\\d{1,3}(?:[\\s._)\\-]+|(?=\\p{L}))")

    fun parse(fileName: String): Guess {
        var s = fileName.substringAfterLast('/')
        s = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
        s = s.substringBeforeLast('.', s).let { if (s.length - it.length in 2..5) it else s }
        s = hashPrefix.replace(s, "")
        s = s.replace('_', ' ')
        s = brackets.replace(s, " ")
        s = domain.replace(s, " ")
        s = s.replace('–', '-').replace('—', '-')

        val spaced = s.split(Regex("\\s+-\\s+")).map { it.trim() }.filter { it.isNotEmpty() }.filterNot { isSite(it) }
        if (spaced.size >= 2) {
            val artist = stripNumber(spaced[0])
            val title = spaced.drop(1).joinToString(" - ")
            if (artist.isNotEmpty()) return Guess(clean(title), clean(artist))
        }

        val one = spaced.firstOrNull() ?: s
        val words = one.split('-', ' ').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        while (words.isNotEmpty() && isSite(words.first())) words.removeAt(0)
        while (words.isNotEmpty() && isSite(words.last())) words.removeAt(words.size - 1)
        if (words.isNotEmpty()) {
            val first = stripNumber(words[0])
            if (first.isEmpty()) words.removeAt(0) else words[0] = first
        }
        val dashSlug = one.contains('-') && !one.contains(' ')
        return when {
            words.isEmpty() -> Guess(clean(one), "")
            dashSlug && words.size >= 3 -> Guess(words.dropLast(2).joinToString(" "), words.takeLast(2).joinToString(" "))
            dashSlug && words.size == 2 -> Guess(words[1], words[0])
            else -> Guess(words.joinToString(" "), "")
        }
    }

    // True when the title MediaStore gave is just the file name (no tags).
    fun looksLikeFileName(title: String, path: String): Boolean {
        val base = path.substringAfterLast('/').substringBeforeLast('.')
        return title.isBlank() || title == base || title == path.substringAfterLast('/')
    }

    private fun isSite(w: String): Boolean = w.lowercase().replace(Regex("[\\s.\\-]"), "") in sites

    private fun stripNumber(w: String): String = leadingNumber.replace(w.trim(), "").trim()

    private fun clean(s: String): String = s.replace(Regex("\\s+"), " ").trim().trim('-', '.', ' ')
}

// Picks the search result that really is the song: the artist must match
// and the title must be close, so "Tohi - Ba Man Miraghsi" is not taken for
// "Sami Beigi - Bala Ba Tohi".
object CoverMatch {
    data class Candidate(val artist: String, val title: String, val artUrl: String)

    fun pick(artist: String, title: String, candidates: List<Candidate>): Candidate? {
        val a = TextNorm.searchKey(artist)
        val t = baseTitle(title)
        if (t.isEmpty()) return null
        return candidates
            .map { it to score(a, t, it) }
            .filter { it.second >= 0.75 }
            .maxByOrNull { it.second }
            ?.first
    }

    private fun score(a: String, t: String, c: Candidate): Double {
        val ca = TextNorm.searchKey(c.artist)
        val ct = baseTitle(c.title)
        val artistOk = a.isEmpty() || ca == a || ca.contains(a) || a.contains(ca) && ca.isNotEmpty()
        if (!artistOk) return 0.0
        val ts = similarity(t, ct)
        return if (a.isEmpty()) ts * 0.9 else ts
    }

    // "Song (feat. X) [Remastered]" -> "song"
    fun baseTitle(s: String): String =
        TextNorm.searchKey(s.replace(Regex("[\\[(].*?[\\])]"), " ").substringBefore(" - ").replace(Regex("(?i)\\bfeat\\..*"), ""))

    // Word overlap (Dice) of the two titles.
    fun similarity(x: String, y: String): Double {
        if (x == y) return 1.0
        val wx = x.split(' ').filter { it.isNotEmpty() }.toSet()
        val wy = y.split(' ').filter { it.isNotEmpty() }.toSet()
        if (wx.isEmpty() || wy.isEmpty()) return 0.0
        return 2.0 * wx.intersect(wy).size / (wx.size + wy.size)
    }
}
