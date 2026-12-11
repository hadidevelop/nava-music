package com.navamusic.app.catalog

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// "Nava songs": the catalog the app's owner publishes in the GitHub repo
// (catalog/catalog.json). Only songs the owner may distribute go in it.
@Immutable
data class CatalogItem(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String = "",
    val audioUrl: String,
    val durationSec: Int = 0,
    val lyricsUrl: String? = null,
    val genre: String? = null,
    // The same song on Spotify, if the owner adds it (used for its cover).
    val spotifyUrl: String? = null,
)

@Immutable
data class CatalogSection(
    val id: String,
    val title: String,
    val titleEn: String = "",
    // "featured" (big cards), "row" (a shelf of covers) or "list" (numbered rows).
    val kind: String = "row",
    val itemIds: List<String> = emptyList(),
    val playlistIds: List<String> = emptyList(),
)

@Immutable
data class CatalogPlaylist(
    val id: String,
    val title: String,
    val titleEn: String = "",
    val description: String = "",
    val coverUrl: String = "",
    val itemIds: List<String> = emptyList(),
)

@Immutable
data class Catalog(
    val version: Int,
    val updated: String,
    val items: List<CatalogItem>,
    val sections: List<CatalogSection> = emptyList(),
    val playlists: List<CatalogPlaylist> = emptyList(),
) {
    val byId: Map<String, CatalogItem> by lazy { items.associateBy { it.id } }
    val playlistById: Map<String, CatalogPlaylist> by lazy { playlists.associateBy { it.id } }
    val isEmpty get() = items.isEmpty()

    fun itemsOf(ids: List<String>): List<CatalogItem> = ids.mapNotNull { byId[it] }

    companion object {
        val Empty = Catalog(1, "", emptyList())
    }
}

object CatalogJson {
    // Relative urls ("media/x.jpg") are resolved against the folder the
    // catalog itself came from, so they follow whichever mirror worked.
    fun parse(json: String, baseUrl: String = Mirrors.CATALOG_URLS.first()): Catalog {
        val o = JSONObject(json)
        val base = baseUrl.substringBeforeLast('/') + "/"
        fun abs(u: String): String = when {
            u.isBlank() -> ""
            u.startsWith("http://") || u.startsWith("https://") -> u
            else -> base + u.trimStart('/')
        }
        fun ids(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
        val items = o.optJSONArray("items")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val it = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = it.optString("id").trim()
                val audio = abs(it.optString("audioUrl").trim())
                val title = it.optString("title").trim()
                if (id.isEmpty() || audio.isEmpty() || title.isEmpty()) return@mapNotNull null
                CatalogItem(
                    id = id, title = title, artist = it.optString("artist").trim(), album = it.optString("album").trim(),
                    coverUrl = abs(it.optString("coverUrl").trim()), audioUrl = audio,
                    durationSec = it.optInt("durationSec", 0).coerceAtLeast(0),
                    lyricsUrl = it.optString("lyricsUrl").trim().takeIf { s -> s.isNotEmpty() }?.let(::abs),
                    genre = it.optString("genre").trim().takeIf { s -> s.isNotEmpty() },
                    spotifyUrl = it.optString("spotifyUrl").trim().takeIf { s -> s.startsWith("https://open.spotify.com/track/") },
                )
            }.distinctBy { it.id }
        }.orEmpty()
        val known = items.map { it.id }.toSet()
        val playlists = o.optJSONArray("playlists")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val p = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = p.optString("id").trim()
                if (id.isEmpty()) return@mapNotNull null
                CatalogPlaylist(id, p.optString("title").trim().ifEmpty { id }, p.optString("titleEn").trim(), p.optString("description").trim(),
                    abs(p.optString("coverUrl").trim()), ids(p.optJSONArray("items")).filter { it in known })
            }.filter { it.itemIds.isNotEmpty() }
        }.orEmpty()
        val plIds = playlists.map { it.id }.toSet()
        val sections = o.optJSONArray("sections")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val s = arr.optJSONObject(i) ?: return@mapNotNull null
                CatalogSection(
                    s.optString("id").trim().ifEmpty { "s$i" }, s.optString("title").trim(), s.optString("titleEn").trim(),
                    s.optString("kind", "row").trim().ifEmpty { "row" },
                    ids(s.optJSONArray("items")).filter { it in known }, ids(s.optJSONArray("playlists")).filter { it in plIds },
                )
            }.filter { it.itemIds.isNotEmpty() || it.playlistIds.isNotEmpty() }
        }.orEmpty()
        return Catalog(o.optInt("version", 1), o.optString("updated"), items, sections, playlists)
    }
}

// The places the repo's files can be read from. jsDelivr opens from Iran
// without a VPN on most networks (it has several CDN front doors; gcore and
// fastly are tried as well), raw.githubusercontent.com and github.com are
// filtered on some networks. An Iranian mirror of the repo's files (for
// example an ArvanCloud bucket kept in sync) can be given at build time as
// NAVA_MIRROR_BASE and is then tried first.
object Mirrors {
    const val REPO = "hadidevelop/nava-music"
    private val LOCAL: String? = com.navamusic.app.BuildConfig.NAVA_MIRROR_BASE.trim().takeIf { it.startsWith("https://") }?.let { if (it.endsWith("/")) it else "$it/" }
    private const val JSD = "https://cdn.jsdelivr.net/gh/$REPO@main/"
    private const val JSD_GCORE = "https://gcore.jsdelivr.net/gh/$REPO@main/"
    private const val JSD_FASTLY = "https://fastly.jsdelivr.net/gh/$REPO@main/"
    private const val RAW = "https://raw.githubusercontent.com/$REPO/main/"
    private const val GH = "https://github.com/$REPO/raw/main/"
    private val BASES = listOfNotNull(LOCAL, JSD, JSD_GCORE, JSD_FASTLY, RAW, GH)

    val CATALOG_URLS = BASES.map { it + "catalog/catalog.json" }
    val COVER_INDEX_URLS = BASES.map { it + "catalog/covers-index.json" }

    // Every form of a repo file url, the given one first. Other urls (a
    // release asset, another host) have only themselves.
    fun alternatives(url: String): List<String> {
        val base = BASES.firstOrNull { url.startsWith(it) } ?: return listOf(url)
        val path = url.removePrefix(base)
        return (listOf(url) + BASES.map { it + path }).distinct()
    }

    // The first url that answers and parses, with the url that worked.
    inline fun <T> firstWorking(urls: List<String>, fetch: (String) -> String, parse: (String, String) -> T): Pair<T, String>? {
        for (u in urls) {
            val r = runCatching { parse(fetch(u), u) }.getOrNull()
            if (r != null) return r to u
        }
        return null
    }

    // All mirrors at once; the first good answer wins, in at most limitMs.
    // A filtered host (which often hangs rather than refusing) costs nothing
    // when another mirror answers.
    suspend fun <T> race(urls: List<String>, limitMs: Long, fetch: (String) -> String, parse: (String, String) -> T): Pair<T, String>? {
        val result = kotlinx.coroutines.CompletableDeferred<Pair<T, String>?>()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        val left = java.util.concurrent.atomic.AtomicInteger(urls.size)
        urls.forEachIndexed { i, u ->
            scope.launch {
                // A small head start for the earlier mirrors.
                kotlinx.coroutines.delay(i * 150L)
                val r = runCatching { parse(fetch(u), u) }.getOrNull()
                if (r != null) result.complete(r to u)
                if (left.decrementAndGet() == 0) result.complete(null)
            }
        }
        return try {
            kotlinx.coroutines.withTimeoutOrNull(limitMs) { result.await() }
        } finally {
            scope.cancel()
        }
    }
}
