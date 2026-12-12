package com.navamusic.app.art

import com.navamusic.app.Nava
import com.navamusic.app.catalog.Mirrors
import com.navamusic.app.data.CoverMatch
import com.navamusic.app.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder

// Looks a song's cover up in every source at once (each with short
// timeouts) and returns the covers that strictly match, best source first:
// the Nava catalog, the community index, Iranian music sites, Spotify,
// MusicBrainz, then iTunes and Deezer. Matching is never loosened for speed:
// only candidates CoverMatch accepts for this exact song are returned.
object CoverFinder {
    data class Result(val candidates: List<CoverMatch.Candidate>, val allAnswered: Boolean)

    private class Source(val name: String, val fetch: (String, String) -> List<CoverMatch.Candidate>)

    @Volatile private var index: Map<String, String>? = null
    @Volatile private var indexAt = 0L

    private fun coverIndex(): Map<String, String> {
        val now = System.currentTimeMillis()
        index?.let { if (now - indexAt < 6 * 3600_000L) return it }
        val got = kotlinx.coroutines.runBlocking { Mirrors.race(Mirrors.COVER_INDEX_URLS, 3500, { Http.text(it, 2 * 1024 * 1024, 2000, 3000) }) { t, _ -> CoverSearchJson.coverIndex(t) } }
            ?: throw java.io.IOException("cover index unreachable")
        index = got.first
        indexAt = now
        return got.first
    }

    // Best first. The owner's own sources and the Iranian sites open from
    // Iran without a VPN; Spotify and the Western databases often refuse
    // Iranian addresses or are filtered, so they only win when nothing above
    // has this exact song.
    private val sources: List<Source> by lazy {
        buildList {
            add(Source("catalog") { _, _ ->
                Nava.catalog.current()?.items.orEmpty().filter { it.coverUrl.isNotBlank() }
                    .map { CoverMatch.Candidate(it.artist, it.title, it.coverUrl, it.durationSec, it.album, source = "catalog") }
            })
            add(Source("index") { _, _ -> CoverSearchJson.indexCandidates(coverIndex()) })
            CoverSearchJson.wordpressSites.forEach { host ->
                add(Source(host) { a, t -> CoverSearchJson.wordpress(CoverSearchJson.wordpressAnswer(Http.text(CoverSearchJson.wordpressUrl(host, a, t), connectMs = 2000, readMs = 3000)), host) })
            }
            // Spotify: the Web API when the build has credentials, otherwise
            // only Spotify links already known to the catalog or the index.
            add(Source("spotify") { a, t -> Spotify.search(a, t) })
            add(Source("spotify-link") { a, t ->
                val links = Nava.catalog.current()?.items.orEmpty().mapNotNull { i -> i.spotifyUrl?.let { Triple(i.artist, i.title, it) } } +
                    runCatching { coverIndex() }.getOrDefault(emptyMap()).filterValues { Spotify.isTrackUrl(it) }
                        .map { (k, u) -> Triple(k.substringBefore('|'), k.substringAfter('|'), u) }
                Spotify.fromLinks(a, t, links)
            })
            add(Source("musicbrainz") { a, t -> CoverSearchJson.musicBrainz(Http.text(CoverSearchJson.musicBrainzUrl(a, t), connectMs = 2000, readMs = 3000)) })
            add(Source("itunes") { a, t ->
                CoverSearchJson.itunes(Http.text("https://itunes.apple.com/search?entity=song&limit=10&term=" + URLEncoder.encode("$a $t", "UTF-8"), connectMs = 2000, readMs = 3000))
            })
            add(Source("deezer") { a, t ->
                CoverSearchJson.deezer(Http.text("https://api.deezer.com/search?limit=10&q=" + URLEncoder.encode("$a $t", "UTF-8"), connectMs = 2000, readMs = 3000))
            })
        }
    }

    // Strictly matching candidates of one source's answer, best first.
    private fun matches(artist: String, title: String, durationSec: Int, album: String, list: List<CoverMatch.Candidate>?) =
        list.orEmpty()
            .map { it to CoverMatch.score(artist, title, durationSec, album, it) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .map { it.first }

    // Every source runs at once, each with a short limit. The answer is given
    // as soon as the best source that has finished has an exact match and
    // every better source has finished too, or a little after the first
    // match when a better source is still waiting on a filtered host; a
    // slow or unreachable host never holds a cover back for long.
    // The lookups run outside the caller, so a blocked socket that only gives
    // up at its own timeout never keeps the answer waiting.
    private val lookups = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    // The remote config's name for a source (it may turn groups off).
    fun group(name: String): String = when {
        name == "spotify-link" -> "spotify"
        name in CoverSearchJson.wordpressSites -> "wordpress"
        else -> name
    }

    // The sources asked for one song. Iran-reachable and global sources are
    // always asked together, whatever the network (with or without a VPN, in
    // Iran or abroad): there is no guess about where the phone is, the race
    // decides. Only the remote config can turn a group off. The Spotify search
    // needs build credentials; without them it would "answer" nothing at once
    // and make a miss look like "every source said not found".
    fun activeSources(names: List<String>, sourceOn: (String) -> Boolean, spotifyApi: Boolean): List<String> =
        names.filter { n ->
            when {
                n == "catalog" -> true
                n == "spotify" && !spotifyApi -> false
                else -> sourceOn(group(n))
            }
        }

    fun sourceNames(): List<String> = sources.map { it.name }

    suspend fun find(artist: String, title: String, durationSec: Int, album: String): Result {
        val cfg = Nava.config
        val keep = activeSources(sources.map { it.name }, cfg::coverSourceOn, Spotify.hasCredentials).toSet()
        val active = sources.filter { it.name in keep }
        val n = active.size
        val done = arrayOfNulls<List<CoverMatch.Candidate>>(n)
        val finished = BooleanArray(n)
        val answered = BooleanArray(n)
        val events = kotlinx.coroutines.channels.Channel<Int>(n)
        val jobs = active.mapIndexed { i, s ->
            lookups.launch {
                val r = withTimeoutOrNull(PER_SOURCE_MS) { runCatching { s.fetch(artist, title) }.getOrNull() }
                done[i] = matches(artist, title, durationSec, album, r)
                answered[i] = r != null
                events.send(i)
            }
        }
        fun ready(): Boolean {
            val firstHit = (0 until n).firstOrNull { finished[it] && done[it].orEmpty().isNotEmpty() } ?: return false
            return (0 until firstHit).all { finished[it] }
        }
        var firstMatchAt = 0L
        var count = 0
        try { while (count < n) {
            val wait = if (firstMatchAt == 0L) Long.MAX_VALUE else (firstMatchAt + GRACE_MS - System.currentTimeMillis()).coerceAtLeast(0)
            val i = if (wait == Long.MAX_VALUE) events.receive() else withTimeoutOrNull(wait) { events.receive() } ?: break
            finished[i] = true
            count++
            if (firstMatchAt == 0L && done[i].orEmpty().isNotEmpty()) firstMatchAt = System.currentTimeMillis()
            if (ready()) break
        } } finally {
            jobs.forEach { it.cancel() }
        }
        val picks = (0 until n).filter { finished[it] }.flatMap { done[it].orEmpty() }.distinctBy { it.artUrl }
        return Result(picks, picks.isEmpty() && (0 until n).all { finished[it] && answered[it] })
    }

    private const val PER_SOURCE_MS = 3500L
    private const val GRACE_MS = 800L
}
