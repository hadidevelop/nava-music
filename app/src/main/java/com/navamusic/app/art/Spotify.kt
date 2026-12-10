package com.navamusic.app.art

import android.util.Base64
import com.navamusic.app.BuildConfig
import com.navamusic.app.data.CoverMatch
import com.navamusic.app.net.Http
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

// Spotify, tried first for covers (reachable from Iran at the time of
// writing, per the app owner; not tested from inside Iran).
//  - With SPOTIFY_CLIENT_ID / SPOTIFY_CLIENT_SECRET given at build time (repo
//    secrets, never committed): the Web API track search, using a
//    client-credentials token (the documented flow), cached until it expires.
//  - Without them Spotify cannot be searched. Only a track whose Spotify link
//    is already known (a catalog item's spotifyUrl, or a cover-index entry
//    that is an open.spotify.com/track link) is read, through the public
//    oEmbed endpoint. No private or undocumented endpoints are used.
object Spotify {
    val hasCredentials: Boolean get() = BuildConfig.SPOTIFY_CLIENT_ID.isNotBlank() && BuildConfig.SPOTIFY_CLIENT_SECRET.isNotBlank()

    @Volatile private var token: String? = null
    @Volatile private var tokenUntil = 0L
    private val oembedCache = ConcurrentHashMap<String, Pair<String, String>>()

    @Synchronized
    private fun token(): String {
        val now = System.currentTimeMillis()
        token?.let { if (now < tokenUntil) return it }
        val c = Http.open("https://accounts.spotify.com/api/token", 4000, 6000)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            val basic = Base64.encodeToString("${BuildConfig.SPOTIFY_CLIENT_ID}:${BuildConfig.SPOTIFY_CLIENT_SECRET}".toByteArray(), Base64.NO_WRAP)
            c.setRequestProperty("Authorization", "Basic $basic")
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write("grant_type=client_credentials".toByteArray()) }
            if (c.responseCode !in 200..299) throw IOException("token HTTP ${c.responseCode}")
            val o = JSONObject(c.inputStream.bufferedReader().readText())
            val t = o.getString("access_token")
            token = t
            tokenUntil = now + (o.optLong("expires_in", 3600) - 60) * 1000
            return t
        } finally {
            c.disconnect()
        }
    }

    fun search(artist: String, title: String): List<CoverMatch.Candidate> {
        if (!hasCredentials) return emptyList()
        val q = URLEncoder.encode("track:${title.replace("\"", "")} artist:${artist.replace("\"", "")}", "UTF-8")
        val c = Http.open("https://api.spotify.com/v1/search?type=track&limit=10&q=$q", 4000, 6000)
        try {
            c.setRequestProperty("Authorization", "Bearer ${token()}")
            if (c.responseCode == 401) token = null
            if (c.responseCode !in 200..299) throw IOException("search HTTP ${c.responseCode}")
            return parseSearch(c.inputStream.bufferedReader().readText())
        } finally {
            c.disconnect()
        }
    }

    fun parseSearch(json: String): List<CoverMatch.Candidate> {
        val items = JSONObject(json).optJSONObject("tracks")?.optJSONArray("items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val t = items.optJSONObject(i) ?: return@mapNotNull null
            val artists = t.optJSONArray("artists")
            val artist = if (artists == null) "" else (0 until artists.length()).joinToString(", ") { artists.optJSONObject(it)?.optString("name").orEmpty() }
            val album = t.optJSONObject("album")
            val images = album?.optJSONArray("images")
            // The biggest picture up to 640 px.
            val img = if (images == null) null else (0 until images.length()).mapNotNull { images.optJSONObject(it) }
                .maxByOrNull { it.optInt("width").let { w -> if (w in 1..800) w else 0 } }?.optString("url")
            if (img.isNullOrBlank()) null
            else CoverMatch.Candidate(artist, t.optString("name"), img, (t.optLong("duration_ms") / 1000).toInt(), album?.optString("name").orEmpty(), source = "spotify")
        }
    }

    fun isTrackUrl(u: String) = u.startsWith("https://open.spotify.com/track/")

    // oEmbed: (title, thumbnail) of a known track link.
    fun oembed(trackUrl: String): Pair<String, String>? {
        oembedCache[trackUrl]?.let { return it }
        val r = parseOembed(Http.text("https://open.spotify.com/oembed?url=" + URLEncoder.encode(trackUrl, "UTF-8"), 256 * 1024)) ?: return null
        oembedCache[trackUrl] = r
        return r
    }

    fun parseOembed(json: String): Pair<String, String>? {
        val o = JSONObject(json)
        val title = o.optString("title")
        val thumb = o.optString("thumbnail_url")
        return if (title.isBlank() || !thumb.startsWith("http")) null else title to thumb
    }

    // Known links (artist, title, link) that could be this song, read
    // through oEmbed; the title Spotify gives must still match.
    fun fromLinks(artist: String, title: String, links: List<Triple<String, String, String>>): List<CoverMatch.Candidate> =
        links.filter { (a, t, u) -> isTrackUrl(u) && CoverMatch.sameArtist(artist, a) && CoverMatch.sameTitle(CoverMatch.baseTitle(title), CoverMatch.baseTitle(t)) }
            .take(3)
            .mapNotNull { (a, _, u) -> oembed(u)?.let { (t, img) -> CoverMatch.Candidate(a, t, img, source = "spotify-link") } }
}
