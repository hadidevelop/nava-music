package com.navamusic.app.data

import androidx.compose.runtime.Immutable

// A track on the device, as MediaStore describes it.
@Immutable
data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val albumArtist: String = "",
    val durationMs: Long,
    val track: Int = 0,
    val year: Int = 0,
    val genre: String = "",
    // Absolute path when MediaStore gives one (for the folder view and .lrc sidecars).
    val path: String = "",
    val dateAddedSec: Long = 0,
    val sizeBytes: Long = 0,
    val mimeType: String = "",
) {
    // The folder the file sits in, "" when the path is unknown.
    val folder: String get() = path.substringBeforeLast('/', "")
    val disc: Int get() = if (track >= 1000) track / 1000 else 1
    val trackInDisc: Int get() = if (track >= 1000) track % 1000 else track
}

@Immutable
data class Album(
    val id: Long,
    val title: String,
    val artist: String,
    val year: Int,
    val songs: List<Song>,
) {
    val durationMs: Long get() = songs.sumOf { it.durationMs }
    val coverSongId: Long get() = songs.firstOrNull()?.id ?: -1
}

@Immutable
data class Artist(
    val name: String,
    val songs: List<Song>,
    val albumCount: Int,
) {
    val coverSongId: Long get() = songs.firstOrNull()?.id ?: -1
}

@Immutable
data class Folder(
    val path: String,
    val songs: List<Song>,
) {
    val name: String get() = path.substringAfterLast('/').ifEmpty { path }
}

// An internet radio station from the Radio Browser directory.
@Immutable
data class Station(
    val uuid: String,
    val name: String,
    val url: String,
    val homepage: String = "",
    val favicon: String = "",
    val country: String = "",
    val countryCode: String = "",
    val language: String = "",
    val tags: List<String> = emptyList(),
    val codec: String = "",
    val bitrate: Int = 0,
    val hls: Boolean = false,
    val votes: Int = 0,
    val clickCount: Int = 0,
)

// How often and how recently a song was played (Room keeps these).
@Immutable
data class PlayStat(val songId: Long, val playCount: Int, val lastPlayedMs: Long)
