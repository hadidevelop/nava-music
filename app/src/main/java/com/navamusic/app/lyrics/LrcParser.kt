package com.navamusic.app.lyrics

import androidx.compose.runtime.Immutable

@Immutable
sealed interface Lyrics {
    // Time-synced lines, sorted by time.
    @Immutable
    data class Synced(val lines: List<LyricLine>, val title: String = "", val artist: String = "") : Lyrics {
        // The line being sung at positionMs: the last one that started; -1 before the first.
        fun indexAt(positionMs: Long): Int {
            var lo = 0
            var hi = lines.size - 1
            var ans = -1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (lines[mid].timeMs <= positionMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
            }
            return ans
        }

        // When the line at index ends: the next line's start, or a few seconds on.
        fun endOf(index: Int): Long =
            if (index + 1 < lines.size) lines[index + 1].timeMs else lines[index].timeMs + 5_000
    }

    @Immutable
    data class Plain(val text: String) : Lyrics
}

@Immutable
data class LyricWord(val text: String, val startMs: Long)

@Immutable
data class LyricLine(
    val timeMs: Long,
    val text: String,
    // Per-word times from enhanced LRC (<mm:ss.xx>); empty when only the line is timed.
    val words: List<LyricWord> = emptyList(),
) {
    val isBreak: Boolean get() = text.isBlank()
}

// Reads LRC: [mm:ss.xx] lines (several stamps per line allowed), [offset:],
// [ti:]/[ar:] tags, and enhanced <mm:ss.xx> word stamps for karaoke. Text
// without any time stamp is plain lyrics.
object LrcParser {
    private val lineStamp = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val wordStamp = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val tag = Regex("""^\[([a-zA-Z#]+):(.*)]\s*$""")

    fun parse(raw: String): Lyrics? {
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        if (text.isBlank()) return null
        var offset = 0L
        var title = ""
        var artist = ""
        val lines = ArrayList<LyricLine>()
        var sawStamp = false

        for (rawLine in text.split('\n')) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val t = tag.matchEntire(line)
            if (t != null && !lineStamp.containsMatchIn(line)) {
                val value = t.groupValues[2].trim()
                when (t.groupValues[1].lowercase()) {
                    "offset" -> offset = value.removePrefix("+").toLongOrNull() ?: 0L
                    "ti" -> title = value
                    "ar" -> artist = value
                }
                continue
            }
            // Leading stamps: [00:12.00][00:40.50]text
            val stamps = ArrayList<Long>()
            var rest = line
            while (true) {
                val m = lineStamp.find(rest) ?: break
                if (m.range.first != 0) break
                stamps += toMs(m)
                rest = rest.substring(m.range.last + 1)
            }
            if (stamps.isEmpty()) continue
            sawStamp = true
            val (lineText, words) = parseWords(rest)
            for (s in stamps) {
                // Word times are absolute; a repeated line shifts them with it.
                val shift = if (words.isNotEmpty()) s - stamps.first() else 0
                lines += LyricLine(
                    timeMs = (s - offset).coerceAtLeast(0),
                    text = lineText,
                    words = words.map { it.copy(startMs = (it.startMs + shift - offset).coerceAtLeast(0)) },
                )
            }
        }
        if (!sawStamp) {
            val plain = text.lines().filterNot { tag.matchEntire(it.trim()) != null }.joinToString("\n").trim()
            return if (plain.isEmpty()) null else Lyrics.Plain(plain)
        }
        lines.sortBy { it.timeMs }
        // Drop trailing empty breaks; keep inner ones (instrumental parts).
        while (lines.isNotEmpty() && lines.last().isBreak) lines.removeAt(lines.size - 1)
        if (lines.isEmpty()) return null
        return Lyrics.Synced(lines, title, artist)
    }

    private fun parseWords(rest: String): Pair<String, List<LyricWord>> {
        if (!wordStamp.containsMatchIn(rest)) return rest.trim() to emptyList()
        val words = ArrayList<LyricWord>()
        val matches = wordStamp.findAll(rest).toList()
        val lead = rest.substring(0, matches.first().range.first)
        if (lead.isNotBlank()) words += LyricWord(lead, toMs(matches.first()))
        for ((i, m) in matches.withIndex()) {
            val end = if (i + 1 < matches.size) matches[i + 1].range.first else rest.length
            val w = rest.substring(m.range.last + 1, end)
            if (w.isNotEmpty()) words += LyricWord(w, toMs(m))
        }
        val plain = words.joinToString("") { it.text }.replace(Regex("\\s+"), " ").trim()
        return plain to words.filter { it.text.isNotBlank() }.map { it.copy(text = it.text) }
    }

    private fun toMs(m: MatchResult): Long {
        val min = m.groupValues[1].toLong()
        val sec = m.groupValues[2].toLong()
        val frac = m.groupValues[3]
        val ms = when (frac.length) {
            0 -> 0L
            1 -> frac.toLong() * 100
            2 -> frac.toLong() * 10
            else -> frac.take(3).toLong()
        }
        return min * 60_000 + sec * 1000 + ms
    }
}
