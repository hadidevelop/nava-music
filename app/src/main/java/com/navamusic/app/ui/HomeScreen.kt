package com.navamusic.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.navamusic.app.R
import com.navamusic.app.data.Mix
import com.navamusic.app.data.Song
import java.util.Calendar

@Composable
fun greeting(): String {
    val h = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    return stringResource(
        when (h) {
            in 5..11 -> R.string.greeting_morning
            in 12..15 -> R.string.greeting_noon
            in 16..19 -> R.string.greeting_evening
            else -> R.string.greeting_night
        },
    )
}

@Composable
fun HomeScreen(vm: MainViewModel, onMore: (Song) -> Unit, onLink: () -> Unit, onGrant: () -> Unit) {
    val lib by vm.library.collectAsState()
    val mixes by vm.mixes.collectAsState()
    val recent by vm.recent.collectAsState()
    val most by vm.mostPlayed.collectAsState()
    val favStations by vm.favoriteStations.collectAsState()
    val radio by vm.radio.collectAsState()
    val ui by vm.player.flow.collectAsState()
    val tracker = rememberEnterTracker()
    LaunchedEffect(Unit) { vm.loadRadio(RadioSection.Iran) }
    val currentId = com.navamusic.app.playback.MediaItems.songId(ui.current)
    val list = rememberLazyListState()
    val title = stringResource(R.string.nav_home)

    TabPage(title, list) { collapse ->
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
        item(key = "head") {
            LargeTitle(title, subtitle = greeting(), collapse = collapse) {
                GlassCircle(Ic.link, stringResource(R.string.home_play_link), onClick = onLink)
                GlassCircle(Ic.settings, stringResource(R.string.settings_title)) { vm.nav.push(Screen.SettingsScreen) }
            }
        }

        if (!lib.hasPermission && !lib.loading) {
            item(key = "perm") {
                EmptyState(Ic.lock, stringResource(R.string.perm_denied_title), stringResource(R.string.perm_denied_body),
                    Modifier.enterAnim(tracker, "perm", 0), action = stringResource(R.string.action_grant), onAction = onGrant)
            }
        } else if (lib.songs.isEmpty() && !lib.loading) {
            item(key = "empty") {
                EmptyState(Ic.library, stringResource(R.string.empty_library_title), stringResource(R.string.empty_library_body),
                    Modifier.enterAnim(tracker, "empty", 0), action = stringResource(R.string.home_play_link), onAction = onLink)
            }
        } else if (lib.songs.isNotEmpty()) {
            // Top picks: shuffle-all and the mixes as big colored cards.
            item(key = "picksH") { SectionHeader(stringResource(R.string.home_top_picks), Modifier.enterAnim(tracker, "picksH", 0)) }
            item(key = "picks") {
                val seed = remember(lib.songs.size) { lib.songs[(lib.songs.size * 7 / 13).coerceIn(0, lib.songs.size - 1)] }
                LazyRow(Modifier.enterAnim(tracker, "picks", 1), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    item(key = "all") {
                        TopPickCard(
                            stringResource(R.string.home_top_pick_caption), stringResource(R.string.home_shuffle_all), stringResource(R.string.home_shuffle_sub),
                            songArt(seed), Brand.Accent,
                            onClick = { vm.player.playSongs(lib.songs, shuffle = true) }, onPlay = { vm.player.playSongs(lib.songs, shuffle = true) },
                        )
                    }
                    itemsIndexed(mixes.take(6), key = { _, m -> "p" + m.id }) { _, m ->
                        TopPickCard(
                            mixSubtitle(m), mixTitle(m), m.songs.take(3).joinToString("، ") { it.title },
                            songArt(m.songs.first()), mixColors(m)[1],
                            onClick = { vm.nav.push(Screen.MixDetail(m.id)) }, onPlay = { vm.player.playSongs(m.songs) },
                        )
                    }
                }
            }

            if (recent.isNotEmpty()) {
                item(key = "recentH") { SectionHeader(stringResource(R.string.home_recent), Modifier.enterAnim(tracker, "recentH", 2), stringResource(R.string.home_more)) { vm.nav.push(Screen.Smart(SmartKind.RECENT)) } }
                item(key = "recent") {
                    LazyRow(Modifier.enterAnim(tracker, "recent", 3), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(recent.take(15), key = { _, s -> s.id }) { i, s ->
                            AlbumTile(songArt(s), s.title, artistName(s.artist), { vm.player.playSongs(recent, i) }, Modifier.width(150.dp), 150.dp, onLongClick = { onMore(s) })
                        }
                    }
                }
            }

            val added = recentlyAdded(lib.albums).take(12)
            if (added.isNotEmpty()) {
                item(key = "addedH") { SectionHeader(stringResource(R.string.home_recently_added), Modifier.enterAnim(tracker, "addedH", 4), stringResource(R.string.home_more)) { vm.nav.push(Screen.LibSection(LibTab.ALBUMS)) } }
                item(key = "added") {
                    LazyRow(Modifier.enterAnim(tracker, "added", 5), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(added, key = { _, a -> a.id }) { _, a ->
                            AlbumTile(ArtModel.OfSong(a.songs.first()), albumName(a.title), artistName(a.artist), { vm.nav.push(Screen.AlbumDetail(a.id)) }, Modifier.width(150.dp), 150.dp)
                        }
                    }
                }
            }

            if (mixes.isNotEmpty()) {
                item(key = "mixH") { SectionHeader(stringResource(R.string.home_mixes), Modifier.enterAnim(tracker, "mixH", 6)) }
                item(key = "mixes") {
                    LazyRow(Modifier.enterAnim(tracker, "mixes", 7), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(mixes, key = { _, m -> m.id }) { _, m ->
                            MixCard(m, onClick = { vm.nav.push(Screen.MixDetail(m.id)) }, onPlay = { vm.player.playSongs(m.songs) })
                        }
                    }
                }
            }
        }

        val picks = (favStations + radio.stations.takeIf { radio.section == RadioSection.Iran }.orEmpty()).distinctBy { it.uuid }.take(12)
        if (picks.isNotEmpty()) {
            item(key = "radioH") { SectionHeader(stringResource(R.string.home_radio_picks), Modifier.enterAnim(tracker, "radioH", 8), stringResource(R.string.home_more)) { vm.nav.switchTab(Screen.Radio) } }
            item(key = "radio") {
                LazyRow(Modifier.enterAnim(tracker, "radio", 9), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(picks, key = { _, s -> s.uuid }) { _, s -> StationCard(s, { vm.player.playStation(s) }) }
                }
            }
        }

        if (most.isNotEmpty()) {
            item(key = "mostH") { SectionHeader(stringResource(R.string.home_most_played), Modifier.enterAnim(tracker, "mostH", 10), stringResource(R.string.home_more)) { vm.nav.push(Screen.Smart(SmartKind.MOST_PLAYED)) } }
            itemsIndexed(most.take(5), key = { _, s -> "most${s.id}" }) { i, s ->
                ChartRow(i, s, s.id == currentId, ui.isPlaying, { vm.player.playSongs(most, i) }, { onMore(s) }, Modifier.enterAnim(tracker, "most${s.id}", 11 + i))
            }
        } else if (recent.isEmpty() && lib.songs.isNotEmpty()) {
            // A fresh install: newest songs instead of history.
            val fresh = mixes.firstOrNull { it.kind == Mix.Kind.FRESH }?.songs ?: lib.songs.take(8)
            item(key = "freshH") { SectionHeader(stringResource(R.string.home_fresh), Modifier.enterAnim(tracker, "freshH", 10)) }
            itemsIndexed(fresh.take(6), key = { _, s -> "fresh${s.id}" }) { i, s ->
                ChartRow(i, s, s.id == currentId, ui.isPlaying, { vm.player.playSongs(fresh, i) }, { onMore(s) }, Modifier.enterAnim(tracker, "fresh${s.id}", 11 + i))
            }
        }
        item(key = "pad") { Spacer(Modifier.size(24.dp)) }
    }
    }
}

// "New": what arrived in the library lately, newest first.
@Composable
fun NewScreen(vm: MainViewModel, onMore: (Song) -> Unit) {
    val lib by vm.library.collectAsState()
    val mixes by vm.mixes.collectAsState()
    val ui by vm.player.flow.collectAsState()
    val currentId = com.navamusic.app.playback.MediaItems.songId(ui.current)
    val list = rememberLazyListState()
    val title = stringResource(R.string.new_title)
    val albums = remember(lib.albums) { recentlyAdded(lib.albums) }
    val fresh = remember(lib.songs) { lib.songs.sortedByDescending { it.dateAddedSec } }
    TabPage(title, list) { collapse ->
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
            item(key = "head") { LargeTitle(title, collapse = collapse) }
            if (lib.songs.isEmpty()) {
                item(key = "empty") { EmptyState(Ic.note, stringResource(R.string.empty_library_title), stringResource(R.string.empty_library_body)) }
                return@LazyColumn
            }
            albums.firstOrNull()?.let { a ->
                item(key = "hero") {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        TopPickCard(
                            stringResource(R.string.new_latest), albumName(a.title), artistName(a.artist), ArtModel.OfSong(a.songs.first()), Brand.Accent,
                            onClick = { vm.nav.push(Screen.AlbumDetail(a.id)) }, onPlay = { vm.player.playSongs(a.songs) },
                            modifier = Modifier.fillMaxWidth(), width = 360.dp,
                        )
                    }
                }
            }
            item(key = "songsH") { SectionHeader(stringResource(R.string.new_songs), action = stringResource(R.string.home_more)) { vm.nav.push(Screen.LibSection(LibTab.SONGS)) } }
            itemsIndexed(fresh.take(6), key = { _, s -> "n${s.id}" }) { i, s ->
                SongRow(s, s.id == currentId, ui.isPlaying, { vm.player.playSongs(fresh, i) }, { onMore(s) })
            }
            if (albums.size > 1) {
                item(key = "albH") { SectionHeader(stringResource(R.string.home_recently_added), action = stringResource(R.string.home_more)) { vm.nav.push(Screen.LibSection(LibTab.ALBUMS)) } }
                item(key = "alb") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(albums.drop(1).take(14), key = { _, a -> a.id }) { _, a ->
                            AlbumTile(ArtModel.OfSong(a.songs.first()), albumName(a.title), artistName(a.artist), { vm.nav.push(Screen.AlbumDetail(a.id)) }, Modifier.width(150.dp), 150.dp)
                        }
                    }
                }
            }
            val genre = mixes.filter { it.kind == Mix.Kind.GENRE || it.kind == Mix.Kind.ARTIST }
            if (genre.isNotEmpty()) {
                item(key = "gH") { SectionHeader(stringResource(R.string.new_genres)) }
                item(key = "g") {
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(genre, key = { _, m -> m.id }) { _, m ->
                            MixCard(m, onClick = { vm.nav.push(Screen.MixDetail(m.id)) }, onPlay = { vm.player.playSongs(m.songs) })
                        }
                    }
                }
            }
        }
    }
}
