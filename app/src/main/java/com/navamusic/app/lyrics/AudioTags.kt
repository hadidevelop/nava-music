package com.navamusic.app.lyrics

import java.nio.charset.Charset

// Random access to a file's bytes: a FileChannel on the device, an array in tests.
interface ByteSource {
    val size: Long
    fun read(pos: Long, len: Int): ByteArray
}

class ArraySource(private val bytes: ByteArray) : ByteSource {
    override val size: Long get() = bytes.size.toLong()
    override fun read(pos: Long, len: Int): ByteArray {
        if (pos >= bytes.size) return ByteArray(0)
        val end = minOf(bytes.size.toLong(), pos + len).toInt()
        return bytes.copyOfRange(pos.toInt(), end)
    }
}

// The tags read from inside an audio file.
data class FileTags(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    // Raw lyrics text (LRC or plain) for LrcParser.
    val lyrics: String? = null,
    val hasPicture: Boolean = false,
)

// Reads tags stored inside the audio file without Android: ID3v2 (MP3:
// TIT2/TPE1/TALB, APIC, USLT/SYLT/TXXX:LYRICS), FLAC Vorbis comments and
// PICTURE, and MP4/M4A atoms (©nam ©ART ©alb covr ©lyr).
object AudioTags {
    private const val MAX_FRAME = 512 * 1024

    fun read(src: ByteSource): String? = tags(src)?.lyrics

    fun tags(src: ByteSource): FileTags? = try {
        val head = src.read(0, 12)
        when {
            head.size >= 10 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() -> id3(src)
            head.size >= 4 && String(head, 0, 4, Charsets.ISO_8859_1) == "fLaC" -> flac(src)
            head.size >= 8 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> mp4(src)
            else -> null
        }
    } catch (_: Exception) {
        null
    }

    // ---------- ID3v2 ----------
    private fun id3(src: ByteSource): FileTags {
        val h = src.read(0, 10)
        val major = h[3].toInt()
        val flags = h[5].toInt()
        val tagSize = syncsafe(h, 6)
        var pos = 10L
        if (flags and 0x40 != 0 && major >= 3) {
            // Extended header: skip it.
            val e = src.read(pos, 4)
            pos += if (major == 4) syncsafe(e, 0) else (be32(e, 0) + 4)
        }
        val end = minOf(10L + tagSize, src.size)
        var uslt: String? = null
        var sylt: String? = null
        var txxx: String? = null
        var title = ""
        var artist = ""
        var album = ""
        var picture = false
        while (pos + (if (major == 2) 6 else 10) <= end) {
            val idLen = if (major == 2) 3 else 4
            val fh = src.read(pos, if (major == 2) 6 else 10)
            val id = String(fh, 0, idLen, Charsets.ISO_8859_1)
            if (id[0] == 0.toChar()) break // padding
            val size = when (major) {
                2 -> ((fh[3].toInt() and 0xff) shl 16) or ((fh[4].toInt() and 0xff) shl 8) or (fh[5].toInt() and 0xff)
                4 -> syncsafe(fh, 4)
                else -> be32(fh, 4)
            }
            val dataPos = pos + fh.size
            if (size <= 0 || dataPos + size > end) break
            if (id == "APIC" || id == "PIC") picture = true
            if (size <= MAX_FRAME) {
                when (id) {
                    "TIT2", "TT2" -> title = textFrame(src.read(dataPos, size))
                    "TPE1", "TP1" -> artist = textFrame(src.read(dataPos, size))
                    "TALB", "TAL" -> album = textFrame(src.read(dataPos, size))
                    "USLT", "ULT" -> if (uslt == null) uslt = usltText(src.read(dataPos, size))
                    "SYLT", "SLT" -> if (sylt == null) sylt = syltToLrc(src.read(dataPos, size))
                    "TXXX", "TXX" -> if (txxx == null) txxx = txxxLyrics(src.read(dataPos, size))
                }
            }
            pos = dataPos + size
        }
        // Timed lyrics win: SYLT, then USLT/TXXX holding LRC, then plain.
        val candidates = listOfNotNull(sylt, uslt, txxx).filter { it.isNotBlank() }
        val lyrics = candidates.firstOrNull { LrcParser.parse(it) is Lyrics.Synced } ?: candidates.firstOrNull()
        return FileTags(title, artist, album, lyrics, picture)
    }

    private fun textFrame(b: ByteArray): String {
        if (b.isEmpty()) return ""
        val enc = b[0].toInt()
        // v2.4 may hold several values split by NUL; the first one names it.
        return decode(b, 1, b.size, enc).split('\u0000').first().trim()
    }

    private fun charset(enc: Int): Charset = when (enc) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    // Index just after the terminator of a string starting at from.
    private fun skipString(b: ByteArray, from: Int, enc: Int): Int {
        if (enc == 1 || enc == 2) {
            var i = from
            while (i + 1 < b.size) {
                if (b[i].toInt() == 0 && b[i + 1].toInt() == 0) return i + 2
                i += 2
            }
            return b.size
        }
        var i = from
        while (i < b.size && b[i].toInt() != 0) i++
        return minOf(i + 1, b.size)
    }

    private fun decode(b: ByteArray, from: Int, to: Int, enc: Int): String {
        if (to <= from) return ""
        return String(b, from, to - from, charset(enc)).trimEnd('\u0000')
    }

    internal fun usltText(b: ByteArray): String? {
        if (b.size < 5) return null
        val enc = b[0].toInt()
        val textStart = skipString(b, 4, enc)
        return decode(b, textStart, b.size, enc).trim().ifEmpty { null }
    }

    private fun txxxLyrics(b: ByteArray): String? {
        if (b.size < 2) return null
        val enc = b[0].toInt()
        val descEnd = skipString(b, 1, enc)
        val desc = decode(b, 1, descEnd, enc).trim().uppercase()
        if (desc != "LYRICS" && desc != "UNSYNCEDLYRICS") return null
        return decode(b, descEnd, b.size, enc).trim().ifEmpty { null }
    }

    // SYLT with millisecond stamps becomes LRC text.
    internal fun syltToLrc(b: ByteArray): String? {
        if (b.size < 7) return null
        val enc = b[0].toInt()
        val format = b[4].toInt() // 1 = MPEG frames, 2 = milliseconds
        if (format != 2) return null
        var i = skipString(b, 6, enc)
        val sb = StringBuilder()
        while (i < b.size) {
            val textEnd = skipString(b, i, enc)
            val termLen = if (enc == 1 || enc == 2) 2 else 1
            val text = decode(b, i, maxOf(i, textEnd - termLen), enc)
            if (textEnd + 4 > b.size) break
            val ms = be32(b, textEnd).toLong()
            sb.append(stamp(ms)).append(text.trim('\n', '\r')).append('\n')
            i = textEnd + 4
        }
        return sb.toString().ifBlank { null }
    }

    private fun stamp(ms: Long): String {
        val m = ms / 60000
        val s = (ms / 1000) % 60
        val cs = (ms % 1000) / 10
        return "[%02d:%02d.%02d]".format(m, s, cs)
    }

    // ---------- FLAC ----------
    private fun flac(src: ByteSource): FileTags {
        var pos = 4L
        var tags = FileTags()
        var picture = false
        while (pos + 4 <= src.size) {
            val h = src.read(pos, 4)
            val last = h[0].toInt() and 0x80 != 0
            val type = h[0].toInt() and 0x7f
            val len = ((h[1].toInt() and 0xff) shl 16) or ((h[2].toInt() and 0xff) shl 8) or (h[3].toInt() and 0xff)
            if (type == 6) picture = true
            if (type == 4 && len in 8..(4 * 1024 * 1024)) {
                tags = vorbis(src.read(pos + 4, len))
            }
            pos += 4 + len
            if (last) break
        }
        return tags.copy(hasPicture = picture)
    }

    internal fun vorbisLyrics(b: ByteArray): String? = vorbis(b).lyrics

    internal fun vorbis(b: ByteArray): FileTags {
        val c = vorbisComments(b)
        return FileTags(
            title = c["TITLE"].orEmpty(),
            artist = c["ARTIST"].orEmpty(),
            album = c["ALBUM"].orEmpty(),
            lyrics = c["LYRICS"] ?: c["UNSYNCEDLYRICS"],
        )
    }

    private fun vorbisComments(b: ByteArray): Map<String, String> {
        val out = HashMap<String, String>()
        var i = 0
        val vendorLen = le32(b, i); i += 4 + vendorLen
        if (i + 4 > b.size) return out
        val count = le32(b, i); i += 4
        repeat(count) {
            if (i + 4 > b.size) return out
            val len = le32(b, i); i += 4
            if (len < 0 || i + len > b.size) return out
            val c = String(b, i, len, Charsets.UTF_8); i += len
            val eq = c.indexOf('=')
            if (eq > 0) out.putIfAbsent(c.substring(0, eq).uppercase(), c.substring(eq + 1))
        }
        return out
    }

    // ---------- MP4 ----------
    private val containers = setOf("moov", "udta", "meta", "ilst")

    private fun mp4(src: ByteSource): FileTags {
        val found = HashMap<String, String>()
        atoms(src, 0, src.size, 0, found)
        return FileTags(
            title = found["\u00A9nam"].orEmpty(),
            artist = found["\u00A9ART"] ?: found["aART"].orEmpty(),
            album = found["\u00A9alb"].orEmpty(),
            lyrics = found["\u00A9lyr"],
            hasPicture = found.containsKey("covr"),
        )
    }

    private val textAtoms = setOf("\u00A9nam", "\u00A9ART", "aART", "\u00A9alb", "\u00A9lyr")

    private fun atoms(src: ByteSource, from: Long, to: Long, depth: Int, found: MutableMap<String, String>) {
        if (depth > 6) return
        var pos = from
        while (pos + 8 <= to) {
            val h = src.read(pos, 16)
            if (h.size < 8) return
            var size = be32(h, 0).toLong() and 0xffffffffL
            val type = String(h, 4, 4, Charsets.ISO_8859_1)
            var header = 8L
            if (size == 1L && h.size >= 16) { size = be64(h, 8); header = 16 }
            if (size == 0L) size = to - pos
            if (size < header || pos + size > to) return
            when {
                type == "covr" -> found["covr"] = ""
                type in textAtoms -> {
                    val body = src.read(pos + header, minOf(size - header, MAX_FRAME.toLong()).toInt())
                    // data atom: size, "data", 4 type, 4 locale, text
                    if (body.size > 16 && String(body, 4, 4, Charsets.ISO_8859_1) == "data") {
                        val dataSize = minOf(be32(body, 0), body.size)
                        val text = String(body, 16, dataSize - 16, Charsets.UTF_8)
                        if (text.isNotBlank()) found[type] = text
                    }
                }
                type in containers -> {
                    // meta is a full atom: 4 bytes of version/flags first.
                    val skip = if (type == "meta") 4 else 0
                    atoms(src, pos + header + skip, pos + size, depth + 1, found)
                }
            }
            pos += size
        }
    }

    // ---------- bytes ----------
    private fun syncsafe(b: ByteArray, i: Int) =
        ((b[i].toInt() and 0x7f) shl 21) or ((b[i + 1].toInt() and 0x7f) shl 14) or
            ((b[i + 2].toInt() and 0x7f) shl 7) or (b[i + 3].toInt() and 0x7f)

    private fun be32(b: ByteArray, i: Int) =
        ((b[i].toInt() and 0xff) shl 24) or ((b[i + 1].toInt() and 0xff) shl 16) or
            ((b[i + 2].toInt() and 0xff) shl 8) or (b[i + 3].toInt() and 0xff)

    private fun be64(b: ByteArray, i: Int): Long =
        (be32(b, i).toLong() shl 32) or (be32(b, i + 4).toLong() and 0xffffffffL)

    private fun le32(b: ByteArray, i: Int) =
        (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8) or
            ((b[i + 2].toInt() and 0xff) shl 16) or ((b[i + 3].toInt() and 0xff) shl 24)
}
