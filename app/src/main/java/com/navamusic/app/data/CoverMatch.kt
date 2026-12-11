package com.navamusic.app.data

// Deciding whether a cover found online is the cover of this exact song.
// A wrong cover is worse than none, so the rule is strict: the artist AND the
// title must both match (Persian, Arabic-script variants and Finglish are
// compared through a consonant skeleton), a remix, live or other version of
// the song is never taken for the original, and when the length is known on
// both sides it must agree within 3 seconds.
object CoverMatch {
    data class Candidate(
        val artist: String,
        val title: String,
        val artUrl: String,
        val durationSec: Int = 0,
        val album: String = "",
        // A page title where artist and title are not separated
        // ("دانلود آهنگ محسن یگانه رگ خواب"); used when artist/title are blank.
        val combined: String = "",
        val source: String = "",
    )

    private val versionWords = listOf(
        "remix", "rmx", "mix", "live", "acoustic", "instrumental", "karaoke", "cover", "edit", "version", "sped up", "slowed",
        "reverb", "8d", "mashup", "unplugged", "demo", "orchestral", "piano version", "bass boosted",
        "ریمیکس", "رمیکس", "میکس", "لایو", "زنده", "اجرای زنده", "بی کلام", "بیکلام", "آکوستیک", "اکوستیک", "کاور", "ورژن", "نسخه",
        "هوش مصنوعی", "کارائوکه", "تیزر", "ترکیبی", "موزیک ویدیو",
    ).map { TextNorm.searchKey(it) }

    // Words that are not part of a name on download pages.
    private val pageWords = setOf("دانلود", "اهنگ", "جدید", "به", "نام", "از", "با", "متن", "کیفیت", "mp3", "320", "128", "download", "song", "new", "music", "موزیک", "ترانه", "فول", "البوم")

    fun pick(artist: String, title: String, candidates: List<Candidate>, durationSec: Int = 0, album: String = ""): Candidate? =
        candidates.map { it to score(artist, title, durationSec, album, it) }.filter { it.second > 0.0 }.maxByOrNull { it.second }?.first

    // Pictures that are not a song's own cover: an artist photo, a site logo,
    // a placeholder, or a source's empty cover.
    private val genericPicture = Regex(
        "(?i)(/artists?/|/artist[-_]|[-_/]artist[-_.]|/images/artist/|placeholder|default[-_.]|no[-_]?image|no[-_]?cover|avatar|logo|site[-_]?icon|blank\\.|/cover//)",
    )

    fun isGenericPicture(url: String): Boolean = url.isBlank() || genericPicture.containsMatchIn(url)

    // 0 = rejected; above 0 = accepted, higher is better.
    fun score(artist: String, title: String, durationSec: Int, album: String, c: Candidate): Double {
        if (isGenericPicture(c.artUrl)) return 0.0
        val t = baseTitle(title)
        if (t.isEmpty() || LibraryGrouping.isUnknown(artist) || artist.isBlank()) return 0.0
        val ours = versionsIn(TextNorm.searchKey(title))
        if (c.artist.isBlank() && c.title.isBlank()) {
            if (c.combined.isBlank()) return 0.0
            val theirsKey = TextNorm.searchKey(c.combined)
            if (versionsIn(theirsKey) != ours) return 0.0
            if (!combinedMatches(artist, title, c.combined)) return 0.0
            val d = durationBonus(durationSec, c.durationSec) ?: return 0.0
            return 1.5 + d
        }
        if (versionsIn(TextNorm.searchKey(c.title)) != ours) return 0.0
        if (!sameTitle(t, baseTitle(c.title))) return 0.0
        if (!sameArtist(artist, c.artist)) return 0.0
        val d = durationBonus(durationSec, c.durationSec) ?: return 0.0
        val a = if (album.isNotBlank() && c.album.isNotBlank() && Translit.sameName(album, c.album)) 0.3 else 0.0
        return 2.0 + d + a
    }

    // null when both lengths are known and differ by more than 3 s.
    private fun durationBonus(ours: Int, theirs: Int): Double? = when {
        ours <= 0 || theirs <= 0 -> 0.0
        kotlin.math.abs(ours - theirs) <= 3 -> 0.5
        else -> null
    }

    private fun versionsIn(key: String): Set<String> {
        val padded = " $key "
        return versionWords.filter { padded.contains(" $it ") }.toSet()
    }

    // "Song (feat. X) [Remastered]" -> "song". A version note in brackets is
    // kept out of the name here but still checked by versionsIn.
    fun baseTitle(s: String): String =
        TextNorm.searchKey(
            s.replace(Regex("[\\[(].*?[\\])]"), " ")
                .replace(Regex("(?i)\\s(feat|ft)\\.?\\s.*"), "")
                .replace(Regex("\\s-\\s.*"), ""),
        )

    fun sameTitle(a: String, b: String): Boolean = a.isNotEmpty() && (a == b || Translit.sameName(a, b))

    fun artistsOf(s: String): List<String> =
        TextNorm.searchKey(s.replace(Regex("(?i)\\s(feat|ft|featuring|x)\\.?\\s"), ",").replace(Regex("\\s(و|and|&)\\s"), ","))
            .let { listOf(it) + s.split(',', '&', '،', '/', ';').map { p -> TextNorm.searchKey(p) } }
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    fun sameArtist(a: String, b: String): Boolean {
        val xs = artistsOf(a)
        val ys = artistsOf(b) + TextNorm.searchKey(b).split(Regex("\\s(و|and)\\s")).map { it.trim() }
        return xs.any { x -> ys.any { y -> x == y || Translit.sameName(x, y) } }
    }

    // The words of a page title, without "download song ... named", must be
    // exactly the artist's and the title's words (either order).
    fun combinedMatches(artist: String, title: String, combined: String): Boolean {
        val words = TextNorm.searchKey(combined).split(' ').filter { it.isNotEmpty() && it !in pageWords }
        val a = TextNorm.searchKey(artist).split(' ').filter { it.isNotEmpty() && it !in pageWords }
        val t = baseTitle(title).split(' ').filter { it.isNotEmpty() && it !in pageWords }
        if (a.isEmpty() || t.isEmpty()) return false
        fun eq(x: List<String>, y: List<String>) = x.size == y.size && x.indices.all { x[it] == y[it] || Translit.sameName(x[it], y[it]) }
        fun joinedEq(x: List<String>, y: List<String>) = Translit.sameName(x.joinToString(" "), y.joinToString(" ")) && Translit.skeleton(x.joinToString("")).length >= 4
        return eq(words, a + t) || eq(words, t + a) || joinedEq(words, a + t) || joinedEq(words, t + a)
    }
}

// Finglish <-> Persian: both sides reduced to a consonant skeleton. Vowels
// (and ا ع و ی, which are vowels as often as not) are left out, letters that
// sound alike fold together (ث س ص -> s, ز ذ ض ظ -> z, ق غ -> gh, ت ط -> t,
// ح ه -> h), doubled letters collapse and a word-final silent "h" drops.
object Translit {
    private val fa: Map<Char, String> = buildMap {
        "اآعءأإئؤویى".forEach { put(it, "") }
        put('ب', "b"); put('پ', "p"); put('ت', "t"); put('ط', "t"); put('ث', "s"); put('س', "s"); put('ص', "s")
        put('ج', "j"); put('چ', "ch"); put('ح', "h"); put('ه', "h"); put('خ', "kh"); put('د', "d")
        put('ذ', "z"); put('ز', "z"); put('ض', "z"); put('ظ', "z"); put('ر', "r"); put('ژ', "zh"); put('ش', "sh")
        put('غ', "gh"); put('ق', "gh"); put('ف', "f"); put('ک', "k"); put('گ', "g"); put('ل', "l"); put('م', "m"); put('ن', "n")
    }

    fun isPersian(s: String) = s.any { it in '\u0600'..'\u06FF' }

    private fun wordTokens(w: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < w.length) {
            val c = w[i]
            val two = if (i + 1 < w.length) w.substring(i, i + 2) else ""
            when {
                c in fa -> { fa.getValue(c).takeIf { it.isNotEmpty() }?.let(out::add); i++ }
                two in setOf("kh", "sh", "ch", "zh", "gh") -> { out += two; i += 2 }
                c in "aeiouyvw" -> i++
                c == 'q' -> { out += "gh"; i++ }
                c == 'c' -> { out += "k"; i++ }
                c == 'x' -> { out += "k"; out += "s"; i++ }
                c in 'a'..'z' || c.isDigit() -> { out += c.toString(); i++ }
                else -> i++
            }
        }
        // Collapse doubles, drop a final silent h on longer words.
        val d = out.filterIndexed { k, t -> k == 0 || out[k - 1] != t }.toMutableList()
        if (d.size >= 3 && d.last() == "h") d.removeAt(d.lastIndex)
        return d
    }

    fun skeleton(s: String): String =
        TextNorm.searchKey(s).split(' ').filter { it.isNotEmpty() }.joinToString("") { wordTokens(it).joinToString("") }

    // Same script: plain normalized equality. Different scripts: equal
    // skeletons of at least two sounds.
    fun sameName(a: String, b: String): Boolean {
        val x = TextNorm.searchKey(a)
        val y = TextNorm.searchKey(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y || x.replace(" ", "") == y.replace(" ", "")) return true
        val px = isPersian(x)
        val py = isPersian(y)
        val sx = skeleton(x)
        val sy = skeleton(y)
        // Two Persian spellings must be equal as written; two Finglish ones
        // ("Yeganeh"/"Yegane") or Finglish against Persian may differ in vowels.
        return when {
            px && py -> false
            !px && !py -> sx.length >= 4 && sx == sy
            // "VOODOO"/"وودو" reduce to one sound; the Latin side must still be a real word.
            else -> sx.isNotEmpty() && sx == sy && (if (px) y else x).replace(" ", "").length >= 3
        }
    }
}
