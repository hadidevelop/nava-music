package com.navamusic.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.res.stringResource
import com.navamusic.app.R
import com.navamusic.app.data.FilenameParser
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import com.navamusic.app.data.Station
import com.navamusic.app.playback.MediaItems
import com.navamusic.app.playback.PlayerConnection
import com.navamusic.app.playback.PlayerUi
import kotlinx.coroutines.delay

// What plays now, whatever it is: a song, a station or a link.
@Immutable
data class NowItem(
    val title: String,
    val subtitle: String,
    val art: ArtModel,
    val song: Song? = null,
    val station: Station? = null,
    val linkUrl: String? = null,
) {
    val isRadio get() = station != null
    val isLink get() = linkUrl != null
    val key get() = art.key
}

@Composable
fun rememberNowItem(ui: PlayerUi, songById: (Long?) -> Song?): NowItem? {
    val item = ui.current ?: return null
    val unknown = stringResource(R.string.unknown_artist)
    return remember(item.mediaId, ui.streamTitle, ui.metaTitle, ui.metaArtist) {
        val song = songById(MediaItems.songId(item))
        val stationId = MediaItems.stationId(item)
        val link = MediaItems.linkUrl(item)
        when {
            song != null -> NowItem(song.title, if (LibraryGrouping.isUnknown(song.artist)) unknown else song.artist, ArtModel.OfSong(song), song = song)
            stationId != null -> {
                val st = MediaItems.stations[stationId] ?: Station(stationId, item.mediaMetadata.title?.toString().orEmpty(), "")
                NowItem(st.name, ui.streamTitle ?: item.mediaMetadata.artist?.toString().orEmpty(), ArtModel.OfStation(st), station = st)
            }
            link != null -> {
                // The file's own tags (once read) beat the name guessed from the link.
                val guess = FilenameParser.parse(link)
                val title = ui.metaTitle ?: item.mediaMetadata.title?.toString() ?: guess.title
                val artist = ui.metaArtist ?: item.mediaMetadata.artist?.toString() ?: guess.artist
                NowItem(title, artist.ifBlank { unknown }, ArtModel.OfName(artist, title), linkUrl = link)
            }
            else -> NowItem(item.mediaMetadata.title?.toString().orEmpty(), item.mediaMetadata.artist?.toString().orEmpty(), ArtModel.OfName("", item.mediaMetadata.title?.toString().orEmpty()))
        }
    }
}

// The playback position, read every frame while playing (the controller
// works it out locally, so this is cheap) and every half second otherwise.
@Composable
fun rememberPosition(player: PlayerConnection, ui: PlayerUi, active: Boolean = true): State<Long> {
    val pos = remember { mutableLongStateOf(player.positionMs) }
    LaunchedEffect(ui.isPlaying, ui.current?.mediaId, active) {
        pos.longValue = player.positionMs
        if (!active) return@LaunchedEffect
        if (ui.isPlaying) {
            while (true) withFrameMillis { pos.longValue = player.positionMs }
        } else {
            while (true) {
                pos.longValue = player.positionMs
                delay(500)
            }
        }
    }
    return pos
}
