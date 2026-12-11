@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.navamusic.app.catalog

import android.content.Context
import com.navamusic.app.net.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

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

    private fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_")
    private fun scan(): Set<String> = dir.listFiles()?.filter { it.name.endsWith(".audio") }?.map { it.name.removeSuffix(".audio") }?.toSet().orEmpty()

    fun file(id: String): File? = File(dir, safe(id) + ".audio").takeIf { it.exists() && it.length() > 0 }

    fun start(item: CatalogItem) {
        if (item.id in running.value || file(item.id) != null) return
        running.value = running.value + (item.id to -1f)
        scope.launch(Dispatchers.IO) {
            val target = File(dir, safe(item.id) + ".audio")
            val tmp = File(dir, safe(item.id) + ".part")
            var ok = false
            val alts = Mirrors.alternatives(item.audioUrl)
            for (url in (listOfNotNull(Mirrors.fastest(alts)) + alts).distinct()) {
                try {
                    val c = Http.open(url, 6000, 15000)
                    try {
                        if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
                        val total = c.contentLengthLong
                        var read = 0L
                        var lastShown = 0L
                        c.inputStream.use { input ->
                            tmp.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    read += n
                                    if (total > 0 && read - lastShown > 256 * 1024) {
                                        lastShown = read
                                        running.value = running.value + (item.id to (read.toFloat() / total).coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }
                        if (total > 0 && read < total) throw IOException("short read")
                    } finally {
                        c.disconnect()
                    }
                    ok = tmp.renameTo(target)
                    if (ok) break
                } catch (_: Exception) {
                    tmp.delete()
                }
            }
            running.value = running.value - item.id
            if (ok) done.value = done.value + item.id else failures.value++
        }
    }

    fun remove(id: String) {
        file(id)?.delete()
        done.value = done.value - id
    }
}
