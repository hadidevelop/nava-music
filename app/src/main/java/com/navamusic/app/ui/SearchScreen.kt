package com.navamusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.navamusic.app.R
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import com.navamusic.app.playback.MediaItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun SearchField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    keyboardOptions: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    onClear: () -> Unit = { onChange("") },
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(LocalExtra.current.cardStrong).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NIcon(Ic.search, null, tint = muted)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
            if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = muted, maxLines = 2)
            BasicTextField(
                value, onChange, Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                singleLine = true,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
            )
        }
        if (value.isNotEmpty()) IconBtn(Ic.close, stringResource(R.string.action_clear), tint = muted, onClick = onClear)
    }
}

@Composable
fun SearchScreen(vm: MainViewModel, onMore: (Song) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val ui by vm.player.flow.collectAsState()
    val lib by vm.library.collectAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val catalogUi by com.navamusic.app.Nava.catalog.flow.collectAsState()
    val result by produceState(LibraryGrouping.SearchResult(emptyList(), emptyList(), emptyList()), query, lib) {
        delay(120)
        value = withContext(Dispatchers.Default) { LibraryGrouping.search(query, lib.songs, lib.albums, lib.artists) }
    }
    // Nava songs, matched off the main thread (the catalog can hold thousands).
    val catHits by produceState(emptyList<com.navamusic.app.catalog.CatalogItem>(), query, catalogUi.catalog) {
        val cat = catalogUi.catalog
        if (cat == null || query.isBlank()) { value = emptyList(); return@produceState }
        delay(120)
        value = withContext(Dispatchers.Default) {
            val m = LibraryGrouping.Matcher(query)
            cat.items.filter { m.matches(it.title, it.artist, it.album) }.sortedBy { m.rank(it.title, it.artist, it.album) }.take(20)
        }
    }
    val currentId = MediaItems.songId(ui.current)
    val tracker = rememberEnterTracker()

    val list = rememberLazyListState()
    val pageTitle = stringResource(R.string.nav_search)
    TabPage(pageTitle, list) { collapse ->
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
        item(key = "field") {
            androidx.compose.foundation.layout.Column {
                LargeTitle(pageTitle, collapse = collapse)
                SearchField(query, { query = it }, stringResource(R.string.search_hint), Modifier.padding(horizontal = 16.dp),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }))
            }
        }
        if (query.isBlank()) {
            item(key = "empty") { EmptyState(Ic.search, stringResource(R.string.search_empty_title), stringResource(R.string.search_empty_body)) }
            return@LazyColumn
        }
        if (result.isEmpty && catHits.isEmpty()) {
            item(key = "none") { EmptyState(Ic.search, stringResource(R.string.search_no_results, query), null) }
        }
        if (result.artists.isNotEmpty()) {
            item(key = "arH") { SectionHeader(stringResource(R.string.search_artists)) }
            item(key = "ar") {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(result.artists, key = { it.name }) { a ->
                        SquareCard(a.songs.firstOrNull()?.let { ArtModel.OfSong(it) } ?: ArtModel.OfName(a.name, a.name), artistName(a.name), null,
                            { vm.nav.push(Screen.ArtistDetail(a.name)) }, size = 112.dp, circle = true)
                    }
                }
            }
        }
        if (catHits.isNotEmpty()) {
            item(key = "catH") { SectionHeader(stringResource(R.string.nava_songs)) }
            itemsIndexed(catHits, key = { _, c -> "c${c.id}" }) { i, c ->
                CatalogRow(c, c.id == MediaItems.catalogId(ui.current), ui.isPlaying, { vm.player.playCatalog(catHits, i) }, { vm.player.queueCatalog(listOf(c), next = true); vm.toast(res.getString(R.string.queue_next)) })
            }
        }
        if (result.songs.isNotEmpty()) {
            item(key = "sH") { SectionHeader(stringResource(R.string.search_songs)) }
            itemsIndexed(result.songs, key = { _, s -> "s${s.id}" }) { i, s ->
                SongRow(s, s.id == currentId, ui.isPlaying, { vm.player.playSongs(result.songs, i) }, { onMore(s) }, Modifier.enterAnim(tracker, "s${s.id}$query", i))
            }
        }
        if (result.albums.isNotEmpty()) {
            item(key = "alH") { SectionHeader(stringResource(R.string.search_albums)) }
            item(key = "al") {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(result.albums, key = { it.id }) { a ->
                        SquareCard(ArtModel.OfSong(a.songs.first()), albumName(a.title), artistName(a.artist), { vm.nav.push(Screen.AlbumDetail(a.id)) }, size = 128.dp)
                    }
                }
            }
        }
    }
    }
}
