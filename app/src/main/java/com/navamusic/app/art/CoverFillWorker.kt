package com.navamusic.app.art

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.navamusic.app.Settings
import com.navamusic.app.library.MediaStoreScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

// Finds covers for songs on the phone that have none, in the background,
// only while the phone charges on an unmetered network (Wi-Fi), so a long
// library gets its covers without using mobile data or battery. Only the
// artist and title are sent, as for covers looked up on screen; it does
// nothing when online covers are off in Settings.
class CoverFillWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!Settings.value.onlineCovers || !MediaStoreScanner.hasPermission(applicationContext)) return Result.success()
        val songs = withContext(Dispatchers.IO) {
            runCatching { MediaStoreScanner.scan(applicationContext, Settings.value.minDurationSec * 1000L) }.getOrDefault(emptyList())
        }
        var asked = 0
        for (song in songs) {
            if (isStopped || asked >= PER_RUN || !Settings.value.onlineCovers) break
            val usedNetwork = runCatching { Artwork.fillMissing(song) }.getOrDefault(false)
            if (usedNetwork) {
                asked++
                // Gentle on the sources: one song at a time, with a pause.
                delay(1_500)
            }
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "cover-fill"
        private const val PER_RUN = 150

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresCharging(true)
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .build()
            val request = PeriodicWorkRequestBuilder<CoverFillWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
