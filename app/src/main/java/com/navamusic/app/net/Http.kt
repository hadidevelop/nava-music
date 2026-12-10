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
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = connectMs
        c.readTimeout = readMs
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", userAgent)
        c.setRequestProperty("Accept", "application/json, text/html;q=0.9, image/*;q=0.8, */*;q=0.5")
        return c
    }

    fun bytes(url: String, max: Int, connectMs: Int = 4000, readMs: Int = 6000): ByteArray {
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
}
