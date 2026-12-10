package com.navamusic.app.lyrics

import android.content.Context
import android.net.Uri
import android.util.LruCache
import com.navamusic.app.Nava
import com.navamusic.app.data.Song
import com.navamusic.app.db.LyricsEntity
import com.navamusic.app.library.MediaStoreScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

// Finds a song's lyrics: a file the user picked, an .lrc next to the song,
// or lyrics inside the file. Nothing is fetched from the internet.
class LyricsRepository(private val context: Context) {
    // Lyrics or null (none) per song.
    private val cache = LruCache<Long, Result>(40)

    private class Result(val lyrics: Lyrics?)

    suspend fun load(song: Song): Lyrics? {
        cache.get(song.id)?.let { return it.lyrics }
        val l = withContext(Dispatchers.IO) { find(song) }
        cache.put(song.id, Result(l))
        return l
    }

    private suspend fun find(song: Song): Lyrics? {
        runCatching { Nava.db.dao().lyrics(song.id) }.getOrNull()?.let { LrcParser.parse(it) }?.let { return it }
        sidecar(song)?.let { LrcParser.parse(it) }?.let { return it }
        return embedded(song)?.let { LrcParser.parse(it) }
    }

    // song.mp3 -> song.lrc (any case), readable where storage access allows it.
    private fun sidecar(song: Song): String? {
        if (song.path.isEmpty()) return null
        val base = song.path.substringBeforeLast('.')
        for (ext in listOf(".lrc", ".LRC", ".txt")) {
            val f = File(base + ext)
            val text = runCatching { if (f.canRead() && f.length() < 512 * 1024) readText(f) else null }.getOrNull()
            if (text != null) return text
        }
        return null
    }

    private fun readText(f: File): String {
        val bytes = f.readBytes()
        return decode(bytes)
    }

    // UTF-8 most of the time; old Persian LRC files are often Windows-1256.
    private fun decode(bytes: ByteArray): String {
        val utf8 = String(bytes, Charsets.UTF_8)
        if (!utf8.contains('\uFFFD')) return utf8
        return runCatching { String(bytes, charset("windows-1256")) }.getOrDefault(utf8)
    }

    private fun embedded(song: Song): String? = runCatching {
        context.contentResolver.openFileDescriptor(MediaStoreScanner.songUri(song.id), "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { ch -> AudioTags.read(ChannelSource(ch)) }
        }
    }.getOrNull()

    // A lyrics file the user chose for the song (from the player).
    suspend fun import(song: Song, uri: Uri): Boolean = withContext(Dispatchers.IO) {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: return@withContext false
        if (bytes.size > 1024 * 1024) return@withContext false
        val text = decode(bytes)
        if (LrcParser.parse(text) == null) return@withContext false
        Nava.db.dao().putLyrics(LyricsEntity(song.id, text))
        cache.remove(song.id)
        true
    }

    suspend fun removeImported(song: Song) {
        withContext(Dispatchers.IO) { Nava.db.dao().removeLyrics(song.id) }
        cache.remove(song.id)
    }

    private class ChannelSource(private val ch: FileChannel) : ByteSource {
        override val size: Long get() = ch.size()
        override fun read(pos: Long, len: Int): ByteArray {
            if (pos >= size || len <= 0) return ByteArray(0)
            val n = minOf(len.toLong(), size - pos).toInt()
            val buf = ByteBuffer.allocate(n)
            var p = pos
            while (buf.hasRemaining()) {
                val r = ch.read(buf, p)
                if (r <= 0) break
                p += r
            }
            return buf.array().copyOf(buf.position())
        }
    }
}
