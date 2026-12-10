package com.navamusic.app.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.navamusic.app.art.Artwork
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import com.navamusic.app.data.Station
import com.navamusic.app.library.MediaStoreScanner
import java.util.concurrent.ConcurrentHashMap

// Songs and stations as Media3 items. The media id says what an item is:
// "song:<MediaStore id>" or "radio:<station uuid>".
object MediaItems {
    private const val SONG = "song:"
    private const val RADIO = "radio:"
    private const val LINK = "url:"
    const val EXTRA_STATION_URL = "nava.station.url"

    // Stations played in this run, so the UI can show them again from an id.
    val stations = ConcurrentHashMap<String, Station>()

    fun songId(item: MediaItem?): Long? =
        item?.mediaId?.takeIf { it.startsWith(SONG) }?.removePrefix(SONG)?.toLongOrNull()

    fun stationId(item: MediaItem?): String? =
        item?.mediaId?.takeIf { it.startsWith(RADIO) }?.removePrefix(RADIO)

    fun isRadio(item: MediaItem?) = stationId(item) != null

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
                    .setArtworkUri(Artwork.cachedCoverFile(song.artist, song.title)?.let { Uri.fromFile(it) })
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()
    }

    fun of(station: Station): MediaItem {
        stations[station.uuid] = station
        val uri = Uri.parse(station.url)
        val builder = MediaItem.Builder()
            .setMediaId(RADIO + station.uuid)
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(station.name)
                    .setStation(station.name)
                    .setArtist(listOf(station.country, station.tags.take(2).joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · "))
                    .setArtworkUri(station.favicon.takeIf { it.isNotBlank() }?.let(Uri::parse))
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                    .setExtras(Bundle().apply { putString(EXTRA_STATION_URL, station.url) })
                    .build(),
            )
        if (station.hls || station.url.contains(".m3u8")) builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        return builder.build()
    }
}
