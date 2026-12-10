package com.navamusic.app.radio

import android.content.Context
import com.navamusic.app.BuildConfig
import com.navamusic.app.data.Station
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

// The result of a directory request: fresh from the network, or the last
// saved copy when the network failed (filtered or offline).
sealed interface RadioResult<out T> {
    data class Ok<T>(val data: T, val fromCache: Boolean) : RadioResult<T>
    data class Failed(val error: Throwable) : RadioResult<Nothing>
}

data class Tag(val name: String, val stationCount: Int)

// The free Radio Browser directory (radio-browser.info): no key, no account.
// Several mirrors are tried in turn, https and then plain http, and every
// good answer is saved so the radio still lists stations when the network
// is down. Nothing about the listener is sent: no click counting, no ids.
class RadioBrowser(context: Context) {
    private val cacheDir = File(context.cacheDir, "radio").apply { mkdirs() }

    // The mirror that answered last goes first next time.
    @Volatile private var preferred: String? = null

    private val hosts = listOf(
        "de1.api.radio-browser.info",
        "fi1.api.radio-browser.info",
        "de2.api.radio-browser.info",
        "all.api.radio-browser.info",
    )

    suspend fun stations(query: StationQuery): RadioResult<List<Station>> =
        get(query.path()) { RadioJson.stations(it) }

    // Iran first: stations in Iran and Persian-language ones anywhere.
    suspend fun iranAndPersian(limit: Int = 80): RadioResult<List<Station>> {
        val a = stations(StationQuery(countryCode = "IR", limit = limit))
        val b = stations(StationQuery(language = "persian", limit = limit))
        if (a is RadioResult.Failed && b is RadioResult.Failed) return a
        val la = (a as? RadioResult.Ok)?.data.orEmpty()
        val lb = (b as? RadioResult.Ok)?.data.orEmpty()
        val merged = (la + lb).distinctBy { it.uuid }.sortedByDescending { it.votes + it.clickCount * 5 }
        val cached = (a as? RadioResult.Ok)?.fromCache != false && (b as? RadioResult.Ok)?.fromCache != false
        return RadioResult.Ok(merged, cached)
    }

    suspend fun tags(limit: Int = 60): RadioResult<List<Tag>> =
        get("/json/tags?order=stationcount&reverse=true&hidebroken=true&limit=$limit") { RadioJson.tags(it) }

    private suspend fun <T> get(path: String, parse: (String) -> T): RadioResult<T> = withContext(Dispatchers.IO) {
        val cacheFile = File(cacheDir, sha1(path) + ".json")
        var lastError: Throwable = IOException("no server")
        val order = listOfNotNull(preferred) + hosts.filter { it != preferred }
        for (host in order) {
            for (scheme in listOf("https", "http")) {
                try {
                    val body = fetch("$scheme://$host$path")
                    val data = parse(body)
                    preferred = host
                    runCatching { cacheFile.writeText(body) }
                    return@withContext RadioResult.Ok(data, fromCache = false)
                } catch (e: Exception) {
                    lastError = e
                }
            }
        }
        // Offline or filtered: the last good answer, if there is one.
        if (cacheFile.exists()) {
            runCatching { return@withContext RadioResult.Ok(parse(cacheFile.readText()), fromCache = true) }
        }
        RadioResult.Failed(lastError)
    }

    private fun fetch(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 6000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", "NavaMusic/${BuildConfig.VERSION_NAME}")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            if (!body.trimStart().startsWith("[")) throw IOException("not JSON") // a block page
            return body
        } finally {
            conn.disconnect()
        }
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

data class StationQuery(
    val name: String = "",
    val countryCode: String = "",
    val tag: String = "",
    val language: String = "",
    val limit: Int = 60,
    val offset: Int = 0,
) {
    fun path(): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val p = StringBuilder("/json/stations/search?hidebroken=true&order=clickcount&reverse=true")
        if (name.isNotBlank()) p.append("&name=").append(enc(name.trim()))
        if (countryCode.isNotBlank()) p.append("&countrycode=").append(enc(countryCode))
        if (tag.isNotBlank()) p.append("&tag=").append(enc(tag)).append("&tagExact=false")
        if (language.isNotBlank()) p.append("&language=").append(enc(language))
        p.append("&limit=").append(limit).append("&offset=").append(offset)
        return p.toString()
    }
}

object RadioJson {
    fun stations(json: String): List<Station> {
        val arr = JSONArray(json)
        val out = ArrayList<Station>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }.trim()
            val uuid = o.optString("stationuuid")
            if (uuid.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) continue
            out += Station(
                uuid = uuid,
                name = o.optString("name").trim().ifEmpty { url },
                url = url,
                homepage = o.optString("homepage"),
                favicon = o.optString("favicon").takeIf { it.startsWith("http") } ?: "",
                country = o.optString("country"),
                countryCode = o.optString("countrycode"),
                language = o.optString("language"),
                tags = o.optString("tags").split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(6),
                codec = o.optString("codec"),
                bitrate = o.optInt("bitrate"),
                hls = o.optInt("hls") == 1,
                votes = o.optInt("votes"),
                clickCount = o.optInt("clickcount"),
            )
        }
        return out.distinctBy { it.uuid }
    }

    fun tags(json: String): List<Tag> {
        val arr = JSONArray(json)
        val out = ArrayList<Tag>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name").trim()
            if (name.length in 2..24) out += Tag(name, o.optInt("stationcount"))
        }
        return out
    }
}
