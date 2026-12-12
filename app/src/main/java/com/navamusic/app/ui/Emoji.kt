package com.navamusic.app.ui

// Emoji in text. The app font has none (they come from the system emoji
// font), so the font coverage test skips them and the Settings dedication
// draws them smaller.
object Emoji {
    fun isEmojiPart(cp: Int): Boolean =
        cp in 0x2600..0x27BF || // symbols and dingbats (the heart)
            cp in 0x1F000..0x1FAFF || // pictographs, regional indicators (flags)
            cp == 0xFE0F || cp == 0xFE0E || // emoji / text presentation
            cp in 0x1F3FB..0x1F3FF // skin tones

    // Char index ranges (inclusive) of each run of emoji code points.
    fun runs(text: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var i = 0
        var start = -1
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val n = Character.charCount(cp)
            if (isEmojiPart(cp)) {
                if (start < 0) start = i
            } else if (start >= 0) {
                out += start until i
                start = -1
            }
            i += n
        }
        if (start >= 0) out += start until text.length
        return out
    }
}
