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
import androidx.compose.foundation.layout.height
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.navamusic.app.R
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

// Home: the Nava songs only (the songs the owner publishes): today's mix,
// the most played ones on this phone and the newest ones, then the owner's
// own shelves. Songs on the phone are in the library. Everything here comes
// from the cached catalog, so it shows offline and at once.
@Composable
fun HomeScreen(vm: MainViewModel, onMore: (Song) -> Unit, onGrant: () -> Unit, onItemMore: (com.navamusic.app.catalog.CatalogItem) -> Unit) {
    val state by com.navamusic.app.Nava.catalog.flow.collectAsState()
    val cfg by com.navamusic.app.Nava.remote.flow.collectAsState()
    val dismissed by com.navamusic.app.Nava.remote.dismissed.collectAsState()
    val plays by com.navamusic.app.Nava.catalogPlays.flow.collectAsState()
    val ui by vm.player.flow.collectAsState()
    val tracker = rememberEnterTracker()
    LaunchedEffect(Unit) { com.navamusic.app.Nava.catalog.refresh() }
    val currentCat = com.navamusic.app.playback.MediaItems.catalogId(ui.current)
    val list = rememberLazyListState()
    val title = stringResource(R.string.nav_home)
    val c = state.catalog
    val items = c?.items.orEmpty()
    val day = remember { com.navamusic.app.catalog.NavaHome.today() }
    val mix = remember(items, day) { com.navamusic.app.catalog.CatalogMixes.daily(items, day) }
    val most = remember(items, plays) { com.navamusic.app.catalog.NavaHome.mostPlayed(items, plays) }
    val added = remember(items) { com.navamusic.app.catalog.NavaHome.recentlyAdded(items) }
    val moods = rememberMoodGroups(vm)
    val tagMixes = rememberTagMixes()
    // Covers of the Home sections, read as soon as the catalog is here (from
    // disk, or the mirrors), so the tiles have them when they scroll in.
    val density = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(c, mix, added) {
        if (c == null) return@LaunchedEffect
        val tile = with(density) { 150.dp.roundToPx() }
        val row = with(density) { 50.dp.roundToPx() }
        com.navamusic.app.art.Artwork.prefetchCatalog(mix.take(8) + added.take(8), tile, tag = "home")
        com.navamusic.app.art.Artwork.prefetchCatalog(most.take(8), row, tag = "homeRows")
    }

    TabPage(title, list) { collapse ->
    CatalogPull(vm, state) {
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
        item(key = "head") {
            LargeTitle(title, subtitle = greeting(), collapse = collapse) {
                GlassCircle(Ic.settings, stringResource(R.string.settings_title)) { vm.nav.push(Screen.SettingsScreen) }
            }
        }
        remoteHomeCards(vm, cfg, dismissed)
        when {
            cfg.maintenance.enabled -> item(key = "maint") { MaintenanceCard(cfg.maintenance.message) }
            c == null && state.loading -> item(key = "load") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.nava_loading), color = muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
            c == null -> item(key = "fail") {
                NoteCard(Ic.offline, stringResource(R.string.nava_offline_title), stringResource(R.string.nava_offline_body), stringResource(R.string.action_retry)) { com.navamusic.app.Nava.catalog.refresh(force = true) }
            }
            items.isEmpty() -> item(key = "empty") {
                NoteCard(Ic.note, stringResource(R.string.nava_empty_title), stringResource(R.string.nava_empty_body), null, null)
            }
            else -> {
                if (state.offline) item(key = "off") {
                    NoteCard(Ic.offline, stringResource(R.string.nava_cached), null, stringResource(R.string.action_retry)) { com.navamusic.app.Nava.catalog.refresh(force = true) }
                }

                // The sections in the owner's order (remote config); the
                // ones turned off are left out.
                for (sec in cfg.visibleHome()) when (sec) {
                    "featured" -> featuredSection(vm, c, onItemMore)
                    "pinned" -> pinnedSection(vm, c, onItemMore)
                    "mix" -> {
                        mix.firstOrNull()?.let { first ->
                            item(key = "mixCard") {
                                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp).enterAnim(tracker, "mixCard", 1)) {
                                    TopPickCard(
                                        stringResource(R.string.home_daily_mix_sub), stringResource(R.string.home_daily_mix),
                                        mix.take(3).joinToString("، ") { it.artist },
                                        catalogArt(first), Brand.Accent,
                                        onClick = { vm.player.playCatalog(mix, 0) }, onPlay = { vm.player.playCatalog(mix, 0) },
                                        modifier = Modifier.fillMaxWidth(), width = 360.dp,
                                    )
                                }
                            }
                            item(key = "mixRow") {
                                LazyRow(Modifier.enterAnim(tracker, "mixRow", 2), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    itemsIndexed(mix, key = { _, it -> "m-" + it.id }) { i, it ->
                                        AlbumTile(catalogArt(it), it.title, it.artist, { vm.player.playCatalog(mix, i) }, Modifier.width(150.dp), 150.dp, onLongClick = { onItemMore(it) })
                                    }
                                }
                            }
                        }
                    }
                    "most" -> {
                        if (most.isNotEmpty()) {
                            item(key = "mostH") { SectionHeader(stringResource(R.string.home_most_played), Modifier.enterAnim(tracker, "mostH", 3)) }
                            itemsIndexed(most, key = { _, it -> "p-" + it.id }) { i, it ->
                                CatalogRow(it, it.id == currentCat, ui.isPlaying, { vm.player.playCatalog(most, i) }, { onItemMore(it) }, index = i)
                            }
                        }
                    }
                    "added" -> {
                        if (added.isNotEmpty()) {
                            item(key = "addedH") { SectionHeader(stringResource(R.string.home_recently_added), Modifier.enterAnim(tracker, "addedH", 5), stringResource(R.string.home_more)) { vm.nav.switchTab(Screen.New) } }
                            item(key = "added") {
                                LazyRow(Modifier.enterAnim(tracker, "added", 6), contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    itemsIndexed(added, key = { _, it -> "a-" + it.id }) { i, it ->
                                        AlbumTile(catalogArt(it), it.title, it.artist, { vm.player.playCatalog(added, i) }, Modifier.width(150.dp), 150.dp, onLongClick = { onItemMore(it) })
                                    }
                                }
                            }
                        }
                    }
                    "shelves" -> catalogOwnerSections(vm, c, currentCat, ui.isPlaying, onItemMore)
                }
                if (moods.isNotEmpty()) item(key = "moods") { MoodShelf(vm, moods) }
                if (tagMixes.isNotEmpty()) item(key = "tagMixes") { TagMixShelf(vm, tagMixes) }
            }
        }
        item(key = "pad") { Spacer(Modifier.size(24.dp)) }
    }
    }
    }
}

// "New": the Nava songs only (what the app itself offers), newest first.
// Songs on the phone stay in the library.
@Composable
fun NewScreen(vm: MainViewModel, onItemMore: (com.navamusic.app.catalog.CatalogItem) -> Unit) {
    val state by com.navamusic.app.Nava.catalog.flow.collectAsState()
    val ui by vm.player.flow.collectAsState()
    LaunchedEffect(Unit) { com.navamusic.app.Nava.catalog.refresh() }
    val currentCat = com.navamusic.app.playback.MediaItems.catalogId(ui.current)
    val list = rememberLazyListState()
    val title = stringResource(R.string.new_title)
    val c = state.catalog
    val fresh = remember(c) { c?.items.orEmpty().asReversed() }
    val pagedFresh = remember(fresh) { com.navamusic.app.data.ListPagingSource.pager(fresh) }.collectAsLazyPagingItems()
    // Covers of the rows on screen and the next ones, read ahead.
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 50.dp.roundToPx() }
    LaunchedEffect(list, fresh) {
        androidx.compose.runtime.snapshotFlow { list.firstVisibleItemIndex }
            .collect { first ->
                val from = (first - 3).coerceIn(0, fresh.size)
                com.navamusic.app.art.Artwork.prefetchCatalog(fresh.subList(from, (from + 20).coerceAtMost(fresh.size)), rowPx, tag = "new")
            }
    }
    TabPage(title, list) { collapse ->
        CatalogPull(vm, state) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
            item(key = "head") { LargeTitle(title, collapse = collapse) }
            when {
                com.navamusic.app.Nava.config.maintenance.enabled -> item(key = "maint") { MaintenanceCard(com.navamusic.app.Nava.config.maintenance.message) }
                c == null && state.loading -> item(key = "load") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.nava_loading), color = muted, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                c == null -> item(key = "fail") {
                    NoteCard(Ic.offline, stringResource(R.string.nava_offline_title), stringResource(R.string.nava_offline_body), stringResource(R.string.action_retry)) { com.navamusic.app.Nava.catalog.refresh(force = true) }
                }
                fresh.isEmpty() -> item(key = "empty") {
                    NoteCard(Ic.note, stringResource(R.string.nava_empty_title), stringResource(R.string.nava_empty_body), null, null)
                }
                else -> {
                    if (state.offline) item(key = "off") {
                        NoteCard(Ic.offline, stringResource(R.string.nava_cached), null, stringResource(R.string.action_retry)) { com.navamusic.app.Nava.catalog.refresh(force = true) }
                    }
                    fresh.firstOrNull()?.let { top ->
                        item(key = "hero") {
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                                TopPickCard(
                                    stringResource(R.string.nava_new), top.title, top.artist, catalogArt(top), Brand.Accent,
                                    onClick = { vm.player.playCatalog(fresh, 0) }, onPlay = { vm.player.playCatalog(fresh, 0) },
                                    modifier = Modifier.fillMaxWidth(), width = 360.dp,
                                )
                            }
                        }
                    }
                    item(key = "songsH") { SectionHeader(stringResource(R.string.new_songs)) }
                    // Paged: the catalog can hold thousands of songs.
                    items(pagedFresh.itemCount, key = pagedFresh.itemKey { "n-" + it.id }) { i ->
                        val it = pagedFresh[i]
                        if (it == null) Spacer(Modifier.fillMaxWidth().height(62.dp))
                        else CatalogRow(it, it.id == currentCat, ui.isPlaying, { vm.player.playCatalog(fresh, i) }, { onItemMore(it) })
                    }
                }
            }
        }
    }
    }
}

// Pull down to check for new songs: the same spinner as Settings, then a
// short note with what was found.
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun CatalogPull(vm: MainViewModel, ui: com.navamusic.app.catalog.CatalogUi, content: @Composable () -> Unit) {
    var pulled by remember { androidx.compose.runtime.mutableStateOf(false) }
    val res = androidx.compose.ui.platform.LocalResources.current
    LaunchedEffect(ui.loading) {
        if (pulled && !ui.loading) {
            pulled = false
            when (ui.result) {
                com.navamusic.app.catalog.RefreshResult.UPDATED -> vm.toast(res.getString(R.string.catalog_updated))
                com.navamusic.app.catalog.RefreshResult.UP_TO_DATE -> vm.toast(res.getString(R.string.catalog_up_to_date))
                com.navamusic.app.catalog.RefreshResult.OFFLINE -> vm.toast(res.getString(R.string.catalog_no_connection))
                else -> {}
            }
        }
    }
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = pulled && ui.loading,
        onRefresh = {
            pulled = true
            com.navamusic.app.Nava.catalog.refresh(force = true)
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        content()
    }
}
