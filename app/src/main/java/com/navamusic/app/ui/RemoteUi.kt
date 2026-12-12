package com.navamusic.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.navamusic.app.BuildConfig
import com.navamusic.app.Nava
import com.navamusic.app.R
import com.navamusic.app.catalog.Catalog
import com.navamusic.app.catalog.CatalogItem
import com.navamusic.app.catalog.RemoteConfig
import com.navamusic.app.catalog.UpdateState
import com.navamusic.app.playback.MediaItems

// What the owner's remote config shows (catalog/app-config.json): the
// emergency stop, a forced or offered update, one-time popups, what's new,
// and on Home banners, announcements and the maintenance note.

@Composable
fun RemoteGate(vm: MainViewModel, content: @Composable () -> Unit) {
    val cfg by Nava.remote.flow.collectAsState()
    val dismissed by Nava.remote.dismissed.collectAsState()
    val code = BuildConfig.VERSION_CODE
    val ctx = LocalContext.current
    when {
        cfg.killSwitch.enabled -> FullNotice(Ic.lock, stringResource(R.string.stopped_title), cfg.killSwitch.message, null, null)
        cfg.updateState(code, BuildConfig.STORE) == UpdateState.FORCED -> FullNotice(
            Ic.download, stringResource(R.string.update_required_title),
            cfg.update.notes.ifBlank { stringResource(R.string.update_required_body) },
            stringResource(R.string.action_update),
        ) { openUpdate(ctx, cfg) }
        else -> {
            content()
            RemoteDialogs(vm, cfg, dismissed)
        }
    }
}

// At most one dialog at a time: the offered update, then a popup, then
// what's new after an update. Each is shown once on this phone.
@Composable
private fun RemoteDialogs(vm: MainViewModel, cfg: RemoteConfig, dismissed: Set<String>) {
    val ctx = LocalContext.current
    val code = BuildConfig.VERSION_CODE
    val updateKey = "v:${cfg.latestVersionCode(BuildConfig.STORE)}"
    val popup = cfg.activeMessages(System.currentTimeMillis(), code, dismissed).firstOrNull { it.kind == "popup" }
    val whatsNew = cfg.changelogFor(BuildConfig.VERSION_NAME)?.takeIf {
        Nava.remote.upgradedFrom in 1 until code && "cl:${it.version}" !in dismissed
    }
    when {
        cfg.updateState(code, BuildConfig.STORE) == UpdateState.SOFT && updateKey !in dismissed -> AlertDialog(
            onDismissRequest = { Nava.remote.dismiss(updateKey) },
            title = { Text(stringResource(R.string.update_available_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (cfg.update.latestVersionName.isNotBlank()) Text(stringResource(R.string.update_available_body, cfg.update.latestVersionName), style = MaterialTheme.typography.titleSmall)
                    if (cfg.update.notes.isNotBlank()) Text(cfg.update.notes, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                TextButton({ Nava.remote.dismiss(updateKey); openUpdate(ctx, cfg) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_update)) }
            },
            dismissButton = { TextButton({ Nava.remote.dismiss(updateKey) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_later)) } },
        )
        popup != null -> AlertDialog(
            onDismissRequest = { Nava.remote.dismiss(popup.id) },
            title = popup.title.takeIf { it.isNotBlank() }?.let { t -> { Text(t) } },
            text = popup.body.takeIf { it.isNotBlank() }?.let { b -> { Text(b, Modifier.verticalScroll(rememberScrollState())) } },
            confirmButton = {
                if (popup.link.isNotBlank()) TextButton({ Nava.remote.dismiss(popup.id); openLink(ctx, vm, popup.link) }, Modifier.heightIn(min = 48.dp)) {
                    Text(popup.linkText.ifBlank { stringResource(R.string.action_open) })
                } else TextButton({ Nava.remote.dismiss(popup.id) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_got_it)) }
            },
            dismissButton = if (popup.link.isNotBlank()) {
                { TextButton({ Nava.remote.dismiss(popup.id) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_dismiss)) } }
            } else null,
        )
        whatsNew != null -> AlertDialog(
            onDismissRequest = { Nava.remote.dismiss("cl:${whatsNew.version}") },
            title = { Text(stringResource(R.string.whats_new_title, whatsNew.version)) },
            text = { Text(whatsNew.notes.joinToString("\n") { "• $it" }, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ Nava.remote.dismiss("cl:${whatsNew.version}") }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.action_got_it)) } },
        )
    }
}

@Composable
private fun FullNotice(icon: Int, title: String, body: String, action: String?, onAction: (() -> Unit)?) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        NIcon(icon, null, tint = MaterialTheme.colorScheme.primary, size = 48.dp)
        Spacer(Modifier.size(20.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (body.isNotBlank()) Text(body, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyLarge, color = muted, textAlign = TextAlign.Center)
        if (action != null && onAction != null) {
            Spacer(Modifier.size(28.dp))
            GradientButton(action, Modifier.fillMaxWidth(), icon = Ic.download, onClick = onAction)
        }
    }
}

@Composable
fun MaintenanceCard(message: String) {
    NoteCard(Ic.timer, stringResource(R.string.maintenance_title), message.ifBlank { stringResource(R.string.maintenance_body) }, null, null)
}

// Banners, announcements and the offered update, at the top of Home.
fun LazyListScope.remoteHomeCards(vm: MainViewModel, cfg: RemoteConfig, dismissed: Set<String>) {
    val code = BuildConfig.VERSION_CODE
    val latest = cfg.latestVersionCode(BuildConfig.STORE)
    if (cfg.updateState(code, BuildConfig.STORE) == UpdateState.SOFT && "vc:$latest" !in dismissed) item(key = "rc-update") {
        val ctx = LocalContext.current
        MessageCard(
            stringResource(R.string.update_available_title),
            cfg.update.latestVersionName.takeIf { it.isNotBlank() }?.let { stringResource(R.string.update_available_body, it) }.orEmpty(),
            stringResource(R.string.action_update), { openUpdate(ctx, cfg) },
        ) { Nava.remote.dismiss("vc:$latest") }
    }
    cfg.activeMessages(System.currentTimeMillis(), code, dismissed).filter { it.kind != "popup" }.forEach { m ->
        item(key = "rc-" + m.id) {
            val ctx = LocalContext.current
            MessageCard(
                m.title, m.body,
                if (m.link.isNotBlank()) m.linkText.ifBlank { stringResource(R.string.action_open) } else null,
                { openLink(ctx, vm, m.link) },
            ) { Nava.remote.dismiss(m.id) }
        }
    }
}

@Composable
private fun MessageCard(title: String, body: String, action: String?, onAction: () -> Unit, onDismiss: () -> Unit) {
    Row(
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(LocalExtra.current.grouped).padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (title.isNotBlank()) FitText(title, style = MaterialTheme.typography.titleSmall, maxLines = 2)
            if (body.isNotBlank()) Text(body, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 4)
            if (action != null) TextButton(onAction, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 0.dp)) { Text(action) }
        }
        IconBtn(Ic.close, stringResource(R.string.action_dismiss), tint = muted, size = 20.dp, onClick = onDismiss)
    }
}

// https links open in the browser; nava:// links open inside the app:
// nava://song/<id>, nava://playlist/<id>, nava://artist/<name>, and
// nava://update, which opens wherever this build updates from.
fun openLink(ctx: Context, vm: MainViewModel, link: String) {
    if (link == "nava://update") return openUpdate(ctx, Nava.config)
    // A link to a release APK is the update: the Myket build goes to Myket.
    if (BuildConfig.STORE == com.navamusic.app.catalog.Store.MYKET && link.endsWith(".apk")) return openUpdate(ctx, Nava.config)
    if (link.startsWith("https://")) return openUrl(ctx, link)
    val c = Nava.catalog.current() ?: return
    val path = link.removePrefix("nava://")
    val kind = path.substringBefore('/')
    val arg = Uri.decode(path.substringAfter('/', ""))
    when (kind) {
        "song" -> c.byId[arg]?.let { vm.player.playCatalog(listOf(it)) }
        "playlist" -> if (c.playlistById.containsKey(arg)) vm.nav.push(Screen.CatalogPlaylist(arg))
        "artist" -> if (arg.isNotBlank() && Nava.config.flag("artistPages")) vm.nav.push(Screen.CatalogArtist(arg))
    }
}

// The update: the GitHub build downloads the release APK in the browser;
// the Myket build opens the app's page in Myket (the website when Myket is
// not installed) and never downloads an APK itself.
fun openUpdate(ctx: Context, cfg: RemoteConfig) {
    if (BuildConfig.STORE == com.navamusic.app.catalog.Store.MYKET) {
        val market = Intent(Intent.ACTION_VIEW, Uri.parse(com.navamusic.app.catalog.Store.MYKET_DETAILS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(market)
        } catch (_: android.content.ActivityNotFoundException) {
            openUrl(ctx, com.navamusic.app.catalog.Store.MYKET_WEB)
        }
    } else {
        openUrl(ctx, cfg.update.apkUrl)
    }
}

fun openUrl(ctx: Context, url: String) {
    if (!url.startsWith("https://")) return
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

// ---- Home: the owner's song and artist of the day, and pinned songs ----

fun LazyListScope.featuredSection(vm: MainViewModel, c: Catalog, onItemMore: (CatalogItem) -> Unit) {
    val f = c.featured ?: return
    f.songId?.let { c.byId[it] }?.let { song ->
        item(key = "ft-song") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                TopPickCard(
                    stringResource(R.string.home_today_pick), song.title, song.artist, catalogArt(song), Brand.Accent,
                    onClick = { vm.player.playCatalog(listOf(song)) }, onPlay = { vm.player.playCatalog(listOf(song)) },
                    modifier = Modifier.fillMaxWidth(), width = 360.dp,
                )
            }
        }
    }
    val name = f.artist ?: return
    val songs = c.itemsByArtist(name)
    if (songs.isEmpty() && c.artistByName[name] == null) return
    item(key = "ft-artist") {
        val pages = Nava.config.flag("artistPages")
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(LocalExtra.current.grouped)
                .clickable { if (pages) vm.nav.push(Screen.CatalogArtist(name)) else if (songs.isNotEmpty()) vm.player.playCatalog(songs) }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(artistArt(c, name), Modifier.size(64.dp), CircleShape, 64.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.home_artist_of_day), style = MaterialTheme.typography.labelMedium, color = muted)
                FitText(name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            }
            if (songs.isNotEmpty()) IconBtn(Ic.play, stringResource(R.string.action_play), size = 24.dp) { vm.player.playCatalog(songs) }
        }
    }
}

fun LazyListScope.pinnedSection(vm: MainViewModel, c: Catalog, onItemMore: (CatalogItem) -> Unit) {
    val items = c.itemsOf(c.pinned)
    if (items.isEmpty()) return
    item(key = "pin-h") { SectionHeader(stringResource(R.string.home_pinned)) }
    item(key = "pin") {
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(items, key = { _, it -> "pin-" + it.id }) { i, it ->
                AlbumTile(catalogArt(it), it.title, it.artist, { vm.player.playCatalog(items, i) }, Modifier.width(150.dp), 150.dp, onLongClick = { onItemMore(it) })
            }
        }
    }
}

fun artistArt(c: Catalog, name: String): ArtModel =
    ArtModel.OfUrl(c.artistByName[name]?.photoUrl?.takeIf { it.isNotBlank() } ?: c.itemsByArtist(name).firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl.orEmpty(), name)

// An artist's page for the Nava songs: photo, bio and songs.
@Composable
fun CatalogArtistScreen(vm: MainViewModel, name: String, onItemMore: (CatalogItem) -> Unit) {
    val state by Nava.catalog.flow.collectAsState()
    val ui by vm.player.flow.collectAsState()
    val c = state.catalog
    val songs = c?.itemsByArtist(name).orEmpty()
    if (c == null || (songs.isEmpty() && c.artistByName[name] == null)) {
        Column(Modifier.fillMaxWidth()) {
            TopBar("", onBack = { vm.nav.back() })
            EmptyState(Ic.person, name, null)
        }
        return
    }
    val bio = c.artistByName[name]?.bio.orEmpty()
    val cur = MediaItems.catalogId(ui.current)
    val list = rememberLazyListState()
    TabPage(name, list, onBack = { vm.nav.back() }) { _ ->
        LazyColumn(Modifier.fillMaxWidth(), list, contentPadding = ScreenBottomPadding) {
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Cover(artistArt(c, name), Modifier.size(200.dp), CircleShape, 200.dp)
                    Spacer(Modifier.size(16.dp))
                    FitText(name, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                    if (bio.isNotBlank()) Text(bio, Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = muted)
                    if (songs.isNotEmpty()) {
                        Spacer(Modifier.size(12.dp))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            SoftButton(stringResource(R.string.action_play), Modifier.weight(1f), icon = Ic.play) { vm.player.playCatalog(songs) }
                            SoftButton(stringResource(R.string.action_shuffle), Modifier.weight(1f), icon = Ic.shuffle) { vm.player.playCatalog(songs.shuffled()) }
                        }
                    }
                    Spacer(Modifier.size(8.dp))
                }
            }
            if (songs.isNotEmpty()) item(key = "songsH") { SectionHeader(stringResource(R.string.artist_songs)) }
            itemsIndexed(songs, key = { _, it -> "as-" + it.id }) { i, it ->
                CatalogRow(it, it.id == cur, ui.isPlaying, { vm.player.playCatalog(songs, i) }, { onItemMore(it) })
            }
            item(key = "pad") { Box(Modifier.size(24.dp)) }
        }
    }
}
