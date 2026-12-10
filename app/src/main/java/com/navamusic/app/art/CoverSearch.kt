package com.navamusic.app.art

import com.navamusic.app.data.CoverMatch
import org.json.JSONObject

// Reads the iTunes Search and Deezer search answers into candidates.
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
            else CoverMatch.Candidate(o.optString("artistName"), o.optString("trackName"), upscaleItunes(art))
        }
    }

    fun deezer(json: String): List<CoverMatch.Candidate> {
        val arr = JSONObject(json).optJSONArray("data") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val album = o.optJSONObject("album")
            val art = album?.optString("cover_big")?.ifBlank { null } ?: album?.optString("cover_xl")?.ifBlank { null }
            val artist = o.optJSONObject("artist")?.optString("name").orEmpty()
            if (art.isNullOrBlank()) null else CoverMatch.Candidate(artist, o.optString("title"), art)
        }
    }
}
