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
import java.io.File

@Immutable
data class CatalogUi(
    val catalog: Catalog? = null,
    val loading: Boolean = false,
    // Showing the last saved copy because no mirror answered.
    val offline: Boolean = false,
    val failed: Boolean = false,
)

// Fetches the catalog through the mirrors in order and keeps the last good
// copy on disk, so the Home tab still has something without internet.
class CatalogRepository(private val context: Context, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "catalog").apply { mkdirs() }
    private val cacheFile = File(dir, "catalog.json")
    private val baseFile = File(dir, "catalog.base")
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
            // Every mirror at once; a CDN can still hold an older copy, so the
            // newest answer within a moment of the first one wins.
            val fresh = Mirrors.raceBest(
                Mirrors.CATALOG_URLS, 15_000, 1_500,
                { Http.text(it, 4 * 1024 * 1024, 3000, 6000) },
                { text, url -> CatalogJson.parse(text, url) to text },
            ) { a, b -> newer(a.first, b.first) }
            val current = state.value.catalog
            state.value = if (fresh != null) {
                lastFetch = System.currentTimeMillis()
                val (c, text) = fresh.first
                if (current == null || !newer(current, c)) {
                    withContext(Dispatchers.IO) { save(text, fresh.second) }
                    CatalogUi(c)
                } else CatalogUi(current)
            } else {
                CatalogUi(current, loading = false, offline = current != null, failed = current == null)
            }
        }
    }

    private fun readCache(): Catalog? = runCatching {
        if (!cacheFile.exists()) null
        else CatalogJson.parse(cacheFile.readText(), runCatching { baseFile.readText() }.getOrDefault(Mirrors.CATALOG_URLS.first()))
    }.getOrNull()

    private fun save(text: String, url: String) {
        runCatching {
            val tmp = File(dir, "catalog.tmp")
            tmp.writeText(text)
            tmp.renameTo(cacheFile)
            baseFile.writeText(url)
        }
    }

    companion object {
        @Volatile var hideExplicit = false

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
