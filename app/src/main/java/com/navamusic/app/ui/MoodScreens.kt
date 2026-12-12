package com.navamusic.app.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.navamusic.app.Nava
import com.navamusic.app.R
import com.navamusic.app.catalog.CatalogItem
import com.navamusic.app.mood.Mood
import com.navamusic.app.catalog.CatalogMixes
import com.navamusic.app.catalog.MoodMix
import com.navamusic.app.catalog.TagMix
import com.navamusic.app.mood.Moods
import com.navamusic.app.playback.MediaItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun moodName(m: Mood): String = stringResource(
    when (m) {
        Mood.SAD -> R.string.mood_sad
        Mood.HAPPY -> R.string.mood_happy
        Mood.ROMANTIC -> R.string.mood_romantic
        Mood.CALM -> R.string.mood_calm
        Mood.ENERGETIC -> R.string.mood_energetic
    },
)

internal fun moodColors(m: Mood): List<Color> = when (m) {
    Mood.SAD -> listOf(Color(0xFF3D5A80), Color(0xFF293241))
    Mood.HAPPY -> listOf(Color(0xFFFFB703), Color(0xFFFB5607))
    Mood.ROMANTIC -> listOf(Color(0xFFFF5E8A), Color(0xFF8B5CFF))
    Mood.CALM -> listOf(Color(0xFF2EC4B6), Color(0xFF3A86FF))
    Mood.ENERGETIC -> listOf(Color(0xFFE0336A), Color(0xFFFF8A3D))
}

// The mood mixes, from Aviko Beat catalog songs only, worked out off the
// main thread and again when a mood changes.
@Composable
fun rememberMoodGroups(@Suppress("UNUSED_PARAMETER") vm: MainViewModel): List<MoodMix> {
    val cat by Nava.catalog.flow.collectAsState()
    val version by Moods.version.collectAsState()
    val items = cat.catalog?.items.orEmpty()
    val groups by produceState(emptyList<MoodMix>(), items, version) {
        value = withContext(Dispatchers.Default) { Moods.groups(items) }
    }
    return groups
}

// The hashtag mixes (#میکس_رانندگی and the like), newest first.
@Composable
fun rememberTagMixes(): List<TagMix> {
    val cat by Nava.catalog.flow.collectAsState()
    val items = cat.catalog?.items.orEmpty()
    val mixes by produceState(emptyList<TagMix>(), items) {
        value = withContext(Dispatchers.Default) { CatalogMixes.tagMixes(items) }
    }
    return mixes
}

// A shelf of mood mixes (Home and Library); nothing when no song has a mood yet.
@Composable
fun MoodShelf(vm: MainViewModel, groups: List<MoodMix>) {
    if (groups.isEmpty()) return
    Column {
        SectionHeader(stringResource(R.string.mood_mixes))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(groups, key = { it.mood.key }) { g -> MixTile(moodName(g.mood), g.size, moodColors(g.mood)) { vm.nav.push(Screen.MoodDetail(g.mood.key)) } }
        }
    }
}

// A shelf of the hashtag mixes (Home); nothing when no song has a tag.
@Composable
fun TagMixShelf(vm: MainViewModel, mixes: List<TagMix>) {
    if (mixes.isEmpty()) return
    Column {
        SectionHeader(stringResource(R.string.tag_mixes))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(mixes, key = { it.key }) { m -> MixTile(m.title, m.items.size, tagColors(m.key)) { vm.nav.push(Screen.TagMixDetail(m.key)) } }
        }
    }
}

// Two colors picked from the tag, so each mix keeps its own.
internal fun tagColors(key: String): List<Color> {
    val hue = (kotlin.math.abs(key.hashCode()) % 360).toFloat()
    return listOf(Color.hsv(hue, 0.62f, 0.86f), Color.hsv((hue + 40f) % 360f, 0.7f, 0.55f))
}

@Composable
private fun MixTile(title: String, count: Int, colors: List<Color>, onClick: () -> Unit) {
    Box(
        Modifier.size(140.dp, 96.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(colors)).clickable(onClick = onClick).padding(14.dp),
    ) {
        FitText(title, Modifier.align(Alignment.TopStart), style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 2, minSize = 11.sp)
        Text(
            pluralStringResource(R.plurals.count_songs, count, num(count)), Modifier.align(Alignment.BottomStart),
            style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f),
        )
    }
}

@Composable
fun MoodScreen(vm: MainViewModel, key: String, onItemMore: (CatalogItem) -> Unit) {
    val mood = Mood.parse(key) ?: return Missing(vm)
    val groups = rememberMoodGroups(vm)
    val g = groups.firstOrNull { it.mood == mood }
    MixPage(vm, moodName(mood), moodColors(mood), stringResource(R.string.mood_mix_sub), g?.items.orEmpty(), stringResource(R.string.mood_empty), onItemMore)
}

@Composable
fun TagMixScreen(vm: MainViewModel, key: String, onItemMore: (CatalogItem) -> Unit) {
    val mixes = rememberTagMixes()
    val m = mixes.firstOrNull { it.key == key }
    MixPage(vm, m?.title ?: "", tagColors(key), stringResource(R.string.tag_mix_sub), m?.items.orEmpty(), stringResource(R.string.mood_empty), onItemMore)
}

// A mix's page: its card, Play and Shuffle, then its catalog songs.
@Composable
private fun MixPage(vm: MainViewModel, title: String, colors: List<Color>, sub: String, items: List<CatalogItem>, empty: String, onItemMore: (CatalogItem) -> Unit) {
    val ui by vm.player.flow.collectAsState()
    val list = rememberLazyListState()
    val curItem = MediaItems.catalogId(ui.current)
    TabPage(title, list, onBack = { vm.nav.back() }) { _ ->
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(200.dp, 120.dp).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(colors)), contentAlignment = Alignment.Center) {
                        FitText(title, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 2, minSize = 14.sp)
                    }
                    Text(sub, Modifier.padding(horizontal = 24.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = muted)
                    if (items.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GradientButton(stringResource(R.string.action_play), Modifier.weight(1f), icon = Ic.play) { vm.player.playCatalog(items) }
                        SoftButton(stringResource(R.string.action_shuffle), Modifier.weight(1f), icon = Ic.shuffle) { vm.player.playCatalog(items.shuffled()) }
                    }
                    Spacer(Modifier.size(8.dp))
                }
            }
            if (items.isEmpty()) item(key = "empty") { EmptyState(Ic.note, empty, null) }
            itemsIndexed(items, key = { _, it -> "c" + it.id }) { i, it ->
                CatalogRow(it, it.id == curItem, ui.isPlaying, { vm.player.playCatalog(items, i) }, { onItemMore(it) })
            }
        }
    }
}

// Choosing a song's mood by hand (long press, "Mood"); "Automatic" gives
// the choice back to the app.
@Composable
fun MoodPickSheet(ref: String, current: Mood?, onDismiss: () -> Unit) {
    val corrected = Moods.correction(ref)
    NavaSheet(onDismiss) {
        Text(stringResource(R.string.mood_pick_title), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
        for (m in Mood.entries) {
            MenuRow(if (m == current) Ic.check else Ic.note, moodName(m)) { Moods.correct(ref, m); onDismiss() }
        }
        MenuRow(if (corrected == null) Ic.check else Ic.refresh, stringResource(R.string.mood_auto)) { Moods.correct(ref, null); onDismiss() }
    }
}
