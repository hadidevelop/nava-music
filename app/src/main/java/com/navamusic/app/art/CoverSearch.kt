package com.navamusic.app.art

import com.navamusic.app.data.CoverMatch
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

// The online cover sources and how their answers are read. Parsing is kept
// apart from the network so each source is tested with a saved answer.
//
// Reachable from Iran without a VPN (as far as we know; not tested from
// inside Iran): jsDelivr (the catalog and the cover index), Iranian music
// sites built on WordPress (mytehranmusic.com, upmusics.com, melovaz.ir) and
// the wsrv.nl image proxy. Usually filtered: iTunes, Deezer, Cover Art
// Archive direct; MusicBrainz varies.
object CoverSearchJson {
    // artworkUrl100 ".../100x100bb.jpg" -> ".../600x600bb.jpg"
    fun upscaleItunes(url: String): String =
        url.replace(Regex("/\\d+x\\d+(bb|cc|sr)?\\.(jpg|png|webp)$"), "/600x600bb.jpg")

    fun itunes(json: String): List<CoverMatch.Candidate> {
        val arr = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val art = o.optString("artworkUrl100").ifBlank { o.optString("artworkUrl60") }
            if (art.isBlank()) null
            else CoverMatch.Candidate(
                o.optString("artistName"), o.optString("trackName"), upscaleItunes(art),
                durationSec = (o.optLong("trackTimeMillis") / 1000).toInt(), album = o.optString("collectionName"), source = "itunes",
            )
        }
    }

    fun deezer(json: String): List<CoverMatch.Candidate> {
        val arr = JSONObject(json).optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val album = o.optJSONObject("album")
            val art = album?.optString("cover_big")?.ifBlank { null } ?: album?.optString("cover_xl")?.ifBlank { null }
            val artist = o.optJSONObject("artist")?.optString("name").orEmpty()
            if (art.isNullOrBlank()) null
            else CoverMatch.Candidate(artist, o.optString("title"), art, durationSec = o.optInt("duration"), album = album?.optString("title").orEmpty(), source = "deezer")
        }
    }

    // MusicBrainz recording search; the picture is the release's front
    // cover on the Cover Art Archive.
    fun musicBrainz(json: String): List<CoverMatch.Candidate> {
        val arr = JSONObject(json).optJSONArray("recordings") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            val credit = r.optJSONArray("artist-credit")
            val artist = if (credit == null) "" else (0 until credit.length()).joinToString(", ") { credit.optJSONObject(it)?.optString("name").orEmpty() }
            val releases = r.optJSONArray("releases") ?: return@mapNotNull null
            val rel = (0 until releases.length()).mapNotNull { releases.optJSONObject(it) }
                .sortedBy { if (it.optString("status") == "Official") 0 else 1 }.firstOrNull() ?: return@mapNotNull null
            val id = rel.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            CoverMatch.Candidate(
                artist, r.optString("title"), "https://coverartarchive.org/release/$id/front-500",
                durationSec = (r.optLong("length") / 1000).toInt(), album = rel.optString("title"), source = "musicbrainz",
            )
        }
    }

    fun musicBrainzUrl(artist: String, title: String): String {
        val q = "recording:\"${title.replace("\"", "")}\" AND artist:\"${artist.replace("\"", "")}\""
        return "https://musicbrainz.org/ws/2/recording?fmt=json&limit=10&query=" + URLEncoder.encode(q, "UTF-8")
    }

    // ---- Iranian music sites (WordPress REST search) ----

    val wordpressSites = listOf("mytehranmusic.com", "upmusics.com", "melovaz.ir")

    fun wordpressUrl(host: String, artist: String, title: String): String =
        "https://$host/wp-json/wp/v2/posts?per_page=10&_fields=title,link,yoast_head_json.og_image&search=" +
            URLEncoder.encode("$artist $title".trim(), "UTF-8")

    // A real WordPress REST answer is a JSON array. A site that refuses an
    // address abroad (or a filter page inside Iran) often answers 200 with an
    // HTML page instead; that is "could not ask", never "no such song", so it
    // must not become a long-lived "not found".
    fun wordpressAnswer(text: String): String {
        if (!text.trimStart().startsWith("[")) throw java.io.IOException("not a WordPress answer")
        return text
    }

    private val entity = Regex("&#(\\d+);|&(amp|quot|lt|gt|nbsp);")
    fun unescape(s: String): String = entity.replace(s) { m ->
        m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: when (m.groupValues[2]) {
            "amp" -> "&"; "quot" -> "\""; "lt" -> "<"; "gt" -> ">"; else -> " "
        }
    }.replace(Regex("<[^>]+>"), "")

    // A post titled "دانلود آهنگ <artist> به نام <title>" gives artist and
    // title; any other title is kept whole (matched word for word). The
    // picture's file name ("Mohammad-Piri-Mishavad.jpg") adds a Finglish
    // reading of the same post.
    fun wordpress(json: String, source: String): List<CoverMatch.Candidate> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<CoverMatch.Candidate>()
        fun imgOf(o: org.json.JSONObject?) = o?.optJSONObject("yoast_head_json")?.optJSONArray("og_image")?.optJSONObject(0)?.optString("url").orEmpty()
        // One picture on several different posts is the site's default image.
        val shared = (0 until arr.length()).map { imgOf(arr.optJSONObject(it)) }.filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = unescape(o.optJSONObject("title")?.optString("rendered").orEmpty()).trim()
            val img = imgOf(o)
            if (title.isBlank() || !img.startsWith("http") || img in shared) continue
            val named = Regex("^(?:دانلود\\s+)?(?:آهنگ|موزیک)\\s+(?:جدید\\s+)?(.+?)\\s+به\\s+نام\\s+(.+)$").find(title)
            if (named != null) out += CoverMatch.Candidate(named.groupValues[1].trim(), named.groupValues[2].trim(), img, source = source)
            out += CoverMatch.Candidate("", "", img, combined = title, source = source)
            val file = img.substringAfterLast('/').substringBefore('.').replace(Regex("-\\d+x\\d+$"), "")
            if (Regex("^[A-Za-z]+(-[A-Za-z]+)+$").matches(file) && !file.startsWith("Screenshot", true)) {
                out += CoverMatch.Candidate("", "", img, combined = file.replace('-', ' '), source = "$source-file")
            }
        }
        return out
    }

    // ---- the community cover index on jsDelivr ----

    // {"covers": {"artist|title": "url"}}
    fun coverIndex(json: String): Map<String, String> {
        val c = JSONObject(json).optJSONObject("covers") ?: return emptyMap()
        return c.keys().asSequence().mapNotNull { k -> c.optString(k).takeIf { it.startsWith("http") }?.let { k to it } }.toMap()
    }

    fun indexCandidates(index: Map<String, String>): List<CoverMatch.Candidate> =
        index.filterValues { !Spotify.isTrackUrl(it) }
            .map { (k, url) -> CoverMatch.Candidate(k.substringBefore('|'), k.substringAfter('|'), url, source = "index") }

    // Ways to fetch a picture: hosts that are often filtered from Iran go
    // through the wsrv.nl image proxy first.
    // The remote config can turn the proxy off (proxy = false).
    fun imageUrls(url: String, proxy: Boolean = true): List<String> {
        val alts = com.navamusic.app.catalog.Mirrors.alternatives(url)
        if (!proxy) return alts
        val proxied = "https://wsrv.nl/?url=" + URLEncoder.encode(url, "UTF-8") + "&output=jpg&w=720"
        val blockedHosts = listOf("coverartarchive.org", "archive.org", "mzstatic.com", "dzcdn.net", "deezer.com")
        return if (blockedHosts.any { url.contains(it) }) listOf(proxied) + alts else alts + proxied
    }
}
