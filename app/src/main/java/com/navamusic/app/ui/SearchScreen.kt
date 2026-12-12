package com.navamusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.pluralStringResource
import com.navamusic.app.catalog.CatalogSearch
import com.navamusic.app.catalog.RecentSearches
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
fun SearchScreen(vm: MainViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    val ui by vm.player.flow.collectAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    val res = androidx.compose.ui.platform.LocalResources.current
    val catalogUi by com.navamusic.app.Nava.catalog.flow.collectAsState()
    val recent by RecentSearches.flow.collectAsState()
    // Only Aviko Beat catalog songs, matched off the main thread (the
    // catalog can hold thousands). No phone songs, no other source. A short
    // pause while typing (debounce) keeps it light on slower phones; the
    // index of the catalog is built once and reused.
    val found by produceState(CatalogSearch.EMPTY to "", query, catalogUi.catalog) {
        val cat = catalogUi.catalog
        if (cat == null || query.isBlank()) { value = CatalogSearch.EMPTY to query; return@produceState }
        delay(SEARCH_DEBOUNCE_MS)
        value = withContext(Dispatchers.Default) { CatalogSearch.find(query, cat) } to query
    }
    val (result, forQuery) = found
    val saveRecent = { if (query.isNotBlank()) RecentSearches.add(query) }

    val list = rememberLazyListState()
    val pageTitle = stringResource(R.string.nav_search)
    TabPage(pageTitle, list) { collapse ->
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
        item(key = "field") {
            Column {
                LargeTitle(pageTitle, collapse = collapse)
                SearchField(query, { query = it }, stringResource(R.string.search_hint), Modifier.padding(horizontal = 16.dp),
                    keyboardActions = KeyboardActions(onSearch = { saveRecent(); keyboard?.hide() }))
            }
        }
        if (query.isBlank()) {
            if (recent.isNotEmpty()) {
                item(key = "recent-head") {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.search_recent), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { RecentSearches.clear() }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.search_recent_clear))
                        }
                    }
                }
                items(recent, key = { "r$it" }) { r ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { query = r }.padding(start = 20.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        NIcon(Ic.history, null, tint = muted, size = 20.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(r, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2)
                        IconBtn(Ic.close, stringResource(R.string.search_recent_remove), tint = muted, size = 20.dp) { RecentSearches.remove(r) }
                    }
                }
            } else {
                item(key = "empty") { EmptyState(Ic.search, stringResource(R.string.search_empty_title), stringResource(R.string.search_empty_body)) }
            }
            return@LazyColumn
        }
        // Nothing is said until the search for this text has run.
        if (forQuery == query && result.isEmpty) {
            item(key = "none") { EmptyState(Ic.search, stringResource(R.string.search_no_results, query.trim()), stringResource(R.string.search_no_results_body)) }
        }
        if (result.artists.isNotEmpty()) {
            item(key = "artists-head") { SectionHeader(stringResource(R.string.search_artists)) }
            items(result.artists, key = { "a" + it.name }) { a ->
                ArtistResultRow(a) {
                    saveRecent()
                    if (com.navamusic.app.Nava.config.flag("artistPages")) vm.nav.push(Screen.CatalogArtist(a.name))
                    else vm.player.playCatalog(a.songs)
                }
            }
        }
        if (result.songs.isNotEmpty() && result.artists.isNotEmpty()) {
            item(key = "songs-head") { SectionHeader(stringResource(R.string.search_songs)) }
        }
        val songs = result.songs.map { it.item }
        itemsIndexed(result.songs, key = { _, h -> "c${h.item.id}" }) { i, h ->
            val c = h.item
            CatalogRow(
                c, c.id == MediaItems.catalogId(ui.current), ui.isPlaying,
                { saveRecent(); vm.player.playCatalog(songs, i) },
                { vm.player.queueCatalog(listOf(c), next = true); vm.toast(res.getString(R.string.queue_next)) },
                titleMarks = h.titleMarks, artistMarks = h.artistMarks,
            )
        }
    }
    }
}

private const val SEARCH_DEBOUNCE_MS = 150L

@Composable
private fun ArtistResultRow(a: CatalogSearch.ArtistHit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val first = a.songs.firstOrNull()
        Cover(first?.let { catalogArt(it) } ?: ArtModel.OfName(a.name, ""), Modifier.size(52.dp), CircleShape, 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            FitText(highlighted(a.name, a.marks, MaterialTheme.colorScheme.primary), style = MaterialTheme.typography.titleSmall, maxLines = 2)
            Text(pluralStringResource(R.plurals.count_songs, a.songs.size, num(a.songs.size)), style = MaterialTheme.typography.bodySmall, color = muted)
        }
        NIcon(Ic.chevron, null, tint = muted)
    }
}
