package com.navamusic.app.lyrics

// Lyrics a user pastes or picks from a file (.lrc or .txt), for a phone song
// (LyricsTarget.songId) or an Aviko Beat catalog song (catalogId).
data class LyricsTarget(val songId: Long? = null, val catalogId: String? = null)

object LyricsInput {
    const val MAX_BYTES = 512 * 1024
    const val MAX_CHARS = 64 * 1024

    // Tidied text worth saving, or null (empty, too long, or not lyrics).
    fun clean(raw: String): String? {
        val t = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
            .lines().joinToString("\n") { it.trimEnd() }.trim('\n', ' ')
        if (t.isBlank() || t.length > MAX_CHARS) return null
        if (LrcParser.parse(t) == null) return null
        return t
    }

    // Whether the text has LRC time tags (synced) or is plain.
    fun isSynced(text: String): Boolean = LrcParser.parse(text) is Lyrics.Synced

    // A picked file's bytes as text; null for a file that is not text (a
    // song or a picture picked by mistake: NUL bytes or many control codes).
    fun text(bytes: ByteArray, decode: (ByteArray) -> String): String? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        if (bytes.any { it == 0.toByte() }) return null
        val s = decode(bytes)
        val control = s.count { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }
        if (control > s.length / 50 + 2) return null
        return clean(s)
    }
}
