package com.navamusic.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.navamusic.app.Nava
import com.navamusic.app.R
import com.navamusic.app.Settings
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import com.navamusic.app.playback.SleepTimer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavaSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentWindowInsets = { androidx.compose.foundation.layout.WindowInsets(0) },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 12.dp)) {
            content()
        }
    }
}

@Composable
fun MenuRow(@DrawableRes icon: Int, text: String, tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NIcon(icon, null, tint = tint)
        Spacer(Modifier.width(18.dp))
        FitText(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = tint, maxLines = 2)
    }
}

@Composable
internal fun SheetHeader(art: ArtModel?, title: String, subtitle: String?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (art != null) {
            Cover(art, Modifier.size(56.dp), RoundedCornerShape(10.dp), 56.dp)
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            FitText(title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
            if (subtitle != null) FitText(subtitle, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1)
        }
    }
    Spacer(Modifier.size(8.dp))
}

// Song actions, from a long press or the three dots.
@Composable
fun SongMenuSheet(vm: MainViewModel, song: Song, onDismiss: () -> Unit, playlistId: Long? = null, playlistIndex: Int = -1) {
    val favs by vm.favoriteSet.collectAsState()
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    var toPlaylist by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // A cover from the gallery for this song (kept in the app, the file is not changed).
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val ok = com.navamusic.app.art.Artwork.setManualCover(song.id, uri)
            vm.toast(res.getString(if (ok) R.string.cover_changed else R.string.cover_failed))
        }
        onDismiss()
    }
    // Read on IO: whether this song's cover came from an online lookup.
    val coverOrigin by androidx.compose.runtime.produceState<com.navamusic.app.art.CoverReport.Origin?>(null, song.id) {
        value = com.navamusic.app.art.Artwork.songCoverOrigin(song)
    }
    if (toPlaylist) {
        AddToPlaylistSheet(vm, listOf(song), onDismiss)
        return
    }
    NavaSheet(onDismiss) {
        SheetHeader(ArtModel.OfSong(song), song.title, artistName(song.artist))
        MenuRow(Ic.playNext, stringResource(R.string.action_play_next)) {
            vm.player.playNext(listOf(song)); vm.toast(res.getString(R.string.queue_next)); onDismiss()
        }
        MenuRow(Ic.queue, stringResource(R.string.action_add_queue)) {
            vm.player.addToQueue(listOf(song)); vm.toast(res.getString(R.string.queue_added)); onDismiss()
        }
        MenuRow(Ic.playlistAdd, stringResource(R.string.action_add_playlist)) { toPlaylist = true }
        val fav = song.id in favs
        MenuRow(if (fav) Ic.heartFilled else Ic.heart, stringResource(if (fav) R.string.action_favorite_remove else R.string.action_favorite_add)) {
            vm.toggleFavorite(song); onDismiss()
        }
        if (playlistId != null && playlistIndex >= 0) {
            MenuRow(Ic.playlistRemove, stringResource(R.string.action_remove_from_playlist)) {
                vm.removeFromPlaylist(playlistId, playlistIndex); onDismiss()
            }
        }
        if (!LibraryGrouping.isUnknown(song.album)) MenuRow(Ic.album, stringResource(R.string.action_go_album)) {
            vm.nav.push(Screen.AlbumDetail(song.albumId)); onDismiss()
        }
        if (!LibraryGrouping.isUnknown(song.artist)) MenuRow(Ic.person, stringResource(R.string.action_go_artist)) {
            vm.nav.push(Screen.ArtistDetail(LibraryGrouping.primaryArtist(song.artist))); onDismiss()
        }
        MenuRow(Ic.image, stringResource(R.string.cover_change)) {
            pickCover.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        if (com.navamusic.app.art.Artwork.hasManual(song.id)) MenuRow(Ic.refresh, stringResource(R.string.cover_reset)) {
            com.navamusic.app.art.Artwork.clearManualCover(song.id); onDismiss()
        } else if (com.navamusic.app.art.CoverReport.canReport(false, coverOrigin)) MenuRow(Ic.close, stringResource(R.string.cover_report)) {
            Nava.scope.launch { com.navamusic.app.art.Artwork.reportWrongCover(song) }
            vm.toast(res.getString(R.string.cover_reported)); onDismiss()
        }
    }
}

@Composable
fun AddToPlaylistSheet(vm: MainViewModel, songs: List<Song>, onDismiss: () -> Unit) {
    val playlists by vm.playlists.collectAsState()
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        NameDialog(stringResource(R.string.playlist_new), "", onDismiss = onDismiss) { name ->
            vm.createPlaylist(name, songs)
            vm.toast(res.getString(R.string.playlist_added, name))
            onDismiss()
        }
        return
    }
    NavaSheet(onDismiss) {
        SheetHeader(null, stringResource(R.string.action_add_playlist), null)
        MenuRow(Ic.add, stringResource(R.string.playlist_new), tint = MaterialTheme.colorScheme.primary) { naming = true }
        playlists.forEach { p ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable {
                    vm.addToPlaylist(p.id, songs)
                    vm.toast(res.getString(R.string.playlist_added, p.name))
                    onDismiss()
                }.padding(horizontal = 24.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val first = vm.songById(p.firstSongId)
                Cover(first?.let { ArtModel.OfSong(it) } ?: ArtModel.OfName("", p.name), Modifier.size(48.dp), RoundedCornerShape(8.dp), 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    FitText(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    Text(androidx.compose.ui.res.pluralStringResource(R.plurals.count_songs, p.count, num(p.count)), style = MaterialTheme.typography.bodySmall, color = muted)
                }
            }
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it.take(80) },
                singleLine = true,
                label = { Text(stringResource(R.string.playlist_name_hint)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onDone(text) }),
            )
        },
        confirmButton = { TextButton({ onDone(text) }, enabled = text.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun ConfirmDialog(text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { TextButton({ onConfirm(); onDismiss() }, Modifier.heightIn(min = 48.dp)) { Text(confirm, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepSheet(onDismiss: () -> Unit) {
    val sleep by SleepTimer.flow.collectAsState()
    NavaSheet(onDismiss) {
        SheetHeader(null, stringResource(R.string.sleep_title), when {
            sleep.endOfTrack -> stringResource(R.string.sleep_active_track)
            sleep.endsAtElapsed > 0 -> stringResource(R.string.sleep_active, formatDuration(sleep.endsAtElapsed - SystemClock.elapsedRealtime()))
            else -> null
        })
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 10, 15, 30, 45, 60, 90).forEach { m ->
                Chip(androidx.compose.ui.res.pluralStringResource(R.plurals.count_minutes, m, num(m)), selected = false) {
                    SleepTimer.start(m, SystemClock.elapsedRealtime()); onDismiss()
                }
            }
        }
        Spacer(Modifier.size(8.dp))
        MenuRow(Ic.note, stringResource(R.string.sleep_end_track)) { SleepTimer.endOfTrack(); onDismiss() }
        if (sleep.active) MenuRow(Ic.close, stringResource(R.string.sleep_off)) { SleepTimer.cancel(); onDismiss() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpeedSheet(current: Float, onSet: (Float) -> Unit, onDismiss: () -> Unit) {
    NavaSheet(onDismiss) {
        SheetHeader(null, stringResource(R.string.speed_title), null)
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                Chip(if (s == 1f) stringResource(R.string.speed_normal) else speedLabel(s), selected = s == current) { onSet(s); onDismiss() }
            }
        }
        Spacer(Modifier.size(12.dp))
    }
}

@Composable
fun PlayerMenu(vm: MainViewModel, now: NowItem, onDismiss: () -> Unit, onSleep: () -> Unit, onSpeed: () -> Unit, onPlaylist: () -> Unit, onCollapse: () -> Unit) {
    val context = LocalContext.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val scope = rememberCoroutineScope()
    // Lyrics for this song, phone or catalog: add, or change and remove.
    val lyricsTarget = lyricsTargetOf(now)
    var editLyrics by remember { mutableStateOf(false) }
    val version by Nava.lyrics.version.collectAsState()
    val hasOwnLyrics by androidx.compose.runtime.produceState(false, lyricsTarget, version) {
        value = lyricsTarget != null && Nava.lyrics.userText(lyricsTarget) != null
    }
    if (editLyrics && lyricsTarget != null) {
        LyricsEditorSheet(vm, lyricsTarget, now.art, now.title, now.subtitle, onDismiss)
        return
    }
    val playerCoverOrigin by androidx.compose.runtime.produceState<com.navamusic.app.art.CoverReport.Origin?>(null, now.song?.id) {
        value = now.song?.let { com.navamusic.app.art.Artwork.songCoverOrigin(it) }
    }
    NavaSheet(onDismiss) {
        SheetHeader(now.art, now.title, now.subtitle)
        now.song?.let { song ->
            MenuRow(Ic.playlistAdd, stringResource(R.string.action_add_playlist)) { onDismiss(); onPlaylist() }
            if (!LibraryGrouping.isUnknown(song.album)) MenuRow(Ic.album, stringResource(R.string.action_go_album)) {
                onDismiss(); onCollapse(); vm.nav.push(Screen.AlbumDetail(song.albumId))
            }
            if (!LibraryGrouping.isUnknown(song.artist)) MenuRow(Ic.person, stringResource(R.string.action_go_artist)) {
                onDismiss(); onCollapse(); vm.nav.push(Screen.ArtistDetail(LibraryGrouping.primaryArtist(song.artist)))
            }
            if (com.navamusic.app.art.CoverReport.canReport(false, playerCoverOrigin)) MenuRow(Ic.close, stringResource(R.string.cover_report)) {
                Nava.scope.launch { com.navamusic.app.art.Artwork.reportWrongCover(song) }
                vm.toast(res.getString(R.string.cover_reported)); onDismiss()
            }
        }
        if (now.catalog != null) {
            val liked by vm.catalogLikedSet.collectAsState()
            val fav = now.catalog.id in liked
            MenuRow(if (fav) Ic.heartFilled else Ic.heart, stringResource(if (fav) R.string.action_favorite_remove else R.string.action_favorite_add)) {
                vm.toggleCatalogLike(now.catalog); onDismiss()
            }
        }
        if (lyricsTarget != null) MenuRow(Ic.file, stringResource(if (hasOwnLyrics) R.string.action_edit_lyrics else R.string.action_add_lyrics)) { editLyrics = true }
        // Catalog songs: no "wrong cover" (the owner published that cover).
        MenuRow(Ic.sleep, stringResource(R.string.player_sleep)) { onDismiss(); onSleep() }
        MenuRow(Ic.speed, stringResource(R.string.player_speed)) { onDismiss(); onSpeed() }
        MenuRow(Ic.equalizer, stringResource(R.string.player_equalizer)) { onDismiss(); onCollapse(); vm.nav.push(Screen.Equalizer) }
    }
}


