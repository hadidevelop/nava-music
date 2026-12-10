package com.navamusic.app.ui

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import com.navamusic.app.Nava
import com.navamusic.app.R
import com.navamusic.app.playback.PlayerUi
import com.navamusic.app.playback.SleepTimer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

private val OnArt = Color.White
private val OnArtMuted = Color.White.copy(alpha = 0.68f)

@Composable
fun NowPlaying(
    vm: MainViewModel,
    ui: PlayerUi,
    now: NowItem,
    state: PlayerSheetState,
    modifier: Modifier,
    onArtArea: (LayoutCoordinates) -> Unit,
    onSmallArt: (LayoutCoordinates) -> Unit,
    onCollapse: () -> Unit,
) {
    val favs by vm.favoriteSet.collectAsState()
    val favStations by vm.favoriteStations.collectAsState()
    val haptic = rememberHaptic()
    val density = LocalDensity.current
    var menu by remember { mutableStateOf(false) }
    var sleepSheet by remember { mutableStateOf(false) }
    var speedSheet by remember { mutableStateOf(false) }
    var playlistSheet by remember { mutableStateOf(false) }
    val isFav = now.song?.id?.let { it in favs } ?: now.station?.let { s -> favStations.any { it.uuid == s.uuid } } ?: false
    val toggleFav: () -> Unit = {
        haptic(HapticFeedbackType.LongPress)
        now.song?.let { vm.toggleFavorite(it) }
        now.station?.let { vm.toggleStation(it) }
    }

    CompositionLocalProvider(LocalContentColor provides OnArt) {
        Column(modifier.statusBarsPadding().navigationBarsPadding()) {
            // Header
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Ic.down, stringResource(R.string.cd_minimize), tint = OnArt, onClick = onCollapse)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    FitText(
                        stringResource(if (now.isRadio) R.string.nav_radio else R.string.player_now_playing),
                        style = MaterialTheme.typography.labelMedium, color = OnArtMuted, maxLines = 1, textAlign = TextAlign.Center,
                    )
                }
                IconBtn(Ic.more, stringResource(R.string.action_more), tint = OnArt) { menu = true }
            }

            // Middle: the cover, or lyrics / queue with a small cover above.
            AnimatedContent(
                targetState = state.mode,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = { fadeIn(androidx.compose.animation.core.tween(260, 90)) togetherWith fadeOut(androidx.compose.animation.core.tween(150)) },
                label = "mode",
            ) { mode ->
                if (mode == PlayerMode.ART) {
                    ArtSwipeArea(now, vm, Modifier.fillMaxSize().onPlaced(onArtArea))
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(56.dp).onPlaced(onSmallArt))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                FitText(now.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                                FitText(now.subtitle, style = MaterialTheme.typography.bodySmall, color = OnArtMuted, maxLines = 1)
                            }
                            HeartButton(isFav, toggleFav)
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (mode == PlayerMode.LYRICS) LyricsPane(vm, ui, now, Modifier.fillMaxSize())
                            else QueuePane(vm, ui, Modifier.fillMaxSize())
                        }
                    }
                }
            }

            Column(Modifier.padding(horizontal = 24.dp)) {
                AnimatedVisibility(
                    state.mode == PlayerMode.ART,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            AnimatedContent(now.title to now.subtitle, transitionSpec = {
                                (fadeIn(androidx.compose.animation.core.tween(300)) togetherWith fadeOut(androidx.compose.animation.core.tween(150)))
                            }, label = "title") { (t, s) ->
                                Column {
                                    FitText(t, style = MaterialTheme.typography.headlineSmall, maxLines = 2, minSize = 14.sp)
                                    FitText(
                                        s, style = MaterialTheme.typography.bodyLarge, color = OnArtMuted, maxLines = 2, minSize = 11.sp,
                                        modifier = Modifier.clickable(enabled = now.song != null) {
                                            now.song?.let {
                                                onCollapse()
                                                vm.nav.push(Screen.ArtistDetail(com.navamusic.app.data.LibraryGrouping.primaryArtist(it.artist)))
                                            }
                                        },
                                    )
                                }
                            }
                        }
                        HeartButton(isFav, toggleFav)
                    }
                }

                ErrorBanner(ui, now) { vm.player.retry() }

                if (now.isRadio) {
                    LiveIndicator(ui)
                } else {
                    val pos = rememberPosition(vm.player, ui)
                    WaveSeekBar(
                        seed = now.key.hashCode(),
                        durationMs = ui.durationMs,
                        position = pos,
                        playing = ui.isPlaying,
                        onSeek = { vm.player.seekTo(it) },
                    )
                }

                Controls(vm, ui, now)

                // Bottom actions
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        if (!now.isRadio) ToggleAction(Ic.lyrics, stringResource(R.string.player_lyrics), state.mode == PlayerMode.LYRICS) {
                            state.mode = if (state.mode == PlayerMode.LYRICS) PlayerMode.ART else PlayerMode.LYRICS
                        } else Spacer(Modifier.size(48.dp))
                        SleepAction { sleepSheet = true }
                        if (!now.isRadio) SpeedAction(ui.speed) { speedSheet = true } else Spacer(Modifier.size(48.dp))
                        ToggleAction(Ic.queue, stringResource(R.string.player_queue), state.mode == PlayerMode.QUEUE) {
                            state.mode = if (state.mode == PlayerMode.QUEUE) PlayerMode.ART else PlayerMode.QUEUE
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (menu) PlayerMenu(vm, now, onDismiss = { menu = false }, onSleep = { sleepSheet = true }, onSpeed = { speedSheet = true },
        onPlaylist = { playlistSheet = true }, onCollapse = onCollapse)
    if (sleepSheet) SleepSheet { sleepSheet = false }
    if (speedSheet) SpeedSheet(ui.speed, { vm.player.setSpeed(it) }) { speedSheet = false }
    if (playlistSheet && now.song != null) AddToPlaylistSheet(vm, listOf(now.song)) { playlistSheet = false }
}

@Composable
private fun ArtSwipeArea(now: NowItem, vm: MainViewModel, modifier: Modifier) {
    val haptic = rememberHaptic()
    val density = LocalDensity.current
    var dx by remember { mutableStateOf(0f) }
    Box(
        modifier.pointerInput(now.key) {
            if (now.isRadio) return@pointerInput
            detectHorizontalDragGestures(
                onDragEnd = {
                    if (abs(dx) > with(density) { 80.dp.toPx() }) {
                        haptic(HapticFeedbackType.LongPress)
                        if (dx < 0) vm.player.next() else vm.player.previous()
                    }
                    dx = 0f
                },
                onDragCancel = { dx = 0f },
            ) { _, d -> dx += d }
        }.pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { now.song?.let { haptic(HapticFeedbackType.LongPress); vm.toggleFavorite(it) } })
        },
    )
}

@Composable
fun HeartButton(isFav: Boolean, onClick: () -> Unit) {
    val motion = LocalMotion.current
    val pop = remember { Animatable(1f) }
    LaunchedEffect(isFav) {
        if (isFav && !motion.reduced) {
            pop.snapTo(0.6f)
            pop.animateTo(1f, spring(0.35f, 500f))
        }
    }
    Box(Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
        IconBtn(
            if (isFav) Ic.heartFilled else Ic.heart,
            stringResource(if (isFav) R.string.action_favorite_remove else R.string.cd_favorite),
            tint = if (isFav) Brand.Pink else OnArt,
            size = 28.dp,
            onClick = onClick,
        )
    }
}

@Composable
private fun ErrorBanner(ui: PlayerUi, now: NowItem, onRetry: () -> Unit) {
    AnimatedVisibility(ui.errorCode != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        val msg = when {
            now.isRadio -> R.string.player_error_radio
            now.isLink -> R.string.player_error_link
            ui.errorCode in PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> R.string.player_error_link
            else -> R.string.player_error
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NIcon(Ic.cloudOff, null, tint = OnArt, size = 20.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(msg), Modifier.weight(1f).padding(vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = OnArt)
            IconBtn(Ic.refresh, stringResource(R.string.action_retry), tint = OnArt, onClick = onRetry)
        }
    }
}

@Composable
private fun LiveIndicator(ui: PlayerUi) {
    Row(Modifier.fillMaxWidth().padding(vertical = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        val motion = LocalMotion.current
        val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "live")
        val a by if (ui.isPlaying && !motion.reduced) t.animateFloat(0.35f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "a")
        else remember { mutableStateOf(1f) }
        Box(Modifier.size(10.dp).graphicsLayer { alpha = a }.clip(CircleShape).background(Color(0xFFFF4D5E)))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.player_live), style = MaterialTheme.typography.labelLarge, color = OnArt)
        if (ui.buffering) {
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.player_buffering), style = MaterialTheme.typography.labelMedium, color = OnArtMuted)
        }
    }
}

// The seek bar drawn as sound bars. Playback is left to right in every
// language (as media timelines are), dragging scrubs, a tap jumps.
@Composable
fun WaveSeekBar(seed: Int, durationMs: Long, position: State<Long>, playing: Boolean, onSeek: (Long) -> Unit) {
    val haptic = rememberHaptic()
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val accent = Color.White
    val rest = Color.White.copy(alpha = 0.26f)
    val motion = LocalMotion.current
    val grow by animateFloatAsState(if (dragFraction != null) 1f else 0f, motion.spring(), label = "grow")
    val shown by remember(durationMs) {
        derivedStateOf { dragFraction ?: if (durationMs > 0) (position.value.toFloat() / durationMs).coerceIn(0f, 1f) else 0f }
    }
    val seconds by remember(durationMs) { derivedStateOf { ((dragFraction?.let { it * durationMs }?.toLong() ?: position.value) / 1000) } }
    val desc = stringResource(R.string.cd_seek)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.padding(top = 16.dp)) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .semantics { contentDescription = desc }
                    .pointerInput(durationMs) {
                        detectTapGestures { o ->
                            if (durationMs > 0) {
                                haptic(HapticFeedbackType.TextHandleMove)
                                onSeek((o.x / size.width * durationMs).toLong())
                            }
                        }
                    }
                    .pointerInput(durationMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { o -> dragFraction = (o.x / size.width).coerceIn(0f, 1f) },
                            onDragEnd = {
                                dragFraction?.let { if (durationMs > 0) onSeek((it * durationMs).toLong()) }
                                dragFraction = null
                            },
                            onDragCancel = { dragFraction = null },
                        ) { change, d ->
                            change.consume()
                            dragFraction = ((dragFraction ?: 0f) + d / size.width).coerceIn(0f, 1f)
                        }
                    },
            ) {
                val bar = 3.dp.toPx()
                val gap = 2.2.dp.toPx()
                val count = ((size.width + gap) / (bar + gap)).toInt().coerceAtLeast(8)
                val heights = waveCache(seed, count)
                val f = shown
                val cx = f * size.width
                for (i in 0 until count) {
                    val x = i * (bar + gap)
                    // Bars near the finger lift while scrubbing.
                    val near = exp(-((x - cx) / (24.dp.toPx())).let { it * it })
                    val h = size.height * 0.78f * heights[i] * (1f + 0.35f * grow * near)
                    val played = x + bar / 2 <= cx
                    drawRoundRect(
                        if (played) accent else rest,
                        topLeft = Offset(x, (size.height - h) / 2),
                        size = Size(bar, h),
                        cornerRadius = CornerRadius(bar / 2),
                    )
                }
                // The playhead.
                drawCircle(accent, radius = (4.dp.toPx() + 3.dp.toPx() * grow), center = Offset(cx.coerceIn(4f, size.width - 4f), size.height / 2))
            }
            Row(Modifier.fillMaxWidth()) {
                Text(formatDuration(seconds * 1000), style = MaterialTheme.typography.labelMedium, color = OnArtMuted)
                Spacer(Modifier.weight(1f))
                Text("-" + formatDuration((durationMs - seconds * 1000).coerceAtLeast(0)), style = MaterialTheme.typography.labelMedium, color = OnArtMuted)
            }
        }
    }
}

private val waveMemo = HashMap<Long, FloatArray>()
private fun waveCache(seed: Int, count: Int): FloatArray {
    val k = (seed.toLong() shl 16) xor count.toLong()
    return waveMemo.getOrPut(k) {
        if (waveMemo.size > 32) waveMemo.clear()
        waveformHeights(seed, count)
    }
}

@Composable
private fun Controls(vm: MainViewModel, ui: PlayerUi, now: NowItem) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!now.isRadio) {
                IconBtn(Ic.shuffle, stringResource(R.string.cd_shuffle), tint = if (ui.shuffle) Brand.Pink else OnArtMuted) { vm.player.toggleShuffle() }
                IconBtn(Ic.prev, stringResource(R.string.cd_prev), tint = OnArt, size = 38.dp) { vm.player.previous() }
            } else Spacer(Modifier.size(48.dp))
            BigPlayButton(ui) { vm.player.togglePlay() }
            if (!now.isRadio) {
                IconBtn(Ic.next, stringResource(R.string.cd_next), tint = OnArt, size = 38.dp) { vm.player.next() }
                IconBtn(
                    if (ui.repeat == Player.REPEAT_MODE_ONE) Ic.repeatOne else Ic.repeat,
                    stringResource(if (ui.repeat == Player.REPEAT_MODE_ONE) R.string.cd_repeat_one else R.string.cd_repeat),
                    tint = if (ui.repeat != Player.REPEAT_MODE_OFF) Brand.Pink else OnArtMuted,
                ) { vm.player.cycleRepeat() }
            } else Spacer(Modifier.size(48.dp))
        }
    }
}

@Composable
private fun BigPlayButton(ui: PlayerUi, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    Box(
        Modifier
            .size(76.dp)
            .pressScale(interaction, 0.9f)
            .clip(CircleShape)
            .background(Color.White)
            .clickable(interaction, androidx.compose.material3.ripple(color = Color.Black), onClickLabel = stringResource(if (ui.playWhenReady) R.string.cd_pause else R.string.cd_play)) {
                haptic(HapticFeedbackType.LongPress)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        if (ui.buffering && ui.playWhenReady) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(70.dp), strokeWidth = 2.5.dp, color = Brand.Violet)
        }
        PlayPauseIcon(ui.playWhenReady, color = Color(0xFF111018), size = 40.dp)
    }
}

@Composable
private fun ToggleAction(icon: Int, label: String, active: Boolean, onClick: () -> Unit) {
    val motion = LocalMotion.current
    val bg by animateFloatAsState(if (active) 1f else 0f, motion.spring(), label = "toggle")
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f * bg)),
        contentAlignment = Alignment.Center,
    ) {
        IconBtn(icon, label, tint = if (active) OnArt else OnArtMuted, onClick = onClick)
    }
}

@Composable
private fun SleepAction(onClick: () -> Unit) {
    val sleep by SleepTimer.flow.collectAsState()
    var left by remember { mutableStateOf(0L) }
    LaunchedEffect(sleep) {
        while (sleep.endsAtElapsed > 0) {
            left = (sleep.endsAtElapsed - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            delay(1000)
        }
    }
    Row(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (sleep.active) Color.White.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClickLabel = stringResource(R.string.player_sleep), onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NIcon(Ic.sleep, stringResource(R.string.player_sleep), tint = if (sleep.active) OnArt else OnArtMuted)
        if (sleep.endsAtElapsed > 0) {
            Spacer(Modifier.width(6.dp))
            Text(formatDuration(left), style = MaterialTheme.typography.labelMedium, color = OnArt)
        }
    }
}

@Composable
private fun SpeedAction(speed: Float, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (speed != 1f) Color.White.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClickLabel = stringResource(R.string.player_speed), onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NIcon(Ic.speed, stringResource(R.string.player_speed), tint = if (speed != 1f) OnArt else OnArtMuted)
        if (speed != 1f) {
            Spacer(Modifier.width(6.dp))
            Text(speedLabel(speed), style = MaterialTheme.typography.labelMedium, color = OnArt)
        }
    }
}

fun speedLabel(s: Float): String {
    val plain = String.format(java.util.Locale.US, "%.2f", s).trimEnd('0').trimEnd('.')
    return localDigits(plain) + "×"
}

// Persian digits (and decimal mark) when the app speaks Persian.
fun localDigits(s: String): String {
    if (java.util.Locale.getDefault().language != "fa") return s
    val sb = StringBuilder(s.length)
    for (c in s) sb.append(
        when (c) {
            in '0'..'9' -> '۰' + (c - '0')
            '.' -> '٫'
            else -> c
        },
    )
    return sb.toString()
}
