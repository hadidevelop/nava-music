@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.navamusic.app.catalog

import android.content.Context
import androidx.compose.runtime.Immutable
import com.navamusic.app.net.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException

// A catalog song the app downloaded, with when.
@Immutable
data class DownloadedSong(val item: CatalogItem, val at: Long)

// What is kept next to each downloaded file in the app's own storage:
// <id>.audio (the song), <id>.json (the song's details and when it was
// downloaded, so the list stays right after a restart and after the song
// leaves the catalog) and <id>.cover (its picture, for offline).
object DownloadIndex {
    fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    fun looksLikeImage(b: ByteArray): Boolean = b.size > 64 && (
        (b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) ||
            (b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte()) ||
            (b[0] == 'R'.code.toByte() && b[1] == 'I'.code.toByte() && b[8] == 'W'.code.toByte()) ||
            (b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte())
        )

    fun toJson(item: CatalogItem, at: Long): String = JSONObject().apply {
        put("id", item.id); put("title", item.title); put("artist", item.artist); put("album", item.album)
        put("coverUrl", item.coverUrl); put("audioUrl", item.audioUrl); put("durationSec", item.durationSec)
        item.lyricsUrl?.let { put("lyricsUrl", it) }
        item.genre?.let { put("genre", it) }
        item.spotifyUrl?.let { put("spotifyUrl", it) }
        item.year?.let { put("year", it) }
        put("explicit", item.explicit); put("lyricsSynced", item.lyricsSynced)
        item.mood?.let { put("mood", it) }
        put("downloadedAt", at)
    }.toString()

    fun fromJson(text: String): DownloadedSong? = runCatching {
        val o = JSONObject(text)
        val id = o.optString("id").trim()
        val title = o.optString("title").trim()
        val audio = o.optString("audioUrl").trim()
        if (id.isEmpty() || title.isEmpty() || audio.isEmpty()) return null
        DownloadedSong(
            CatalogItem(
                id = id, title = title, artist = o.optString("artist"), album = o.optString("album"),
                coverUrl = o.optString("coverUrl"), audioUrl = audio, durationSec = o.optInt("durationSec", 0),
                lyricsUrl = o.optString("lyricsUrl").takeIf { it.isNotBlank() },
                genre = o.optString("genre").takeIf { it.isNotBlank() },
                spotifyUrl = o.optString("spotifyUrl").takeIf { it.isNotBlank() },
                year = o.optInt("year", 0).takeIf { it > 0 },
                explicit = o.optBoolean("explicit", false), lyricsSynced = o.optBoolean("lyricsSynced", false),
                mood = o.optString("mood").takeIf { it.isNotBlank() },
            ),
            o.optLong("downloadedAt", 0L),
        )
    }.getOrNull()

    // Every complete download in dir, newest first. A file from before the
    // details were kept is named from known (the catalog) and dated by
    // the file itself; one that is in neither is left out.
    fun list(dir: File, known: (String) -> CatalogItem?): List<DownloadedSong> {
        val files = dir.listFiles().orEmpty()
        val byName = files.associateBy { it.name }
        return files.filter { it.name.endsWith(".audio") && it.length() > 0 }.mapNotNull { audio ->
            val base = audio.name.removeSuffix(".audio")
            val meta = byName["$base.json"]?.let { runCatching { fromJson(it.readText()) }.getOrNull() }
            meta?.let { if (it.at > 0) it else it.copy(at = audio.lastModified()) }
                ?: known(base)?.let { DownloadedSong(it, audio.lastModified()) }
        }.sortedWith(compareByDescending<DownloadedSong> { it.at }.thenBy { it.item.title })
    }
}

// "Download for offline": a catalog song saved whole into the app's own
// storage. Played from the file afterwards, no network needed.
class Downloads(context: Context, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "offline").apply { mkdirs() }
    private val done = MutableStateFlow(scan())
    val downloaded: StateFlow<Set<String>> = done.asStateFlow()
    private val running = MutableStateFlow<Map<String, Float>>(emptyMap())
    // id -> progress 0..1 (or -1 while the size is unknown).
    val progress: StateFlow<Map<String, Float>> = running.asStateFlow()
    private val failures = MutableStateFlow(0)
    val failed: StateFlow<Int> = failures.asStateFlow()
    private val songs = MutableStateFlow<List<DownloadedSong>>(emptyList())
    // The Library's Downloads list, newest first.
    val list: StateFlow<List<DownloadedSong>> = songs.asStateFlow()
    @Volatile private var known: Map<String, CatalogItem> = emptyMap()

    init {
        scope.launch(Dispatchers.IO) { reload() }
    }

    private fun safe(id: String) = DownloadIndex.safe(id)
    private fun scan(): Set<String> = dir.listFiles()?.filter { it.name.endsWith(".audio") }?.map { it.name.removeSuffix(".audio") }?.toSet().orEmpty()
    private fun reload() {
        songs.value = DownloadIndex.list(dir) { known[it] }
    }

    fun file(id: String): File? = File(dir, safe(id) + ".audio").takeIf { it.exists() && it.length() > 0 }

    // The saved picture of a downloaded song, if there is one.
    fun cover(id: String): File? = File(dir, safe(id) + ".cover").takeIf { it.exists() && it.length() > 0 }

    // The catalog as it is now: names downloads from before their details
    // were kept, and writes those details so the next start knows them.
    fun learn(items: List<CatalogItem>) {
        scope.launch(Dispatchers.IO) {
            known = items.associateBy { safe(it.id) }
            for (base in scan()) {
                val meta = File(dir, "$base.json")
                val item = known[base] ?: continue
                if (!meta.exists()) runCatching { meta.writeText(DownloadIndex.toJson(item, File(dir, "$base.audio").lastModified())) }
            }
            reload()
        }
    }

    fun start(item: CatalogItem) {
        if (item.id in running.value || file(item.id) != null) return
        running.value = running.value + (item.id to -1f)
        scope.launch(Dispatchers.IO) {
            val target = File(dir, safe(item.id) + ".audio")
            val tmp = File(dir, safe(item.id) + ".part")
            var ok = false
            val alts = Mirrors.alternatives(item.audioUrl)
            // Slow or unstable internet: a broken download goes on from where
            // it stopped (HTTP Range, the .part file is kept), every mirror is
            // tried, and whole rounds are repeated with growing pauses.
            round@ for (round in 0 until ResumableDownload.ROUNDS) {
                if (round > 0) kotlinx.coroutines.delay(ResumableDownload.pauseMs(round))
                for (url in (listOfNotNull(Mirrors.fastest(alts)) + alts).distinct()) {
                    try {
                        val have = if (tmp.exists()) tmp.length() else 0L
                        val c = Http.open(url, 5000, 15000)
                        if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
                        try {
                            val code = c.responseCode
                            if (code == 416 && have > 0) {
                                // Already complete (or the mirror has another size): start over.
                                tmp.delete()
                                throw IOException("range not satisfiable")
                            }
                            if (code !in 200..299) throw IOException("HTTP $code")
                            val plan = ResumableDownload.plan(have, code, c.getHeaderField("Content-Range"), c.contentLengthLong)
                            var read = plan.startAt
                            var lastShown = 0L
                            c.inputStream.use { input ->
                                java.io.FileOutputStream(tmp, plan.append).use { out ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        out.write(buf, 0, n)
                                        read += n
                                        if (plan.total > 0 && read - lastShown > 256 * 1024) {
                                            lastShown = read
                                            running.value = running.value + (item.id to (read.toFloat() / plan.total).coerceIn(0f, 1f))
                                        }
                                    }
                                }
                            }
                            if (plan.total > 0 && read < plan.total) throw IOException("short read")
                        } finally {
                            c.disconnect()
                        }
                        ok = tmp.renameTo(target)
                        if (ok) break@round
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // The part already read is kept for the next try.
                    }
                }
            }
            if (!ok) tmp.delete()
            if (ok) {
                runCatching { File(dir, safe(item.id) + ".json").writeText(DownloadIndex.toJson(item, System.currentTimeMillis())) }
                saveCover(item)
            }
            running.value = running.value - item.id
            if (ok) {
                done.value = done.value + item.id
                reload()
            } else {
                failures.value++
            }
        }
    }

    private fun saveCover(item: CatalogItem) {
        if (item.coverUrl.isBlank()) return
        val dest = File(dir, safe(item.id) + ".cover")
        for (url in Mirrors.alternatives(item.coverUrl).ifEmpty { listOf(item.coverUrl) }.take(3)) {
            val bytes = runCatching { Http.bytes(url, 4 * 1024 * 1024, 2500, 5000) }.getOrNull() ?: continue
            if (!DownloadIndex.looksLikeImage(bytes)) continue
            runCatching { dest.writeBytes(bytes) }
            return
        }
    }

    fun remove(id: String) {
        file(id)?.delete()
        for (ext in listOf(".json", ".cover", ".part")) File(dir, safe(id) + ext).delete()
        done.value = done.value - id
        songs.value = songs.value.filterNot { it.item.id == id }
    }
}

// Going on with a download that stopped part way (HTTP Range).
object ResumableDownload {
    const val ROUNDS = 4

    // Pause before round n (from 1): 2 s, 4 s, 8 s.
    fun pauseMs(round: Int): Long = 1_000L shl round.coerceIn(1, 3)

    data class Plan(val append: Boolean, val startAt: Long, val total: Long)

    // have: bytes already in the .part file. A 206 answer for our range goes
    // on from there; anything else (200, or a 206 for another range) starts
    // over. total is the whole file's size when known, else -1.
    fun plan(have: Long, code: Int, contentRange: String?, contentLength: Long): Plan {
        if (code == 206 && have > 0) {
            val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""").find(contentRange.orEmpty())
            val from = m?.groupValues?.get(1)?.toLongOrNull()
            if (from == have) {
                val total = m!!.groupValues[3].toLongOrNull() ?: if (contentLength > 0) have + contentLength else -1L
                return Plan(true, have, total)
            }
        }
        return Plan(false, 0L, if (contentLength > 0) contentLength else -1L)
    }
}
