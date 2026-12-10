package com.navamusic.app.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import com.navamusic.app.Settings
import com.navamusic.app.data.Album
import com.navamusic.app.data.Artist
import com.navamusic.app.data.FilenameParser
import com.navamusic.app.data.Folder
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@Immutable
data class LibraryState(
    val hasPermission: Boolean = false,
    val loading: Boolean = true,
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val folders: List<Folder> = emptyList(),
    val byId: Map<Long, Song> = emptyMap(),
)

object MediaStoreScanner {
    fun audioPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, audioPermission()) == PackageManager.PERMISSION_GRANTED

    val collection: Uri
        get() = if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        else MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

    fun songUri(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    @Suppress("DEPRECATION")
    fun scan(context: Context, minDurationMs: Long): List<Song> {
        val cr = context.contentResolver
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.YEAR)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.DATE_ADDED)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add("album_artist")
            if (Build.VERSION.SDK_INT >= 30) add(MediaStore.Audio.Media.GENRE)
        }.toTypedArray()
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val out = ArrayList<Song>()
        val cursor = try {
            cr.query(collection, projection, selection, arrayOf(minDurationMs.toString()), null)
        } catch (_: Exception) {
            // Some old ROMs lack album_artist: try again without it.
            cr.query(collection, projection.filter { it != "album_artist" }.toTypedArray(), selection, arrayOf(minDurationMs.toString()), null)
        } ?: return emptyList()
        cursor.use { c ->
            fun col(n: String) = c.getColumnIndex(n)
            val iId = col(MediaStore.Audio.Media._ID)
            val iTitle = col(MediaStore.Audio.Media.TITLE)
            val iArtist = col(MediaStore.Audio.Media.ARTIST)
            val iAlbum = col(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = col(MediaStore.Audio.Media.ALBUM_ID)
            val iDur = col(MediaStore.Audio.Media.DURATION)
            val iTrack = col(MediaStore.Audio.Media.TRACK)
            val iYear = col(MediaStore.Audio.Media.YEAR)
            val iData = col(MediaStore.Audio.Media.DATA)
            val iAdded = col(MediaStore.Audio.Media.DATE_ADDED)
            val iSize = col(MediaStore.Audio.Media.SIZE)
            val iMime = col(MediaStore.Audio.Media.MIME_TYPE)
            val iAlbumArtist = col("album_artist")
            val iGenre = if (Build.VERSION.SDK_INT >= 30) col(MediaStore.Audio.Media.GENRE) else -1
            fun str(i: Int) = if (i >= 0) c.getString(i) ?: "" else ""
            while (c.moveToNext()) {
                val path = str(iData)
                var title = str(iTitle).ifBlank { path.substringAfterLast('/').substringBeforeLast('.') }
                var artist = str(iArtist).ifBlank { LibraryGrouping.UNKNOWN }
                // Untagged files: title and artist from the file name.
                val titleIsFile = FilenameParser.looksLikeFileName(title, path)
                if (titleIsFile || LibraryGrouping.isUnknown(artist)) {
                    val g = FilenameParser.parse(path.ifEmpty { title })
                    if (titleIsFile && g.title.isNotBlank()) title = g.title
                    if (LibraryGrouping.isUnknown(artist) && g.artist.isNotBlank() && titleIsFile) artist = g.artist
                }
                out += Song(
                    id = c.getLong(iId),
                    title = title,
                    artist = artist,
                    album = str(iAlbum).ifBlank { LibraryGrouping.UNKNOWN },
                    albumId = if (iAlbumId >= 0) c.getLong(iAlbumId) else -1,
                    albumArtist = str(iAlbumArtist),
                    durationMs = if (iDur >= 0) c.getLong(iDur) else 0,
                    track = if (iTrack >= 0) c.getInt(iTrack) else 0,
                    year = if (iYear >= 0) c.getInt(iYear) else 0,
                    genre = str(iGenre),
                    path = path,
                    dateAddedSec = if (iAdded >= 0) c.getLong(iAdded) else 0,
                    sizeBytes = if (iSize >= 0) c.getLong(iSize) else 0,
                    mimeType = str(iMime),
                )
            }
        }
        if (Build.VERSION.SDK_INT < 30 && out.isNotEmpty()) return withLegacyGenres(context, out)
        return out
    }

    // Before Android 11 the genre is not a column; read the genre tables.
    @Suppress("DEPRECATION")
    private fun withLegacyGenres(context: Context, songs: List<Song>): List<Song> = try {
        val cr = context.contentResolver
        val genreOf = HashMap<Long, String>()
        cr.query(MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME), null, null, null)?.use { g ->
            while (g.moveToNext()) {
                val gid = g.getLong(0)
                val name = g.getString(1) ?: continue
                cr.query(MediaStore.Audio.Genres.Members.getContentUri("external", gid), arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID), null, null, null)?.use { m ->
                    while (m.moveToNext()) genreOf[m.getLong(0)] = name
                }
            }
        }
        songs.map { s -> genreOf[s.id]?.let { s.copy(genre = it) } ?: s }
    } catch (_: Exception) {
        songs
    }
}

// The device's music, scanned from MediaStore and grouped, rescanned when
// MediaStore changes.
class Library(private val context: Context, private val scope: CoroutineScope) {
    private val state = MutableStateFlow(LibraryState())
    val flow: StateFlow<LibraryState> = state.asStateFlow()
    val value: LibraryState get() = state.value
    private var job: Job? = null
    private var observing = false

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            refresh(debounceMs = 1500)
        }
    }

    // Screenshot tests show a made-up library through this.
    @androidx.annotation.VisibleForTesting
    fun publish(songs: List<Song>) {
        state.value = LibraryState(
            hasPermission = true, loading = false,
            songs = LibraryGrouping.sortSongs(songs, LibraryGrouping.SongSort.TITLE),
            albums = LibraryGrouping.albums(songs), artists = LibraryGrouping.artists(songs),
            folders = LibraryGrouping.folders(songs), byId = songs.associateBy { it.id },
        )
    }

    fun refresh(debounceMs: Long = 0) {
        val granted = MediaStoreScanner.hasPermission(context)
        if (!granted) {
            state.value = LibraryState(hasPermission = false, loading = false)
            return
        }
        if (!observing) {
            observing = true
            runCatching { context.contentResolver.registerContentObserver(MediaStoreScanner.collection, true, observer) }
        }
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            if (debounceMs > 0) delay(debounceMs)
            if (state.value.songs.isEmpty()) state.value = state.value.copy(hasPermission = true, loading = true)
            val songs = try {
                MediaStoreScanner.scan(context, Settings.value.minDurationSec * 1000L)
            } catch (_: SecurityException) {
                state.value = LibraryState(hasPermission = false, loading = false)
                return@launch
            } catch (_: Exception) {
                emptyList()
            }
            val sorted = LibraryGrouping.sortSongs(songs, LibraryGrouping.SongSort.TITLE)
            state.value = LibraryState(
                hasPermission = true,
                loading = false,
                songs = sorted,
                albums = LibraryGrouping.albums(songs),
                artists = LibraryGrouping.artists(songs),
                folders = LibraryGrouping.folders(songs),
                byId = songs.associateBy { it.id },
            )
        }
    }
}
