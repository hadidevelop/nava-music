package com.navamusic.app.mood

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.Immutable
import com.navamusic.app.Nava
import com.navamusic.app.Settings
import com.navamusic.app.catalog.CatalogItem
import com.navamusic.app.data.Song
import com.navamusic.app.library.MediaStoreScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File


// What the app knows about songs' moods: the sound of each phone song
// (measured in the background, kept per file and its change time) and the
// user's corrections (which always win). Saved as two small files.
object Moods {
    private lateinit var dir: File
    private val features = HashMap<String, AudioFeatures>()
    private val corrections = HashMap<String, Mood>()
    private val tick = MutableStateFlow(0)
    // Changes whenever a mood may have changed.
    val version: StateFlow<Int> = tick.asStateFlow()
    private val lock = Any()

    fun init(context: Context) {
        dir = File(context.filesDir, "mood").apply { mkdirs() }
        Nava.scope.launch(Dispatchers.IO) {
            synchronized(lock) {
                read(File(dir, "features.json")) { k, o ->
                    features[k] = AudioFeatures(
                        o.optDouble("bpm").toFloat(), o.optDouble("db").toFloat(), o.optDouble("bright").toFloat(),
                        o.optDouble("major").toFloat(), o.optDouble("punch").toFloat(),
                    )
                }
                read(File(dir, "corrections.json")) { k, o -> Mood.parse(o.optString("mood"))?.let { corrections[k] = it } }
            }
            tick.value++
        }
    }

    private fun ready() = ::dir.isInitialized

    private fun read(f: File, put: (String, JSONObject) -> Unit) {
        val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return
        for (k in o.keys()) o.optJSONObject(k)?.let { put(k, it) }
    }

    private fun write(name: String, o: JSONObject) {
        if (!ready()) return
        val tmp = File(dir, "$name.tmp")
        runCatching { tmp.writeText(o.toString()); tmp.renameTo(File(dir, name)) }
    }

    fun ref(song: Song) = "s:" + song.path.ifEmpty { song.id.toString() }
    fun ref(item: CatalogItem) = "c:" + item.id

    // The file as it is now: a changed file is measured again.
    fun fileKey(song: Song): String {
        val mtime = if (song.path.isNotEmpty()) runCatching { File(song.path).lastModified() }.getOrDefault(0L) else 0L
        return "${song.id}|${song.path}|${if (mtime > 0) mtime else song.dateAddedSec}|${song.sizeBytes}"
    }

    fun correction(ref: String): Mood? = synchronized(lock) { corrections[ref] }

    // null puts the song back to the automatic choice.
    fun correct(ref: String, mood: Mood?) {
        synchronized(lock) {
            if (mood == null) corrections.remove(ref) else corrections[ref] = mood
        }
        tick.value++
        Nava.scope.launch(Dispatchers.IO) {
            val o = JSONObject()
            synchronized(lock) { corrections.forEach { (k, m) -> o.put(k, JSONObject().put("mood", m.key)) } }
            write("corrections.json", o)
        }
    }

    fun of(song: Song, key: String = fileKey(song)): Mood? = MoodScoring.decide(
        text = MoodScoring.fromText(song.title, song.album, song.genre),
        // Files that could not be read are kept as silence; they say nothing.
        audio = synchronized(lock) { features[key] }?.takeIf { it.loudnessDb > -80f }?.let(MoodScoring::fromAudio).orEmpty(),
        correction = correction(ref(song)),
    )

    fun of(item: CatalogItem): Mood? = MoodScoring.decide(
        text = MoodScoring.fromText(item.title, item.album, item.genre.orEmpty()),
        tag = Mood.parse(item.mood),
        correction = correction(ref(item)),
    )

    // Every mood with at least one catalog song, in the enum's order. Mood
    // mixes are made of Aviko Beat catalog songs only (CatalogMixes); a
    // mood's hashtag wins over the app's own guess.
    fun groups(items: List<CatalogItem>): List<com.navamusic.app.catalog.MoodMix> =
        com.navamusic.app.catalog.CatalogMixes.moodMixes(items) { of(it) }

    fun measured(key: String) = synchronized(lock) { key in features }

    fun remember(key: String, f: AudioFeatures) {
        synchronized(lock) { features[key] = f }
    }

    fun saveFeatures() {
        val o = JSONObject()
        synchronized(lock) {
            features.forEach { (k, f) ->
                o.put(k, JSONObject().put("bpm", f.bpm.toDouble()).put("db", f.loudnessDb.toDouble()).put("bright", f.brightness.toDouble())
                    .put("major", f.majorness.toDouble()).put("punch", f.punch.toDouble()))
            }
        }
        write("features.json", o)
        tick.value++
    }

    // Measures phone songs not measured yet; stops when asked.
    suspend fun measure(context: Context, limit: Int) {
        if (!ready() || !MediaStoreScanner.hasPermission(context)) return
        val songs = runCatching { MediaStoreScanner.scan(context, Settings.value.minDurationSec * 1000L) }.getOrDefault(emptyList())
        var done = 0
        for (song in songs) {
            if (!kotlinx.coroutines.currentCoroutineContext().isActive || done >= limit) break
            val key = fileKey(song)
            if (measured(key)) continue
            val pcm = PcmDecoder.excerpt(context, MediaStoreScanner.songUri(song.id), 30, song.durationMs)
            // A file that can not be read is remembered too, as silence, so it is not tried every night.
            remember(key, pcm?.let { AudioAnalysis.analyze(it) } ?: AudioFeatures(0f, -90f, 0f, 0f, 0f))
            done++
            if (done % 20 == 0) saveFeatures()
        }
        if (done > 0) saveFeatures()
    }
}

// Measures the sound of phone songs for the mood mixes while the phone is
// charging, a batch at a time (JobScheduler, no extra library).
class MoodJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = Nava.scope.launch(Dispatchers.IO) {
            try {
                Moods.measure(applicationContext, PER_RUN)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        Nava.scope.launch(Dispatchers.IO) { Moods.saveFeatures() }
        return true
    }

    companion object {
        private const val JOB_ID = 4108
        private const val PER_RUN = 300

        // Mood mixes use catalog songs only now, so phone songs are no longer
        // measured: the job of 1.5.0 is taken off and not scheduled again.
        fun cancel(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            if (js.getPendingJob(JOB_ID)?.service?.className == MoodJob::class.java.name) runCatching { js.cancel(JOB_ID) }
        }

        fun schedule(context: Context) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            if (js.getPendingJob(JOB_ID) != null) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, MoodJob::class.java))
                .setRequiresCharging(true)
                .apply { if (android.os.Build.VERSION.SDK_INT >= 26) setRequiresBatteryNotLow(true) }
                .setPeriodic(6 * 60 * 60 * 1000L)
                .build()
            runCatching { js.schedule(info) }
        }
    }
}
