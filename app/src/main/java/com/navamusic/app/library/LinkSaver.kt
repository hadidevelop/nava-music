package com.navamusic.app.library

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.navamusic.app.data.FilenameParser

// Links: checking what the user pasted, and saving the song to the phone's
// Music folder with the system downloader (it shows its own progress, and
// MediaStore adds the file to the library when it is done).
object Links {
    // A direct http(s) link, trimmed; null when it is not one.
    fun clean(raw: String): String? {
        val s = raw.trim().trim('"', '\'', '<', '>')
        val first = s.split(Regex("\\s+")).firstOrNull { it.startsWith("http://") || it.startsWith("https://") } ?: return null
        val uri = runCatching { Uri.parse(first) }.getOrNull() ?: return null
        if (uri.host.isNullOrBlank()) return null
        return first
    }

    fun fileName(url: String): String {
        val last = Uri.parse(url).lastPathSegment.orEmpty().ifBlank { "song.mp3" }
        val safe = last.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return if (safe.contains('.')) safe else "$safe.mp3"
    }

    fun guess(url: String): FilenameParser.Guess = FilenameParser.parse(fileName(url))

    // Returns false when the system downloader is not available.
    fun save(context: Context, url: String, title: String): Boolean = try {
        val dm = context.getSystemService(DownloadManager::class.java)
        val req = DownloadManager.Request(Uri.parse(url))
            .setTitle(title)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, "Nava/" + fileName(url))
            .setAllowedOverMetered(true)
        @Suppress("DEPRECATION")
        req.allowScanningByMediaScanner()
        dm.enqueue(req)
        true
    } catch (_: Exception) {
        false
    }
}
