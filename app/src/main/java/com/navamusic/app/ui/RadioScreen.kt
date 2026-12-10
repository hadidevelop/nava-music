package com.navamusic.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.navamusic.app.R
import com.navamusic.app.Settings
import com.navamusic.app.playback.MediaItems

private val countryCodes = listOf("IR", "AF", "TJ", "TR", "AE", "IQ", "AZ", "DE", "GB", "US", "FR", "CA")
private val genreTags = listOf("pop", "traditional", "persian", "classical", "jazz", "rock", "news", "dance", "electronic", "chillout", "hiphop", "instrumental", "talk", "oldies", "folk", "lounge", "ambient")

@Composable
fun countryName(code: String): String = when (code) {
    "IR" -> stringResource(R.string.country_IR)
    "AF" -> stringResource(R.string.country_AF)
    "TJ" -> stringResource(R.string.country_TJ)
    "TR" -> stringResource(R.string.country_TR)
    "AE" -> stringResource(R.string.country_AE)
    "IQ" -> stringResource(R.string.country_IQ)
    "AZ" -> stringResource(R.string.country_AZ)
    "DE" -> stringResource(R.string.country_DE)
    "GB" -> stringResource(R.string.country_GB)
    "US" -> stringResource(R.string.country_US)
    "FR" -> stringResource(R.string.country_FR)
    "CA" -> stringResource(R.string.country_CA)
    else -> code
}

@Composable
fun tagName(tag: String): String = when (tag.lowercase()) {
    "pop" -> stringResource(R.string.tag_pop)
    "rock" -> stringResource(R.string.tag_rock)
    "jazz" -> stringResource(R.string.tag_jazz)
    "classical" -> stringResource(R.string.tag_classical)
    "news" -> stringResource(R.string.tag_news)
    "traditional" -> stringResource(R.string.tag_traditional)
    "dance" -> stringResource(R.string.tag_dance)
    "electronic" -> stringResource(R.string.tag_electronic)
    "chillout" -> stringResource(R.string.tag_chillout)
    "hiphop", "hip hop", "hip-hop" -> stringResource(R.string.tag_hiphop)
    "ambient" -> stringResource(R.string.tag_ambient)
    "talk" -> stringResource(R.string.tag_talk)
    "lounge" -> stringResource(R.string.tag_lounge)
    "folk" -> stringResource(R.string.tag_folk)
    "oldies" -> stringResource(R.string.tag_oldies)
    "instrumental" -> stringResource(R.string.tag_instrumental)
    "persian" -> stringResource(R.string.lang_fa)
    else -> tag
}

@Composable
fun RadioScreen(vm: MainViewModel) {
    val radio by vm.radio.collectAsState()
    val favs by vm.favoriteStations.collectAsState()
    val ui by vm.player.flow.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val tracker = rememberEnterTracker()
    LaunchedEffect(Unit) { vm.loadRadio() }
    val playingId = MediaItems.stationId(ui.current)

    val list = rememberLazyListState()
    val pageTitle = stringResource(R.string.nav_radio)
    TabPage(pageTitle, list) { collapse ->
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
        item(key = "top") {
            Column {
                LargeTitle(pageTitle, collapse = collapse)
                SearchField(query, { query = it }, stringResource(R.string.radio_search_hint), Modifier.padding(horizontal = 16.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        if (query.isNotBlank()) vm.loadRadio(RadioSection.Query(query.trim()), force = true)
                    }),
                    onClear = { query = ""; vm.loadRadio(RadioSection.Iran) })
                Spacer(Modifier.height(4.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Chip(stringResource(R.string.radio_iran), radio.section == RadioSection.Iran, icon = Ic.tower) { vm.loadRadio(RadioSection.Iran) } }
                    items(genreTags) { t ->
                        Chip(tagName(t), radio.section == RadioSection.Genre(t)) { vm.loadRadio(RadioSection.Genre(t)) }
                    }
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(countryCodes.drop(1)) { c ->
                        Chip(countryName(c), radio.section == RadioSection.Country(c), icon = Ic.globe) {
                            Settings.update { it.copy(lastRadioCountry = c) }
                            vm.loadRadio(RadioSection.Country(c))
                        }
                    }
                }
            }
        }

        if (favs.isNotEmpty()) {
            item(key = "favH") { SectionHeader(stringResource(R.string.radio_favorites)) }
            item(key = "favs") {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(favs, key = { it.uuid }) { s -> StationCard(s, { vm.player.playStation(s) }) }
                }
            }
        }

        item(key = "banner") {
            AnimatedVisibility(radio.fromCache && !radio.loading, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NIcon(Ic.offline, null, tint = MaterialTheme.colorScheme.secondary, size = 20.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.radio_cached), Modifier.weight(1f).padding(vertical = 10.dp), style = MaterialTheme.typography.bodySmall)
                    IconBtn(Ic.refresh, stringResource(R.string.action_retry)) { vm.loadRadio(force = true) }
                }
            }
        }

        when {
            radio.loading -> items(8, key = { "sk$it" }) { SkeletonRow(it) }
            radio.failed -> item(key = "fail") {
                EmptyState(Ic.offline, stringResource(R.string.radio_offline_title), stringResource(R.string.radio_offline_body),
                    action = stringResource(R.string.action_retry), onAction = { vm.loadRadio(force = true) })
            }
            radio.stations.isEmpty() -> item(key = "none") { EmptyState(Ic.radio, stringResource(R.string.radio_empty), null) }
            else -> itemsIndexed(radio.stations, key = { _, s -> s.uuid }) { i, s ->
                StationRow(
                    s, s.uuid == playingId, ui.isPlaying, favs.any { it.uuid == s.uuid },
                    onClick = { vm.player.playStation(s) }, onFav = { vm.toggleStation(s) },
                    modifier = Modifier.enterAnim(tracker, s.uuid, i),
                )
            }
        }
        item(key = "note") {
            Text(stringResource(R.string.radio_directory_note), Modifier.fillMaxWidth().padding(24.dp), style = MaterialTheme.typography.labelSmall, color = muted)
        }
    }
    }
}

// A shimmering placeholder row while stations load.
@Composable
fun SkeletonRow(i: Int) {
    val motion = LocalMotion.current
    val t = rememberInfiniteTransition(label = "sk")
    val a by if (motion.reduced) remember { mutableStateOf(0.5f) } else t.animateFloat(0.35f, 0.75f, infiniteRepeatable(tween(800, delayMillis = i * 60), RepeatMode.Reverse), label = "a")
    val c = LocalExtra.current.cardStrong
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 8.dp).graphicsLayer { alpha = a }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(c))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth(0.6f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(c))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(0.35f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(c))
        }
    }
}
