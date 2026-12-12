@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.navamusic.app.playback

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.navamusic.app.net.Net
import com.navamusic.app.net.NetPriority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

// Playback on slow or unstable connections (Iran, Galaxy A04), 1.5.2:
//  - a larger buffer, and more of it before playing again after a stall,
//    so a weak connection stalls less often;
//  - load errors are retried more times with growing pauses (1, 2, 4, 8,
//    16 s, then 20 s) instead of failing after a few quick tries;
//  - a song that still stops on a network error is started again by itself
//    after a pause (retryDelayMs), while the user wants it to play; the
//    player then shows a quiet "slow connection" note, not an error;
//  - once the playing song is fully buffered, the NEXT song in the queue
//    (only that one) is read into the disk cache, on an unmetered network
//    without Data Saver, through the download gate as PREFETCH;
//  - while the playing song buffers, other downloads wait (NetScheduler).
object NetPlayback {
    // Buffer sizes in ms of audio. Defaults are 50 s / 50 s / 2.5 s / 5 s.
    const val MIN_BUFFER_MS = 30_000
    const val MAX_BUFFER_MS = 120_000
    const val START_MS = 2_500
    const val AFTER_STALL_MS = 8_000

    fun loadControl(): DefaultLoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(MIN_BUFFER_MS, MAX_BUFFER_MS, START_MS, AFTER_STALL_MS)
        .setPrioritizeTimeOverSizeThresholds(true)
        .build()

    // Pause before the n-th retry of a failed load (n from 1).
    fun loadRetryDelayMs(n: Int): Long = (1000L shl (n - 1).coerceIn(0, 4)).coerceAtMost(16_000L).let { if (n > 5) 20_000L else it }

    const val LOAD_RETRIES = 8

    class ErrorPolicy : DefaultLoadErrorHandlingPolicy(LOAD_RETRIES) {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val e = info.exception
            // Not worth retrying: the file is not audio, or the server says it is gone.
            if (e is androidx.media3.common.ParserException) return C.TIME_UNSET
            if (e is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException && e.responseCode in 400..499 && e.responseCode != 408 && e.responseCode != 429) return C.TIME_UNSET
            return loadRetryDelayMs(info.errorCount)
        }
    }

    // Network errors (no connection, timeout, bad answer) as opposed to a
    // broken file or a decoder problem.
    fun isNetworkError(code: Int?): Boolean =
        code != null && code in PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED &&
            code != PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND && code != PlaybackException.ERROR_CODE_IO_NO_PERMISSION &&
            code != PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE

    // Pause before starting a song again after its n-th network failure in a
    // row (n from 1), or null to stop trying (the error banner shows then).
    fun retryDelayMs(n: Int): Long? = when {
        n < 1 -> 0L
        n > 6 -> null
        else -> minOf(2_000L shl (n - 1), 30_000L)
    }

    private val retryingState = MutableStateFlow(false)
    // True while a song waits to be started again after a network failure.
    val retrying: StateFlow<Boolean> = retryingState.asStateFlow()
    fun setRetrying(v: Boolean) { retryingState.value = v }

    fun isStreamed(item: MediaItem?): Boolean {
        val s = item?.localConfiguration?.uri?.scheme ?: return false
        return s == "https" || s == "http"
    }

    // Unmetered and no Data Saver: reading ahead is allowed. (Android counts
    // a VPN as metered unless the VPN app says otherwise.)
    fun mayReadAhead(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        if (android.os.Build.VERSION.SDK_INT >= 24 && cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED) return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) && !cm.isActiveNetworkMetered
    }

    // Whether the playing song is in the buffer to its end.
    fun fullyBuffered(p: Player): Boolean {
        val d = p.duration
        return d > 0 && p.playbackState == Player.STATE_READY && !p.isLoading && p.bufferedPosition >= d - 1_000
    }

    // Reads one item into the player's disk cache. One at a time; a new one
    // (or a change of song) cancels the one before.
    class NextPrefetcher(private val scope: CoroutineScope, private val cache: CacheDataSource.Factory, private val allowed: () -> Boolean) {
        private var job: Job? = null
        private var forId: String? = null
        @Volatile private var writer: CacheWriter? = null

        fun cancel() {
            writer?.cancel()
            job?.cancel()
            job = null
            forId = null
        }

        fun prefetch(item: MediaItem) {
            if (!isStreamed(item) || forId == item.mediaId) return
            cancel()
            forId = item.mediaId
            val uri = item.localConfiguration!!.uri
            val key = item.localConfiguration!!.customCacheKey
            job = scope.launch {
                try {
                    Net.scheduler.run(NetPriority.PREFETCH) {
                        if (!allowed()) return@run
                        withContext(Dispatchers.IO) {
                            val spec = DataSpec.Builder().setUri(uri).apply { if (key != null) setKey(key) }.build()
                            val w = CacheWriter(cache.createDataSource(), spec, null, null)
                            writer = w
                            try {
                                w.cache()
                            } catch (_: IOException) {
                                // Next time; playback reads it anyway when it comes.
                            } finally {
                                writer = null
                            }
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    writer?.cancel()
                    throw e
                }
            }
        }
    }
}
