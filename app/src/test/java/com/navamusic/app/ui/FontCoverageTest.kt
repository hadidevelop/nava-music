package com.navamusic.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

// The Estedad files are cut down to the characters the app shows
// (scripts/fonts/subset_estedad.py). Every character of every string
// resource, in every language, and the whole Persian alphabet must still be
// in each weight, or that text would fall back to another font.
class FontCoverageTest {
    private fun res(): File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    // Code points of the font's Unicode cmap (format 4 or 12).
    private fun cmap(bytes: ByteArray): Set<Int> {
        val b = ByteBuffer.wrap(bytes)
        val tables = b.getShort(4).toInt() and 0xFFFF
        var cmapAt = -1
        for (i in 0 until tables) {
            val rec = 12 + 16 * i
            val tag = String(bytes, rec, 4, Charsets.US_ASCII)
            if (tag == "cmap") cmapAt = b.getInt(rec + 8)
        }
        check(cmapAt >= 0) { "no cmap" }
        val subtables = b.getShort(cmapAt + 2).toInt() and 0xFFFF
        val out = HashSet<Int>()
        for (i in 0 until subtables) {
            val rec = cmapAt + 4 + 8 * i
            val platform = b.getShort(rec).toInt() and 0xFFFF
            val encoding = b.getShort(rec + 2).toInt() and 0xFFFF
            if (platform != 3 && platform != 0) continue
            if (platform == 3 && encoding != 1 && encoding != 10) continue
            val st = cmapAt + b.getInt(rec + 4)
            when (b.getShort(st).toInt() and 0xFFFF) {
                4 -> {
                    val segX2 = b.getShort(st + 6).toInt() and 0xFFFF
                    val ends = st + 14
                    val starts = ends + segX2 + 2
                    val deltas = starts + segX2
                    val offsets = deltas + segX2
                    for (s in 0 until segX2 / 2) {
                        val end = b.getShort(ends + 2 * s).toInt() and 0xFFFF
                        val start = b.getShort(starts + 2 * s).toInt() and 0xFFFF
                        val delta = b.getShort(deltas + 2 * s).toInt()
                        val ro = b.getShort(offsets + 2 * s).toInt() and 0xFFFF
                        for (c in start..end) {
                            if (c == 0xFFFF) continue
                            val glyph = if (ro == 0) (c + delta) and 0xFFFF
                            else {
                                val g = b.getShort(offsets + 2 * s + ro + 2 * (c - start)).toInt() and 0xFFFF
                                if (g == 0) 0 else (g + delta) and 0xFFFF
                            }
                            if (glyph != 0) out += c
                        }
                    }
                }
                12 -> {
                    val groups = b.getInt(st + 12)
                    for (g in 0 until groups) {
                        val at = st + 16 + 12 * g
                        for (c in b.getInt(at)..b.getInt(at + 4)) out += c
                    }
                }
            }
        }
        return out
    }

    private fun stringChars(): Set<Int> {
        val chars = HashSet<Int>()
        val dirs = res().listFiles { f -> f.isDirectory && f.name.startsWith("values") }.orEmpty()
        assertTrue(dirs.size >= 2)
        val item = Regex("<(string|item)\\b[^>]*>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL)
        for (d in dirs) for (f in d.listFiles { f -> f.name.endsWith(".xml") }.orEmpty()) {
            val text = f.readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
            for (m in item.findAll(text)) {
                val v = m.groupValues[2]
                    .replace(Regex("\\\\u([0-9a-fA-F]{4})")) { it.groupValues[1].toInt(16).toChar().toString() }
                    .replace(Regex("&#x([0-9a-fA-F]+);")) { String(Character.toChars(it.groupValues[1].toInt(16))) }
                    .replace(Regex("&#([0-9]+);")) { String(Character.toChars(it.groupValues[1].toInt())) }
                    .replace(Regex("&(amp|lt|gt|quot|apos);"), "")
                    .replace(Regex("\\\\[nt'\"@?]"), "")
                // Emoji (one approved string) come from the system emoji font.
                v.codePoints().forEach { if (it >= 0x20 && !Emoji.isEmojiPart(it)) chars += it }
            }
        }
        return chars
    }

    private val persian = "ابپتثجچحخدذرزژسشصضطظعغفقکگلمنوهیآأإؤئءةيكۀ" +
        "۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩،؛؟٫٬ـ«»" + "\u200c\u200d\u200e\u200f" +
        "ًٌٍَُِّْٰ"

    @Test fun everyWeightCoversTheStringsAndThePersianAlphabet() {
        val fonts = res().resolve("font").listFiles { f -> f.name.startsWith("estedad_") && f.name.endsWith(".ttf") }.orEmpty()
        assertTrue("four weights", fonts.size == 4)
        val ascii = (0x20..0x7E).toSet()
        val needed = stringChars() + persian.codePoints().toArray().toSet() + ascii
        assertTrue(needed.size > 120)
        for (f in fonts) {
            val have = cmap(f.readBytes())
            val missing = needed.filter { it !in have }.sorted()
            assertTrue("${f.name} lacks " + missing.joinToString { "U+%04X".format(it) }, missing.isEmpty())
        }
    }
}
