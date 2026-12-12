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
import com.navamusic.app.catalog.Mirrors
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
        memory.put("s:$songId:$MAX_BUCKET", bitmap)
    }

    @androidx.annotation.VisibleForTesting
    fun putUrlForTest(url: String, bitmap: Bitmap) {
        CatalogCovers.urlKey(url)?.let { memory.put("${it.id}:$MAX_BUCKET", bitmap) }
    }

    @androidx.annotation.VisibleForTesting
    fun putCatalogForTest(id: String, coverUrl: String, bitmap: Bitmap) {
        CatalogCovers.songKey(id, coverUrl)?.let { memory.put("${it.id}:$MAX_BUCKET", bitmap) }
    }

    // Pictures are decoded at the size they are drawn, rounded up to one of
    // these steps, so a 50dp row never holds a full-size bitmap.
    private val BUCKETS = intArrayOf(128, 192, 256, 384, 512, 720)
    private const val MAX_BUCKET = 720

    fun bucket(sizePx: Int): Int = BUCKETS.firstOrNull { it >= sizePx } ?: MAX_BUCKET

    // The picture in memory at this size or any larger one (drawn scaled
    // down), without waiting: what a screen shows on its first frame.
    private fun peek(prefix: String, sizePx: Int): Bitmap? {
        val b = bucket(sizePx)
        for (s in BUCKETS) if (s >= b) memory.get("$prefix:$s")?.let { return it }
        return null
    }

    private fun dropAll(prefix: String) {
        for (s in BUCKETS) memory.remove("$prefix:$s")
    }

    fun peekSong(id: Long, sizePx: Int): Bitmap? = peek("s:$id", sizePx)
    fun peekUrl(url: String, sizePx: Int): Bitmap? = CatalogCovers.urlKey(url)?.let { peek(it.id, sizePx) }
    fun peekCatalog(id: String, coverUrl: String, sizePx: Int): Bitmap? = CatalogCovers.songKey(id, coverUrl)?.let { peek(it.id, sizePx) }

    // priority: the cover on screen in the player (or its neighbours); asked
    // at once, without the small delay list rows wait.
    suspend fun song(song: Song, sizePx: Int, online: Boolean = true, priority: Boolean = false): Bitmap? {
        val bucket = bucket(sizePx)
        val key = "s:${song.id}:$bucket"
        peek("s:${song.id}", sizePx)?.let { return it }
        memory.get(key)?.let { return it }
        // A cover the user chose wins; then the one inside the file.
        val embedded = withContext(io) {
            if (hasManual(song.id)) decodeFile(manualFile(song.id), bucket)?.let { return@withContext it }
            if (knownWithoutArt(song) || embeddedBlocked(song)) null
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
    // When a VPN last came on or went off (not the first network seen).
    @Volatile private var routeChangedAt = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var retryJob: Job? = null

    private fun watchNetwork() {
        runCatching {
            val cm = appContext.getSystemService(ConnectivityManager::class.java)
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                private var lastVpn: Boolean? = null
                override fun onAvailable(network: android.net.Network) = changed()
                // A VPN coming on or going off shows here (the default network
                // becomes the VPN or the network under it).
                override fun onCapabilitiesChanged(network: android.net.Network, caps: NetworkCapabilities) {
                    val vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    if (lastVpn != null && lastVpn != vpn) {
                        routeChangedAt = System.currentTimeMillis()
                        changed()
                        // Songs still without a cover get another background pass.
                        runCatching { CoverFillJob.scheduleSoon(appContext) }
                    }
                    lastVpn = vpn
                }
            })
        }
    }

    private fun changed() {
        networkChangedAt = System.currentTimeMillis()
        pausedUntil = 0
        // The mirror that answered on the last network may be the slow one now.
        goodHost = null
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

    // A new picture was saved (a catalog cover downloaded, a lookup found
    // one). Covers still on the placeholder elsewhere (the player, the mini
    // bar, the notification) ask again; several arrivals close together are
    // one bump, so a list filling in does not recompose everything each time.
    private val arrivedFlow = MutableStateFlow(0)
    val arrived: StateFlow<Int> = arrivedFlow.asStateFlow()
    private var arrivedJob: Job? = null

    private fun coverArrived() {
        if (arrivedJob?.isActive == true) return
        arrivedJob = scope.launch {
            delay(600)
            arrivedFlow.value++
            tick.value++
        }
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
        if (!CoverRetryPolicy.shouldTry(store.miss(track), System.currentTimeMillis(), networkChangedAt, routeChangedAt)) return null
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
            routeChangedMs = routeChangedAt,
        )
        if (r.file != null) { trimSoon(); coverArrived() }
        val miss = r.miss
        if (r.file == null && miss != null && !miss.allAnswered) {
            // List rows wait a little after a network failure; the player does not.
            pausedUntil = SystemClock.elapsedRealtime() + 20_000
            scheduleRetry(CoverRetryPolicy.delayMs(miss))
        }
        return r.file
    }

    // The bytes of a picture: every way to it (the host itself, its mirrors,
    // the image proxy) raced at once, a moment apart, the first real image
    // wins. One after the other, a host that hangs from where the phone is
    // (an Iranian site seen through a VPN abroad, or a Western CDN filtered in
    // Iran) held the next way back for up to 7.5 s per picture.
    private fun fetchImage(url: String): ByteArray {
        val urls = CoverSearchJson.imageUrls(url, com.navamusic.app.Nava.config.coverSourceOn("wsrv"))
        val r = kotlinx.coroutines.runBlocking {
            Mirrors.raceBest<ByteArray, ByteArray>(
                urls, 9_000, 0L,
                { Http.bytes(it, 4 * 1024 * 1024, 2500, 5000) },
                { b, _ -> if (isImage(b)) b else throw IOException("not an image") },
            ) { _, _ -> false }
        }
        return r?.first ?: throw IOException("no image")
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
        dropAll("s:$songId")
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

    // Catalog songs, playlists and artist photos all come through here: one
    // file per song on disk, found by the song and its cover's path in the
    // repo (never by mirror), memory first, then disk, then the mirrors
    // raced for the picture. A cover loaded on one screen shows at once on
    // every other.
    private val catalogDir by lazy { File(coverDir, "catalog") }
    private val covers by lazy { CatalogCovers(catalogDir, ::raceImage, ::shrinkForDisk) }
    private val disk = Dispatchers.IO.limitedParallelism(3)
    private val downloads = kotlinx.coroutines.sync.Semaphore(4)

    suspend fun url(url: String, sizePx: Int): Bitmap? {
        if (url.isBlank() || isBlocked(url)) return null
        return picture(CatalogCovers.urlKey(url) ?: return null, url, sizePx, legacyName = url)
    }

    suspend fun catalog(id: String, coverUrl: String, sizePx: Int): Bitmap? {
        if (coverUrl.isBlank() || isBlocked(coverUrl)) return null
        return picture(CatalogCovers.songKey(id, coverUrl) ?: return null, coverUrl, sizePx, legacyName = coverUrl, saved = id)
    }

    // saved: a catalog song whose picture was kept with its download, used
    // when the cover cache no longer has it (offline, or after a clear).
    private suspend fun picture(k: CatalogCovers.Key, url: String, sizePx: Int, legacyName: String?, saved: String? = null): Bitmap? {
        peek(k.id, sizePx)?.let { return it }
        val bucket = bucket(sizePx)
        // Disk first, on its own threads, so a saved cover never waits
        // behind downloads.
        val onDisk = withContext(disk) {
            covers.cached(k) ?: legacyName?.let { n -> covers.adopt(k, File(appContext.cacheDir, "logos/" + CatalogCovers.sha1(n))) }
                ?: saved?.let { id -> runCatching { com.navamusic.app.Nava.downloads.cover(id) }.getOrNull() }
        }
        val file = onDisk ?: run {
            if (!isOnline()) return null
            covers.get(k, imageSources(url), scope)
        } ?: return null
        val bmp = withContext(disk) { decodeFile(file, bucket) } ?: return null
        memory.put("${k.id}:$bucket", bmp)
        if (onDisk == null) { trimSoon(); coverArrived() }
        return bmp
    }

    // Every place the picture can come from: for a repo file each mirror
    // (the one that answered last time first), otherwise the url and the
    // image proxy.
    private fun imageSources(url: String): List<String> {
        val all = if (Mirrors.split(url) != null) Mirrors.alternatives(url)
        else CoverSearchJson.imageUrls(url, com.navamusic.app.Nava.config.coverSourceOn("wsrv"))
        val good = goodHost ?: return all
        return all.sortedBy { if (it.startsWith(good)) 0 else 1 }
    }

    @Volatile private var goodHost: String? = null

    // All sources at once (each a moment after the one before); the first
    // real image wins. At most four pictures download at a time.
    private suspend fun raceImage(urls: List<String>): ByteArray? = downloads.withPermit {
        val r = Mirrors.raceBest<ByteArray, ByteArray>(
            urls, 12_000, 0L,
            { Http.bytes(it, 4 * 1024 * 1024, 2500, 5000) },
            { b, _ -> if (isImage(b)) b else throw IOException("not an image") },
        ) { _, _ -> false } ?: return@withPermit null
        goodHost = r.second.split("/").take(3).joinToString("/") + "/"
        r.first
    }

    private fun isImage(b: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, bounds)
        return bounds.outWidth >= 64 && bounds.outHeight >= 64
    }

    // Reads covers of what is about to show into memory (from disk, or the
    // mirrors when not saved yet): the Home sections right after the catalog
    // loads, and the next rows of a list.
    // A newer request with the same tag replaces the one still running.
    private val prefetchJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    fun prefetchCatalog(items: List<com.navamusic.app.catalog.CatalogItem>, sizePx: Int, tag: String = "list") {
        if (!::appContext.isInitialized || items.isEmpty()) return
        prefetchJobs.put(tag, scope.launch {
            for (it in items) {
                if (it.coverUrl.isBlank() || peekCatalog(it.id, it.coverUrl, sizePx) != null) continue
                try {
                    catalog(it.id, it.coverUrl, sizePx)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        })?.cancel()
    }

    suspend fun byName(artist: String, title: String, sizePx: Int): Bitmap? {
        val f = onlineCover(artist, title) ?: return null
        val key = "n:${f.name}:${bucket(sizePx)}"
        memory.get(key)?.let { return it }
        return withContext(io) { decodeFile(f, bucket(sizePx)) }?.also { memory.put(key, it) }
    }

    // The saved online cover file of a song, for the notification.
    fun cachedCoverFile(artist: String, title: String, songId: Long = -1): File? =
        if (!::appContext.isInitialized) null
        else (if (songId >= 0) manualFile(songId).takeIf { it.exists() } else null)
            ?: store.cached(trackKey(songId, artist, title))
            ?: File(coverDir, cacheName(artist, title) + ".jpg").takeIf { it.exists() }

    // Where the cover shown for a phone song comes from, read from disk (call
    // off the main thread). Embedded art wins over a saved online cover, so a
    // song whose file has its own picture (or has not been looked at yet)
    // never counts as ONLINE.
    suspend fun songCoverOrigin(song: Song): CoverReport.Origin = withContext(io) {
        if (!::appContext.isInitialized) return@withContext CoverReport.Origin.NONE
        if (hasManual(song.id)) return@withContext CoverReport.Origin.MANUAL
        val noOwnArt = knownWithoutArt(song) || embeddedBlocked(song)
        val online = store.cached(trackKey(song.id, song.artist, song.title)) != null ||
            File(coverDir, cacheName(song.artist, song.title) + ".jpg").exists()
        when {
            !noOwnArt -> CoverReport.Origin.EMBEDDED
            online -> CoverReport.Origin.ONLINE
            else -> CoverReport.Origin.NONE
        }
    }

    // ---- wrong covers ----

    // Bumped when a cover is reported or the saved covers are cleared, so
    // covers on screen drop what they show and load again.
    private val gen = MutableStateFlow(0)
    val generation: StateFlow<Int> = gen.asStateFlow()

    private val embeddedBlockFile by lazy { File(coverDir, "embedded-blocked.txt") }
    private val urlBlockFile by lazy { File(coverDir, "url-blocked.txt") }
    @Volatile private var embeddedBlocks: Set<String>? = null
    @Volatile private var urlBlocks: Set<String>? = null

    private fun readSet(f: File): Set<String> =
        runCatching { if (f.exists()) f.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() else emptySet() }.getOrDefault(emptySet())

    private fun embeddedBlocked(song: Song): Boolean {
        val set = embeddedBlocks ?: readSet(embeddedBlockFile).also { embeddedBlocks = it }
        return artKey(song) in set
    }

    private fun blockedUrls(): Set<String> {
        if (!::appContext.isInitialized) return emptySet()
        return urlBlocks ?: readSet(urlBlockFile).also { urlBlocks = it }
    }

    // A reported picture, by its path in the repo (any mirror) or its url.
    private fun isBlocked(url: String): Boolean {
        val set = blockedUrls()
        return set.isNotEmpty() && (url in set || com.navamusic.app.catalog.Mirrors.cacheKey(url) in set)
    }

    private fun logReport(what: String, source: String) {
        runCatching { File(coverDir, "reports.txt").appendText("${System.currentTimeMillis()}\t$what\t$source\n") }
    }

    // The user says this song's cover is wrong. Whatever it came from (the
    // online source, the picture inside the file, a cover saved by an older
    // version) is kept on record and never shown for this song again; the
    // song shows the placeholder until a different cover is found. A cover
    // the user picked is simply removed. Nothing is sent anywhere.
    suspend fun reportWrongCover(song: Song) = withContext(io) {
        if (hasManual(song.id)) {
            manualFile(song.id).delete()
            logReport("id:${song.id}", "manual")
        } else {
            val track = trackKey(song.id, song.artist, song.title)
            val online = store.report(track, System.currentTimeMillis())
            val legacy = File(coverDir, cacheName(song.artist, song.title) + ".jpg")
            when {
                online != null -> {
                    if (legacy.exists()) legacy.delete()
                }
                legacy.exists() -> {
                    legacy.delete()
                    logReport(track, "legacy")
                }
                else -> {
                    val k = artKey(song)
                    runCatching { synchronized(this@Artwork) { embeddedBlockFile.appendText(k + "\n") } }
                    embeddedBlocks = (embeddedBlocks ?: readSet(embeddedBlockFile)) + k
                    logReport(track, "embedded")
                }
            }
        }
        forget(song.id)
        gen.value += 1
    }

    // The same for a catalog song: its cover (on every mirror) is not shown
    // again, and the song's saved copy goes.
    suspend fun reportWrongCover(item: com.navamusic.app.catalog.CatalogItem) = withContext(io) {
        CatalogCovers.songKey(item.id, item.coverUrl)?.let { k ->
            covers.remove(k)
            dropAll(k.id)
        }
        reportWrongCover(item.coverUrl)
    }

    suspend fun reportWrongCover(url: String) = withContext(io) {
        if (url.isBlank()) return@withContext
        val path = com.navamusic.app.catalog.Mirrors.cacheKey(url)
        runCatching { synchronized(this@Artwork) { urlBlockFile.appendText(path + "\n") } }
        urlBlocks = blockedUrls() + path
        logReport("url", url)
        CatalogCovers.urlKey(url)?.let { covers.remove(it); dropAll(it.id) }
        gen.value += 1
    }

    // ---- disk space ----

    private val logoDir get() = File(appContext.cacheDir, "logos")

    private fun legacyCovers(): List<File> = coverDir.listFiles()?.filter { it.isFile && it.name.endsWith(".jpg") }.orEmpty()

    // Bytes used by covers found online (not the ones the user picked).
    suspend fun savedCoverBytes(): Long = withContext(io) {
        if (!::appContext.isInitialized) return@withContext 0L
        store.usedBytes() + covers.usedBytes() + legacyCovers().sumOf { it.length() } + (logoDir.listFiles()?.sumOf { it.length() } ?: 0L)
    }

    // Deletes every cover found online; they are looked up again when shown.
    suspend fun clearSavedCovers() = withContext(io) {
        store.clear()
        covers.clear()
        legacyCovers().forEach { it.delete() }
        logoDir.listFiles()?.forEach { it.delete() }
        memory.evictAll()
        colors.evictAll()
        gen.value += 1
        tick.value += 1
    }

    @Volatile private var lastTrim = 0L

    // Keeps the saved covers under the size set in Settings, checked at
    // most every half minute while covers are being saved.
    private fun trimSoon() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTrim < 30_000) return
        lastTrim = now
        val cap = Settings.value.coverCacheMb.coerceAtLeast(10) * 1024L * 1024L
        // Songs found online and catalog covers share the space.
        runCatching {
            store.trimTo((cap - covers.usedBytes()).coerceAtLeast(cap / 4))
            covers.trimTo((cap - store.usedBytes()).coerceAtLeast(cap / 4))
        }
    }

    suspend fun applyCoverLimit() = withContext(io) {
        lastTrim = 0L
        trimSoon()
    }

    // ---- background fill (CoverFillJob) ----

    // Songs whose file is known to have its own picture, kept across starts
    // so the background fill does not open them again.
    private val withArtFile by lazy { File(coverDir, "hasart.txt") }
    @Volatile private var withArt: MutableSet<String>? = null

    private fun knownWithArt(song: Song): Boolean {
        val set = withArt ?: java.util.concurrent.ConcurrentHashMap.newKeySet<String>().also { set ->
            set += readSet(withArtFile)
            withArt = set
        }
        return artKey(song) in set
    }

    private fun markWithArt(song: Song) {
        knownWithArt(song)
        val k = artKey(song)
        if (withArt?.add(k) == true) runCatching { synchronized(this) { withArtFile.appendText(k + "\n") } }
    }

    // Looks up and saves the cover of one song that has none yet. Returns
    // whether the network was asked (the caller paces itself on that).
    suspend fun fillMissing(song: Song): Boolean {
        if (hasManual(song.id) || knownWithArt(song)) return false
        val album = song.album.takeIf { !LibraryGrouping.isUnknown(it) }.orEmpty()
        val seconds = (song.durationMs / 1000).toInt()
        if (withContext(io) { onlineCover(song.artist, song.title, false, seconds, album, songId = song.id) } != null) return false
        val hasOwn = withContext(io) {
            if (knownWithoutArt(song) || embeddedBlocked(song)) false
            else (embedded(song, 200) != null).also { if (!it) markWithoutArt(song) }
        }
        if (hasOwn) { markWithArt(song); return false }
        onlineCover(song.artist, song.title, true, seconds, album, songId = song.id)
        return true
    }

    // ---- decoding ----

    private fun sample(w: Int, h: Int, target: Int): Int {
        var s = 1
        while (w / (s * 2) >= target && h / (s * 2) >= target) s *= 2
        return s
    }

    // Decoded no bigger than drawn: power-of-two sampling first, then an exact
    // scale when that still leaves it well over the size. List and tile sizes use
    // 16-bit pixels (covers have no transparency), half the memory.
    private fun options(w: Int, h: Int, size: Int) = BitmapFactory.Options().apply {
        inSampleSize = sample(w, h, size)
        if (size <= 384) inPreferredConfig = Bitmap.Config.RGB_565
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
