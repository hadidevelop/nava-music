package com.navamusic.app.art

import com.navamusic.app.Nava
import com.navamusic.app.catalog.Mirrors
import com.navamusic.app.data.CoverMatch
import com.navamusic.app.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder

// Looks a song's cover up in every source at once (each with short
// timeouts) and returns the covers that strictly match, best source first:
// Spotify, the Nava catalog, the community index, Iranian music sites,
// MusicBrainz, then iTunes and Deezer. All run at the same time; a passing
// Spotify match is preferred over the others.
object CoverFinder {
    data class Result(val candidates: List<CoverMatch.Candidate>, val allAnswered: Boolean)

    private class Source(val name: String, val fetch: (String, String) -> List<CoverMatch.Candidate>)

    @Volatile private var index: Map<String, String>? = null
    @Volatile private var indexAt = 0L

    private fun coverIndex(): Map<String, String> {
        val now = System.currentTimeMillis()
        index?.let { if (now - indexAt < 6 * 3600_000L) return it }
        val got = Mirrors.firstWorking(Mirrors.COVER_INDEX_URLS, { Http.text(it, 2 * 1024 * 1024) }) { t, _ -> CoverSearchJson.coverIndex(t) }
            ?: throw java.io.IOException("cover index unreachable")
        index = got.first
        indexAt = now
        return got.first
    }

    private val sources: List<Source> by lazy {
        buildList {
            // Spotify first: the Web API when the build has credentials,
            // otherwise only Spotify links already known to the catalog or index.
            add(Source("spotify") { a, t -> Spotify.search(a, t) })
            add(Source("spotify-link") { a, t ->
                val links = Nava.catalog.current()?.items.orEmpty().mapNotNull { i -> i.spotifyUrl?.let { Triple(i.artist, i.title, it) } } +
                    runCatching { coverIndex() }.getOrDefault(emptyMap()).filterValues { Spotify.isTrackUrl(it) }
                        .map { (k, u) -> Triple(k.substringBefore('|'), k.substringAfter('|'), u) }
                Spotify.fromLinks(a, t, links)
            })
            add(Source("catalog") { _, _ ->
                Nava.catalog.current()?.items.orEmpty().filter { it.coverUrl.isNotBlank() }
                    .map { CoverMatch.Candidate(it.artist, it.title, it.coverUrl, it.durationSec, it.album, source = "catalog") }
            })
            add(Source("index") { _, _ -> CoverSearchJson.indexCandidates(coverIndex()) })
            CoverSearchJson.wordpressSites.forEach { host ->
                add(Source(host) { a, t -> CoverSearchJson.wordpress(Http.text(CoverSearchJson.wordpressUrl(host, a, t)), host) })
            }
            add(Source("musicbrainz") { a, t -> CoverSearchJson.musicBrainz(Http.text(CoverSearchJson.musicBrainzUrl(a, t))) })
            add(Source("itunes") { a, t ->
                CoverSearchJson.itunes(Http.text("https://itunes.apple.com/search?entity=song&limit=10&term=" + URLEncoder.encode("$a $t", "UTF-8")))
            })
            add(Source("deezer") { a, t ->
                CoverSearchJson.deezer(Http.text("https://api.deezer.com/search?limit=10&q=" + URLEncoder.encode("$a $t", "UTF-8")))
            })
        }
    }

    suspend fun find(artist: String, title: String, durationSec: Int, album: String): Result = coroutineScope {
        val answers = sources.map { s ->
            async(Dispatchers.IO) {
                withTimeoutOrNull(9000) { runCatching { s.fetch(artist, title) }.getOrNull() }
            }
        }.awaitAll()
        val picks = ArrayList<CoverMatch.Candidate>()
        answers.forEach { list ->
            list.orEmpty()
                .map { it to CoverMatch.score(artist, title, durationSec, album, it) }
                .filter { it.second > 0.0 }
                .sortedByDescending { it.second }
                .forEach { picks += it.first }
        }
        Result(picks.distinctBy { it.artUrl }, answers.all { it != null })
    }
}
