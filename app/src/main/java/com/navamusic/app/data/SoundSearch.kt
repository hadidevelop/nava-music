package com.navamusic.app.data

// Persian names are often typed in Latin letters ("Finglish") and the other
// way round: «ابی» and "Ebi", «محسن یگانه» and "Mohsen Yeganeh". Both
// spellings are reduced to the same skeleton of consonant sounds: vowels are
// dropped (Persian writes most of them only as ا و ی, Finglish spells them
// many ways), letters that sound the same fold together (س ص ث, ز ذ ض ظ,
// ت ط, ح ه, غ ق) and doubled letters count once. A word that starts with a
// vowel keeps a mark for it, so "Ebi" is not just "b".
object SoundSearch {
    private const val VOWEL_START = '\''

    private val persian: Map<Char, String> = mapOf(
        'ب' to "b", 'پ' to "p", 'ت' to "t", 'ط' to "t", 'ث' to "s", 'س' to "s", 'ص' to "s",
        'ج' to "j", 'ژ' to "j", 'چ' to "c", 'ح' to "h", 'ه' to "h", 'خ' to "x",
        'د' to "d", 'ذ' to "z", 'ز' to "z", 'ض' to "z", 'ظ' to "z", 'ر' to "r",
        'ش' to "S", 'ع' to "", 'غ' to "q", 'ق' to "q", 'ف' to "f", 'ک' to "k", 'گ' to "g",
        'ل' to "l", 'م' to "m", 'ن' to "n",
        // Vowel letters (و and ی are also v and y; both are dropped on the Latin side too).
        'ا' to "", 'و' to "", 'ی' to "", 'ء' to "",
    )

    private fun isPersianVowelStart(c: Char) = c == 'ا' || c == 'ع'

    private fun isLatinVowel(c: Char) = c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u'

    // The skeleton of one word (already folded by TextNorm: lower case,
    // Arabic letter forms mapped to Persian ones).
    fun word(w: String): String {
        if (w.isEmpty()) return ""
        val sb = StringBuilder(w.length + 1)
        val first = w[0]
        if (first in persian || first in '\u0600'..'\u06FF') {
            if (isPersianVowelStart(first)) sb.append(VOWEL_START)
            for ((i, c) in w.withIndex()) {
                // A final ه is a vowel ("Yeganeh", «یگانه»).
                if (c == 'ه' && i == w.length - 1 && i > 0) continue
                val m = persian[c] ?: if (c.isDigit()) c.toString() else ""
                sb.append(m)
            }
        } else {
            if (isLatinVowel(first)) sb.append(VOWEL_START)
            var i = 0
            while (i < w.length) {
                val c = w[i]
                val next = w.getOrNull(i + 1)
                if (next == 'h' && c in "skcgz") {
                    sb.append(when (c) { 's' -> "S"; 'k' -> "x"; 'c' -> "c"; 'g' -> "q"; else -> "j" })
                    i += 2
                    continue
                }
                when {
                    isLatinVowel(c) || c == 'y' || c == 'w' || c == 'v' -> {}
                    // A final h after a vowel is the vowel ("-eh", "-ah").
                    c == 'h' && i == w.length - 1 && i > 0 && isLatinVowel(w[i - 1]) -> {}
                    c == 'c' -> sb.append('k')
                    c == 'q' -> sb.append('q')
                    c in 'a'..'z' -> sb.append(c)
                    c.isDigit() -> sb.append(c)
                }
                i++
            }
        }
        // Doubled sounds count once ("Hassan", «حسن»).
        val out = StringBuilder(sb.length)
        for (c in sb) if (out.isEmpty() || out[out.length - 1] != c) out.append(c)
        return out.toString()
    }

    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    // Skeletons of every word of a text, cached like TextNorm.searchKey.
    fun words(text: String): List<String> {
        cache[text]?.let { return it }
        val k = TextNorm.searchKey(text).split(' ').filter { it.isNotEmpty() }.map(::word).filter { it.isNotEmpty() }
        if (cache.size > 50_000) cache.clear()
        cache[text] = k
        return k
    }

    // Whether every word of the query sounds like the start of a word in
    // one of the fields. A query word with no consonant at all ("a") does
    // not narrow anything and is left out; a query of only such words
    // matches nothing.
    fun matches(query: String, vararg fields: String): Boolean {
        val q = words(query).filter { it.any { c -> c != VOWEL_START } }
        if (q.isEmpty()) return false
        val hay = fields.flatMap { words(it) }
        return q.all { w -> hay.any { it.startsWith(w) } }
    }
}
