package com.navamusic.app.art

import java.io.File
import java.io.IOException
import java.security.MessageDigest

// Covers found online, kept on disk for good (in the app's files, so they
// survive restarts and are not cleared with the cache). Each track has a
// small record: the source url its cover came from, or a miss with the time
// to ask again. Pictures are stored once per source url, so the same picture
// is never downloaded twice, even for two tracks that share it. Everything on
// disk is read before anything goes to the network.
class CoverStore(private val dir: File) {
    data class Found(val urls: List<String>, val allAnswered: Boolean)
    data class Result(val file: File?, val miss: CoverRetryPolicy.Miss?)

    private val images get() = File(dir, "img").apply { mkdirs() }
    private val tracks get() = File(dir, "track").apply { mkdirs() }

    fun imageFor(url: String) = File(images, sha1(url) + ".jpg")
    private fun recordFor(track: String) = File(tracks, sha1(track))

    private fun record(track: String): String? = runCatching { recordFor(track).readText().trim() }.getOrNull()

    private fun write(track: String, text: String) {
        runCatching {
            val f = recordFor(track)
            val tmp = File(f.path + ".tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
        }
    }

    // The track's picture when it was found before and its file is still here.
    // Reading it marks it as recently used (at most once an hour), for trim.
    fun cached(track: String, nowMs: Long = System.currentTimeMillis()): File? {
        val r = record(track) ?: return null
        if (!r.startsWith(URL)) return null
        val f = imageFor(r.removePrefix(URL)).takeIf { it.exists() } ?: return null
        if (nowMs - f.lastModified() > 3_600_000L) runCatching { f.setLastModified(nowMs) }
        return f
    }

    // Where the track's saved picture came from (its url), or null.
    fun source(track: String): String? = record(track)?.takeIf { it.startsWith(URL) }?.removePrefix(URL)

    // ---- wrong covers ----
    //
    // A cover the user reports as wrong is never used again for that track:
    // its url and the picture's checksum are kept in the track's block list,
    // the track goes back to the placeholder, and a later lookup skips both.

    private val blocks get() = File(dir, "block").apply { mkdirs() }
    private fun blockFile(track: String) = File(blocks, sha1(track))

    fun blocked(track: String): Set<String> =
        runCatching { blockFile(track).readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }.getOrDefault(emptySet())

    // Blocks the track's current online cover. Returns the source that was
    // blocked, or null when the track has no online cover.
    fun report(track: String, nowMs: Long): String? {
        val url = source(track) ?: return null
        val img = imageFor(url)
        val hash = runCatching { HASH + sha1Bytes(img.readBytes()) }.getOrNull()
        runCatching { blockFile(track).appendText(listOfNotNull(url, hash).joinToString("\n", postfix = "\n")) }
        runCatching { File(dir, "reports.txt").appendText("$nowMs\t$track\t$url\n") }
        // Another track may still use the same picture; only the link goes.
        write(track, MISS + CoverRetryPolicy.encode(CoverRetryPolicy.Miss(1, nowMs, false)))
        return url
    }

    // ---- size ----

    fun usedBytes(): Long = images.listFiles()?.sumOf { it.length() } ?: 0L

    // Deletes the least recently used pictures until at most maxBytes are
    // kept (down to nine tenths, so it does not run on every save). Tracks
    // whose picture went are looked up again when they are next shown.
    fun trimTo(maxBytes: Long): Int {
        val files = images.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return 0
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

    // Every saved online picture and track record; block lists stay.
    fun clear() {
        images.listFiles()?.forEach { it.delete() }
        tracks.listFiles()?.forEach { it.delete() }
    }

    fun miss(track: String): CoverRetryPolicy.Miss? =
        record(track)?.takeIf { it.startsWith(MISS) }?.let { CoverRetryPolicy.decode(it.removePrefix(MISS)) }

    fun remember(track: String, url: String) = write(track, URL + url)

    fun forget(track: String) {
        recordFor(track).delete()
    }

    // Saves the picture at url once; a url already on disk is not fetched.
    fun saveImage(url: String, fetch: (String) -> ByteArray, encode: (ByteArray) -> ByteArray): File {
        val f = imageFor(url)
        if (f.exists()) return f
        val bytes = encode(fetch(url))
        if (bytes.isEmpty()) throw IOException("empty image")
        val tmp = File(f.path + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) throw IOException("could not store the image")
        return f
    }

    // Disk first. Only a track with no picture on disk, and no miss still
    // waiting out its retry time, asks the network: find gives the matching
    // pictures' urls, fetch downloads one (encode may shrink it before it is
    // stored). A miss is remembered with when to try again.
    suspend fun resolve(
        track: String,
        nowMs: Long,
        networkChangedMs: Long,
        find: suspend () -> Found,
        fetch: (String) -> ByteArray,
        encode: (ByteArray) -> ByteArray = { it },
        routeChangedMs: Long = 0L,
    ): Result {
        cached(track)?.let { return Result(it, null) }
        val old = miss(track)
        if (!CoverRetryPolicy.shouldTry(old, nowMs, networkChangedMs, routeChangedMs)) return Result(null, old)
        val found = find()
        val blocked = blocked(track)
        for (url in found.urls) {
            if (url in blocked) continue
            val f = runCatching { saveImage(url, fetch, encode) }.getOrNull() ?: continue
            if (blocked.isNotEmpty() && (HASH + sha1Bytes(f.readBytes())) in blocked) continue
            remember(track, url)
            return Result(f, null)
        }
        // "Not found" only when every source really answered and none had the
        // song. A source that could not be reached, or matching pictures that
        // could not be downloaded, is a network failure: short backoff.
        val notFound = found.allAnswered && found.urls.isEmpty()
        val attempts = if (old != null && old.allAnswered == notFound) old.attempts + 1 else 1
        val miss = CoverRetryPolicy.Miss(attempts, nowMs, notFound)
        write(track, MISS + CoverRetryPolicy.encode(miss))
        return Result(null, miss)
    }

    companion object {
        private const val URL = "url:"
        private const val MISS = "miss:"
        private const val HASH = "sha1:"

        fun sha1Bytes(b: ByteArray): String =
            MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }

        fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
