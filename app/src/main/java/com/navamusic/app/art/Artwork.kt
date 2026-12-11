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
import com.navamusic.app.Settings
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import com.navamusic.app.data.TextNorm
import com.navamusic.app.library.MediaStoreScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.navamusic.app.net.Http
import java.io.File
import java.io.IOException
import java.security.MessageDigest

@Immutable
data class ArtColors(
    val dominant: Int,
    val vibrant: Int,
    val dark: Int,
    val light: Int,
)

// Covers for songs, catalog songs and links. A cover the user picked first,
// then the song's own picture (inside the file, via MediaStore), then one
// found online for this exact song (see CoverFinder), saved to disk; until
// then the UI shows a quiet placeholder and fades the real cover in when it
// arrives. A miss is never final: it is retried with a backoff and whenever
// the network changes (a VPN going on, Wi-Fi coming back).
@OptIn(ExperimentalCoroutinesApi::class)
object Artwork {
    private lateinit var appContext: Context
    private val io = Dispatchers.IO.limitedParallelism(4)
    private val net = Dispatchers.IO.limitedParallelism(2)

    private val memory: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).coerceAtMost(48L * 1024 * 1024).toInt(),
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    // Songs known to have no picture inside: not decoded again this run.
    private val noEmbedded: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val colors = LruCache<String, ArtColors>(64)

    // Online lookups: the same song is looked up once however many places ask,
    // and at most three songs at a time so a list cannot starve the player.
    private val lookupSlots = kotlinx.coroutines.sync.Semaphore(3)
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<File?>>()
    @Volatile private var pausedUntil = 0L
    @Volatile private var lastRequest = 0L

    fun init(context: Context) {
        appContext = context.applicationContext
        watchNetwork()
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

    @androidx.annotation.VisibleForTesting
    fun putUrlForTest(url: String, bitmap: Bitmap) {
        memory.put("u:$url:720", bitmap)
        memory.put("u:$url:200", Bitmap.createScaledBitmap(bitmap, 200, 200, true))
    }

    fun peekSong(id: Long, sizePx: Int): Bitmap? = memory.get("s:$id:${if (sizePx > 256) 720 else 200}")
    fun peekUrl(url: String, sizePx: Int): Bitmap? = memory.get("u:$url:${if (sizePx > 256) 720 else 200}")

    // priority: the cover on screen in the player (or its neighbours); asked
    // at once, without the small delay list rows wait.
    suspend fun song(song: Song, sizePx: Int, online: Boolean = true, priority: Boolean = false): Bitmap? {
        val bucket = if (sizePx > 256) 720 else 200
        val key = "s:${song.id}:$bucket"
        memory.get(key)?.let { return it }
        // A cover the user chose wins; then the one inside the file.
        val embedded = withContext(io) {
            if (hasManual(song.id)) decodeFile(manualFile(song.id), bucket)?.let { return@withContext it }
            if (knownWithoutArt(song)) null
            else embedded(song, bucket) ?: run { markWithoutArt(song); null }
        }
        if (embedded != null) {
            memory.put(key, embedded)
            return embedded
        }
        val album = song.album.takeIf { !LibraryGrouping.isUnknown(it) }.orEmpty()
        val seconds = (song.durationMs / 1000).toInt()
        // A cover already found online comes from disk at once; a new search
        // waits a moment so rows that only flash by while scrolling ask nothing.
        val file = withContext(io) { onlineCover(song.artist, song.title, false, seconds, album, songId = song.id) }
            ?: if (online) {
                if (!priority) delay(350)
                onlineCover(song.artist, song.title, true, seconds, album, priority, song.id)
            } else null
        file ?: return null
        val bmp = withContext(io) { decodeFile(file, bucket) } ?: return null
        memory.put(key, bmp)
        return bmp
    }

    // Loads covers of rows about to scroll in (memory and disk only).
    suspend fun prefetch(songs: List<Song>, sizePx: Int) {
        for (s in songs) {
            if (peekSong(s.id, sizePx) == null) song(s, sizePx, online = false)
        }
    }

    // Songs known to have no picture inside, kept across starts so their
    // files are not opened again on every launch. Keyed by id, date and size,
    // so a replaced file is looked at again.
    private val noArtFile by lazy { File(coverDir, "noart.txt") }
    @Volatile private var noArtLoaded = false

    private fun artKey(song: Song) = "${song.id}:${song.dateAddedSec}:${song.sizeBytes}"

    private fun knownWithoutArt(song: Song): Boolean {
        if (!noArtLoaded) synchronized(this) {
            if (!noArtLoaded) {
                runCatching { if (noArtFile.exists()) noArtFile.readLines().forEach { if (it.isNotBlank()) noEmbeddedKeys += it.trim() } }
                noArtLoaded = true
            }
        }
        return song.id in noEmbedded || artKey(song) in noEmbeddedKeys
    }

    private fun markWithoutArt(song: Song) {
        noEmbedded += song.id
        val k = artKey(song)
        if (noEmbeddedKeys.add(k)) runCatching { synchronized(this) { noArtFile.appendText(k + "\n") } }
    }

    private val noEmbeddedKeys: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private fun embedded(song: Song, size: Int): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val b = appContext.contentResolver.loadThumbnail(MediaStoreScanner.songUri(song.id), Size(size, size), null)
            // The player reads pixels (colors, the blurred backdrop); list rows only draw.
            if (size > 256 && b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        } else {
            albumArt(song.albumId, size) ?: run {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(appContext, MediaStoreScanner.songUri(song.id))
                    r.embeddedPicture?.let { decodeBytes(it, size) }
                } finally {
                    runCatching { r.release() }
                }
            }
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    // Before Android 10 MediaStore keeps a decoded copy of each album's
    // picture; reading it is much cheaper than opening the audio file.
    private fun albumArt(albumId: Long, size: Int): Bitmap? {
        if (albumId < 0) return null
        val uri = android.content.ContentUris.withAppendedId(android.net.Uri.parse("content://media/external/audio/albumart"), albumId)
        return runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { decodeBytes(it, size) }
        }.getOrNull()
    }

    // ---- online covers ----

    private fun cacheName(artist: String, title: String): String {
        val k = TextNorm.searchKey(if (LibraryGrouping.isUnknown(artist)) "" else artist) + "|" + TextNorm.searchKey(title)
        return MessageDigest.getInstance("SHA-1").digest(k.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    // Bumped when covers missing on screen are worth asking for again (the
    // network came back or changed, a retry delay ran out, a cover was set).
    private val tick = MutableStateFlow(0)
    val retryTick: StateFlow<Int> = tick.asStateFlow()
    @Volatile private var networkChangedAt = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var retryJob: Job? = null

    private fun watchNetwork() {
        runCatching {
            val cm = appContext.getSystemService(ConnectivityManager::class.java)
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var lastVpn: Boolean? = null
                override fun onAvailable(network: android.net.Network) = changed()
                override fun onCapabilitiesChanged(network: android.net.Network, caps: NetworkCapabilities) {
                    val vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    if (lastVpn != null && lastVpn != vpn) changed()
                    lastVpn = vpn
                }
            })
        }
    }

    private fun changed() {
        networkChangedAt = System.currentTimeMillis()
        pausedUntil = 0
        tick.value++
        // The Nava songs list follows the network too.
        runCatching {
            val c = com.navamusic.app.Nava.catalog
            val v = c.flow.value
            if (v.catalog == null || v.offline) com.navamusic.app.Nava.scope.launch { c.refresh(force = true) }
        }
    }

    fun trimMemory() {
        memory.evictAll()
        colors.evictAll()
    }

    private fun scheduleRetry(afterMs: Long) {
        if (retryJob?.isActive == true) return
        retryJob = scope.launch {
            delay(afterMs.coerceAtMost(30 * 60_000L))
            tick.value++
        }
    }

    // Online covers on disk: one record per track (the source url, or a miss
    // with when to ask again) and one picture per source url.
    private val store by lazy { CoverStore(coverDir) }

    private fun trackKey(songId: Long, artist: String, title: String) =
        if (songId >= 0) "id:$songId" else "name:" + cacheName(artist, title)

    // The saved cover of a track, looked up online when missing. Disk is
    // always read first: the track's own record, then a cover saved for the
    // same artist and title by an earlier version.
    suspend fun onlineCover(
        artist: String, title: String, allowNetwork: Boolean = true, durationSec: Int = 0, album: String = "",
        priority: Boolean = false, songId: Long = -1,
    ): File? {
        // Without an artist a title alone finds too many wrong covers.
        if (title.isBlank() || LibraryGrouping.isUnknown(artist)) return null
        val track = trackKey(songId, artist, title)
        val name = cacheName(artist, title)
        val legacy = File(coverDir, "$name.jpg")
        store.cached(track)?.let { return it }
        if (legacy.exists()) return legacy
        if (!CoverRetryPolicy.shouldTry(store.miss(track), System.currentTimeMillis(), networkChangedAt)) return null
        if (!allowNetwork || !Settings.value.onlineCovers || !com.navamusic.app.Nava.config.flag("onlineCovers") || !isOnline()) return null
        if (!priority && SystemClock.elapsedRealtime() < pausedUntil) return null
        val running = inFlight[track]?.takeIf { it.isActive }
        val job = running ?: scope.async(Dispatchers.IO) {
            try {
                lookupSlots.withPermit { lookup(track, artist, title, durationSec, album) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } finally {
                inFlight.remove(track)
            }
        }.also { inFlight[track] = it }
        // The lookup goes on for other callers when this one leaves.
        return job.await()
    }

    private suspend fun lookup(track: String, artist: String, title: String, durationSec: Int, album: String): File? {
        val r = store.resolve(
            track, System.currentTimeMillis(), networkChangedAt,
            find = {
                val found = CoverFinder.find(artist, title, durationSec, album)
                CoverStore.Found(found.candidates.map { it.artUrl }, found.allAnswered)
            },
            fetch = ::fetchImage,
            encode = ::shrinkForDisk,
        )
        val miss = r.miss
        if (r.file == null && miss != null && !miss.allAnswered) {
            // List rows wait a little after a network failure; the player does not.
            pausedUntil = SystemClock.elapsedRealtime() + 20_000
            scheduleRetry(CoverRetryPolicy.delayMs(miss))
        }
        return r.file
    }

    // The bytes of a picture, through the mirrors that open from Iran first.
    private fun fetchImage(url: String): ByteArray {
        var last: Exception? = null
        for (u in CoverSearchJson.imageUrls(url, com.navamusic.app.Nava.config.coverSourceOn("wsrv"))) {
            try {
                val bytes = Http.bytes(u, 4 * 1024 * 1024, 2500, 5000)
                // Only real images are kept.
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth < 64 || bounds.outHeight < 64) throw IOException("not an image")
                return bytes
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("no image")
    }

    // Kept at the largest size the app draws, so later loads decode less.
    private fun shrinkForDisk(bytes: ByteArray): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (maxOf(bounds.outWidth, bounds.outHeight) <= SAVED_MAX * 5 / 4) return bytes
        val bmp = decodeBytes(bytes, SAVED_MAX) ?: return bytes
        return java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    // ---- covers the user picked ----

    private val manualDir by lazy { File(coverDir, "manual").apply { mkdirs() } }
    private fun manualFile(songId: Long) = File(manualDir, "$songId.jpg")
    fun hasManual(songId: Long) = ::appContext.isInitialized && manualFile(songId).exists()

    // Copies a picture from the gallery, scaled down, as this song's cover.
    suspend fun setManualCover(songId: Long, uri: android.net.Uri): Boolean = withContext(io) {
        try {
            val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext false
            val bmp = decodeBytes(bytes, 900) ?: return@withContext false
            val side = minOf(bmp.width, bmp.height)
            val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
            val scaled = if (side > 900) Bitmap.createScaledBitmap(square, 900, 900, true) else square
            val tmp = File(manualDir, "$songId.tmp")
            tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            tmp.renameTo(manualFile(songId))
            forget(songId)
            true
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    fun clearManualCover(songId: Long) {
        manualFile(songId).delete()
        forget(songId)
    }

    private fun forget(songId: Long) {
        memory.remove("s:$songId:720")
        memory.remove("s:$songId:200")
        noEmbedded -= songId
        noEmbeddedKeys.removeAll { it.startsWith("$songId:") }
        tick.value++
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
                    if (!isOnline()) return@withContext null
                    val bytes = CoverSearchJson.imageUrls(url, com.navamusic.app.Nava.config.coverSourceOn("wsrv")).firstNotNullOfOrNull { u -> runCatching { Http.bytes(u, 4 * 1024 * 1024) }.getOrNull() }
                        ?: return@withContext null
                    val tmp = File(file.path + ".tmp")
                    tmp.writeBytes(bytes)
                    tmp.renameTo(file)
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
    fun cachedCoverFile(artist: String, title: String, songId: Long = -1): File? =
        if (!::appContext.isInitialized) null
        else (if (songId >= 0) manualFile(songId).takeIf { it.exists() } else null)
            ?: store.cached(trackKey(songId, artist, title))
            ?: File(coverDir, cacheName(artist, title) + ".jpg").takeIf { it.exists() }

    // ---- decoding ----

    private fun sample(w: Int, h: Int, target: Int): Int {
        var s = 1
        while (w / (s * 2) >= target && h / (s * 2) >= target) s *= 2
        return s
    }

    // Decoded no bigger than drawn: power-of-two sampling first, then an exact
    // scale when that still leaves it well over the size. List sizes use
    // 16-bit pixels (covers have no transparency), half the memory.
    private fun options(w: Int, h: Int, size: Int) = BitmapFactory.Options().apply {
        inSampleSize = sample(w, h, size)
        if (size <= 256) inPreferredConfig = Bitmap.Config.RGB_565
    }

    private fun fit(b: Bitmap?, size: Int): Bitmap? {
        b ?: return null
        val side = minOf(b.width, b.height)
        if (side <= size * 5 / 4) return b
        val k = size.toFloat() / side
        return Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
            .also { if (it !== b) b.recycle() }
    }

    private fun decodeBytes(b: ByteArray, size: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (o.outWidth <= 0) null
        else fit(BitmapFactory.decodeByteArray(b, 0, b.size, options(o.outWidth, o.outHeight, size)), size)
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun decodeFile(f: File, size: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) null
        else fit(BitmapFactory.decodeFile(f.path, options(o.outWidth, o.outHeight, size)), size)
    } catch (_: OutOfMemoryError) {
        null
    }

    private const val SAVED_MAX = 800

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
