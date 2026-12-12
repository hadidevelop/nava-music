@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.navamusic.app.ui

import androidx.compose.ui.graphics.drawscope.clipRect

import androidx.compose.runtime.snapshotFlow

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
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import com.navamusic.app.playback.SeekMath
import androidx.compose.ui.semantics.progressBarRangeInfo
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
    val liked by vm.liked.collectAsState()
    val haptic = rememberHaptic()
    val density = LocalDensity.current
    var menu by remember { mutableStateOf(false) }
    var sleepSheet by remember { mutableStateOf(false) }
    var speedSheet by remember { mutableStateOf(false) }
    var playlistSheet by remember { mutableStateOf(false) }
    // Phone songs and Aviko Beat catalog songs alike (1.5.1 only knew phone songs).
    val isFav = vm.isLiked(now, liked)
    val toggleFav: () -> Unit = {
        haptic(HapticFeedbackType.LongPress)
        vm.toggleLike(now)
    }

    val context = LocalContext.current
    CompositionLocalProvider(LocalContentColor provides OnArt) {
        Column(modifier.statusBarsPadding().navigationBarsPadding()) {
            // The grabber: tap (or drag the sheet) to put the player away.
            val minimize = stringResource(R.string.cd_minimize)
            Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(width = 72.dp, height = 40.dp).clip(RoundedCornerShape(20.dp))
                        .clickable(onClickLabel = minimize, onClick = onCollapse)
                        .semantics { contentDescription = minimize },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(width = 40.dp, height = 5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.42f)))
                }
            }

            // Middle: the cover, or lyrics / queue with a small cover above.
            AnimatedContent(
                targetState = state.mode,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = { fadeIn(androidx.compose.animation.core.tween(260, 90)) togetherWith fadeOut(androidx.compose.animation.core.tween(150)) },
                label = "mode",
            ) { mode ->
                if (mode == PlayerMode.ART) {
                    ArtSwipeArea(now, vm, ui, state, Modifier.fillMaxSize().onPlaced(onArtArea))
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 12.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(64.dp).onPlaced(onSmallArt))
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(now.title, Modifier.basicMarqueeIfLong(), style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
                                Text(now.subtitle, Modifier.basicMarqueeIfLong(), style = MaterialTheme.typography.bodyMedium, color = OnArtMuted, maxLines = 1, softWrap = false)
                            }
                            HeartButton(isFav, toggleFav)
                            GlassCircle(Ic.moreH, stringResource(R.string.action_more), tint = OnArt, size = 32.dp, iconSize = 20.dp, overArt = true) { menu = true }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (mode == PlayerMode.LYRICS) LyricsPane(vm, ui, now, Modifier.fillMaxSize())
                            else QueuePane(vm, ui, Modifier.fillMaxSize())
                        }
                    }
                }
            }

            Column(Modifier.padding(horizontal = 26.dp)) {
                AnimatedVisibility(
                    state.mode == PlayerMode.ART,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            AnimatedContent(now.title to now.subtitle, transitionSpec = {
                                (fadeIn(androidx.compose.animation.core.tween(300)) togetherWith fadeOut(androidx.compose.animation.core.tween(150)))
                            }, label = "title") { (t, s) ->
                                Column {
                                    Text(t, Modifier.basicMarqueeIfLong(), style = MaterialTheme.typography.headlineSmall, maxLines = 1, softWrap = false)
                                    Text(
                                        s, Modifier.basicMarqueeIfLong().clickable(enabled = now.song != null) {
                                            now.song?.let {
                                                onCollapse()
                                                vm.nav.push(Screen.ArtistDetail(com.navamusic.app.data.LibraryGrouping.primaryArtist(it.artist)))
                                            }
                                        },
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp), color = OnArtMuted, maxLines = 1, softWrap = false,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        HeartButton(isFav, toggleFav)
                        GlassCircle(Ic.moreH, stringResource(R.string.action_more), tint = OnArt, size = 32.dp, iconSize = 20.dp, overArt = true) { menu = true }
                    }
                }

                ErrorBanner(ui, now) { vm.player.retry() }

                val pos = rememberPosition(vm.player, ui)
                val tone = LocalArtColors.current
                GlassSeekBar(durationMs = ui.durationMs, position = pos, playing = ui.isPlaying, tone = tone, onSeek = { vm.player.seekTo(it) })

                Controls(vm, ui, now)

                // Sleep timer and speed show here only while they are set;
                // both live in the "more" menu.
                ActiveExtras(ui.speed, onSleep = { sleepSheet = true }, onSpeed = { speedSheet = true })

                // Bottom row: lyrics, audio output, queue.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp, start = 12.dp, end = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        if (true) ToggleAction(Ic.lyricsQuote, stringResource(R.string.player_lyrics), state.mode == PlayerMode.LYRICS) {
                            state.mode = if (state.mode == PlayerMode.LYRICS) PlayerMode.ART else PlayerMode.LYRICS
                        } else Spacer(Modifier.size(48.dp))
                        ToggleAction(Ic.output, stringResource(R.string.player_output), false) { openOutputSwitcher(context) }
                        ToggleAction(Ic.queue, stringResource(R.string.player_queue), state.mode == PlayerMode.QUEUE) {
                            state.mode = if (state.mode == PlayerMode.QUEUE) PlayerMode.ART else PlayerMode.QUEUE
                        }
                    }
                }
            }
        }
    }

    if (menu) PlayerMenu(vm, now, onDismiss = { menu = false }, onSleep = { sleepSheet = true }, onSpeed = { speedSheet = true },
        onPlaylist = { playlistSheet = true }, onCollapse = onCollapse)
    if (sleepSheet) SleepSheet { sleepSheet = false }
    if (speedSheet) SpeedSheet(ui.speed, { vm.player.setSpeed(it) }) { speedSheet = false }
    if (playlistSheet && now.song != null) AddToPlaylistSheet(vm, listOf(now.song)) { playlistSheet = false }
}

// The big cover's touch area. The cover follows the finger: a swipe to the
// right goes to the next song, to the left to the previous one. Let go past
// about a third of the cover (or with a quick flick) and it springs on to that
// song; a short drag springs back. With no song that way it only gives a little.
@Composable
private fun ArtSwipeArea(now: NowItem, vm: MainViewModel, ui: PlayerUi, state: PlayerSheetState, modifier: Modifier) {
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    val motion = LocalMotion.current
    val queue by vm.player.queue.collectAsState()
    val uiNow by rememberUpdatedState(ui)
    // Read when the tap comes: pointerInput(Unit) keeps its first lambda, so
    // a captured `now` liked the song the player was opened on (1.5.1 bug).
    val nowLatest by rememberUpdatedState(now)
    val queueSize by rememberUpdatedState(queue.size)
    fun target(step: Int) = PlayerSheetState.neighbour(uiNow.index, queueSize, uiNow.repeat == Player.REPEAT_MODE_ALL, step)
    val drag = rememberDraggableState { d ->
        if (state.swipeTarget >= 0) return@rememberDraggableState
        val cur = state.artSwipe.value
        val way = if (cur + d >= 0f) 1 else -1
        val limit = state.swipePitch * 0.18f
        val next = if (target(way) >= 0) cur + d else (cur + d * 0.35f).coerceIn(-limit, limit)
        scope.launch(start = CoroutineStart.UNDISPATCHED) { state.artSwipe.snapTo(next) }
    }
    suspend fun release(velocity: Float) {
        val pitch = state.swipePitch
        val dir = PlayerSheetState.swipeDirection(state.artSwipe.value, velocity, pitch)
        val to = if (dir == 0) -1 else target(dir)
        if (to < 0) {
            if (motion.reduced) state.artSwipe.snapTo(0f)
            else state.artSwipe.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 420f), velocity)
            return
        }
        haptic(HapticFeedbackType.TextHandleMove)
        state.swipeDir = dir
        state.swipeTarget = to
        vm.player.jumpTo(to)
        if (motion.reduced) state.artSwipe.snapTo(dir * pitch)
        else state.artSwipe.animateTo(dir * pitch, spring(dampingRatio = 0.9f, stiffness = 380f), velocity)
        // The player is usually there already; give it a moment if not.
        val reached = withTimeoutOrNull(2000) { snapshotFlow { uiNow.index }.first { it == to } } != null
        state.swipeTarget = -1
        state.swipeDir = 0
        if (reached || motion.reduced) state.artSwipe.snapTo(0f)
        else state.artSwipe.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 380f))
    }
    Box(
        modifier
            .draggable(
                drag, Orientation.Horizontal,
                onDragStarted = { if (state.swipeTarget < 0) state.artSwipe.stop() },
                onDragStopped = { v -> scope.launch { release(v) } },
            )
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { val n = nowLatest; if (n.song != null || n.catalog != null) { haptic(HapticFeedbackType.LongPress); vm.toggleLike(n) } })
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
        GlassCircle(
            if (isFav) Ic.heartFilled else Ic.heart,
            stringResource(if (isFav) R.string.action_favorite_remove else R.string.cd_favorite),
            tint = if (isFav) Brand.Pink else OnArt,
            size = 32.dp, iconSize = 19.dp, overArt = true,
            onClick = onClick,
        )
    }
}

@Composable
private fun ErrorBanner(ui: PlayerUi, now: NowItem, onRetry: () -> Unit) {
    // Slow or unstable internet is said quietly (the player keeps trying by
    // itself, NetPlayback); only other failures read as an error.
    val retrying by com.navamusic.app.playback.NetPlayback.retrying.collectAsState()
    val waiting = ui.buffering && ui.playWhenReady
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(waiting, ui.current?.mediaId) {
        slow = false
        if (waiting) {
            kotlinx.coroutines.delay(SLOW_AFTER_MS)
            slow = true
        }
    }
    val network = com.navamusic.app.playback.NetPlayback.isNetworkError(ui.errorCode)
    val state = when {
        ui.errorCode != null && !network -> 2
        ui.errorCode != null && retrying -> 1
        ui.errorCode != null -> 3
        slow -> 1
        else -> 0
    }
    AnimatedVisibility(state != 0, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        val msg = when (state) {
            1 -> R.string.player_slow_net
            3 -> R.string.player_error_network
            else -> R.string.player_error
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 12.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = if (state == 1) 0.22f else 0.35f)).padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NIcon(if (state == 1) Ic.history else Ic.cloudOff, null, tint = OnArtMuted, size = 20.dp)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(msg), Modifier.weight(1f).padding(vertical = 10.dp), style = MaterialTheme.typography.bodySmall, color = if (state == 1) OnArtMuted else OnArt)
            if (state != 1) IconBtn(Ic.refresh, stringResource(R.string.action_retry), tint = OnArt, onClick = onRetry)
            else Spacer(Modifier.width(14.dp))
        }
    }
}

private const val SLOW_AFTER_MS = 4_000L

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

// Previous, play/pause, next: big glyphs with no disc behind them; a soft
// round highlight shows under the finger. Shuffle and repeat live in the
// queue.
@Composable
private fun Controls(vm: MainViewModel, ui: PlayerUi, now: NowItem) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TransportButton(Ic.prev, stringResource(R.string.cd_prev), 46.dp) { vm.player.previous() }
            Box(contentAlignment = Alignment.Center) {
                if (ui.buffering && ui.playWhenReady) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(76.dp), strokeWidth = 2.dp, color = Color.White.copy(alpha = 0.7f))
                }
                TransportButton(if (ui.playWhenReady) Ic.pause else Ic.play, stringResource(if (ui.playWhenReady) R.string.cd_pause else R.string.cd_play), 62.dp, playPause = ui.playWhenReady) {
                    vm.player.togglePlay()
                }
            }
            TransportButton(Ic.next, stringResource(R.string.cd_next), 46.dp) { vm.player.next() }
        }
    }
}

@Composable
private fun TransportButton(icon: Int, label: String, iconSize: androidx.compose.ui.unit.Dp, playPause: Boolean? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val motion = LocalMotion.current
    val haptic = rememberHaptic()
    val glow by animateFloatAsState(if (pressed) 1f else 0f, motion.tween(140), label = "glow")
    Box(
        Modifier.size(84.dp)
            .clickable(interaction, null, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = label) {
                haptic(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(76.dp).graphicsLayer { alpha = glow; scaleX = 0.8f + 0.2f * glow; scaleY = 0.8f + 0.2f * glow }.clip(CircleShape).background(Color.White.copy(alpha = 0.16f)))
        Box(Modifier.pressScale(interaction, 0.84f)) {
            if (playPause != null) PlayPauseIcon(playPause, color = OnArt, size = iconSize)
            else NIcon(icon, null, tint = OnArt, size = iconSize)
        }
    }
}

@Composable
private fun ActiveExtras(speed: Float, onSleep: () -> Unit, onSpeed: () -> Unit) {
    val sleep by SleepTimer.flow.collectAsState()
    if (!sleep.active && speed == 1f) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        if (sleep.active) SleepAction(onSleep)
        if (speed != 1f) SpeedAction(speed, onSpeed)
    }
}

// The seek line, as in Apple Music: a thin glass track with no thumb that
// swells under the finger, a fill tinted by the cover with a soft glow and,
// while playing, a slow light moving through it. The shown position glides
// between updates and holds where the finger let go until playback gets
// there, so it never jumps back. Time runs left to right in every language.
@Composable
fun GlassSeekBar(durationMs: Long, position: State<Long>, playing: Boolean, tone: com.navamusic.app.art.ArtColors?, onSeek: (Long) -> Unit) {
    val haptic = rememberHaptic()
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    // Where the user let go, until the player reports a position near it.
    var pending by remember { mutableStateOf<Float?>(null) }
    val motion = LocalMotion.current
    val grow by animateFloatAsState(if (dragFraction != null) 1f else 0f, motion.spring(0.62f, 380f), label = "grow")
    // The length as a state that is read, not captured: the glide below is
    // started once, so a value captured then (0 before the stream reported
    // its length, or the previous song's length) froze the line, empty or
    // full, until the player was closed (1.5.1 bug, GlassSeekBarTest).
    val duration = rememberUpdatedState(durationMs)
    val target by remember {
        derivedStateOf { dragFraction ?: pending ?: SeekMath.fraction(position.value, duration.value) }
    }
    LaunchedEffect(durationMs) { pending = null }
    LaunchedEffect(pending, durationMs) {
        val p = pending ?: return@LaunchedEffect
        // Give the player a moment; drop the hold once it has caught up or after 1.5 s.
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < 1500) {
            if (durationMs > 0 && kotlin.math.abs(SeekMath.fraction(position.value, durationMs) - p) * durationMs < 1200) break
            kotlinx.coroutines.delay(60)
        }
        pending = null
    }
    // Small steps follow exactly; big ones (a seek, a new song) glide.
    val shown = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        snapshotFlow { target }.collect { t ->
            if (dragFraction != null || motion.reduced || kotlin.math.abs(t - shown.value) < 0.015f) shown.snapTo(t)
            else launch { shown.animateTo(t, motion.spring(0.9f, 260f)) }
        }
    }
    val seconds by remember {
        derivedStateOf { SeekMath.elapsed(dragFraction?.let { it * duration.value }?.toLong() ?: position.value, duration.value) / 1000 }
    }
    val desc = stringResource(R.string.cd_seek)
    val tint = remember(tone) { tone?.let { androidx.compose.ui.graphics.lerp(Color(it.light), Color.White, 0.45f) } ?: Color.White }
    val glow = remember(tone) { tone?.let { Color(it.vibrant) } ?: Color.White }
    val shimmerOn = playing && !motion.reduced && dragFraction == null
    val phase = if (shimmerOn) {
        val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "shimmer")
        t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2600, easing = androidx.compose.animation.core.LinearEasing)), label = "ph")
    } else remember { mutableStateOf(-1f) }
    var lastTick by remember { mutableStateOf(-1) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(Modifier.padding(top = 18.dp)) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .semantics {
                        contentDescription = desc
                        progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(shown.value, 0f..1f)
                    }
                    .pointerInput(durationMs) {
                        detectTapGestures { o ->
                            if (durationMs > 0) {
                                haptic(HapticFeedbackType.TextHandleMove)
                                val f = (o.x / size.width).coerceIn(0f, 1f)
                                pending = f
                                onSeek((f * durationMs).toLong())
                            }
                        }
                    }
                    .pointerInput(durationMs) {
                        detectHorizontalDragGestures(
                            onDragStart = { o ->
                                haptic(HapticFeedbackType.TextHandleMove)
                                dragFraction = (o.x / size.width).coerceIn(0f, 1f)
                                lastTick = ((dragFraction ?: 0f) * 10).toInt()
                            },
                            onDragEnd = {
                                dragFraction?.let { if (durationMs > 0) { pending = it; onSeek((it * durationMs).toLong()) } }
                                dragFraction = null
                            },
                            onDragCancel = { dragFraction = null },
                        ) { change, d ->
                            change.consume()
                            val f = ((dragFraction ?: 0f) + d / size.width).coerceIn(0f, 1f)
                            dragFraction = f
                            // A light tick every tenth of the song, a firmer one at the ends.
                            val tick = (f * 10).toInt()
                            if (tick != lastTick) {
                                lastTick = tick
                                haptic(if (f <= 0f || f >= 1f) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove)
                            }
                        }
                    },
            ) {
                val h = 6.dp.toPx() + 8.dp.toPx() * grow
                val top = (size.height - h) / 2
                val r = CornerRadius(h / 2)
                val inset = 6.dp.toPx() * (1f - grow)
                val width = size.width - inset * 2
                // Track: one even translucent fill, no lighter upper edge.
                drawRoundRect(Color.White.copy(alpha = 0.18f + 0.08f * grow), topLeft = Offset(inset, top), size = Size(width, h), cornerRadius = r)
                val w = (shown.value * width).coerceIn(if (shown.value > 0f) h else 0f, width)
                if (w > 0f) {
                    // Glow under the fill, in the cover's color.
                    drawRoundRect(glow.copy(alpha = 0.16f + 0.14f * grow), topLeft = Offset(inset - 3.dp.toPx(), top - 3.dp.toPx()), size = Size(w + 6.dp.toPx(), h + 6.dp.toPx()), cornerRadius = CornerRadius(h / 2 + 3.dp.toPx()))
                    drawRoundRect(
                        Brush.horizontalGradient(listOf(tint.copy(alpha = 0.78f), Color.White.copy(alpha = 0.95f)), startX = inset, endX = inset + w),
                        topLeft = Offset(inset, top), size = Size(w, h), cornerRadius = r,
                    )
                    val p = phase.value
                    if (p >= 0f) {
                        // A soft band of light drifting along the filled part.
                        val band = 90.dp.toPx()
                        val x = inset - band + (w + band * 2) * p
                        clipRect(inset, top, inset + w, top + h) {
                            drawRect(
                                Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.55f), Color.Transparent), startX = x - band / 2, endX = x + band / 2),
                                topLeft = Offset(x - band / 2, top), size = Size(band, h),
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().graphicsLayer { translationY = 4.dp.toPx() * grow }) {
                val c = Color.White.copy(alpha = 0.55f + 0.4f * grow)
                Text(
                    formatDuration(seconds * 1000),
                    Modifier.graphicsLayer { val s = 1f + 0.12f * grow; scaleX = s; scaleY = s; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f) },
                    style = MaterialTheme.typography.labelMedium, color = c,
                )
                Spacer(Modifier.weight(1f))
                val left = SeekMath.remaining(seconds * 1000, durationMs)
                if (left != null) Text(
                    "-" + formatDuration(left),
                    Modifier.graphicsLayer { val s = 1f + 0.12f * grow; scaleX = s; scaleY = s; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f) },
                    style = MaterialTheme.typography.labelMedium, color = c,
                )
            }
        }
    }
}

// The phone's own audio output picker (speaker, headphones, Bluetooth),
// where the system offers one; otherwise its volume panel or Bluetooth.
fun openOutputSwitcher(context: android.content.Context) {
    val pkg = context.packageName
    val tries = buildList {
        add(android.content.Intent("com.android.settings.panel.action.MEDIA_OUTPUT").putExtra("com.android.settings.panel.extra.PACKAGE_NAME", pkg))
        if (android.os.Build.VERSION.SDK_INT >= 29) add(android.content.Intent(android.provider.Settings.Panel.ACTION_VOLUME))
        add(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
    }
    for (i in tries) {
        val ok = runCatching { context.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (ok) return
    }
}

@Composable
private fun ToggleAction(icon: Int, label: String, active: Boolean, onClick: () -> Unit) {
    val motion = LocalMotion.current
    val bg by animateFloatAsState(if (active) 1f else 0f, motion.spring(), label = "toggle")
    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
        if (bg > 0.01f) Box(Modifier.matchParentSize().graphicsLayer { alpha = bg }.veil(CircleShape, 0.2f))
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
