package com.navamusic.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.navamusic.app.Nava
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import com.navamusic.app.R
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import com.navamusic.app.playback.MediaItems

enum class LibTab { SONGS, ALBUMS, ARTISTS, DOWNLOADS, PLAYLISTS }

@Composable
fun libTabLabel(t: LibTab): String = stringResource(
    when (t) {
        LibTab.SONGS -> R.string.lib_songs
        LibTab.ALBUMS -> R.string.lib_albums
        LibTab.ARTISTS -> R.string.lib_artists
        LibTab.DOWNLOADS -> R.string.lib_downloads
        LibTab.PLAYLISTS -> R.string.lib_playlists
    },
)

// The library: a short list of what it holds, then the newest albums.
@Composable
fun LibraryScreen(vm: MainViewModel, onMore: (Song) -> Unit, onGrant: () -> Unit) {
    val lib by vm.library.collectAsState()
    val list = rememberLazyListState()
    val title = stringResource(R.string.nav_library)
    val added = remember(lib.albums) { recentlyAdded(lib.albums).take(12).chunked(2) }
    val moods = rememberMoodGroups(vm)
    TabPage(title, list) { collapse ->
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
            item(key = "head") { LargeTitle(title, collapse = collapse) }
            item(key = "rows") {
                Column(Modifier.padding(top = 4.dp)) {
                    LibRow(Ic.playlistPlay, libTabLabel(LibTab.PLAYLISTS)) { vm.nav.push(Screen.LibSection(LibTab.PLAYLISTS)) }
                    LibRow(Ic.person, libTabLabel(LibTab.ARTISTS)) { vm.nav.push(Screen.LibSection(LibTab.ARTISTS)) }
                    LibRow(Ic.album, libTabLabel(LibTab.ALBUMS)) { vm.nav.push(Screen.LibSection(LibTab.ALBUMS)) }
                    LibRow(Ic.note, libTabLabel(LibTab.SONGS)) { vm.nav.push(Screen.LibSection(LibTab.SONGS)) }
                    LibRow(Ic.heart, stringResource(R.string.lib_favorites)) { vm.nav.push(Screen.Smart(SmartKind.FAVORITES)) }
                    LibRow(Ic.download, libTabLabel(LibTab.DOWNLOADS), last = true) { vm.nav.push(Screen.LibSection(LibTab.DOWNLOADS)) }
                }
            }
            if (moods.isNotEmpty()) item(key = "moods") { MoodShelf(vm, moods) }
            if (!lib.hasPermission && !lib.loading) {
                item(key = "perm") {
                    EmptyState(Ic.lock, stringResource(R.string.perm_denied_title), stringResource(R.string.perm_denied_body), action = stringResource(R.string.action_grant), onAction = onGrant)
                }
            } else if (added.isNotEmpty()) {
                item(key = "addedH") { SectionHeader(stringResource(R.string.lib_recently_added)) }
                itemsIndexed(added, key = { _, r -> "r" + r.first().id }) { _, row ->
                    AlbumGridRow(row) { vm.nav.push(Screen.AlbumDetail(it.id)) }
                }
            }
        }
    }
}

@Composable
private fun LibRow(icon: Int, label: String, last: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(start = 20.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NIcon(icon, null, tint = MaterialTheme.colorScheme.primary, size = 26.dp)
        Spacer(Modifier.width(16.dp))
        Box(Modifier.weight(1f).heightIn(min = 52.dp), contentAlignment = Alignment.CenterStart) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp()))
                NIcon(Ic.chevron, null, tint = muted, size = 22.dp)
            }
            if (!last) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(0.5.dp).background(LocalExtra.current.hairline))
        }
    }
}

// One part of the library (songs, albums, ...) on its own page.
@Composable
fun LibrarySectionScreen(vm: MainViewModel, tab: LibTab, onMore: (Song) -> Unit, onGrant: () -> Unit, onItemMore: (com.navamusic.app.catalog.CatalogItem) -> Unit = {}) {
    val lib by vm.library.collectAsState()
    // Saved sort (DataStore); null only for the moment before the file was read.
    val savedSorts by Nava.listSorts.flow.collectAsState()
    val sort = savedSorts?.let { com.navamusic.app.data.ListSorts.songSort(it) }
    var sortMenu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        TopBar(libTabLabel(tab), { vm.nav.back() }, Modifier.statusBarsPadding()) {
            if (tab == LibTab.SONGS) Box {
                GlassCircle(Ic.sort, stringResource(R.string.sort_label), tint = MaterialTheme.colorScheme.primary) { sortMenu = true }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    listOf(
                        LibraryGrouping.SongSort.TITLE to R.string.sort_title,
                        LibraryGrouping.SongSort.ARTIST to R.string.sort_artist,
                        LibraryGrouping.SongSort.ALBUM to R.string.sort_album,
                        LibraryGrouping.SongSort.DATE_ADDED to R.string.sort_date,
                        LibraryGrouping.SongSort.DURATION to R.string.sort_duration,
                    ).forEach { (s, label) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = { Nava.listSorts.set(com.navamusic.app.data.ListSorts.PHONE_SONGS, s.name); sortMenu = false },
                            leadingIcon = { if (s == sort) NIcon(Ic.check, null, size = 20.dp) else Spacer(Modifier.size(20.dp)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }
        }
        if (!lib.hasPermission && !lib.loading && tab != LibTab.PLAYLISTS && tab != LibTab.DOWNLOADS) {
            EmptyState(Ic.lock, stringResource(R.string.perm_denied_title), stringResource(R.string.perm_denied_body), action = stringResource(R.string.action_grant), onAction = onGrant)
            return@Column
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                LibTab.SONGS -> if (sort != null) SongsTab(vm, lib.songs, sort, onMore)
                LibTab.ALBUMS -> AlbumsTab(vm, lib.albums)
                LibTab.ARTISTS -> ArtistsTab(vm, lib.artists)
                LibTab.DOWNLOADS -> DownloadsTab(vm, onItemMore)
                LibTab.PLAYLISTS -> PlaylistsTab(vm)
            }
        }
    }
}

@Composable
private fun SongsTab(vm: MainViewModel, songs: List<Song>, sort: LibraryGrouping.SongSort, onMore: (Song) -> Unit) {
    val ui by vm.player.flow.collectAsState()
    val sorted = remember(songs, sort) { LibraryGrouping.sortSongs(songs, sort) }
    val paged = remember(sorted) { com.navamusic.app.data.ListPagingSource.pager(sorted) }.collectAsLazyPagingItems()
    val currentId = MediaItems.songId(ui.current)
    val tracker = rememberEnterTracker()
    if (songs.isEmpty()) {
        EmptyState(Ic.note, stringResource(R.string.empty_library_title), stringResource(R.string.empty_library_body))
        return
    }
    val listState = rememberLazyListState()
    // Covers of the next rows are read from disk before they scroll in.
    androidx.compose.runtime.LaunchedEffect(listState, sorted) {
        androidx.compose.runtime.snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collectLatest { last ->
                val from = last.coerceIn(0, sorted.size)
                com.navamusic.app.art.Artwork.prefetch(sorted.subList(from, (from + 12).coerceAtMost(sorted.size)), 150)
            }
    }
    LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = ScreenBottomPadding) {
        item(key = "play") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                GradientButton(stringResource(R.string.action_play), Modifier.weight(1f), icon = Ic.play) { vm.player.playSongs(sorted) }
                SoftButton(stringResource(R.string.action_shuffle), Modifier.weight(1f), icon = Ic.shuffle) { vm.player.playSongs(sorted, shuffle = true) }
            }
            Text(pluralStringResource(R.plurals.count_songs, sorted.size, num(sorted.size)), Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = muted)
        }
        // Paged: only the rows around the screen are handed to the list.
        items(paged.itemCount, key = paged.itemKey { it.id }) { i ->
            val s = paged[i]
            if (s == null) Spacer(Modifier.fillMaxWidth().height(62.dp))
            else SongRow(s, s.id == currentId, ui.isPlaying, { vm.player.playSongs(sorted, i) }, { onMore(s) }, Modifier.enterAnim(tracker, s.id, i))
        }
    }
}

@Composable
private fun AlbumsTab(vm: MainViewModel, albums: List<com.navamusic.app.data.Album>) {
    val tracker = rememberEnterTracker()
    if (albums.isEmpty()) {
        EmptyState(Ic.album, stringResource(R.string.empty_library_title), null)
        return
    }
    val gridState = rememberLazyGridState()
    val tilePx = with(androidx.compose.ui.platform.LocalDensity.current) { 180.dp.roundToPx() }
    // Covers of the next rows of tiles are read from disk before they scroll in.
    androidx.compose.runtime.LaunchedEffect(gridState, albums) {
        androidx.compose.runtime.snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collectLatest { last ->
                val from = (last + 1).coerceIn(0, albums.size)
                com.navamusic.app.art.Artwork.prefetch(albums.subList(from, (from + 8).coerceAtMost(albums.size)).map { it.songs.first() }, tilePx)
            }
    }
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), gridState,
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 180.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(albums, key = { _, a -> a.id }) { i, a ->
            AlbumTile(ArtModel.OfSong(a.songs.first()), albumName(a.title), artistName(a.artist), { vm.nav.push(Screen.AlbumDetail(a.id)) }, Modifier.enterAnim(tracker, a.id, i), 180.dp)
        }
    }
}

@Composable
private fun ArtistsTab(vm: MainViewModel, artists: List<com.navamusic.app.data.Artist>) {
    val tracker = rememberEnterTracker()
    val listState = rememberLazyListState()
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 52.dp.roundToPx() }
    androidx.compose.runtime.LaunchedEffect(listState, artists) {
        androidx.compose.runtime.snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collectLatest { last ->
                val from = (last + 1).coerceIn(0, artists.size)
                com.navamusic.app.art.Artwork.prefetch(artists.subList(from, (from + 12).coerceAtMost(artists.size)).mapNotNull { it.songs.firstOrNull() }, rowPx)
            }
    }
    LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = ScreenBottomPadding) {
        itemsIndexed(artists, key = { _, a -> a.name }) { i, a ->
            Box(Modifier.enterAnim(tracker, a.name, i)) {
                ArtistRow(
                    a.name, a.songs.firstOrNull(),
                    pluralStringResource(R.plurals.count_songs, a.songs.size, num(a.songs.size)) + " · " + pluralStringResource(R.plurals.count_albums, a.albumCount, num(a.albumCount)),
                ) { vm.nav.push(Screen.ArtistDetail(a.name)) }
            }
        }
    }
}

// Songs downloaded from the app's catalog, newest first; they play from
// the phone without the network.
@Composable
private fun DownloadsTab(vm: MainViewModel, onItemMore: (com.navamusic.app.catalog.CatalogItem) -> Unit) {
    val ui by vm.player.flow.collectAsState()
    val downloads by com.navamusic.app.Nava.downloads.list.collectAsState()
    val catalog by com.navamusic.app.Nava.catalog.flow.collectAsState()
    // Names downloads made before their details were kept with them.
    androidx.compose.runtime.LaunchedEffect(catalog.catalog) {
        catalog.catalog?.let { com.navamusic.app.Nava.downloads.learn(it.items) }
    }
    val items = remember(downloads) { downloads.map { it.item } }
    val tracker = rememberEnterTracker()
    if (items.isEmpty()) {
        EmptyState(Ic.download, stringResource(R.string.empty_downloads_title), stringResource(R.string.empty_downloads_body))
        return
    }
    val currentId = MediaItems.catalogId(ui.current)
    var removeAsk by remember { mutableStateOf<com.navamusic.app.catalog.CatalogItem?>(null) }
    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = ScreenBottomPadding) {
        item(key = "play") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                GradientButton(stringResource(R.string.action_play), Modifier.weight(1f), icon = Ic.play) { vm.player.playCatalog(items) }
                SoftButton(stringResource(R.string.action_shuffle), Modifier.weight(1f), icon = Ic.shuffle) { vm.player.playCatalog(items.shuffled()) }
            }
            Text(pluralStringResource(R.plurals.count_songs, items.size, num(items.size)), Modifier.padding(horizontal = 20.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, color = muted)
        }
        itemsIndexed(items, key = { _, it -> it.id }) { i, it ->
            Row(Modifier.fillMaxWidth().enterAnim(tracker, it.id, i), verticalAlignment = Alignment.CenterVertically) {
                CatalogRow(it, it.id == currentId, ui.isPlaying, { vm.player.playCatalog(items, i) }, { onItemMore(it) }, Modifier.weight(1f))
                IconBtn(Ic.delete, stringResource(R.string.nava_remove_download), tint = muted, size = 22.dp) { removeAsk = it }
                Spacer(Modifier.width(4.dp))
            }
        }
    }
    removeAsk?.let { item ->
        ConfirmDialog(stringResource(R.string.nava_remove_download) + "?", stringResource(R.string.action_delete), { removeAsk = null }) {
            removeAsk = null
            com.navamusic.app.Nava.downloads.remove(item.id)
        }
    }
}

private fun Int.sp() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)

@Composable
private fun PlaylistsTab(vm: MainViewModel) {
    val playlists by vm.playlists.collectAsState()
    val favs by vm.favorites.collectAsState()
    val catFavs by vm.catalogFavorites.collectAsState()
    val recent by vm.recent.collectAsState()
    val most by vm.mostPlayed.collectAsState()
    var naming by remember { mutableStateOf(false) }
    val tracker = rememberEnterTracker()
    LazyColumn(Modifier.fillMaxSize(), rememberLazyListState(), contentPadding = ScreenBottomPadding) {
        item(key = "smart") {
            Column(Modifier.enterAnim(tracker, "smart", 0)) {
                SmartRow(Ic.heartFilled, listOf(Brand.Pink, Brand.Violet), stringResource(R.string.lib_favorites), (favs.size + catFavs.size).let { n -> pluralStringResource(R.plurals.count_songs, n, num(n)) }) { vm.nav.push(Screen.Smart(SmartKind.FAVORITES)) }
                SmartRow(Ic.history, listOf(Color(0xFF3A86FF), Color(0xFF06D6A0)), stringResource(R.string.lib_recent), pluralStringResource(R.plurals.count_songs, recent.size, num(recent.size))) { vm.nav.push(Screen.Smart(SmartKind.RECENT)) }
                SmartRow(Ic.trending, listOf(Color(0xFFFF8A3D), Color(0xFFE0336A)), stringResource(R.string.lib_most_played), pluralStringResource(R.plurals.count_songs, most.size, num(most.size))) { vm.nav.push(Screen.Smart(SmartKind.MOST_PLAYED)) }
                SmartRow(Ic.add, listOf(Color(0xFF2B2840), Color(0xFF2B2840)), stringResource(R.string.playlist_new), null) { naming = true }
            }
        }
        if (playlists.isEmpty()) item(key = "none") {
            Text(stringResource(R.string.empty_playlists), Modifier.padding(24.dp), color = muted, style = MaterialTheme.typography.bodyMedium)
        }
        itemsIndexed(playlists, key = { _, p -> p.id }) { i, p ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 68.dp).enterAnim(tracker, p.id, i + 1).clickable { vm.nav.push(Screen.PlaylistDetail(p.id)) }.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val first = vm.songById(p.firstSongId)
                Cover(first?.let { ArtModel.OfSong(it) } ?: ArtModel.OfName("", p.name), Modifier.size(52.dp), RoundedCornerShape(12.dp), 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    FitText(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                    Text(pluralStringResource(R.plurals.count_songs, p.count, num(p.count)), style = MaterialTheme.typography.bodySmall, color = muted)
                }
                NIcon(Ic.chevron, null, tint = muted)
                Spacer(Modifier.width(8.dp))
            }
        }
    }
    if (naming) NameDialog(stringResource(R.string.playlist_new), "", { naming = false }) { name ->
        naming = false
        vm.createPlaylist(name) { id -> vm.nav.push(Screen.PlaylistDetail(id)) }
    }
}

@Composable
private fun SmartRow(icon: Int, colors: List<Color>, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(colors)), contentAlignment = Alignment.Center) {
            NIcon(icon, null, tint = Color.White)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            FitText(title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}
