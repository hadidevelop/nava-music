package com.navamusic.app.art

import com.navamusic.app.catalog.Mirrors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

// Covers of catalog songs (and other pictures at a url: playlists, artist
// photos) on disk, one file per song. A song is known by its catalog id and
// the path of its cover in the repo, never by the mirror the url came from,
// so a cover downloaded once is found again whichever mirror the catalog
// was read from and whichever screen asks. Each song keeps its own file,
// even when two songs point at the same picture.
class CatalogCovers(
    private val dir: File,
    // The picture's bytes, from whichever of the urls answers first; null
    // when none does. Already checked to be an image.
    private val download: suspend (List<String>) -> ByteArray?,
    // Shrinks a downloaded picture before it is saved.
    private val encode: (ByteArray) -> ByteArray = { it },
) {
    data class Key(val owner: String, val path: String) {
        // The file name: a checksum of both parts.
        val name: String get() = sha1("$owner|$path")
        // For memory caches and Compose keys.
        val id: String get() = "c:$owner|$path"
    }

    private val inFlight = ConcurrentHashMap<String, Deferred<File?>>()

    fun file(k: Key): File = File(dir, k.name + ".img")

    // The saved picture, or null. Reading it marks it as recently used (at
    // most once an hour), for trimming.
    fun cached(k: Key, nowMs: Long = System.currentTimeMillis()): File? {
        val f = file(k)
        if (!f.exists() || f.length() <= 0L) return null
        if (nowMs - f.lastModified() > 3_600_000L) runCatching { f.setLastModified(nowMs) }
        return f
    }

    // Moves a picture saved under an older name (the url's checksum) to the
    // song's own file, so an update does not download it again.
    fun adopt(k: Key, old: File): File? {
        if (!old.exists() || old.length() <= 0L) return null
        val f = file(k)
        dir.mkdirs()
        return runCatching { old.copyTo(f, overwrite = true); f }.getOrNull()
    }

    // The saved picture, or one downloaded now. However many screens ask for
    // the same song at once, it is downloaded once and they all get it.
    suspend fun get(k: Key, urls: List<String>, scope: CoroutineScope): File? {
        cached(k)?.let { return it }
        if (urls.isEmpty()) return null
        val fresh = scope.async(start = CoroutineStart.LAZY) {
            try {
                cached(k) ?: download(urls)?.let { save(k, encode(it)) }
            } finally {
                val me = coroutineContext[kotlinx.coroutines.Job]
                if (inFlight[k.name] === me) inFlight.remove(k.name)
            }
        }
        val running = inFlight.putIfAbsent(k.name, fresh)
        val job = if (running != null) { fresh.cancel(); running } else { fresh.start(); fresh }
        // Everyone waiting for this picture is counted; when the last one
        // goes away (its row scrolled off screen) the download is cancelled,
        // also while it still waits for a slot (NetScheduler).
        waiters.merge(k.name, 1, Int::plus)
        try {
            return job.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            // The download was dropped by someone else while this caller still
            // wants it: nothing now, it is asked for again on the next draw.
            if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive == true) return null
            if (waiters[k.name] == 1 && job.isActive) {
                job.cancel()
                inFlight.remove(k.name, job)
            }
            throw e
        } finally {
            waiters.compute(k.name) { _, n -> if (n == null || n <= 1) null else n - 1 }
        }
    }

    private val waiters = ConcurrentHashMap<String, Int>()

    fun inFlightCount(): Int = inFlight.size

    private fun save(k: Key, bytes: ByteArray): File? {
        dir.mkdirs()
        val f = file(k)
        val tmp = File(dir, k.name + ".tmp")
        return runCatching {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
            f
        }.getOrNull()
    }

    fun remove(k: Key) {
        file(k).delete()
    }

    // Every saved picture whose repo path is this one (a reported cover).
    fun removePath(path: String, keys: Collection<Key>) {
        keys.filter { it.path == path }.forEach(::remove)
    }

    fun usedBytes(): Long = dir.listFiles()?.filter { it.name.endsWith(".img") }?.sumOf { it.length() } ?: 0L

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    // Least recently used first, down to nine tenths of maxBytes.
    fun trimTo(maxBytes: Long): Int {
        val files = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".img") } ?: return 0
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return 0
        val target = maxBytes / 10 * 9
        var removed = 0
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= target) break
            val len = f.length()
            if (f.delete()) { total -= len; removed++ }
        }
        return removed
    }

    companion object {
        // A catalog song's cover: its id and the cover's path in the repo
        // (the same on every mirror). Null when it has no cover.
        fun songKey(id: String, coverUrl: String): Key? =
            if (coverUrl.isBlank()) null else Key("song:$id", Mirrors.cacheKey(coverUrl.trim()))

        // Any other picture at a url (playlist covers, artist photos).
        fun urlKey(url: String): Key? =
            if (url.isBlank()) null else Key("url", Mirrors.cacheKey(url.trim()))

        fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
