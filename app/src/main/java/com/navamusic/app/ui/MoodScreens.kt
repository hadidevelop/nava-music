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
import com.navamusic.app.Nava
import com.navamusic.app.R
import com.navamusic.app.catalog.CatalogItem
import com.navamusic.app.data.Song
import com.navamusic.app.mood.Mood
import com.navamusic.app.mood.MoodGroup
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

// The mood groups of the library and the catalog, worked out off the main
// thread and again when a mood changes.
@Composable
fun rememberMoodGroups(vm: MainViewModel): List<MoodGroup> {
    val lib by vm.library.collectAsState()
    val cat by Nava.catalog.flow.collectAsState()
    val version by Moods.version.collectAsState()
    val items = cat.catalog?.items.orEmpty()
    val groups by produceState(emptyList<MoodGroup>(), lib.songs, items, version) {
        value = withContext(Dispatchers.Default) { Moods.groups(lib.songs, items) }
    }
    return groups
}

// A shelf of mood mixes (Home and Library); nothing when no song has a mood yet.
@Composable
fun MoodShelf(vm: MainViewModel, groups: List<MoodGroup>) {
    if (groups.isEmpty()) return
    Column {
        SectionHeader(stringResource(R.string.mood_mixes))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(groups, key = { it.mood.key }) { g -> MoodCard(g) { vm.nav.push(Screen.MoodDetail(g.mood.key)) } }
        }
    }
}

@Composable
private fun MoodCard(g: MoodGroup, onClick: () -> Unit) {
    Box(
        Modifier.size(140.dp, 96.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(moodColors(g.mood))).clickable(onClick = onClick).padding(14.dp),
    ) {
        Text(moodName(g.mood), Modifier.align(Alignment.TopStart), style = MaterialTheme.typography.titleMedium, color = Color.White)
        Text(
            pluralStringResource(R.plurals.count_songs, g.size, num(g.size)), Modifier.align(Alignment.BottomStart),
            style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.85f),
        )
    }
}

@Composable
fun MoodScreen(vm: MainViewModel, key: String, onMore: (Song) -> Unit, onItemMore: (CatalogItem) -> Unit) {
    val mood = Mood.parse(key) ?: return Missing(vm)
    val groups = rememberMoodGroups(vm)
    val g = groups.firstOrNull { it.mood == mood } ?: MoodGroup(mood, emptyList(), emptyList())
    val ui by vm.player.flow.collectAsState()
    val list = rememberLazyListState()
    val title = moodName(mood)
    val curSong = MediaItems.songId(ui.current)
    val curItem = MediaItems.catalogId(ui.current)
    TabPage(title, list, onBack = { vm.nav.back() }) { _ ->
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = ScreenBottomPadding) {
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(200.dp, 120.dp).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(moodColors(mood))), contentAlignment = Alignment.Center) {
                        Text(title, style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    }
                    Text(stringResource(R.string.mood_mix_sub), Modifier.padding(horizontal = 24.dp, vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = muted)
                    if (g.size > 0) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Phone songs and catalog songs play as two queues; the catalog first when there is one.
                        GradientButton(stringResource(R.string.action_play), Modifier.weight(1f), icon = Ic.play) {
                            if (g.items.isNotEmpty()) vm.player.playCatalog(g.items) else vm.player.playSongs(g.songs)
                        }
                        SoftButton(stringResource(R.string.action_shuffle), Modifier.weight(1f), icon = Ic.shuffle) {
                            if (g.items.isNotEmpty()) vm.player.playCatalog(g.items.shuffled()) else vm.player.playSongs(g.songs, shuffle = true)
                        }
                    }
                    Spacer(Modifier.size(8.dp))
                }
            }
            if (g.size == 0) item(key = "empty") { EmptyState(Ic.note, stringResource(R.string.mood_empty), null) }
            if (g.items.isNotEmpty()) {
                item(key = "catH") { SectionHeader(stringResource(R.string.nava_songs)) }
                itemsIndexed(g.items, key = { _, it -> "c" + it.id }) { i, it ->
                    CatalogRow(it, it.id == curItem, ui.isPlaying, { vm.player.playCatalog(g.items, i) }, { onItemMore(it) })
                }
            }
            if (g.songs.isNotEmpty()) {
                item(key = "libH") { SectionHeader(stringResource(R.string.mood_phone_songs)) }
                itemsIndexed(g.songs, key = { _, s -> "s" + s.id }) { i, s ->
                    SongRow(s, s.id == curSong, ui.isPlaying, { vm.player.playSongs(g.songs, i) }, { onMore(s) })
                }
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
