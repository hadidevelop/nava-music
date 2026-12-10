package com.navamusic.app.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.util.LruCache
import android.util.Size
import androidx.compose.runtime.Immutable
import androidx.palette.graphics.Palette
import com.navamusic.app.BuildConfig
import com.navamusic.app.Settings
import com.navamusic.app.data.CoverMatch
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import com.navamusic.app.data.TextNorm
import com.navamusic.app.library.MediaStoreScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

@Immutable
data class ArtColors(
    val dominant: Int,
    val vibrant: Int,
    val dark: Int,
    val light: Int,
)

// Covers for songs, stations and links. A song's own picture first (inside
// the file, via MediaStore); then a cover found online by artist and title
// (iTunes, then Deezer), saved to disk; when nothing is found the UI draws a
// generated cover. Online lookups are one at a time, lazy, never on the main
// thread, and paused while offline or after a failure.
@OptIn(ExperimentalCoroutinesApi::class)
object Artwork {
    private lateinit var appContext: Context
    private val io = Dispatchers.IO.limitedParallelism(3)
    private val net = Dispatchers.IO.limitedParallelism(2)

    private val memory: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).coerceAtMost(48L * 1024 * 1024).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    // Songs known to have no picture inside: not decoded again this run.
    private val noEmbedded: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val colors = LruCache<String, ArtColors>(64)

    private val onlineLock = Mutex()
    @Volatile private var pausedUntil = 0L
    @Volatile private var lastRequest = 0L

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private val coverDir by lazy { File(appContext.filesDir, "covers").apply { mkdirs() } }

    // ---- songs ----

    // What is already in memory, without waiting (no flash of a placeholder).
    // Tests and screenshots: a ready picture for a song, both sizes.
    @androidx.annotation.VisibleForTesting
    fun putForTest(songId: Long, bitmap: Bitmap) {
        memory.put("s:$songId:720", bitmap)
        memory.put("s:$songId:200", Bitmap.createScaledBitmap(bitmap, 200, 200, true))
    }

    fun peekSong(id: Long, sizePx: Int): Bitmap? = memory.get("s:$id:${if (sizePx > 256) 720 else 200}")
    fun peekUrl(url: String, sizePx: Int): Bitmap? = memory.get("u:$url:${if (sizePx > 256) 720 else 200}")

    suspend fun song(song: Song, sizePx: Int, online: Boolean = true): Bitmap? {
        val bucket = if (sizePx > 256) 720 else 200
        val key = "s:${song.id}:$bucket"
        memory.get(key)?.let { return it }
        val embedded = if (song.id in noEmbedded) null else withContext(io) { embedded(song, bucket) }
        if (embedded != null) {
            memory.put(key, embedded)
            return embedded
        }
        noEmbedded += song.id
        val file = onlineCover(song.artist, song.title, online) ?: return null
        val bmp = withContext(io) { decodeFile(file, bucket) } ?: return null
        memory.put(key, bmp)
        return bmp
    }

    private fun embedded(song: Song, size: Int): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val b = appContext.contentResolver.loadThumbnail(MediaStoreScanner.songUri(song.id), Size(size, size), null)
            // Palette and scaling need pixels in memory, not a hardware bitmap.
            if (Build.VERSION.SDK_INT >= 26 && b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        } else {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(appContext, MediaStoreScanner.songUri(song.id))
                r.embeddedPicture?.let { decodeBytes(it, size) }
            } finally {
                runCatching { r.release() }
            }
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    // ---- online covers ----

    private fun cacheName(artist: String, title: String): String {
        val k = TextNorm.searchKey(if (LibraryGrouping.isUnknown(artist)) "" else artist) + "|" + TextNorm.searchKey(title)
        return MessageDigest.getInstance("SHA-1").digest(k.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    // The saved cover for artist/title, looked up online when missing.
    suspend fun onlineCover(artist: String, title: String, allowNetwork: Boolean = true): File? {
        // Without an artist a title alone finds too many wrong covers.
        if (title.isBlank() || LibraryGrouping.isUnknown(artist)) return null
        val name = cacheName(artist, title)
        val file = File(coverDir, "$name.jpg")
        val none = File(coverDir, "$name.none")
        if (file.exists()) return file
        // A "not found" answer is kept a week.
        if (none.exists() && System.currentTimeMillis() - none.lastModified() < 7L * 24 * 3600 * 1000) return null
        if (!allowNetwork || !Settings.value.onlineCovers || !isOnline()) return null
        return withContext(net) {
            onlineLock.withLock {
                if (file.exists()) return@withLock file
                if (SystemClock.elapsedRealtime() < pausedUntil) return@withLock null
                // iTunes allows about 20 searches a minute.
                val wait = 700 - (SystemClock.elapsedRealtime() - lastRequest)
                if (wait > 0) delay(wait)
                lastRequest = SystemClock.elapsedRealtime()
                try {
                    val url = search(artist, title)
                    if (url == null) {
                        none.writeText("")
                        null
                    } else {
                        val bytes = httpBytes(url, 4 * 1024 * 1024)
                        // Only real images are saved.
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        if (bounds.outWidth <= 0) throw IOException("not an image")
                        val tmp = File(coverDir, "$name.tmp")
                        tmp.writeBytes(bytes)
                        tmp.renameTo(file)
                        file
                    }
                } catch (_: Exception) {
                    // Network trouble (filtering, offline): try again later, quietly.
                    pausedUntil = SystemClock.elapsedRealtime() + 90_000
                    null
                }
            }
        }
    }

    private fun search(artist: String, title: String): String? {
        val a = if (LibraryGrouping.isUnknown(artist)) "" else artist
        val term = URLEncoder.encode("$a $title".trim(), "UTF-8")
        var failures = 0
        try {
            val it = CoverSearchJson.itunes(httpText("https://itunes.apple.com/search?term=$term&entity=song&limit=10"))
            CoverMatch.pick(a, title, it)?.let { return it.artUrl }
        } catch (_: Exception) {
            failures++
        }
        try {
            val dz = CoverSearchJson.deezer(httpText("https://api.deezer.com/search?q=$term&limit=10"))
            CoverMatch.pick(a, title, dz)?.let { return it.artUrl }
        } catch (_: Exception) {
            failures++
        }
        if (failures == 2) throw IOException("both searches failed")
        return null
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 7000
        c.readTimeout = 12000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "NavaMusic/${BuildConfig.VERSION_NAME}")
        return c
    }

    private fun httpText(url: String): String = String(httpBytes(url, 512 * 1024), Charsets.UTF_8)

    private fun httpBytes(url: String, max: Int): ByteArray {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) throw IOException("too big")
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }

    fun isOnline(): Boolean = runCatching {
        val cm = appContext.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    // ---- pictures by url (station logos) and by artist/title (links) ----

    suspend fun url(url: String, sizePx: Int): Bitmap? {
        if (url.isBlank()) return null
        val key = "u:$url:${if (sizePx > 256) 720 else 200}"
        memory.get(key)?.let { return it }
        val name = MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val file = File(appContext.cacheDir, "logos/$name").apply { parentFile?.mkdirs() }
        val bmp = withContext(net) {
            try {
                if (!file.exists()) {
                    if (!isOnline() || SystemClock.elapsedRealtime() < pausedUntil) return@withContext null
                    file.writeBytes(httpBytes(url, 1024 * 1024))
                }
                decodeFile(file, if (sizePx > 256) 720 else 200)
            } catch (_: Exception) {
                null
            }
        } ?: return null
        memory.put(key, bmp)
        return bmp
    }

    suspend fun byName(artist: String, title: String, sizePx: Int): Bitmap? {
        val f = onlineCover(artist, title) ?: return null
        val key = "n:${f.name}:${if (sizePx > 256) 720 else 200}"
        memory.get(key)?.let { return it }
        return withContext(io) { decodeFile(f, if (sizePx > 256) 720 else 200) }?.also { memory.put(key, it) }
    }

    // The saved online cover file of a song, for the notification.
    fun cachedCoverFile(artist: String, title: String): File? =
        if (!::appContext.isInitialized) null else File(coverDir, cacheName(artist, title) + ".jpg").takeIf { it.exists() }

    // ---- decoding ----

    private fun sample(w: Int, h: Int, target: Int): Int {
        var s = 1
        while (w / (s * 2) >= target && h / (s * 2) >= target) s *= 2
        return s
    }

    private fun decodeBytes(b: ByteArray, size: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0) return null
        return BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply {
            inSampleSize = sample(o.outWidth, o.outHeight, size)
        })
    }

    private fun decodeFile(f: File, size: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) null
        else BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample(o.outWidth, o.outHeight, size) })
    } catch (_: OutOfMemoryError) {
        null
    }

    // ---- colors ----

    suspend fun colors(key: String, bitmap: Bitmap): ArtColors {
        colors.get(key)?.let { return it }
        val c = withContext(Dispatchers.Default) {
            val safe = if (Build.VERSION.SDK_INT >= 26 && bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
            val p = Palette.from(safe).maximumColorCount(12).resizeBitmapArea(96 * 96).generate()
            val dom = p.getDominantColor(0xFF3A2D6B.toInt())
            ArtColors(
                dominant = dom,
                vibrant = p.getVibrantColor(p.getLightVibrantColor(dom)),
                dark = p.getDarkMutedColor(p.getDarkVibrantColor(dom)),
                light = p.getLightMutedColor(p.getLightVibrantColor(dom)),
            )
        }
        colors.put(key, c)
        return c
    }
}
