package com.navamusic.app.playback

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.navamusic.app.Settings
import com.navamusic.app.data.Song
import com.navamusic.app.catalog.CatalogItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Immutable
data class PlayerUi(
    val connected: Boolean = false,
    val current: MediaItem? = null,
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val buffering: Boolean = false,
    val durationMs: Long = 0,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val shuffle: Boolean = false,
    val speed: Float = 1f,
    // A PlaybackException code; cleared on the next item.
    val errorCode: Int? = null,
    // Title and artist as the player read them from the stream or file.
    val metaTitle: String? = null,
    val metaArtist: String? = null,
) {
    val hasMedia get() = current != null
}

// The UI's side of the player: a MediaController to PlaybackService, with
// its state as flows. Shuffle is done by reordering the queue itself, so the
// queue the user sees is the order that plays.
class PlayerConnection(private val context: Context, private val scope: CoroutineScope) {
    private val ui = MutableStateFlow(PlayerUi())
    val flow: StateFlow<PlayerUi> = ui.asStateFlow()
    private val queueState = MutableStateFlow<List<MediaItem>>(emptyList())
    val queue: StateFlow<List<MediaItem>> = queueState.asStateFlow()

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    // The order before shuffling, to go back to.
    private var unshuffled: List<MediaItem>? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    var onConnected: (() -> Unit)? = null

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun connect() {
        if (future != null) return
        val f = try {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            MediaController.Builder(context, token).buildAsync()
        } catch (_: Exception) {
            return
        }
        future = f
        f.addListener({
            val c: MediaController? = runCatching { f.get() }.getOrNull()
            if (c == null) {
                future = null
                return@addListener
            }
            controller = c
            c.addListener(listener)
            sync(c)
            ui.value = ui.value.copy(connected = true)
            pending.forEach { it(c) }
            pending.clear()
            onConnected?.invoke()
        }, MoreExecutors.directExecutor())
    }

    // Screenshot tests show a player state without a service through this.
    @androidx.annotation.VisibleForTesting
    fun showForTest(state: PlayerUi, items: List<MediaItem>) {
        ui.value = state
        queueState.value = items
    }

    fun disconnect() {
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
        ui.value = ui.value.copy(connected = false)
    }

    private fun run(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else {
            pending += block
            connect()
        }
    }

    val positionMs: Long get() = controller?.currentPosition ?: 0L
    val bufferedMs: Long get() = controller?.bufferedPosition ?: 0L

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sync(player)
        }

        override fun onPlayerError(error: PlaybackException) {
            ui.value = ui.value.copy(errorCode = error.errorCode)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            ui.value = ui.value.copy(errorCode = null)
        }
    }

    private fun sync(p: Player) {
        ui.value = ui.value.copy(
            current = p.currentMediaItem,
            index = p.currentMediaItemIndex,
            isPlaying = p.isPlaying,
            playWhenReady = p.playWhenReady,
            buffering = p.playbackState == Player.STATE_BUFFERING,
            durationMs = p.duration.takeIf { it > 0 } ?: 0,
            repeat = p.repeatMode,
            speed = p.playbackParameters.speed,
            shuffle = unshuffled != null,
            metaTitle = p.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() },
            metaArtist = p.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() },
        )
        val items = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
        if (items != queueState.value) queueState.value = items
    }

    // ---- what the screens call ----

    fun playSongs(songs: List<Song>, start: Int = 0, shuffle: Boolean = false) {
        if (songs.isEmpty()) return
        val items = songs.map(MediaItems::of)
        run { c ->
            if (shuffle) {
                unshuffled = items
                val order = QueueLogic.shuffledStartingWith(items, if (start in items.indices && start > 0) start else (items.indices.random()), System.nanoTime())
                c.setMediaItems(order, 0, 0)
            } else {
                unshuffled = null
                c.setMediaItems(items, start.coerceIn(0, items.size - 1), 0)
            }
            c.prepare()
            c.play()
            sync(c)
        }
    }

    // Nava catalog songs (offline copies are used when downloaded).
    fun playCatalog(items: List<CatalogItem>, start: Int = 0) {
        if (items.isEmpty()) return
        val media = items.map { catalogMedia(it) }
        run { c ->
            unshuffled = null
            c.setMediaItems(media, start.coerceIn(0, media.size - 1), 0)
            c.prepare()
            c.play()
            sync(c)
        }
    }

    fun queueCatalog(items: List<CatalogItem>, next: Boolean) = run { c ->
        if (c.mediaItemCount == 0) return@run playCatalog(items)
        val media = items.map { catalogMedia(it) }
        if (next) c.addMediaItems(QueueLogic.playNextPosition(c.currentMediaItemIndex, c.mediaItemCount), media) else c.addMediaItems(media)
        unshuffled = unshuffled?.let { it + media }
    }

    private fun catalogMedia(item: CatalogItem): MediaItem = MediaItems.of(item, com.navamusic.app.Nava.downloads.file(item.id))

    // A song from a link: played now, or added after the queue.
    fun playLink(url: String, title: String, artist: String, queueOnly: Boolean) = run { c ->
        val item = MediaItems.ofLink(url, title, artist)
        if (queueOnly && c.mediaItemCount > 0) {
            c.addMediaItem(item)
            unshuffled = unshuffled?.let { it + item }
        } else {
            unshuffled = null
            c.setMediaItem(item)
            c.prepare()
            c.play()
        }
    }

    // Puts the saved queue back, paused, when the player is empty.
    fun restore(items: List<MediaItem>, index: Int, positionMs: Long) {
        run { c ->
            if (c.mediaItemCount > 0 || items.isEmpty()) return@run
            c.setMediaItems(items, index, positionMs)
            c.prepare()
        }
    }

    fun togglePlay() = run { c ->
        if (c.playbackState == Player.STATE_ENDED) c.seekTo(0, 0)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        if (c.playWhenReady) c.pause() else c.play()
    }

    fun next() = run { it.seekToNext() }
    fun previous() = run { it.seekToPrevious() }
    fun seekTo(ms: Long) = run { it.seekTo(ms) }
    fun skipTo(index: Int) = run { c ->
        if (index in 0 until c.mediaItemCount) {
            c.seekTo(index, 0)
            c.play()
        }
    }

    fun cycleRepeat() = run { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setSpeed(speed: Float) = run { it.playbackParameters = PlaybackParameters(speed) }

    fun retry() = run { c ->
        c.prepare()
        c.play()
    }

    fun toggleShuffle() = run { c ->
        val n = c.mediaItemCount
        if (n < 2) {
            unshuffled = if (unshuffled == null) (0 until n).map { c.getMediaItemAt(it) } else null
            sync(c)
            return@run
        }
        val cur = c.currentMediaItemIndex
        val items = (0 until n).map { c.getMediaItemAt(it) }
        val original = unshuffled
        if (original == null) {
            unshuffled = items
            val order = QueueLogic.shuffledStartingWith(items, cur, System.nanoTime())
            replaceAround(c, cur, order.drop(1), emptyList())
        } else {
            unshuffled = null
            // The original order, without what was removed and with what was added.
            val present = items.map { it.mediaId }.toMutableList()
            val restored = original.filter { present.remove(it.mediaId) } + items.filter { it.mediaId in present }
            val curId = items[cur].mediaId
            val at = restored.indexOfFirst { it.mediaId == curId }.coerceAtLeast(0)
            replaceAround(c, cur, restored.drop(at + 1), restored.take(at))
        }
        sync(c)
    }

    // Keeps the playing item where it is (no break in sound) and sets what
    // comes before and after it.
    private fun replaceAround(c: MediaController, cur: Int, after: List<MediaItem>, before: List<MediaItem>) {
        val n = c.mediaItemCount
        if (cur + 1 < n) c.removeMediaItems(cur + 1, n)
        if (cur > 0) c.removeMediaItems(0, cur)
        if (after.isNotEmpty()) c.addMediaItems(1, after)
        if (before.isNotEmpty()) c.addMediaItems(0, before)
    }

    fun playNext(songs: List<Song>) = run { c ->
        if (c.mediaItemCount == 0) return@run playSongs(songs)
        val at = QueueLogic.playNextPosition(c.currentMediaItemIndex, c.mediaItemCount)
        c.addMediaItems(at, songs.map(MediaItems::of))
        unshuffled = unshuffled?.let { it + songs.map(MediaItems::of) }
    }

    fun addToQueue(songs: List<Song>) = run { c ->
        if (c.mediaItemCount == 0) return@run playSongs(songs)
        c.addMediaItems(songs.map(MediaItems::of))
        unshuffled = unshuffled?.let { it + songs.map(MediaItems::of) }
    }

    fun moveInQueue(from: Int, to: Int) = run { c ->
        if (from != to && from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to)
    }

    fun removeFromQueue(index: Int) = run { c ->
        if (index in 0 until c.mediaItemCount) c.removeMediaItem(index)
    }

    fun clearUpcoming() = run { c ->
        val cur = c.currentMediaItemIndex
        if (cur + 1 < c.mediaItemCount) c.removeMediaItems(cur + 1, c.mediaItemCount)
    }

    fun stop() = run { c ->
        c.stop()
        c.clearMediaItems()
        unshuffled = null
    }
}
