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
    suspend fun import(song: Song, uri: Uri): Boolean {
        val text = readFile(uri) ?: return false
        return save(LyricsTarget(songId = song.id), text)
    }

    // ---- lyrics the user adds (phone and catalog songs, 1.5.2) ----

    // Goes up when the user's lyrics change, so the lyrics view reloads.
    private val versionState = kotlinx.coroutines.flow.MutableStateFlow(0)
    val version: kotlinx.coroutines.flow.StateFlow<Int> = versionState

    // The text of an .lrc or .txt file the user picked, or null when it is
    // too big or not text.
    suspend fun readFile(uri: Uri): String? = withContext(Dispatchers.IO) {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > LyricsInput.MAX_BYTES) return@use null
                }
                out.toByteArray()
            }
        }.getOrNull() ?: return@withContext null
        LyricsInput.text(bytes, ::decode)
    }

    // The user's own lyrics for a song, as typed or picked (null: none).
    suspend fun userText(t: LyricsTarget): String? = withContext(Dispatchers.IO) {
        runCatching {
            when {
                t.songId != null -> Nava.db.dao().lyrics(t.songId)
                t.catalogId != null -> Nava.db.dao().catalogLyrics(t.catalogId)
                else -> null
            }
        }.getOrNull()
    }

    // Saves pasted or picked lyrics: synced when the text has LRC time tags,
    // plain scrolling text otherwise. False when there is nothing to show.
    suspend fun save(t: LyricsTarget, raw: String): Boolean = withContext(Dispatchers.IO) {
        val text = LyricsInput.clean(raw) ?: return@withContext false
        val dao = Nava.db.dao()
        when {
            t.songId != null -> dao.putLyrics(LyricsEntity(t.songId, text))
            t.catalogId != null -> dao.putCatalogLyrics(com.navamusic.app.db.CatalogLyricsEntity(t.catalogId, text, System.currentTimeMillis()))
            else -> return@withContext false
        }
        forget(t)
        true
    }

    suspend fun remove(t: LyricsTarget) {
        withContext(Dispatchers.IO) {
            runCatching {
                when {
                    t.songId != null -> Nava.db.dao().removeLyrics(t.songId)
                    t.catalogId != null -> Nava.db.dao().removeCatalogLyrics(t.catalogId)
                }
            }
        }
        forget(t)
    }

    private fun forget(t: LyricsTarget) {
        t.songId?.let { cache.remove(it) }
        t.catalogId?.let { id -> catalogCache.snapshot().keys.filter { it.startsWith("$id|") }.forEach { catalogCache.remove(it) } }
        versionState.value = versionState.value + 1
    }

    // ---- lyrics the owner publishes with a Nava song ----

    private val catalogCache = LruCache<String, Result>(20)

    // From the phone's copy when there is one, otherwise through the mirrors
    // (raced; a filtered host costs nothing when another answers). Saved for
    // offline use. Null when there are none or no mirror answered.
    suspend fun loadCatalog(item: com.navamusic.app.catalog.CatalogItem, ownersToo: Boolean = true): Lyrics? {
        // The user's own lyrics for this song win over the owner's file.
        userText(LyricsTarget(catalogId = item.id))?.let { LrcParser.parse(it) }?.let { return it }
        if (!ownersToo) return null
        val url = item.lyricsUrl ?: return null
        val key = item.id + "|" + url
        catalogCache.get(key)?.let { return it.lyrics }
        val dir = File(context.filesDir, "catalog/lyrics").apply { mkdirs() }
        val file = File(dir, item.id.replace(Regex("[^A-Za-z0-9_-]"), "_") + "-" + Integer.toHexString(url.hashCode()) + ".lrc")
        val text = withContext(Dispatchers.IO) {
            runCatching { if (file.exists()) file.readText() else null }.getOrNull()
                ?: com.navamusic.app.catalog.Mirrors.race(
                    com.navamusic.app.catalog.Mirrors.alternatives(url), 10_000,
                    { com.navamusic.app.net.Http.text(it, 512 * 1024, 3000, 6000) },
                ) { t, _ -> t.takeIf { LrcParser.parse(it) != null } ?: error("empty") }?.first?.also { t ->
                    runCatching {
                        dir.listFiles { f -> f.name.startsWith(file.name.substringBeforeLast('-')) }?.forEach { it.delete() }
                        file.writeText(t)
                    }
                }
        } ?: return null
        val l = LrcParser.parse(text)
        catalogCache.put(key, Result(l))
        return l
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
