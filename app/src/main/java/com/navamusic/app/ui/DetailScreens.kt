package com.navamusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.hazeSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.navamusic.app.R
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import com.navamusic.app.playback.MediaItems

// A screen of songs under a big header (cover, title, play and shuffle).
// The header drifts and fades as the list scrolls; the bar shows the title
// once the header has gone.
@Composable
fun CollectionScreen(
    vm: MainViewModel,
    title: String,
    subtitle: String,
    meta: String,
    songs: List<Song>,
    onMore: (Song, Int) -> Unit,
    art: @Composable (Modifier) -> Unit,
    artShape: Shape = RoundedCornerShape(12.dp),
    showCovers: Boolean = true,
    trackNumbers: Boolean = false,
    onSubtitle: (() -> Unit)? = null,
    empty: String? = null,
    barActions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    extra: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = null,
) {
    val ui by vm.player.flow.collectAsState()
    val paged = remember(songs) { com.navamusic.app.data.ListPagingSource.pager(songs) }.collectAsLazyPagingItems()
    val list = rememberLazyListState()
    val tracker = rememberEnterTracker()
    val currentId = MediaItems.songId(ui.current)
    val density = androidx.compose.ui.platform.LocalDensity.current
    // The bar turns to glass as the title passes under it.
    val collapse by remember {
        derivedStateOf {
            if (list.firstVisibleItemIndex > 0) 1f
            else ((list.firstVisibleItemScrollOffset - with(density) { 300.dp.toPx() }) / with(density) { 48.dp.toPx() }).coerceIn(0f, 1f)
        }
    }
    val hz = remember { dev.chrisbanes.haze.HazeState() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().hazeSource(hz).backdropSource(LocalBackdrop.current), list, contentPadding = ScreenBottomPadding) {
            item(key = "header") {
                Column(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(top = 60.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(264.dp).shadow(28.dp, artShape, ambientColor = Color.Black.copy(alpha = 0.35f), spotColor = Color.Black.copy(alpha = 0.45f)),
                    ) { art(Modifier.size(264.dp)) }
                    Spacer(Modifier.height(20.dp))
                    FitText(title, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 3)
                    if (subtitle.isNotBlank()) FitText(
                        subtitle,
                        Modifier.padding(horizontal = 24.dp).then(if (onSubtitle != null) Modifier.clickable(onClick = onSubtitle) else Modifier),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, fontSize = 19.sp),
                        color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center, maxLines = 2,
                    )
                    if (meta.isNotBlank()) Text(meta, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    if (songs.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        SoftButton(stringResource(R.string.action_play), Modifier.weight(1f), icon = Ic.play) { vm.player.playSongs(songs) }
                        SoftButton(stringResource(R.string.action_shuffle), Modifier.weight(1f), icon = Ic.shuffle) { vm.player.playSongs(songs, shuffle = true) }
                    }
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().padding(start = 20.dp).height(0.5.dp).background(LocalExtra.current.hairline))
                }
            }
            extra?.invoke(this)
            if (songs.isEmpty() && empty != null) item(key = "empty") {
                Text(empty, Modifier.fillMaxWidth().padding(32.dp), color = muted, textAlign = TextAlign.Center)
            }
            // Paged: a folder or a smart list can hold thousands of songs.
            items(paged.itemCount, key = { i -> "$i:" + (paged.peek(i)?.id ?: "") }) { i ->
                val s = paged[i] ?: run { Spacer(Modifier.fillMaxWidth().height(62.dp)); return@items }
                SongRow(
                    s, s.id == currentId, ui.isPlaying,
                    onClick = { vm.player.playSongs(songs, i) },
                    onMore = { onMore(s, i) },
                    modifier = Modifier.enterAnim(tracker, "$i:${s.id}", i),
                    showCover = showCovers,
                    leading = if (trackNumbers) ({
                        Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
                            if (s.id == currentId) PlayingBars(ui.isPlaying)
                            else Text(if (s.trackInDisc > 0) num(s.trackInDisc) else num(i + 1), style = MaterialTheme.typography.labelLarge, color = muted)
                        }
                        Spacer(Modifier.width(8.dp))
                    }) else null,
                )
            }
        }
        GlassTopBar(title, { collapse }, hz, onBack = { vm.nav.back() }, actions = barActions)
    }
}

@Composable
fun AlbumScreen(vm: MainViewModel, id: Long, onMore: (Song) -> Unit) {
    val lib by vm.library.collectAsState()
    val album = lib.albums.firstOrNull { it.id == id } ?: return Missing(vm)
    CollectionScreen(
        vm, albumName(album.title), artistName(album.artist),
        listOfNotNull(album.year.takeIf { it > 0 }?.let { num(it) }, pluralStringResource(R.plurals.count_songs, album.songs.size, num(album.songs.size)), totalTime(album.durationMs)).joinToString(" · "),
        album.songs, { s, _ -> onMore(s) },
        art = { m -> album.songs.firstOrNull()?.let { Cover(ArtModel.OfSong(it), m, RoundedCornerShape(12.dp), 264.dp) } },
        showCovers = false, trackNumbers = true,
        onSubtitle = if (LibraryGrouping.isUnknown(album.artist)) null else ({ vm.nav.push(Screen.ArtistDetail(LibraryGrouping.primaryArtist(album.artist))) }),
    )
}

@Composable
fun ArtistScreen(vm: MainViewModel, name: String, onMore: (Song) -> Unit) {
    val lib by vm.library.collectAsState()
    val artist = lib.artists.firstOrNull { it.name == name } ?: return Missing(vm)
    val albums = remember(artist, lib.albums) { lib.albums.filter { a -> a.songs.any { s -> s in artist.songs } } }
    CollectionScreen(
        vm, artistName(artist.name), "",
        pluralStringResource(R.plurals.count_songs, artist.songs.size, num(artist.songs.size)) + " · " + pluralStringResource(R.plurals.count_albums, artist.albumCount, num(artist.albumCount)),
        artist.songs, { s, _ -> onMore(s) },
        art = { m -> Cover(artist.songs.firstOrNull()?.let { ArtModel.OfSong(it) } ?: ArtModel.OfName(name, name), m, CircleShape, 264.dp) },
        artShape = CircleShape,
        extra = if (albums.size > 1) ({
            item(key = "albums") {
                Column {
                    SectionHeader(stringResource(R.string.lib_albums))
                    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(albums, key = { _, a -> a.id }) { _, a ->
                            SquareCard(a.songs.first().let { ArtModel.OfSong(it) }, albumName(a.title), a.year.takeIf { it > 0 }?.let { num(it) }, { vm.nav.push(Screen.AlbumDetail(a.id)) })
                        }
                    }
                    SectionHeader(stringResource(R.string.lib_songs))
                }
            }
        }) else null,
    )
}

@Composable
fun PlaylistScreen(vm: MainViewModel, id: Long, onMore: (Song, Long, Int) -> Unit) {
    val playlists by vm.playlists.collectAsState()
    val p = playlists.firstOrNull { it.id == id } ?: return Missing(vm)
    val songs by remember(id) { vm.playlistSongs(id) }.collectAsState(emptyList())
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    CollectionScreen(
        vm, p.name, "", listOf(pluralStringResource(R.plurals.count_songs, songs.size, num(songs.size)), totalTime(songs.sumOf { it.durationMs })).joinToString(" · "),
        songs, { s, i -> onMore(s, id, i) },
        art = { m -> Box(m.background(LocalExtra.current.cardStrong, RoundedCornerShape(12.dp))) { Collage(songs, 264.dp, Modifier.graphicsLayer { clip = true; shape = RoundedCornerShape(12.dp) }) } },
        empty = stringResource(R.string.playlist_empty),
        barActions = {
            Box {
                IconBtn(Ic.more, stringResource(R.string.action_more)) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.action_rename)) }, { menu = false; rename = true }, leadingIcon = { NIcon(Ic.edit, null) })
                    DropdownMenuItem({ Text(stringResource(R.string.action_delete)) }, { menu = false; delete = true }, leadingIcon = { NIcon(Ic.delete, null) })
                }
            }
        },
    )
    if (rename) NameDialog(stringResource(R.string.action_rename), p.name, { rename = false }) { vm.renamePlaylist(id, it); rename = false }
    if (delete) ConfirmDialog(stringResource(R.string.playlist_delete_confirm, p.name), stringResource(R.string.action_delete), { delete = false }) {
        vm.deletePlaylist(id)
        vm.nav.back()
    }
}

@Composable
fun SmartScreen(vm: MainViewModel, kind: SmartKind, onMore: (Song) -> Unit, onCatalogMore: (com.navamusic.app.catalog.CatalogItem) -> Unit = {}) {
    val songs by when (kind) {
        SmartKind.FAVORITES -> vm.favorites
        SmartKind.RECENT -> vm.recent
        SmartKind.MOST_PLAYED -> vm.mostPlayed
    }.collectAsState()
    val (title, icon, colors, empty) = when (kind) {
        SmartKind.FAVORITES -> Quad(R.string.lib_favorites, Ic.heartFilled, listOf(Brand.Pink, Brand.Violet), R.string.empty_favorites)
        SmartKind.RECENT -> Quad(R.string.lib_recent, Ic.history, listOf(Color(0xFF3A86FF), Color(0xFF06D6A0)), R.string.empty_recent)
        SmartKind.MOST_PLAYED -> Quad(R.string.lib_most_played, Ic.trending, listOf(Color(0xFFFF8A3D), Color(0xFFE0336A)), R.string.empty_recent)
    }
    // Liked Aviko Beat songs sit above the liked phone songs (1.5.2).
    val catFavs by vm.catalogFavorites.collectAsState()
    val cats = if (kind == SmartKind.FAVORITES) catFavs else emptyList()
    val ui by vm.player.flow.collectAsState()
    val currentCat = MediaItems.catalogId(ui.current)
    val total = songs.size + cats.size
    val catExtra: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = if (cats.isEmpty()) null else {
        {
                if (songs.isEmpty()) item(key = "cat-play") {
                    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp)) {
                        SoftButton(stringResource(R.string.action_play), Modifier.weight(1f), icon = Ic.play) { vm.player.playCatalog(cats) }
                        SoftButton(stringResource(R.string.action_shuffle), Modifier.weight(1f), icon = Ic.shuffle) { vm.player.playCatalog(cats.shuffled()) }
                    }
                }
                itemsIndexed(cats, key = { _, c -> "fav-cat-" + c.id }) { i, c ->
                    CatalogRow(c, c.id == currentCat, ui.isPlaying, { vm.player.playCatalog(cats, i) }, { onCatalogMore(c) })
                }
        }
    }
    CollectionScreen(
        vm, stringResource(title), "", pluralStringResource(R.plurals.count_songs, total, num(total)),
        songs, { s, _ -> onMore(s) },
        art = { m ->
            Box(m.background(Brush.linearGradient(colors), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                NIcon(icon, null, tint = Color.White, size = 96.dp)
            }
        },
        empty = if (total == 0) stringResource(empty) else null,
        extra = catExtra,
    )
}

private data class Quad(val a: Int, val b: Int, val c: List<Color>, val d: Int)

@Composable
internal fun Missing(vm: MainViewModel) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("", { vm.nav.back() })
        EmptyState(Ic.note, stringResource(R.string.empty_folder), null)
    }
}

@Suppress("unused")
private fun keep(l: LazyListState) = l
