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
    private val state = MutableStateFlow(CatalogUi())
    val flow: StateFlow<CatalogUi> = state.asStateFlow()
    private var job: Job? = null
    private var lastFetch = 0L

    // Tests and screenshots: a catalog without the network.
    @androidx.annotation.VisibleForTesting
    fun showForTest(c: Catalog) {
        job?.cancel()
        state.value = CatalogUi(c)
        lastFetch = System.currentTimeMillis()
    }

    fun refresh(force: Boolean = false) {
        if (job?.isActive == true) return
        if (!force && state.value.catalog != null && !state.value.offline && System.currentTimeMillis() - lastFetch < 15 * 60_000) return
        job = scope.launch {
            if (state.value.catalog == null) {
                val cached = withContext(Dispatchers.IO) { readCache() }
                state.value = state.value.copy(catalog = cached)
            }
            state.value = state.value.copy(loading = true, failed = false)
            val fresh = withContext(Dispatchers.IO) {
                Mirrors.firstWorking(Mirrors.CATALOG_URLS, { Http.text(it, 4 * 1024 * 1024, 5000, 8000) }) { text, url ->
                    CatalogJson.parse(text, url).also { save(text, url) }
                }
            }
            state.value = if (fresh != null) {
                lastFetch = System.currentTimeMillis()
                CatalogUi(fresh.first)
            } else {
                val c = state.value.catalog
                CatalogUi(c, loading = false, offline = c != null, failed = c == null)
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

    // ---- covers matched to the catalog (for songs on the phone) ----

    fun current(): Catalog? = state.value.catalog
}
