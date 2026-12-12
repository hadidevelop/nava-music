package com.navamusic.app.catalog

import android.content.Context
import androidx.compose.runtime.Immutable
import com.navamusic.app.net.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class CatalogUi(
    val catalog: Catalog? = null,
    val loading: Boolean = false,
    // Showing the last saved copy because no mirror answered.
    val offline: Boolean = false,
    val failed: Boolean = false,
    // What the last check found, for the refresh controls.
    val result: RefreshResult = RefreshResult.NONE,
)

enum class RefreshResult { NONE, UPDATED, UP_TO_DATE, OFFLINE }

// Fetches the catalog through the mirrors and keeps the last good copy on
// disk, so the Home tab still has something without internet. Each mirror is
// asked with the ETag of the copy it gave last time; one that still has the
// same file answers 304 with no body. A catalog in pages fetches only the
// pages whose checksum changed.
class CatalogRepository(private val context: Context, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "catalog").apply { mkdirs() }
    private val cacheFile = File(dir, "catalog.json")
    private val baseFile = File(dir, "catalog.base")
    private val etagFile = File(dir, "etags.json")
    private val pageDir = File(dir, "pages")
    // What arrived, and what the screens get (without explicit songs when
    // the remote config hides them).
    private val raw = MutableStateFlow(CatalogUi())
    private val shown = MutableStateFlow(CatalogUi())
    val flow: StateFlow<CatalogUi> = shown.asStateFlow()
    private val state = object {
        var value: CatalogUi
            get() = raw.value
            set(v) {
                raw.value = v
                shown.value = filtered(v)
            }
    }

    private fun filtered(v: CatalogUi): CatalogUi =
        if (hideExplicit && v.catalog != null) v.copy(catalog = v.catalog.withoutExplicit()) else v

    // The remote config changed what is shown.
    fun reapply() {
        shown.value = filtered(raw.value)
    }
    private var job: Job? = null
    private var lastFetch = 0L

    // Tests and screenshots: a catalog without the network.
    @androidx.annotation.VisibleForTesting
    fun showForTest(c: Catalog) {
        job?.cancel()
        state.value = CatalogUi(c)
        lastFetch = System.currentTimeMillis()
    }

    // One mirror's answer: the index text (null when it answered 304, the
    // copy on disk then stands) and the catalog it makes.
    private class Answer(val catalog: Catalog, val text: String?, val etag: String?, val url: String)

    // Asked on opening Home or New and when the app comes back to the front;
    // at most once a minute unless forced. The saved copy shows meanwhile.
    fun refresh(force: Boolean = false) {
        if (job?.isActive == true) return
        if (!force && state.value.catalog != null && !state.value.offline && System.currentTimeMillis() - lastFetch < 60_000) return
        job = scope.launch {
            if (state.value.catalog == null) {
                val cached = withContext(Dispatchers.IO) { readCache() }
                state.value = state.value.copy(catalog = cached)
            }
            state.value = state.value.copy(loading = true, failed = false)
            val onDisk = state.value.catalog?.takeIf { cacheFile.exists() }
            val etags = withContext(Dispatchers.IO) { if (onDisk != null) readEtags() else emptyMap() }
            // What each mirror answered (serial and ETag), to keep the ETags
            // of every mirror that has the copy that wins.
            val heard = ConcurrentHashMap<String, Pair<Int, String>>()
            // Every mirror at once, and the file at main's current commit
            // ("head:", the copy GitHub has now, through jsDelivr too). A
            // jsDelivr front door can still hold an older catalog of main (a
            // lower serial) and often answers first, so the answers are
            // gathered for a few seconds (less once a fresh copy has come)
            // and the highest serial wins.
            val fresh = Mirrors.raceFreshest(
                Mirrors.CATALOG_URLS + Mirrors.head("catalog/catalog.json"), 15_000, WINDOW_MS, 1_500,
                { url ->
                    val ask = { u: String -> Http.conditionalText(u, etags[u], 4 * 1024 * 1024, 3000, 6000) }
                    if (Mirrors.isHead(url)) Mirrors.atHead(url, ask) else ask(url) to url
                },
                { (got, url), _ ->
                    val a = if (got.notModified) Answer(onDisk ?: error("no copy for 304"), null, got.etag, url)
                    else Answer(CatalogJson.parse(got.text!!, url), got.text, got.etag, url)
                    a.etag?.let { heard[url] = a.catalog.serial to it }
                    a
                },
            ) { a, b -> newer(a.catalog, b.catalog) }
            val current = state.value.catalog
            state.value = if (fresh != null) {
                lastFetch = System.currentTimeMillis()
                val answer = fresh.first
                val text = answer.text
                val winner = if (text == null) {
                    current
                } else if (replaces(current, answer.catalog)) {
                    withContext(Dispatchers.IO) { withPages(text, answer.url) }
                } else null
                if (winner != null) {
                    withContext(Dispatchers.IO) {
                        writeEtags(heard.filterValues { it.first == winner.serial }.mapValues { it.value.second }, keep = if (text == null) etags else emptyMap())
                    }
                    val changed = current == null || winner.serial != current.serial || newer(winner, current)
                    CatalogUi(winner, result = if (changed) RefreshResult.UPDATED else RefreshResult.UP_TO_DATE)
                } else if (current != null) CatalogUi(current, result = RefreshResult.UP_TO_DATE)
                else CatalogUi(null, failed = true, result = RefreshResult.OFFLINE)
            } else {
                CatalogUi(current, loading = false, offline = current != null, failed = current == null, result = RefreshResult.OFFLINE)
            }
        }
    }

    // The full catalog for an index text: its pages from disk when their
    // checksum matches, otherwise from the mirrors (raced, like the index).
    // Saved only when every page came; null when one is missing.
    private suspend fun withPages(index: String, url: String): Catalog? {
        val refs = runCatching { CatalogJson.pageRefs(index) }.getOrDefault(emptyList())
        val texts = ArrayList<String>(refs.size)
        val base = url.substringBeforeLast('/') + "/"
        for (r in refs) {
            val local = pageFile(r)
            val kept = local?.takeIf { it.exists() }?.let { f -> runCatching { f.readText() }.getOrNull() }
                ?.takeIf { r.sha1.isEmpty() || CatalogJson.sha1(it) == r.sha1 }
            if (kept != null) { texts += kept; continue }
            val got = Mirrors.race(Mirrors.alternatives(base + r.path), 15_000, { Http.text(it, 4 * 1024 * 1024, 3000, 6000) }) { t, _ ->
                if (r.sha1.isNotEmpty() && CatalogJson.sha1(t) != r.sha1) error("page checksum")
                JSONObject(t)
                t
            } ?: return null
            texts += got.first
            local?.let { f -> runCatching { f.parentFile?.mkdirs(); val tmp = File(f.path + ".tmp"); tmp.writeText(got.first); tmp.renameTo(f) } }
        }
        val merged = CatalogJson.merge(index, texts)
        val c = runCatching { CatalogJson.parse(merged, url) }.getOrNull() ?: return null
        // Never over a saved copy with a higher serial (one that arrived
        // from another refresh meanwhile).
        if (savedSerial()?.let { it > c.serial } == true) return null
        save(index, url)
        prunePages(refs)
        return c
    }

    private fun pageFile(r: CatalogJson.PageRef): File? =
        if (r.sha1.isEmpty()) null else File(pageDir, r.sha1 + ".json")

    private fun prunePages(refs: List<CatalogJson.PageRef>) {
        val keep = refs.map { it.sha1 + ".json" }.toSet()
        pageDir.listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    private fun readCache(): Catalog? = runCatching {
        if (!cacheFile.exists()) null
        else {
            val index = cacheFile.readText()
            val base = runCatching { baseFile.readText() }.getOrDefault(Mirrors.CATALOG_URLS.first())
            val pages = CatalogJson.pageRefs(index).map { r -> pageFile(r)?.readText() ?: error("page not kept") }
            CatalogJson.parse(CatalogJson.merge(index, pages), base)
        }
    }.getOrNull()

    private fun save(text: String, url: String) {
        runCatching {
            val tmp = File(dir, "catalog.tmp")
            tmp.writeText(text)
            tmp.renameTo(cacheFile)
            baseFile.writeText(url)
        }
    }

    private fun savedSerial(): Int? = runCatching {
        if (cacheFile.exists()) JSONObject(cacheFile.readText()).optInt("serial", 0) else null
    }.getOrNull()

    private fun readEtags(): Map<String, String> = runCatching {
        val o = JSONObject(etagFile.readText())
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    // The ETags of mirrors that hold the saved copy. After a 304 the ones
    // already kept stay; after a new copy only the new ones are valid.
    private fun writeEtags(fresh: Map<String, String>, keep: Map<String, String>) {
        runCatching {
            val o = JSONObject()
            (keep + fresh).forEach { (k, v) -> o.put(k, v) }
            etagFile.writeText(o.toString())
        }
    }

    companion object {
        @Volatile var hideExplicit = false

        // How long the answers of every mirror are gathered before the
        // highest serial is taken (shorter when GitHub itself answers).
        const val WINDOW_MS = 4_000L

        // Whether a catalog that arrived may replace the one shown and saved:
        // never one with a lower serial (a stale CDN copy), and an equal
        // serial only when it is not older by date or size.
        fun replaces(current: Catalog?, candidate: Catalog): Boolean =
            current == null || (candidate.serial >= current.serial && !newer(current, candidate))

        // Whether a is a newer catalog than b.
        fun newer(a: Catalog, b: Catalog): Boolean = when {
            a.serial != b.serial -> a.serial > b.serial
            a.updated != b.updated -> a.updated > b.updated
            else -> a.items.size > b.items.size
        }
    }

    // ---- covers matched to the catalog (for songs on the phone) ----

    fun current(): Catalog? = state.value.catalog
}
