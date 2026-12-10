package com.navamusic.app.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.navamusic.app.art.Artwork
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import com.navamusic.app.catalog.CatalogItem
import com.navamusic.app.library.MediaStoreScanner
import java.util.concurrent.ConcurrentHashMap

// Songs as Media3 items. The media id says what an item is:
// "song:<MediaStore id>", "cat:<catalog id>" or "url:<link>".
object MediaItems {
    private const val SONG = "song:"
    private const val CAT = "cat:"
    private const val LINK = "url:"

    // Catalog songs queued in this run, so the UI can show them from an id.
    val catalogItems = ConcurrentHashMap<String, CatalogItem>()

    fun songId(item: MediaItem?): Long? =
        item?.mediaId?.takeIf { it.startsWith(SONG) }?.removePrefix(SONG)?.toLongOrNull()

    fun catalogId(item: MediaItem?): String? =
        item?.mediaId?.takeIf { it.startsWith(CAT) }?.removePrefix(CAT)

    fun catalogItem(item: MediaItem?): CatalogItem? = catalogId(item)?.let { catalogItems[it] }

    fun linkUrl(item: MediaItem?): String? =
        item?.mediaId?.takeIf { it.startsWith(LINK) }?.removePrefix(LINK)

    // A song streamed from a link the user pasted.
    fun ofLink(url: String, title: String, artist: String): MediaItem {
        val uri = Uri.parse(url)
        return MediaItem.Builder()
            .setMediaId(LINK + url)
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist.ifBlank { null })
                    .setArtworkUri(Artwork.cachedCoverFile(artist, title)?.let { Uri.fromFile(it) })
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()
    }

    fun of(song: Song): MediaItem {
        val uri = MediaStoreScanner.songUri(song.id)
        return MediaItem.Builder()
            .setMediaId(SONG + song.id)
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(if (LibraryGrouping.isUnknown(song.artist)) null else song.artist)
                    .setAlbumTitle(if (LibraryGrouping.isUnknown(song.album)) null else song.album)
                    .setAlbumArtist(song.albumArtist.takeIf { !LibraryGrouping.isUnknown(it) })
                    .setTrackNumber(song.trackInDisc.takeIf { it > 0 })
                    .setDurationMs(song.durationMs)
                    // A cover found online, for the notification and lock screen.
                    .setArtworkUri(Artwork.cachedCoverFile(song.artist, song.title, song.id)?.let { Uri.fromFile(it) })
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()
    }

    // A Nava catalog song: the offline copy when there is one, otherwise
    // streamed (through the mirrors and the disk cache, see PlaybackService).
    fun of(item: CatalogItem, offline: java.io.File? = null): MediaItem {
        catalogItems[item.id] = item
        val uri = offline?.let { Uri.fromFile(it) } ?: Uri.parse(item.audioUrl)
        return MediaItem.Builder()
            .setMediaId(CAT + item.id)
            .setUri(uri)
            .setCustomCacheKey(CAT + item.id)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(item.title)
                    .setArtist(item.artist.ifBlank { null })
                    .setAlbumTitle(item.album.ifBlank { null })
                    .setGenre(item.genre)
                    .setDurationMs(item.durationSec.takeIf { it > 0 }?.let { it * 1000L })
                    .setArtworkUri(item.coverUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()
    }
}
