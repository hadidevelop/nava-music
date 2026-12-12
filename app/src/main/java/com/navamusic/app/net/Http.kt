package com.navamusic.app.net

import com.navamusic.app.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// Small blocking HTTP helpers with short timeouts: a filtered host should
// fail fast so the next source gets its turn.
object Http {
    val userAgent: String get() = "NavaMusic/${BuildConfig.VERSION_NAME} ( https://github.com/hadidevelop/nava-music )"

    fun open(url: String, connectMs: Int = 4000, readMs: Int = 6000): HttpURLConnection {
        // https only: the app allows no plain-text traffic (see
        // network_security_config.xml), so an http link is asked over https.
        val safe = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
        val c = URL(safe).openConnection() as HttpURLConnection
        c.connectTimeout = connectMs
        c.readTimeout = readMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", userAgent)
        c.setRequestProperty("Accept", "application/json, text/html;q=0.9, image/*;q=0.8, */*;q=0.5")
        return c
    }

    // Our own mirrors report how they did (MirrorHealth orders them next time).
    private fun report(url: String, ok: Boolean) {
        val name = runCatching { com.navamusic.app.catalog.Mirrors.mirrorName(url) }.getOrNull() ?: return
        if (ok) com.navamusic.app.catalog.MirrorHealth.ok(name) else com.navamusic.app.catalog.MirrorHealth.failed(name)
    }

    fun bytes(url: String, max: Int, connectMs: Int = 4000, readMs: Int = 6000): ByteArray =
        try {
            bytesNow(url, max, connectMs, readMs).also { report(url, true) }
        } catch (e: IOException) {
            report(url, false)
            throw e
        }

    private fun bytesNow(url: String, max: Int, connectMs: Int, readMs: Int): ByteArray {
        val c = open(url, connectMs, readMs)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode} $url")
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) throw IOException("too big")
                }
            }
            return out.toByteArray()
        } finally {
            c.disconnect()
        }
    }

    fun text(url: String, max: Int = 1024 * 1024, connectMs: Int = 4000, readMs: Int = 6000): String =
        String(bytes(url, max, connectMs, readMs), Charsets.UTF_8)

    // A text file asked for with the ETag of the copy already kept: a host
    // that still has the same file answers 304 and sends nothing.
    class Conditional(val text: String?, val etag: String?) {
        val notModified get() = text == null
    }

    fun conditionalText(url: String, etag: String?, max: Int = 1024 * 1024, connectMs: Int = 4000, readMs: Int = 6000): Conditional {
        val c = open(url, connectMs, readMs)
        try {
            if (!etag.isNullOrBlank()) c.setRequestProperty("If-None-Match", etag)
            val code = c.responseCode
            val tag = c.getHeaderField("ETag")?.takeIf { it.isNotBlank() }
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                if (etag.isNullOrBlank()) throw IOException("HTTP 304 without a validator $url")
                return Conditional(null, tag ?: etag)
            }
            if (code !in 200..299) throw IOException("HTTP $code $url")
            val out = ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > max) throw IOException("too big")
                }
            }
            return Conditional(String(out.toByteArray(), Charsets.UTF_8), tag)
        } finally {
            c.disconnect()
        }
    }
}
