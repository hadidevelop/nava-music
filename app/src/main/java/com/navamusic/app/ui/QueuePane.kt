package com.navamusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.media3.common.MediaItem
import com.navamusic.app.R
import com.navamusic.app.data.Song
import com.navamusic.app.data.Station
import com.navamusic.app.playback.MediaItems
import com.navamusic.app.playback.PlayerUi
import com.navamusic.app.playback.QueueLogic
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class QItem(val key: String, val item: MediaItem)

private fun keyed(items: List<MediaItem>): List<QItem> {
    val seen = HashMap<String, Int>()
    return items.map {
        val n = seen.merge(it.mediaId, 1, Int::plus)!!
        QItem(it.mediaId + "#" + n, it)
    }
}

// The play queue: tap to jump, drag the handle to reorder, swipe away to remove.
@Composable
fun QueuePane(vm: MainViewModel, ui: PlayerUi, modifier: Modifier) {
    val queue by vm.player.queue.collectAsState()
    var items by remember { mutableStateOf(keyed(queue)) }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragFrom by remember { mutableStateOf(-1) }
    val dragOffset = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(queue) { if (dragKey == null) items = keyed(queue) }
    val list = rememberLazyListState()
    val haptic = rememberHaptic()
    val motion = LocalMotion.current
    LaunchedEffect(Unit) { if (ui.index > 0) list.scrollToItem((ui.index - 1).coerceAtLeast(0)) }

    Column(modifier) {
        // Shuffle and repeat as glass pills, as on the queue of a big player.
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QueuePill(Ic.shuffle, stringResource(R.string.cd_shuffle), ui.shuffle, Modifier.weight(1f)) { vm.player.toggleShuffle() }
            QueuePill(
                if (ui.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) Ic.repeatOne else Ic.repeat,
                stringResource(if (ui.repeat == androidx.media3.common.Player.REPEAT_MODE_ONE) R.string.cd_repeat_one else R.string.cd_repeat),
                ui.repeat != androidx.media3.common.Player.REPEAT_MODE_OFF, Modifier.weight(1f),
            ) { vm.player.cycleRepeat() }
        }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            FitText(stringResource(R.string.player_up_next), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1)
            if (items.size - ui.index > 1) {
                Box(
                    Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable { vm.player.clearUpcoming() }.padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(stringResource(R.string.player_clear_upcoming), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.8f)) }
            }
        }
        if (items.isEmpty()) {
            Text(stringResource(R.string.player_queue_empty), Modifier.padding(24.dp), color = Color.White.copy(alpha = 0.7f))
            return@Column
        }
        LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(items, key = { _, q -> q.key }) { index, q ->
                val dragging = dragKey == q.key
                Box(
                    Modifier
                        .then(if (dragging) Modifier.zIndex(1f) else Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = if (motion.reduced) null else spring(stiffness = 500f)))
                        .graphicsLayer {
                            if (dragging) {
                                translationY = dragOffset.floatValue
                                scaleX = 1.03f; scaleY = 1.03f
                                shadowElevation = 16.dp.toPx()
                                shape = RoundedCornerShape(14.dp)
                                clip = true
                            }
                        },
                ) {
                    SwipeToRemove(enabled = dragKey == null, onRemove = {
                        val i = items.indexOfFirst { it.key == q.key }
                        if (i >= 0) {
                            items = items.toMutableList().also { it.removeAt(i) }
                            vm.player.removeFromQueue(i)
                        }
                    }) {
                        QueueRow(
                            q.item, vm,
                            isCurrent = index == ui.index,
                            dragging = dragging,
                            onClick = { vm.player.skipTo(index) },
                            handle = Modifier.pointerInput(q.key) {
                                detectDragGestures(
                                    onDragStart = {
                                        haptic(HapticFeedbackType.LongPress)
                                        dragKey = q.key
                                        dragFrom = items.indexOfFirst { it.key == q.key }
                                        dragOffset.floatValue = 0f
                                    },
                                    onDragEnd = {
                                        val to = items.indexOfFirst { it.key == q.key }
                                        if (dragFrom >= 0 && to >= 0 && dragFrom != to) vm.player.moveInQueue(dragFrom, to)
                                        dragKey = null
                                        dragOffset.floatValue = 0f
                                    },
                                    onDragCancel = {
                                        dragKey = null
                                        dragOffset.floatValue = 0f
                                        items = keyed(queue)
                                    },
                                ) { change, amount ->
                                    change.consume()
                                    dragOffset.floatValue += amount.y
                                    val info = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == q.key } ?: return@detectDragGestures
                                    val center = info.offset + dragOffset.floatValue + info.size / 2f
                                    val target = list.layoutInfo.visibleItemsInfo.firstOrNull {
                                        it.key != q.key && center > it.offset && center < it.offset + it.size
                                    } ?: return@detectDragGestures
                                    items = QueueLogic.move(items, info.index, target.index)
                                    dragOffset.floatValue -= (target.offset - info.offset)
                                    haptic(HapticFeedbackType.TextHandleMove)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueRow(item: MediaItem, vm: MainViewModel, isCurrent: Boolean, dragging: Boolean, onClick: () -> Unit, @Suppress("ModifierParameter") handle: Modifier) {
    val song: Song? = vm.songById(MediaItems.songId(item))
    val station: Station? = MediaItems.stationId(item)?.let { MediaItems.stations[it] }
    val title = song?.title ?: item.mediaMetadata.title?.toString().orEmpty()
    val sub = song?.let { artistName(it.artist) } ?: item.mediaMetadata.artist?.toString().orEmpty()
    val art = when {
        song != null -> ArtModel.OfSong(song)
        station != null -> ArtModel.OfStation(station)
        else -> ArtModel.OfName(sub, title)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .background(if (dragging) Color(0xFF2A2440) else if (isCurrent) Color.White.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(art, Modifier.size(46.dp), RoundedCornerShape(8.dp), 46.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            FitText(title, style = MaterialTheme.typography.titleSmall, color = if (isCurrent) Brand.Pink else Color.White, maxLines = 1, minSize = 10.sp)
            FitText(sub, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.65f), maxLines = 1, minSize = 9.sp)
        }
        if (isCurrent) {
            PlayingBars(true, color = Brand.Pink)
            Spacer(Modifier.width(8.dp))
        }
        Box(handle.size(48.dp), contentAlignment = Alignment.Center) {
            NIcon(Ic.drag, stringResource(R.string.cd_drag), tint = Color.White.copy(alpha = 0.7f))
        }
    }
}

// Swipe sideways to remove; the row slides out over a red strip.
@Composable
fun SwipeToRemove(enabled: Boolean = true, onRemove: () -> Unit, content: @Composable () -> Unit) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = rememberHaptic()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier.pointerInput(enabled) {
            if (!enabled) return@pointerInput
            detectHorizontalDragGestures(
                onDragEnd = {
                    val w = size.width
                    scope.launch {
                        if (abs(offset.value) > w * 0.38f) {
                            haptic(HapticFeedbackType.LongPress)
                            offset.animateTo(if (offset.value > 0) w.toFloat() else -w.toFloat(), tween(160))
                            onRemove()
                            offset.snapTo(0f)
                        } else offset.animateTo(0f, spring(0.7f, 600f))
                    }
                },
                onDragCancel = { scope.launch { offset.animateTo(0f) } },
            ) { change, d ->
                change.consume()
                scope.launch { offset.snapTo(offset.value + d) }
            }
        },
    ) {
        if (offset.value != 0f) {
            Box(
                Modifier.matchParentSize().background(Color(0xFFE5485D)).padding(horizontal = 24.dp),
                contentAlignment = if ((offset.value > 0) != rtl) Alignment.CenterStart else Alignment.CenterEnd,
            ) { NIcon(Ic.delete, stringResource(R.string.action_remove), tint = Color.White) }
        }
        Box(Modifier.graphicsLayer { translationX = offset.value }) { content() }
    }
}

@Composable
private fun QueuePill(icon: Int, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier.heightIn(min = 44.dp)
            .then(if (on) Modifier.clip(shape).background(Color.White.copy(alpha = 0.92f)) else Modifier.veil(shape, 0.14f))
            .clickable(role = androidx.compose.ui.semantics.Role.Switch, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val fg = if (on) Color(0xFF1C1C1E) else Color.White
        NIcon(icon, null, tint = fg, size = 20.dp)
        androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, softWrap = false)
    }
}
