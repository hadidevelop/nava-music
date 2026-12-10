package com.navamusic.app.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class AudioTagsTest {
    private fun fixture(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("fixtures/$name")!!.readBytes()

    // Head (ftyp + moov) of the real file
    // https://uploadkon.ir/uploads/b6a310_26Bala-Ba-Tohi-Sami-Beigi.m4a
    @Test fun realM4aSample() {
        val tags = AudioTags.tags(ArraySource(fixture("sample_bala_ba_tohi_head.m4a")))
        assertNotNull(tags)
        assertEquals("Bala Ba Tohi", tags!!.title)
        assertEquals("Sami Beigi", tags.artist)
        assertEquals("Bala Ba Tohi", tags.album)
        assertFalse(tags.hasPicture)
        assertNull(tags.lyrics)
    }

    private fun syncsafe(n: Int) = byteArrayOf(((n shr 21) and 0x7f).toByte(), ((n shr 14) and 0x7f).toByte(), ((n shr 7) and 0x7f).toByte(), (n and 0x7f).toByte())
    private fun be32(n: Int) = byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())

    private fun frame(id: String, body: ByteArray) = id.toByteArray() + be32(body.size) + byteArrayOf(0, 0) + body

    @Test fun id3v23WithUsltAndTitle() {
        val lyric = "[00:01.00]سلام\n[00:02.00]دنیا"
        val uslt = byteArrayOf(3) + "fas".toByteArray() + byteArrayOf(0) + lyric.toByteArray(Charsets.UTF_8)
        val tit2 = byteArrayOf(3) + "عنوان".toByteArray(Charsets.UTF_8)
        val apic = byteArrayOf(0) + "image/jpeg".toByteArray() + byteArrayOf(0, 3, 0, 1, 2, 3)
        val frames = frame("TIT2", tit2) + frame("APIC", apic) + frame("USLT", uslt) + ByteArray(20)
        val file = "ID3".toByteArray() + byteArrayOf(3, 0, 0) + syncsafe(frames.size) + frames + ByteArray(100)
        val tags = AudioTags.tags(ArraySource(file))!!
        assertEquals("عنوان", tags.title)
        assertTrue(tags.hasPicture)
        assertEquals(lyric, tags.lyrics)
        assertTrue(LrcParser.parse(tags.lyrics!!) is Lyrics.Synced)
    }

    @Test fun syltBecomesLrc() {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1) + byteArrayOf(0))
        out.write("one".toByteArray() + byteArrayOf(0) + be32(1500))
        out.write("two".toByteArray() + byteArrayOf(0) + be32(61_250))
        val lrc = AudioTags.syltToLrc(out.toByteArray())!!
        assertEquals("[00:01.50]one\n[01:01.25]two\n", lrc)
    }

    @Test fun flacVorbisComments() {
        fun le32(n: Int) = byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte())
        val comments = listOf("TITLE=Gol", "ARTIST=Homayoun", "LYRICS=[00:03.00]x").map { it.toByteArray() }
        var body = le32(3) + "abc".toByteArray() + le32(comments.size)
        comments.forEach { body += le32(it.size) + it }
        val streaminfo = byteArrayOf(0, 0, 0, 34) + ByteArray(34)
        val vorbis = byteArrayOf(0x84.toByte(), 0, (body.size shr 8).toByte(), body.size.toByte()) + body
        val tags = AudioTags.tags(ArraySource("fLaC".toByteArray() + streaminfo + vorbis))!!
        assertEquals("Gol", tags.title)
        assertEquals("Homayoun", tags.artist)
        assertEquals("[00:03.00]x", tags.lyrics)
    }

    @Test fun unknownFormatIsNull() {
        assertNull(AudioTags.tags(ArraySource(ByteArray(64))))
        assertNull(AudioTags.tags(ArraySource(ByteArray(0))))
    }
}
