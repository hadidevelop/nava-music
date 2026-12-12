package com.navamusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.navamusic.app.Nava
import com.navamusic.app.R
import kotlinx.coroutines.launch
import com.navamusic.app.catalog.Catalog
import com.navamusic.app.catalog.CatalogItem
import com.navamusic.app.catalog.CatalogPlaylist
import com.navamusic.app.catalog.CatalogSection
import com.navamusic.app.catalog.CatalogUi
import com.navamusic.app.playback.MediaItems

// ---- "Nava songs": the owner's catalog on the Home tab ----

@Composable
fun localized(fa: String, en: String): String {
    val lang = LocalConfiguration.current.locales[0]?.language
    return if (lang == "en" && en.isNotBlank()) en else fa.ifBlank { en }
}

// The sections the catalog defines, or, when it defines none, "new" and
// one shelf per genre.
fun catalogSections(c: Catalog): List<CatalogSection> {
    if (c.ownSections.isNotEmpty()) return c.ownSections
    val out = ArrayList<CatalogSection>()
    out += CatalogSection("auto-new", "", kind = "featured-new", itemIds = c.items.asReversed().take(12).map { it.id })
    if (c.playlists.isNotEmpty()) out += CatalogSection("auto-pl", "", kind = "playlists", playlistIds = c.playlists.map { it.id })
    if (com.navamusic.app.catalog.Categorization.enabled) c.items.groupBy { it.genre.orEmpty() }.filterKeys { it.isNotBlank() }.forEach { (g, l) ->
        if (l.size >= 2) out += CatalogSection("auto-g-$g", g, g, "row", l.map { it.id })
    }
    return out
}

fun LazyListScope.catalogHome(vm: MainViewModel, state: CatalogUi, currentCat: String?, isPlaying: Boolean, onItemMore: (CatalogItem) -> Unit) {
    val c = state.catalog
    item(key = "navaH") {
        SectionHeader(stringResource(R.string.nava_songs))
    }
    when {
        c == null && state.loading -> item(key = "navaLoad") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.nava_loading), color = muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        c == null -> item(key = "navaFail") {
            NoteCard(Ic.offline, stringResource(R.string.nava_offline_title), stringResource(R.string.nava_offline_body), stringResource(R.string.action_retry)) { Nava.catalog.refresh(force = true) }
        }
        c.isEmpty -> item(key = "navaEmpty") {
            NoteCard(Ic.note, stringResource(R.string.nava_empty_title), stringResource(R.string.nava_empty_body), null, null)
        }
        else -> {
            if (state.offline) item(key = "navaOff") {
                NoteCard(Ic.offline, stringResource(R.string.nava_cached), null, stringResource(R.string.action_retry)) { Nava.catalog.refresh(force = true) }
            }
            catalogSections(c).forEach { sec -> catalogSection(vm, c, sec, currentCat, isPlaying, onItemMore) }
        }
    }
}

// Home's part from the catalog file: the sections the owner wrote, and the
// playlists shelf when there are playlists (no automatic shelves).
fun LazyListScope.catalogOwnerSections(vm: MainViewModel, c: Catalog, currentCat: String?, isPlaying: Boolean, onItemMore: (CatalogItem) -> Unit) {
    val own = if (c.ownSections.isNotEmpty()) c.ownSections
    else if (c.playlists.isNotEmpty()) listOf(CatalogSection("auto-pl", "", kind = "playlists", playlistIds = c.playlists.map { it.id }))
    else emptyList()
    own.forEach { sec -> catalogSection(vm, c, sec, currentCat, isPlaying, onItemMore) }
}

private fun LazyListScope.catalogSection(vm: MainViewModel, c: Catalog, sec: CatalogSection, currentCat: String?, isPlaying: Boolean, onItemMore: (CatalogItem) -> Unit) {
    val items = c.itemsOf(sec.itemIds)
    val playlists = sec.playlistIds.mapNotNull { c.playlistById[it] }
    when (sec.kind) {
        "featured", "featured-new" -> {
            item(key = "c-${sec.id}-h") {
                val t = if (sec.kind == "featured-new") stringResource(R.string.nava_new) else localized(sec.title, sec.titleEn)
                Text(t, Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp), style = MaterialTheme.typography.labelLarge, color = muted)
            }
            item(key = "c-${sec.id}") {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(items, key = { _, it -> it.id }) { i, it ->
                        TopPickCard(
                            if (com.navamusic.app.catalog.Categorization.enabled) it.genre.orEmpty() else "", it.title, it.artist, catalogArt(it), Brand.Accent,
                            onClick = { vm.player.playCatalog(items, i) }, onPlay = { vm.player.playCatalog(items, i) },
                        )
                    }
                }
            }
        }
        "list" -> {
            item(key = "c-${sec.id}-h") { SectionHeader(localized(sec.title, sec.titleEn)) }
            itemsIndexed(items.take(8), key = { _, it -> "c-${sec.id}-${it.id}" }) { i, it ->
                CatalogRow(it, it.id == currentCat, isPlaying, { vm.player.playCatalog(items, i) }, { onItemMore(it) }, index = i)
            }
        }
        "playlists" -> {
            item(key = "c-${sec.id}-h") { SectionHeader(if (sec.title.isBlank()) stringResource(R.string.nava_playlists) else localized(sec.title, sec.titleEn)) }
            item(key = "c-${sec.id}") { PlaylistShelf(vm, c, playlists) }
        }
        else -> {
            item(key = "c-${sec.id}-h") { SectionHeader(localized(sec.title, sec.titleEn)) }
            item(key = "c-${sec.id}") {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(items, key = { _, it -> it.id }) { i, it ->
                        AlbumTile(catalogArt(it), it.title, it.artist, { vm.player.playCatalog(items, i) }, Modifier.width(150.dp), 150.dp, onLongClick = { onItemMore(it) })
                    }
                    itemsIndexed(playlists, key = { _, p -> "p" + p.id }) { _, p ->
                        AlbumTile(playlistArt(c, p), localized(p.title, p.titleEn), null, { vm.nav.push(Screen.CatalogPlaylist(p.id)) }, Modifier.width(150.dp), 150.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistShelf(vm: MainViewModel, c: Catalog, playlists: List<CatalogPlaylist>) {
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(playlists, key = { _, p -> p.id }) { _, p ->
            AlbumTile(playlistArt(c, p), localized(p.title, p.titleEn), p.description.takeIf { it.isNotBlank() }, { vm.nav.push(Screen.CatalogPlaylist(p.id)) }, Modifier.width(150.dp), 150.dp)
        }
    }
}

fun playlistArt(c: Catalog, p: CatalogPlaylist): ArtModel =
    ArtModel.OfUrl(p.coverUrl.ifBlank { c.byId[p.itemIds.first()]?.coverUrl.orEmpty() }, p.title)

// A quiet card for a note inside a list (offline, nothing published yet).
@Composable
fun NoteCard(icon: Int, title: String, body: String?, action: String?, onAction: (() -> Unit)?) {
    Row(
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(LocalExtra.current.grouped).padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NIcon(icon, null, tint = muted, size = 24.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            FitText(title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            if (body != null) Text(body, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        if (action != null && onAction != null) {
            androidx.compose.material3.TextButton(onAction, Modifier.heightIn(min = 48.dp)) { Text(action) }
        }
    }
}

@Composable
fun CatalogRow(
    item: CatalogItem, isCurrent: Boolean, isPlaying: Boolean, onClick: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier, index: Int? = null,
    titleMarks: List<IntRange> = emptyList(), artistMarks: List<IntRange> = emptyList(),
) {
    val interaction = androidx.compose.runtime.remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    val downloaded by Nava.downloads.downloaded.collectAsState()
    val progress by Nava.downloads.progress.collectAsState()
    Row(
        modifier.fillMaxWidth().heightIn(min = 62.dp)
            .combinedClickable(interaction, androidx.compose.material3.ripple(), onClick = onClick, onLongClick = { haptic(HapticFeedbackType.LongPress); onMore() })
            .padding(start = 20.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) Text(num(index + 1), Modifier.width(28.dp), style = MaterialTheme.typography.titleMedium, color = muted)
        Box(contentAlignment = Alignment.Center) {
            Cover(catalogArt(item), Modifier.size(50.dp), RoundedCornerShape(8.dp), 50.dp)
            if (isCurrent) Box(Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                PlayingBars(isPlaying, color = Color.White)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val mark = MaterialTheme.colorScheme.primary
            FitText(highlighted(item.title, titleMarks, mark), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 23.sp),
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, maxLines = 2)
            FitText(highlighted(item.artist, artistMarks, mark), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, minSize = 9.sp)
        }
        when {
            item.id in progress -> CircularProgressIndicator(
                progress = { progress[item.id]?.coerceAtLeast(0.02f) ?: 0f }, modifier = Modifier.padding(horizontal = 12.dp).size(18.dp), strokeWidth = 2.dp,
            )
            item.id in downloaded -> NIcon(Ic.check, stringResource(R.string.nava_downloaded), tint = muted, size = 18.dp, modifier = Modifier.padding(horizontal = 12.dp))
        }
        IconBtn(Ic.moreH, stringResource(R.string.action_more), tint = MaterialTheme.colorScheme.onSurface, size = 22.dp, onClick = onMore)
    }
}

@Composable
fun CatalogMenuSheet(vm: MainViewModel, item: CatalogItem, onDismiss: () -> Unit) {
    val res = androidx.compose.ui.platform.LocalResources.current
    val downloaded by Nava.downloads.downloaded.collectAsState()
    val progress by Nava.downloads.progress.collectAsState()
    var pickMood by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (pickMood) {
        MoodPickSheet(com.navamusic.app.mood.Moods.ref(item), com.navamusic.app.mood.Moods.of(item), onDismiss)
        return
    }
    var editLyrics by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (editLyrics) {
        LyricsEditorSheet(vm, com.navamusic.app.lyrics.LyricsTarget(catalogId = item.id), catalogArt(item), item.title, item.artist, onDismiss)
        return
    }
    val lyricsVersion by Nava.lyrics.version.collectAsState()
    val hasOwnLyrics by androidx.compose.runtime.produceState(false, item.id, lyricsVersion) {
        value = Nava.lyrics.userText(com.navamusic.app.lyrics.LyricsTarget(catalogId = item.id)) != null
    }
    NavaSheet(onDismiss) {
        SheetHeader(catalogArt(item), item.title, item.artist)
        MenuRow(Ic.playNext, stringResource(R.string.action_play_next)) {
            vm.player.queueCatalog(listOf(item), next = true); vm.toast(res.getString(R.string.queue_next)); onDismiss()
        }
        MenuRow(Ic.queue, stringResource(R.string.action_add_queue)) {
            vm.player.queueCatalog(listOf(item), next = false); vm.toast(res.getString(R.string.queue_added)); onDismiss()
        }
        val likedSet by vm.catalogLikedSet.collectAsState()
        val fav = item.id in likedSet
        MenuRow(if (fav) Ic.heartFilled else Ic.heart, stringResource(if (fav) R.string.action_favorite_remove else R.string.action_favorite_add)) {
            vm.toggleCatalogLike(item); onDismiss()
        }
        if (Nava.config.flag("artistPages") && item.artist.isNotBlank()) {
            MenuRow(Ic.person, stringResource(R.string.action_go_artist)) { vm.nav.push(Screen.CatalogArtist(item.artist)); onDismiss() }
        }
        if (Nava.config.flag("downloads")) when {
            item.id in downloaded -> MenuRow(Ic.delete, stringResource(R.string.nava_remove_download)) { Nava.downloads.remove(item.id); onDismiss() }
            item.id in progress -> MenuRow(Ic.download, stringResource(R.string.nava_downloading)) { onDismiss() }
            else -> MenuRow(Ic.download, stringResource(R.string.nava_download)) {
                Nava.downloads.start(item); vm.toast(res.getString(R.string.nava_download_started)); onDismiss()
            }
        }
        MenuRow(Ic.file, stringResource(if (hasOwnLyrics) R.string.action_edit_lyrics else R.string.action_add_lyrics)) { editLyrics = true }
        if (com.navamusic.app.catalog.Categorization.enabled) MenuRow(Ic.wave, stringResource(R.string.mood_pick_title)) { pickMood = true }
        // No "wrong cover" here: catalog covers are the owner's (see CoverReport).
    }
}

@Composable
fun CatalogPlaylistScreen(vm: MainViewModel, id: String, onItemMore: (CatalogItem) -> Unit) {
    val state by Nava.catalog.flow.collectAsState()
    val ui by vm.player.flow.collectAsState()
    val c = state.catalog
    val p = c?.playlistById?.get(id)
    if (c == null || p == null) {
        Column(Modifier.fillMaxWidth()) {
            TopBar("", onBack = { vm.nav.back() })
            EmptyState(Ic.note, stringResource(R.string.nava_playlist_missing), null)
        }
        return
    }
    val items = c.itemsOf(p.itemIds)
    val cur = MediaItems.catalogId(ui.current)
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val title = localized(p.title, p.titleEn)
    TabPage(title, list, onBack = { vm.nav.back() }) { _ ->
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth(), list, contentPadding = ScreenBottomPadding) {
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(playlistArt(c, p), Modifier.size(240.dp), RoundedCornerShape(14.dp), 240.dp)
                    Spacer(Modifier.size(16.dp))
                    FitText(title, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                    if (p.description.isNotBlank()) Text(p.description, Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                    Spacer(Modifier.size(16.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SoftButton(stringResource(R.string.action_play), Modifier.weight(1f), icon = Ic.play) { vm.player.playCatalog(items) }
                        SoftButton(stringResource(R.string.action_shuffle), Modifier.weight(1f), icon = Ic.shuffle) { vm.player.playCatalog(items.shuffled()) }
                    }
                    Spacer(Modifier.size(12.dp))
                }
            }
            itemsIndexed(items, key = { i, it -> "$i:${it.id}" }) { i, it ->
                CatalogRow(it, it.id == cur, ui.isPlaying, { vm.player.playCatalog(items, i) }, { onItemMore(it) })
            }
        }
    }
}
