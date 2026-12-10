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
import androidx.compose.foundation.layout.statusBarsPadding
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

    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = ScreenBottomPadding) {
        item(key = "head") {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 4.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    FitText(
                        greeting(),
                        style = MaterialTheme.typography.headlineLarge.merge(TextStyle(brush = Brand.gradient)),
                        maxLines = 2,
                    )
                    Text(stringResource(R.string.greeting_sub), style = MaterialTheme.typography.bodyMedium, color = muted)
                }
                IconBtn(Ic.link, stringResource(R.string.home_play_link), onClick = onLink)
                IconBtn(Ic.settings, stringResource(R.string.settings_title)) { vm.nav.push(Screen.SettingsScreen) }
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
            item(key = "actions") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).enterAnim(tracker, "actions", 0), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GradientButton(stringResource(R.string.home_shuffle_all), Modifier.weight(1f), icon = Ic.shuffle) { vm.player.playSongs(lib.songs, shuffle = true) }
                    SoftButton(stringResource(R.string.home_play_link), Modifier.weight(1f), icon = Ic.link, onClick = onLink)
                }
            }

            if (recent.isNotEmpty()) {
                item(key = "recentH") { SectionHeader(stringResource(R.string.home_recent), Modifier.enterAnim(tracker, "recentH", 1), stringResource(R.string.home_see_all)) { vm.nav.push(Screen.Smart(SmartKind.RECENT)) } }
                item(key = "recent") {
                    LazyRow(Modifier.enterAnim(tracker, "recent", 2), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(recent.take(15), key = { _, s -> s.id }) { i, s ->
                            SquareCard(songArt(s), s.title, artistName(s.artist), onClick = { vm.player.playSongs(recent, i) }, onLongClick = { onMore(s) })
                        }
                    }
                }
            }

            if (mixes.isNotEmpty()) {
                item(key = "mixH") { SectionHeader(stringResource(R.string.home_mixes), Modifier.enterAnim(tracker, "mixH", 3)) }
                item(key = "mixes") {
                    LazyRow(Modifier.enterAnim(tracker, "mixes", 4), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(mixes, key = { _, m -> m.id }) { _, m ->
                            MixCard(m, onClick = { vm.nav.push(Screen.MixDetail(m.id)) }, onPlay = { vm.player.playSongs(m.songs) })
                        }
                    }
                }
            }
        }

        val picks = (favStations + radio.stations.takeIf { radio.section == RadioSection.Iran }.orEmpty()).distinctBy { it.uuid }.take(12)
        if (picks.isNotEmpty()) {
            item(key = "radioH") { SectionHeader(stringResource(R.string.home_radio_picks), Modifier.enterAnim(tracker, "radioH", 5), stringResource(R.string.home_see_all)) { vm.nav.switchTab(Screen.Radio) } }
            item(key = "radio") {
                LazyRow(Modifier.enterAnim(tracker, "radio", 6), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(picks, key = { _, s -> s.uuid }) { _, s -> StationCard(s, { vm.player.playStation(s) }) }
                }
            }
        }

        if (most.isNotEmpty()) {
            item(key = "mostH") { SectionHeader(stringResource(R.string.home_most_played), Modifier.enterAnim(tracker, "mostH", 7), stringResource(R.string.home_see_all)) { vm.nav.push(Screen.Smart(SmartKind.MOST_PLAYED)) } }
            itemsIndexed(most.take(5), key = { _, s -> "most${s.id}" }) { i, s ->
                SongRow(s, s.id == currentId, ui.isPlaying, { vm.player.playSongs(most, i) }, { onMore(s) }, Modifier.enterAnim(tracker, "most${s.id}", 8 + i))
            }
        } else if (recent.isEmpty() && lib.songs.isNotEmpty()) {
            // A fresh install: newest songs instead of history.
            val fresh = mixes.firstOrNull { it.kind == Mix.Kind.FRESH }?.songs ?: lib.songs.take(8)
            item(key = "freshH") { SectionHeader(stringResource(R.string.home_fresh), Modifier.enterAnim(tracker, "freshH", 7)) }
            itemsIndexed(fresh.take(8), key = { _, s -> "fresh${s.id}" }) { i, s ->
                SongRow(s, s.id == currentId, ui.isPlaying, { vm.player.playSongs(fresh, i) }, { onMore(s) }, Modifier.enterAnim(tracker, "fresh${s.id}", 8 + i))
            }
        }
        item(key = "pad") { Spacer(Modifier.size(24.dp)) }
    }
}

@Suppress("unused")
private val keepBrush: Brush = Brand.gradient
