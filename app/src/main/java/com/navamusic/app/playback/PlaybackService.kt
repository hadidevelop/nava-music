package com.navamusic.app.playback

import com.navamusic.app.catalog.Mirrors

import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.navamusic.app.MainActivity
import com.navamusic.app.Nava
import com.navamusic.app.Settings
import com.navamusic.app.library.MediaStoreScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Plays in the background. Media3 gives the notification, the lock screen,
// Bluetooth and headset buttons and audio focus from the session; this adds
// play counts, the saved queue, the fade between songs and the sleep timer.
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tick: Job? = null

    // Play counting: a song counts once it has played 30 s or half its length.
    private var counted = false
    // A fade-in is only for songs that followed on by themselves.
    private var autoTransition = false

    override fun onCreate() {
        super.onCreate()
        val attrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        // Catalog songs stream through the mirrors into a disk cache, so a
        // song heard once plays again without the network.
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setUserAgent(com.navamusic.app.net.Http.userAgent)
            // A blocked host should fail fast (the mirrors were already raced
            // in MirrorDataSource); a slow but working one may take its time.
            .setConnectTimeoutMs(5000)
            .setReadTimeoutMs(15000)
            .setAllowCrossProtocolRedirects(true)
        val upstream = androidx.media3.datasource.DefaultDataSource.Factory(this, MirrorDataSource.Factory(http))
        val cached = androidx.media3.datasource.cache.CacheDataSource.Factory()
            .setCache(Nava.mediaCache)
            .setUpstreamDataSourceFactory(upstream)
            // One cached copy per song, whichever mirror it came from.
            .setCacheKeyFactory { spec -> spec.key ?: Mirrors.cacheKey(spec.uri.toString()) }
            .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        cacheFactory = cached
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(cached)
                    .setLoadErrorHandlingPolicy(NetPlayback.ErrorPolicy()),
            )
            .setLoadControl(NetPlayback.loadControl())
            .setAudioAttributes(attrs, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.addListener(listener)
        prefetcher = NetPlayback.NextPrefetcher(scope, cached) { NetPlayback.mayReadAhead(this) }
        AudioEffects.attach(player.audioSessionId)

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, SessionPlayer(player, ::continuation))
            .setSessionActivity(open)
            .setCallback(callback)
            .build()

        scope.launch { Settings.flow.collectLatest { AudioEffects.apply() } }
        // A cover saved after the song started (a late lookup or download)
        // reaches the notification too.
        scope.launch { com.navamusic.app.art.Artwork.arrived.collect { fillArtwork() } }
        scope.launch {
            SleepTimer.flow.collectLatest { s ->
                player.pauseAtEndOfMediaItems = s.endOfTrack
                if (s.endsAtElapsed > 0) {
                    val wait = s.endsAtElapsed - SystemClock.elapsedRealtime()
                    if (wait > 0) delay(wait)
                    fadeOutAndPause()
                    SleepTimer.cancel()
                }
            }
        }
    }

    private suspend fun fadeOutAndPause() {
        val start = player.volume
        for (i in 10 downTo 0) {
            player.volume = start * i / 10f
            delay(250)
        }
        player.pause()
        player.volume = 1f
    }

    private lateinit var cacheFactory: androidx.media3.datasource.cache.CacheDataSource.Factory
    private var prefetcher: NetPlayback.NextPrefetcher? = null
    private var netFailures = 0
    private var retryJob: Job? = null

    // Slow networks (NetPlayback): other downloads wait while the song
    // buffers; the next song is read ahead once this one is buffered; a
    // network failure starts the song again by itself after a pause.
    private fun onNetEvents(p: Player) {
        val streamed = NetPlayback.isStreamed(p.currentMediaItem)
        com.navamusic.app.net.Net.scheduler.setAudioBusy(streamed && p.playWhenReady && p.playbackState == Player.STATE_BUFFERING)
        if (p.playbackState == Player.STATE_READY) {
            netFailures = 0
            NetPlayback.setRetrying(false)
        }
        if (!streamed || NetPlayback.fullyBuffered(p)) {
            val next = p.nextMediaItemIndex
            if (next != C.INDEX_UNSET) prefetcher?.prefetch(p.getMediaItemAt(next))
        }
    }

    private fun onNetError(error: androidx.media3.common.PlaybackException) {
        if (!NetPlayback.isNetworkError(error.errorCode) || !player.playWhenReady) return
        netFailures++
        val wait = NetPlayback.retryDelayMs(netFailures)
        if (wait == null) {
            NetPlayback.setRetrying(false)
            return
        }
        NetPlayback.setRetrying(true)
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(wait)
            if (player.playerError != null && player.playWhenReady) player.prepare()
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            onNetEvents(player)
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            onNetError(error)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            prefetcher?.cancel()
            netFailures = 0
            // The same song with its cover added (fillArtwork): nothing else changed.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && mediaItem?.mediaId == lastMediaId) {
                fillArtwork()
                return
            }
            dropArtwork()
            lastMediaId = mediaItem?.mediaId
            fillArtwork()
            counted = false
            autoTransition = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            if (!autoTransition) player.volume = 1f
            saveQueue()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) startTick() else {
                tick?.cancel()
                saveQueue()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            // The end-of-song sleep timer has done its work.
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && SleepTimer.value.endOfTrack) {
                SleepTimer.cancel()
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            AudioEffects.attach(audioSessionId)
        }
    }

    private var lastMediaId: String? = null
    private var artJob: Job? = null
    // The item that got cover bytes, so they are taken off when it is left
    // (a long queue does not keep a picture for every song it played).
    private var artItem: String? = null

    // The playing item's cover as bytes for the session (NotificationArt),
    // from the same source as the covers in the app.
    // The cover is extra: whatever goes wrong here, playback goes on.
    private fun fillArtwork() {
        try {
            fillArtworkNow()
        } catch (e: Exception) {
            android.util.Log.w(TAG, "notification cover", e)
        }
    }

    private fun fillArtworkNow() {
        val item = player.currentMediaItem ?: return
        if (item.mediaMetadata.artworkData != null) {
            artItem = item.mediaId
            return
        }
        val index = player.currentMediaItemIndex
        if (artJob?.isActive == true && artItem == item.mediaId) return
        artJob?.cancel()
        artItem = item.mediaId
        artJob = scope.launch {
          try {
            val bmp = runCatching { coverOf(item) }.getOrNull() ?: return@launch
            val bytes = withContext(Dispatchers.Default) { NotificationArt.jpeg(bmp) } ?: return@launch
            if (index >= player.mediaItemCount) return@launch
            val cur = player.getMediaItemAt(index)
            if (cur.mediaId != item.mediaId || cur.mediaMetadata.artworkData != null) return@launch
            val meta = cur.mediaMetadata.buildUpon()
                .setArtworkData(bytes, androidx.media3.common.MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
            player.replaceMediaItem(index, cur.buildUpon().setMediaMetadata(meta).build())
          } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
          } catch (e: Exception) {
            android.util.Log.w(TAG, "notification cover", e)
          }
        }
    }

    private suspend fun coverOf(item: MediaItem): android.graphics.Bitmap? {
        val px = NotificationArt.MAX
        MediaItems.songId(item)?.let { id ->
            val song = Nava.library.flow.value.byId[id] ?: return null
            return com.navamusic.app.art.Artwork.song(song, px, priority = true)
        }
        val cat = MediaItems.catalogItem(item) ?: return null
        return if (cat.coverUrl.isNotBlank()) com.navamusic.app.art.Artwork.catalog(cat.id, cat.coverUrl, px)
        else com.navamusic.app.art.Artwork.byName(cat.artist, cat.title, px)
    }

    private fun dropArtwork() = try {
        dropArtworkNow()
    } catch (e: Exception) {
        android.util.Log.w(TAG, "notification cover", e)
    }

    private fun dropArtworkNow() {
        val id = artItem ?: return
        artItem = null
        artJob?.cancel()
        for (i in 0 until player.mediaItemCount) {
            val it = player.getMediaItemAt(i)
            if (it.mediaId == id && it.mediaMetadata.artworkData != null && i != player.currentMediaItemIndex) {
                player.replaceMediaItem(i, it.buildUpon().setMediaMetadata(it.mediaMetadata.buildUpon().setArtworkData(null, null).build()).build())
            }
        }
    }

    // What "Next" plays at the end of the queue: the rest of the playing
    // song's list (the catalog in its order, or the library in its saved sort).
    private fun continuation(p: Player): List<MediaItem> {
        val item = p.currentMediaItem ?: return emptyList()
        val queued = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId }.toSet()
        MediaItems.songId(item)?.let { id ->
            val lib = Nava.library.flow.value
            val sort = com.navamusic.app.data.ListSorts.songSort(Nava.listSorts.flow.value ?: emptyMap())
            val ids = com.navamusic.app.data.LibraryGrouping.sortSongs(lib.songs, sort).map { it.id }
            val queuedIds = queued.mapNotNull { m -> m.removePrefix("song:").toLongOrNull().takeIf { m.startsWith("song:") } }.toSet()
            return QueueLogic.continuation(ids, id, queuedIds).mapNotNull { lib.byId[it] }.map { MediaItems.of(it) }
        }
        val catId = MediaItems.catalogId(item) ?: return emptyList()
        val cat = Nava.catalog.current() ?: return emptyList()
        val queuedCat = queued.filter { it.startsWith("cat:") }.map { it.removePrefix("cat:") }.toSet()
        val next = QueueLogic.continuation(cat.items.map { it.id }, catId, queuedCat).mapNotNull { cat.byId[it] }
        return next.map { MediaItems.of(it, Nava.downloads.file(it.id)) }
    }

    private fun startTick() {
        tick?.cancel()
        tick = scope.launch {
            while (isActive) {
                val item = player.currentMediaItem
                val songId = MediaItems.songId(item)
                val pos = player.currentPosition
                val dur = player.duration
                if (songId != null) {
                    if (!counted && dur > 0 && pos >= minOf(30_000L, dur / 2)) {
                        counted = true
                        val now = System.currentTimeMillis()
                        launch(Dispatchers.IO) { runCatching { Nava.db.dao().countPlay(songId, now) } }
                    }
                    applyFade(pos, dur)
                } else {
                    // A Nava song counts for Home's most played the same way.
                    val catId = MediaItems.catalogId(item)
                    if (catId != null && !counted && dur > 0 && pos >= minOf(30_000L, dur / 2)) {
                        counted = true
                        Nava.catalogPlays.count(catId, System.currentTimeMillis())
                    }
                    if (player.volume != 1f) player.volume = 1f
                }
                delay(if (Settings.value.crossfadeSec > 0) 100 else 1000)
            }
        }
    }

    // Fades the end of a song out and the next one in. Not an overlap of two
    // songs (one player), but it smooths the change the same way.
    private fun applyFade(pos: Long, dur: Long) {
        val fadeMs = Settings.value.crossfadeSec * 1000L
        if (fadeMs <= 0 || dur <= 0 || dur < fadeMs * 3) {
            if (player.volume != 1f) player.volume = 1f
            return
        }
        val hasNext = player.hasNextMediaItem() && player.repeatMode != Player.REPEAT_MODE_ONE
        val outV = if (hasNext) ((dur - pos).toFloat() / fadeMs).coerceIn(0f, 1f) else 1f
        val inV = if (autoTransition) (pos.toFloat() / fadeMs).coerceIn(0f, 1f) else 1f
        val v = minOf(outV, inV)
        if (kotlin.math.abs(player.volume - v) > 0.01f) player.volume = v
    }

    private fun saveQueue() {
        val ids = ArrayList<Long>()
        var index = 0
        for (i in 0 until player.mediaItemCount) {
            val id = MediaItems.songId(player.getMediaItemAt(i)) ?: continue
            if (i == player.currentMediaItemIndex) index = ids.size
            ids += id
        }
        // Only songs on the phone are restored; a queue of catalog songs
        // or links leaves the last saved song queue as it was.
        if (ids.isEmpty()) return
        Settings.savedQueue = QueueLogic.encode(QueueLogic.Snapshot(ids, index, player.currentPosition.coerceAtLeast(0)))
    }

    private val callback = object : MediaSession.Callback {
        // Items from a controller can arrive without their uri; give it back.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { resolve(it) }.toMutableList())

        // "Play" from a Bluetooth device or the system's media controls when
        // the app is not running: the saved queue.
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            scope.launch {
                val snap = QueueLogic.decode(Settings.savedQueue)
                if (snap == null || !MediaStoreScanner.hasPermission(this@PlaybackService)) {
                    future.setException(IllegalStateException("nothing to resume"))
                    return@launch
                }
                val songs = withContext(Dispatchers.IO) {
                    runCatching { MediaStoreScanner.scan(this@PlaybackService, 0) }.getOrDefault(emptyList())
                }.associateBy { it.id }
                val restored = QueueLogic.restore(snap) { it in songs }
                if (restored == null) {
                    future.setException(IllegalStateException("songs gone"))
                } else {
                    future.set(
                        MediaSession.MediaItemsWithStartPosition(
                            restored.songIds.map { MediaItems.of(songs.getValue(it)) },
                            restored.index,
                            restored.positionMs,
                        ),
                    )
                }
            }
            return future
        }
    }

    private fun resolve(item: MediaItem): MediaItem {
        if (item.localConfiguration != null) return item
        val uri = item.requestMetadata.mediaUri
            ?: MediaItems.songId(item)?.let { MediaStoreScanner.songUri(it) }
            ?: MediaItems.catalogItem(item)?.let { android.net.Uri.parse(it.audioUrl) }
            ?: return item
        return item.buildUpon().setUri(uri).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiped away while paused: stop. While playing, keep playing.
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            saveQueue()
            stopSelf()
        }
    }

    override fun onDestroy() {
        saveQueue()
        prefetcher?.cancel()
        com.navamusic.app.net.Net.scheduler.setAudioBusy(false)
        NetPlayback.setRetrying(false)
        scope.cancel()
        AudioEffects.release()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private companion object {
        const val TAG = "AvikoPlayback"
    }
}
