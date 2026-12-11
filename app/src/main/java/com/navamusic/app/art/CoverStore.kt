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
    fun cached(track: String): File? {
        val r = record(track) ?: return null
        if (!r.startsWith(URL)) return null
        return imageFor(r.removePrefix(URL)).takeIf { it.exists() }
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
    ): Result {
        cached(track)?.let { return Result(it, null) }
        val old = miss(track)
        if (!CoverRetryPolicy.shouldTry(old, nowMs, networkChangedMs)) return Result(null, old)
        val found = find()
        for (url in found.urls) {
            val f = runCatching { saveImage(url, fetch, encode) }.getOrNull() ?: continue
            remember(track, url)
            return Result(f, null)
        }
        val miss = CoverRetryPolicy.Miss((old?.attempts ?: 0) + 1, nowMs, found.allAnswered && found.urls.isEmpty())
        write(track, MISS + CoverRetryPolicy.encode(miss))
        return Result(null, miss)
    }

    companion object {
        private const val URL = "url:"
        private const val MISS = "miss:"

        fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
