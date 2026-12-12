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
    val year: Int? = null,
    val explicit: Boolean = false,
    // The lyrics file has time tags (LRC).
    val lyricsSynced: Boolean = false,
    // The owner's mood for the song (a com.navamusic.app.mood.Mood key).
    val mood: String? = null,
    // The owner's mix hashtags (#میکس_رانندگی is saved as "میکس رانندگی");
    // none in older catalogs.
    val tags: List<String> = emptyList(),
)

@Immutable
data class CatalogArtist(val name: String, val bio: String = "", val photoUrl: String = "")

// The owner's song and artist of the day.
@Immutable
data class CatalogFeatured(val songId: String? = null, val artist: String? = null, val date: String = "")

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
    // Raised by the publishing tools on every change; a higher one is newer.
    val serial: Int = 0,
    val featured: CatalogFeatured? = null,
    val pinned: List<String> = emptyList(),
    val artists: List<CatalogArtist> = emptyList(),
) {
    val byId: Map<String, CatalogItem> by lazy { items.associateBy { it.id } }
    val artistByName: Map<String, CatalogArtist> by lazy { artists.associateBy { it.name } }

    // Sections the app draws itself (from featured and pinned); older apps
    // see them as ordinary shelves.
    val ownSections: List<CatalogSection> get() = sections.filter { it.id !in RESERVED_SECTIONS }

    fun itemsByArtist(name: String): List<CatalogItem> = items.filter { it.artist == name }

    // The catalog without explicit songs (when the remote config hides them).
    fun withoutExplicit(): Catalog {
        if (items.none { it.explicit }) return this
        val keep = items.filter { !it.explicit }
        val ids = keep.map { it.id }.toSet()
        return copy(
            items = keep,
            sections = sections.map { it.copy(itemIds = it.itemIds.filter { i -> i in ids }) }.filter { it.itemIds.isNotEmpty() || it.playlistIds.isNotEmpty() },
            playlists = playlists.map { it.copy(itemIds = it.itemIds.filter { i -> i in ids }) },
            pinned = pinned.filter { it in ids },
            featured = featured?.copy(songId = featured.songId?.takeIf { it in ids }),
        )
    }
    val playlistById: Map<String, CatalogPlaylist> by lazy { playlists.associateBy { it.id } }
    val isEmpty get() = items.isEmpty()

    fun itemsOf(ids: List<String>): List<CatalogItem> = ids.mapNotNull { byId[it] }

    companion object {
        val Empty = Catalog(1, "", emptyList())
        val RESERVED_SECTIONS = setOf("today", "pinned")
    }
}

object CatalogJson {
    // A large catalog may come as an index plus pages of songs:
    //   "pages": [{"path": "pages/0001.json", "sha1": "<sha1 of the file>"}, ...]
    // each page being {"items": [...]}, with paths relative to the catalog
    // file. A page whose sha1 has not changed is never downloaded again.
    data class PageRef(val path: String, val sha1: String)

    fun pageRefs(json: String): List<PageRef> {
        val arr = JSONObject(json).optJSONArray("pages") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val p = arr.optJSONObject(i) ?: return@mapNotNull null
            val path = p.optString("path").trim().trimStart('/')
            if (path.isEmpty() || path.contains("..")) null
            else PageRef(path, p.optString("sha1").trim().lowercase())
        }
    }

    // The index with every page's songs added to its own, as one catalog text.
    fun merge(index: String, pages: List<String>): String {
        if (pages.isEmpty()) return index
        val o = JSONObject(index)
        val items = o.optJSONArray("items") ?: JSONArray().also { o.put("items", it) }
        for (p in pages) {
            val arr = JSONObject(p).optJSONArray("items") ?: continue
            for (i in 0 until arr.length()) items.put(arr.get(i))
        }
        o.remove("pages")
        return o.toString()
    }

    fun sha1(text: String): String =
        java.security.MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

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
        // A song's files at the commit that added them: the same on every
        // mirror and never missing from a CDN that still has an older "main".
        fun absAt(u: String, rev: String): String {
            if (rev.isBlank() || u.isBlank() || u.startsWith("http://") || u.startsWith("https://")) return abs(u)
            val (_, catalogPath) = Mirrors.split(base + "catalog.json") ?: return abs(u)
            val dir = catalogPath.substringBeforeLast('/', "")
            return Mirrors.bases(rev).first() + (if (dir.isEmpty()) "" else "$dir/") + u.trimStart('/')
        }
        fun ids(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
        val items = o.optJSONArray("items")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val it = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = it.optString("id").trim()
                val rev = it.optString("rev").trim().takeIf { r -> Regex("^[0-9a-f]{7,40}$").matches(r) }.orEmpty()
                val audio = absAt(it.optString("audioUrl").trim(), rev)
                // A hashtag never shows inside a title or a name.
                val title = Hashtags.strip(it.optString("title").trim())
                if (id.isEmpty() || audio.isEmpty() || title.isEmpty()) return@mapNotNull null
                CatalogItem(
                    id = id, title = title, artist = Hashtags.strip(it.optString("artist").trim()), album = Hashtags.strip(it.optString("album").trim()),
                    coverUrl = absAt(it.optString("coverUrl").trim(), rev), audioUrl = audio,
                    durationSec = it.optInt("durationSec", 0).coerceAtLeast(0),
                    lyricsUrl = it.optString("lyricsUrl").trim().takeIf { s -> s.isNotEmpty() }?.let { u -> absAt(u, rev) },
                    genre = it.optString("genre").trim().takeIf { s -> s.isNotEmpty() },
                    spotifyUrl = it.optString("spotifyUrl").trim().takeIf { s -> s.startsWith("https://open.spotify.com/track/") },
                    year = it.optInt("year", 0).takeIf { y -> y in 1800..2200 },
                    explicit = it.optBoolean("explicit", false),
                    lyricsSynced = it.optBoolean("lyricsSynced", false),
                    mood = com.navamusic.app.mood.Mood.parse(it.optString("mood"))?.key,
                    tags = it.optJSONArray("tags")?.let { a -> (0 until a.length()).map { n -> Hashtags.title(a.optString(n).trim()) } }
                        .orEmpty().filter { t -> t.isNotEmpty() }.distinctBy(Hashtags::key),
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
        val featured = o.optJSONObject("featured")?.let { f ->
            CatalogFeatured(
                f.optString("songId").trim().takeIf { it in known }, f.optString("artist").trim().ifEmpty { null }, f.optString("date").trim(),
            ).takeIf { it.songId != null || it.artist != null }
        }
        val pinned = ids(o.optJSONArray("pinned")).filter { it in known }.distinct()
        val artists = o.optJSONArray("artists")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val a = arr.optJSONObject(i) ?: return@mapNotNull null
                val name = a.optString("name").trim()
                if (name.isEmpty()) null
                else CatalogArtist(name, a.optString("bio").trim(), absAt(a.optString("photoUrl").trim(),
                    a.optString("rev").trim().takeIf { r -> Regex("^[0-9a-f]{7,40}$").matches(r) }.orEmpty()))
            }.distinctBy { it.name }
        }.orEmpty()
        return Catalog(o.optInt("version", 1), o.optString("updated"), items, sections, playlists, o.optInt("serial", 0), featured, pinned, artists)
    }
}

// The places the repo's files can be read from, raced (Iran-reachable first):
// the owner's own mirror when the build has one (NAVA_MIRROR_BASE), then
// jsDelivr through each of its CDN front doors (they open from Iran without
// a VPN on most networks; one may be filtered while another is not), then
// GitHub itself (raw.githubusercontent.com and github.com, filtered or slow
// on many Iranian networks). A file can be asked for at the branch ("main",
// cached by jsDelivr for hours) or at a fixed commit, which every mirror
// serves the same forever.
private class Box<T>(val value: T)

object Mirrors {
    // The public repo the catalog (songs, covers, app-config.json) is read
    // from, and the one releases are published in. Both are set at build
    // time (NAVA_CATALOG_REPO, NAVA_RELEASE_REPO), so the catalog can move
    // to a repo of its own without touching the code.
    val REPO: String = repoOr(com.navamusic.app.BuildConfig.CATALOG_REPO)
    val RELEASE_REPO: String = repoOr(com.navamusic.app.BuildConfig.RELEASE_REPO)

    fun repoOr(raw: String, default: String = "hadidevelop/nava-music"): String =
        raw.trim().takeIf { Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(it) } ?: default
    private val LOCAL: String? = localBase(com.navamusic.app.BuildConfig.NAVA_MIRROR_BASE)
    private val JSD_HOSTS = listOf("cdn", "fastly", "gcore", "testingcf", "quantil")

    // The build's mirror address as a base url ending in "/", or null when
    // it is unset or not https (plain http is never used).
    fun localBase(raw: String): String? =
        raw.trim().takeIf { it.startsWith("https://") && it.length > "https://".length }?.let { if (it.endsWith("/")) it else "$it/" }

    // The default order: the mirror (a copy of catalog/ as it is on main; a
    // song pinned to a commit has the same files there, since songs never
    // change), then jsDelivr, then GitHub.
    fun basesFor(local: String?, ref: String): List<String> =
        listOfNotNull(local) +
            JSD_HOSTS.map { "https://$it.jsdelivr.net/gh/$REPO@$ref/" } +
            listOf("https://raw.githubusercontent.com/$REPO/$ref/", "https://github.com/$REPO/raw/$ref/")

    // Order and disabled mirrors from the remote config (names as in
    // RemoteConfig.MIRRORS); GitHub stays usable whatever it says.
    @Volatile private var order: List<String> = RemoteConfig.MIRRORS
    @Volatile private var disabled: Set<String> = emptySet()

    fun applyPolicy(order: List<String>, disabled: Set<String>) {
        this.order = order.filter { it in RemoteConfig.MIRRORS }.distinct().let { o -> o + RemoteConfig.MIRRORS.filter { it !in o } }
        this.disabled = disabled - RemoteConfig.ALWAYS_ON
    }

    private fun base(name: String, ref: String): String? = when (name) {
        "local" -> LOCAL
        "raw" -> "https://raw.githubusercontent.com/$REPO/$ref/"
        "github" -> "https://github.com/$REPO/raw/$ref/"
        in JSD_HOSTS -> "https://$name.jsdelivr.net/gh/$REPO@$ref/"
        else -> null
    }

    // The last working mirror first, one that just failed last (MirrorHealth).
    fun bases(ref: String = "main"): List<String> = MirrorHealth.order(order.filter { it !in disabled }).mapNotNull { base(it, ref) }

    fun mirrorName(url: String): String? = MirrorHealth.nameOf(url, LOCAL)

    val CATALOG_URLS: List<String> get() = bases().map { it + "catalog/catalog.json" }
    val COVER_INDEX_URLS: List<String> get() = bases().map { it + "catalog/covers-index.json" }
    val CONFIG_URLS: List<String> get() = bases().map { it + "catalog/app-config.json" }

    private val jsd = Regex("^https://[a-z]+\\.jsdelivr\\.net/gh/${Regex.escape(REPO)}@([^/]+)/(.+)$")
    private val raw = Regex("^https://raw\\.githubusercontent\\.com/${Regex.escape(REPO)}/([^/]+)/(.+)$")
    private val gh = Regex("^https://github\\.com/${Regex.escape(REPO)}/raw/([^/]+)/(.+)$")

    // (ref, path in the repo) of a url on any mirror, or null for other urls.
    fun split(url: String): Pair<String, String>? {
        LOCAL?.let { if (url.startsWith(it)) return "main" to url.removePrefix(it) }
        for (r in listOf(jsd, raw, gh)) r.find(url)?.let { return it.groupValues[1] to it.groupValues[2] }
        return null
    }

    // Every form of a repo file url, the given one first. Other urls (a
    // release asset, another host) have only themselves.
    fun alternatives(url: String): List<String> {
        val (ref, path) = split(url) ?: return listOf(url)
        return (listOf(url) + bases(ref).map { it + path }).distinct()
    }

    // The same name for a repo file on whichever mirror it came from (the
    // audio cache keeps one copy of a song).
    fun cacheKey(url: String): String = split(url)?.let { "nava:" + it.second } ?: url

    // The first mirror that answers for this file (a one-byte request to all
    // of them at once), or null when none does in time. Blocking.
    fun fastest(urls: List<String>, limitMs: Long = 4000): String? {
        if (urls.size <= 1) return urls.firstOrNull()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(urls.size)
        val done = java.util.concurrent.ExecutorCompletionService<String?>(pool)
        try {
            urls.forEachIndexed { i, u ->
                done.submit(
                    java.util.concurrent.Callable<String?> {
                        // A small head start for the earlier mirrors.
                        Thread.sleep(i * 120L)
                        probe(u)
                    },
                )
            }
            val end = System.currentTimeMillis() + limitMs
            repeat(urls.size) {
                val left = end - System.currentTimeMillis()
                if (left <= 0) return null
                val f = done.poll(left, java.util.concurrent.TimeUnit.MILLISECONDS) ?: return null
                runCatching { f.get() }.getOrNull()?.let { return it }
            }
            return null
        } finally {
            pool.shutdownNow()
        }
    }

    private fun probe(url: String): String? = try {
        val c = com.navamusic.app.net.Http.open(url, 2500, 3000)
        c.setRequestProperty("Range", "bytes=0-0")
        try {
            val ok = c.responseCode in 200..299
            if (ok) MirrorHealth.ok(mirrorName(url)) else MirrorHealth.failed(mirrorName(url))
            if (ok) url else null
        } finally {
            c.disconnect()
        }
    } catch (_: Exception) {
        MirrorHealth.failed(mirrorName(url))
        null
    }

    // The first url that answers and parses, with the url that worked.
    inline fun <T> firstWorking(urls: List<String>, fetch: (String) -> String, parse: (String, String) -> T): Pair<T, String>? {
        for (u in urls) {
            val r = runCatching { parse(fetch(u), u) }.getOrNull()
            if (r != null) return r to u
        }
        return null
    }

    // Whether a mirror reads the repo itself rather than through a CDN cache:
    // raw.githubusercontent.com (and github.com, which sends there) always
    // has the newest file on main, and so does a "head:" address (below); the
    // build's own mirror is a copy the owner keeps current. jsDelivr's front
    // doors can hold an older catalog of main for hours, each its own age.
    fun isFresh(url: String): Boolean {
        if (isHead(url)) return true
        LOCAL?.let { if (url.startsWith(it)) return true }
        return raw.containsMatchIn(url) || gh.containsMatchIn(url)
    }

    // "head:<path>" stands for the file at main's current commit. jsDelivr
    // caches what "main" means for hours (a purge does not change it, and
    // a query string does not either), but a file at a fixed commit is the
    // same on every front door. So the commit main is at is read from
    // GitHub (the git refs on github.com, or the GitHub API), which answers
    // on networks where raw.githubusercontent.com does not, and the file is
    // asked for at that commit on every mirror at once.
    const val HEAD = "head:"
    fun head(path: String): String = HEAD + path
    fun isHead(url: String): Boolean = url.startsWith(HEAD)

    fun headCommitUrls(): List<String> = listOf(
        "https://github.com/$REPO.git/info/refs?service=git-upload-pack",
        "https://api.github.com/repos/$REPO/commits/main",
    )

    // The commit of main in a git refs answer or a GitHub API answer.
    fun parseHeadCommit(text: String): String? =
        Regex("([0-9a-f]{40}) refs/heads/main\\n").find(text)?.groupValues?.get(1)
            ?: Regex("^[\\s{]*\"sha\"\\s*:\\s*\"([0-9a-f]{40})\"").find(text)?.groupValues?.get(1)

    @Volatile private var headCache: Pair<String, Long>? = null

    // main's current commit, asked at most once a minute; null when GitHub
    // can not be reached.
    suspend fun headCommit(nowMs: Long = System.currentTimeMillis()): String? {
        headCache?.let { (sha, at) -> if (nowMs - at < 60_000L) return sha }
        val got = race(headCommitUrls(), 6_000, { com.navamusic.app.net.Http.text(it, 64 * 1024, 3000, 4000) }) { t, _ ->
            parseHeadCommit(t) ?: error("no commit")
        } ?: return null
        headCache = got.first to nowMs
        return got.first
    }

    // A "head:" file through every mirror at main's commit; the first good
    // answer, with the address it came from.
    suspend fun <F> atHead(url: String, fetch: (String) -> F): Pair<F, String> {
        val sha = headCommit() ?: throw java.io.IOException("main commit unknown")
        val path = url.removePrefix(HEAD)
        return raceBest<F, F>(bases(sha).map { it + path }, 9_000, 0L, fetch, { f, _ -> f }) { _, _ -> false }
            ?: throw java.io.IOException("not at $sha")
    }

    // For files that change on main (catalog, app-config): every mirror at
    // once, and the best answer by isBetter (the highest serial) wins, so a
    // CDN that still holds an older copy can not win by answering first.
    // Answers are gathered for windowMs from the start; the wait ends earlier
    // once a fresh mirror (isFresh) has answered or every mirror has, and
    // later when nothing has come yet: then the first answer after the window
    // gets settleMs more for a newer one. Never longer than limitMs.
    suspend fun <F, T> raceFreshest(
        urls: List<String>, limitMs: Long, windowMs: Long, settleMs: Long,
        fetch: suspend (String) -> F, parse: (F, String) -> T,
        fresh: (String) -> Boolean = ::isFresh,
        isBetter: (T, T) -> Boolean,
    ): Pair<T, String>? {
        if (urls.isEmpty()) return null
        val answers = kotlinx.coroutines.channels.Channel<Pair<T, String>?>(urls.size)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        urls.forEach { u ->
            scope.launch { answers.send(runCatching { parse(fetch(u), u) }.getOrNull()?.let { it to u }) }
        }
        var best: Pair<T, String>? = null
        val start = System.currentTimeMillis()
        var end = start + windowMs
        try {
            repeat(urls.size) {
                val wait = minOf(start + limitMs, if (best == null) start + limitMs else end) - System.currentTimeMillis()
                if (wait <= 0) return best
                val got = kotlinx.coroutines.withTimeoutOrNull(wait) { Box(answers.receive()) } ?: return best
                val a = got.value ?: return@repeat
                val b = best
                if (b == null || isBetter(a.first, b.first)) best = a
                if (b == null) end = maxOf(end, System.currentTimeMillis() + settleMs)
                if (fresh(a.second)) return best
            }
            return best
        } finally {
            scope.cancel()
        }
    }

    // All mirrors at once; the first good answer wins, in at most limitMs.
    // A filtered host (which often hangs rather than refusing) costs nothing
    // when another mirror answers.
    suspend fun <T> race(urls: List<String>, limitMs: Long, fetch: (String) -> String, parse: (String, String) -> T): Pair<T, String>? =
        raceBest<String, T>(urls, limitMs, 0L, fetch, parse) { _, _ -> false }

    // All mirrors at once; after the first good answer the others get
    // settleMs more, and the best answer by isBetter wins (a CDN may still
    // hold an older copy of a file that changed).
    suspend fun <F, T> raceBest(
        urls: List<String>, limitMs: Long, settleMs: Long,
        fetch: (String) -> F, parse: (F, String) -> T, isBetter: (T, T) -> Boolean,
    ): Pair<T, String>? {
        val answers = kotlinx.coroutines.channels.Channel<Pair<T, String>?>(urls.size)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        urls.forEachIndexed { i, u ->
            scope.launch {
                kotlinx.coroutines.delay(i * 150L)
                answers.send(runCatching { parse(fetch(u), u) }.getOrNull()?.let { it to u })
            }
        }
        var best: Pair<T, String>? = null
        val start = System.currentTimeMillis()
        var settleEnd = Long.MAX_VALUE
        try {
            repeat(urls.size) {
                val now = System.currentTimeMillis()
                val wait = minOf(start + limitMs, settleEnd) - now
                if (wait <= 0) return best
                val got = kotlinx.coroutines.withTimeoutOrNull(wait) { Box(answers.receive()) } ?: return best
                val a = got.value ?: return@repeat
                val b = best
                if (b == null) {
                    best = a
                    if (settleMs <= 0) return a
                    settleEnd = System.currentTimeMillis() + settleMs
                } else if (isBetter(a.first, b.first)) best = a
            }
            return best
        } finally {
            scope.cancel()
        }
    }
}
