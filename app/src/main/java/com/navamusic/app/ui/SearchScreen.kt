package com.navamusic.app.ui

import androidx.compose.foundation.background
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
    // Only Aviko Beat catalog songs, matched off the main thread (the
    // catalog can hold thousands). No phone songs, no other source.
    val catHits by produceState(emptyList<com.navamusic.app.catalog.CatalogItem>(), query, catalogUi.catalog) {
        val cat = catalogUi.catalog
        if (cat == null || query.isBlank()) { value = emptyList(); return@produceState }
        delay(120)
        value = withContext(Dispatchers.Default) { com.navamusic.app.catalog.CatalogSearch.search(query, cat) }
    }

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
        if (catHits.isEmpty()) {
            item(key = "none") { EmptyState(Ic.search, stringResource(R.string.search_no_results, query), null) }
        }
        itemsIndexed(catHits, key = { _, c -> "c${c.id}" }) { i, c ->
            CatalogRow(c, c.id == MediaItems.catalogId(ui.current), ui.isPlaying, { vm.player.playCatalog(catHits, i) }, { vm.player.queueCatalog(listOf(c), next = true); vm.toast(res.getString(R.string.queue_next)) })
        }
    }
    }
}
