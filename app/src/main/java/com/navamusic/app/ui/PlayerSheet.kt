package com.navamusic.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.navamusic.app.R
import com.navamusic.app.art.ArtColors
import com.navamusic.app.art.Artwork
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class PlayerMode { ART, LYRICS, QUEUE }

@Stable
class PlayerSheetState {
    // 0 = mini player, 1 = full player.
    val progress = Animatable(0f)
    var mode by mutableStateOf(PlayerMode.ART)
    // True while a finger moves the sheet; nothing settles it meanwhile.
    var dragging by mutableStateOf(false)
    val expanded get() = progress.targetValue > 0.5f

    // The big cover's sideways swipe in px (finger to the right is positive).
    // While the player moves to the song the swipe chose, swipeTarget is that
    // song's queue index and swipeDir the direction (1 next, -1 previous).
    val artSwipe = Animatable(0f)
    var swipeTarget by mutableIntStateOf(-1)
    var swipeDir by mutableIntStateOf(0)
    // One cover width plus the gap between covers.
    var swipePitch by mutableFloatStateOf(1f)

    // Where the playing song's cover sits. Once the player is on the chosen
    // song the offset counts from that song, so the picture never jumps.
    fun coverOffset(index: Int): Float =
        if (swipeTarget >= 0 && index == swipeTarget) artSwipe.value - swipeDir * swipePitch else artSwipe.value

    suspend fun expand(reduced: Boolean, velocity: Float = 0f) {
        if (reduced) progress.snapTo(1f) else progress.animateTo(1f, SheetSpring, velocity)
    }

    suspend fun collapse(reduced: Boolean, velocity: Float = 0f) {
        if (reduced) progress.snapTo(0f) else progress.animateTo(0f, SheetSpring, velocity)
    }

    // Where a released sheet goes: a fling decides, otherwise the nearer end.
    // velocityPx is the finger's speed (down is positive).
    suspend fun settle(reduced: Boolean, velocityPx: Float, travelPx: Float) {
        val v = -velocityPx / travelPx.coerceAtLeast(1f)
        if (settleTarget(progress.value, velocityPx) == 1f) expand(reduced, v) else collapse(reduced, v)
    }

    companion object {
        val SheetSpring = spring<Float>(dampingRatio = 0.92f, stiffness = 340f)

        // The queue index one step away (1 next, -1 previous), or -1 for none.
        fun neighbour(index: Int, size: Int, repeatAll: Boolean, step: Int): Int {
            if (index !in 0 until size) return -1
            val n = index + step
            return when {
                n in 0 until size -> n
                repeatAll && size > 1 -> (n + size) % size
                else -> -1
            }
        }

        // Which way a released cover goes: 1 next, -1 previous, 0 back.
        // A swipe to the right means the next song.
        fun swipeDirection(offset: Float, velocityPx: Float, pitch: Float): Int = when {
            offset > pitch * 0.3f || (velocityPx > 800f && offset > 0f) -> 1
            offset < -pitch * 0.3f || (velocityPx < -800f && offset < 0f) -> -1
            else -> 0
        }

        fun settleTarget(progress: Float, velocityPx: Float): Float = when {
            velocityPx < -700f -> 1f
            velocityPx > 700f -> 0f
            progress >= 0.5f -> 1f
            else -> 0f
        }
    }
}

// Drags the sheet with the finger and always lets go at one end. Each move
// is applied at once (not queued on the main loop), so a move that arrives
// late can never stop the settle animation and leave the sheet halfway.
fun Modifier.sheetDrag(state: PlayerSheetState, travelPx: () -> Float, reduced: Boolean, scope: kotlinx.coroutines.CoroutineScope): Modifier =
    composed {
        val drag = rememberDraggableState { delta ->
            if (!state.dragging) return@rememberDraggableState
            val next = (state.progress.value - delta / travelPx().coerceAtLeast(1f)).coerceIn(0f, 1f)
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { state.progress.snapTo(next) }
        }
        // Safety net: whatever stopped the motion (a cancelled gesture, a
        // new screen), a sheet left between the ends goes to the nearer one.
        LaunchedEffect(state) {
            androidx.compose.runtime.snapshotFlow { Triple(state.dragging, state.progress.isRunning, state.progress.value) }
                .collect { (dragging, running, value) ->
                    if (!dragging && !running && value > 0.0005f && value < 0.9995f) state.settle(reduced, 0f, travelPx())
                }
        }
        draggable(
            drag, Orientation.Vertical,
            onDragStarted = {
                state.dragging = true
                state.progress.stop()
            },
            onDragStopped = { v ->
                state.dragging = false
                state.settle(reduced, v, travelPx())
            },
        )
    }

private val MiniHeight = 60.dp
private val MiniArt = 44.dp
private val MiniMargin = 14.dp

// The player: a mini bar above the tabs that grows into the full player.
// The cover is one element that moves and scales between the two (and to a
// small corner spot for lyrics and queue), so the change reads as one motion.
@Composable
fun PlayerSheet(vm: MainViewModel, state: PlayerSheetState, bottomBarHeight: Dp, modifier: Modifier = Modifier) {
    val ui by vm.player.flow.collectAsState()
    val now = rememberNowItem(ui) { vm.songById(it) } ?: return
    val motion = LocalMotion.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val haptic = rememberHaptic()
    val settings = LocalSettings.current

    BackHandler(enabled = state.expanded) {
        if (state.mode != PlayerMode.ART) state.mode = PlayerMode.ART
        else scope.launch { state.collapse(motion.reduced) }
    }

    // Cover colors for the player's background.
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var colors by remember { mutableStateOf<ArtColors?>(null) }
    LaunchedEffect(bitmap, settings.artColors) {
        val b = bitmap
        colors = if (b != null && settings.artColors) runCatching { Artwork.colors("bmp:" + System.identityHashCode(b), b) }.getOrNull() else null
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val fullH = constraints.maxHeight.toFloat()
        val fullW = constraints.maxWidth.toFloat()
        val miniHpx = with(density) { MiniHeight.toPx() }
        val collapsedTop = fullH - with(density) { (bottomBarHeight + 8.dp).toPx() } - miniHpx
        val travel = collapsedTop.coerceAtLeast(1f)
        // Read in composition only as yes/no, so a drag does not recompose.
        val showBg by remember { derivedStateOf { state.progress.value > 0.001f } }
        val showMini by remember { derivedStateOf { state.progress.value < 0.5f } }
        val showFull by remember { derivedStateOf { state.progress.value > 0.02f } }
        val settled by remember { derivedStateOf { state.progress.value > 0.98f } }

        val travelNow by androidx.compose.runtime.rememberUpdatedState(travel)

        // Where the cover sits: measured from the full player's layout.
        var sheetCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        var bigRect by remember { mutableStateOf<Rect?>(null) }
        var smallRect by remember { mutableStateOf<Rect?>(null) }
        val modeP = remember { Animatable(0f) }
        LaunchedEffect(state.mode) {
            val t = if (state.mode == PlayerMode.ART) 0f else 1f
            if (motion.reduced) modeP.snapTo(t) else modeP.animateTo(t, spring(0.82f, 380f))
        }
        val playScale by animateFloatAsState(if (ui.playWhenReady) 1f else 0.86f, motion.spring(0.62f, 260f), label = "artScale")

        val cornerPx = with(density) { 30.dp.toPx() }
        val marginPx = with(density) { MiniMargin.toPx() }
        val sheetClip = remember(fullW, collapsedTop) {
            object : Shape {
                override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
                    val pp = state.progress.value.coerceIn(0f, 1f)
                    val h = lerp(miniHpx, size.height, pp)
                    val m = lerp(marginPx, 0f, pp)
                    val r = lerp(cornerPx, 0f, pp)
                    return Outline.Rounded(RoundRect(m, 0f, size.width - m, h, CornerRadius(r)))
                }
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = lerp(collapsedTop, 0f, state.progress.value.coerceIn(0f, 1f))
                    shape = sheetClip
                    clip = true
                }
                .onPlaced { sheetCoords = it }
                .sheetDrag(state, { travelNow }, motion.reduced, scope),
        ) {
            // Backgrounds: the mini player's glass capsule, then the full
            // player's moving cover colors over it.
            Box(
                Modifier.fillMaxWidth().height(MiniHeight).padding(horizontal = MiniMargin)
                    .graphicsLayer { alpha = (1f - state.progress.value * 2.5f).coerceIn(0f, 1f) }
                    .glass(RoundedCornerShape(30.dp)),
            )
            if (showBg) {
                // An opaque base first, so the screens never show through a
                // half-open player; the cover colors fade in over it.
                val base = MaterialTheme.colorScheme.background
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = (state.progress.value * 6f).coerceIn(0f, 1f) }.background(lerp(base, Color.Black, 0.55f)))
                ArtBackground(colors, bitmap, Modifier.fillMaxSize().graphicsLayer { alpha = (state.progress.value * 3f).coerceIn(0f, 1f) }, animate = settled)
            }

            // Mini bar contents.
            if (showMini) {
                MiniBar(vm, ui, now, Modifier.graphicsLayer { alpha = (1f - state.progress.value * 3f).coerceIn(0f, 1f) }, onOpen = {
                    haptic(HapticFeedbackType.TextHandleMove)
                    scope.launch { state.expand(motion.reduced) }
                })
            }

            // Full player.
            if (showFull) androidx.compose.runtime.CompositionLocalProvider(LocalArtColors provides colors) {
                NowPlaying(
                    vm, ui, now, state,
                    Modifier.fillMaxSize().graphicsLayer { alpha = ((state.progress.value - 0.25f) / 0.5f).coerceIn(0f, 1f) },
                    onArtArea = { coords ->
                        val sc = sheetCoords ?: return@NowPlaying
                        if (!coords.isAttached || !sc.isAttached) return@NowPlaying
                        val pos = sc.localPositionOf(coords, Offset.Zero)
                        val w = coords.size.width.toFloat()
                        val h = coords.size.height.toFloat()
                        val side = minOf(w - with(density) { 48.dp.toPx() }, h - with(density) { 8.dp.toPx() }).coerceAtLeast(1f)
                        bigRect = Rect(Offset(pos.x + (w - side) / 2, pos.y + (h - side) / 2), Size(side, side))
                    },
                    onSmallArt = { coords ->
                        val sc = sheetCoords ?: return@NowPlaying
                        if (!coords.isAttached || !sc.isAttached) return@NowPlaying
                        val pos = sc.localPositionOf(coords, Offset.Zero)
                        smallRect = Rect(pos, Size(coords.size.width.toFloat(), coords.size.height.toFloat()))
                    },
                    onCollapse = { scope.launch { state.collapse(motion.reduced) } },
                )
            }

            // The one cover, moving between its places.
            val miniSide = with(density) { MiniArt.toPx() }
            val miniInset = with(density) { (MiniMargin + 8.dp).toPx() }
            val miniLeft = if (rtl) fullW - miniInset - miniSide else miniInset
            val miniRect = Rect(Offset(miniLeft, (miniHpx - miniSide) / 2), Size(miniSide, miniSide))
            val statusTop = WindowInsets.statusBars.getTop(density).toFloat()
            val big = bigRect ?: run {
                val side = minOf(fullW - with(density) { 56.dp.toPx() }, fullH * 0.42f)
                Rect(Offset((fullW - side) / 2, statusTop + with(density) { 88.dp.toPx() }), Size(side, side))
            }
            val small = smallRect ?: Rect(Offset(if (rtl) fullW - miniSide - marginPx * 2 else marginPx * 2, big.top), Size(miniSide, miniSide))
            val artBox = big.size.width
            val artDp = with(density) { artBox.toDp() }
            val gapPx = with(density) { 24.dp.toPx() }
            SideEffect { state.swipePitch = big.width + gapPx }
            // Places a cover: between the mini, big and corner spots, moved
            // sideways by shift while the big cover is swiped.
            val place: GraphicsLayerScope.(Float, Boolean) -> Unit = { shift, main ->
                val pp = state.progress.value.coerceIn(0f, 1f)
                val mp = modeP.value
                val fullRect = lerpRect(big, small, mp)
                val r = lerpRect(miniRect, fullRect, pp)
                val breathe = lerp(1f, playScale, pp * (1f - mp))
                val s = r.width / artBox * breathe
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = s
                scaleY = s
                translationX = r.left + (r.width - r.width * breathe) / 2 + shift * pp * (1f - mp)
                translationY = r.top + (r.width - r.width * breathe) / 2
                // Corners: 9dp in the mini player, 14dp big, 8dp beside lyrics/queue.
                val wantDp = lerp(lerp(9f, 14f, pp), 8f, mp * pp)
                shape = RoundedCornerShape((wantDp * this.density / s).coerceAtLeast(0f))
                clip = true
                shadowElevation = if (main) lerp(0f, 24f, pp * (1f - mp)) * this.density else 0f
            }
            // The songs a swipe brings in: the next one from the left (a swipe
            // to the right), the previous one from the right. Composed while the
            // big cover shows, so their pictures are ready before a finger moves.
            val queue by vm.player.queue.collectAsState()
            val repeatAll = ui.repeat == androidx.media3.common.Player.REPEAT_MODE_ALL
            val unknown = stringResource(R.string.unknown_artist)
            val nextIdx = PlayerSheetState.neighbour(ui.index, queue.size, repeatAll, 1)
            val prevIdx = PlayerSheetState.neighbour(ui.index, queue.size, repeatAll, -1)
            val nextNow = remember(queue, nextIdx) { queue.getOrNull(nextIdx)?.let { nowItemOf(it, { id -> vm.songById(id) }, unknown) } }
            val prevNow = remember(queue, prevIdx) { queue.getOrNull(prevIdx)?.let { nowItemOf(it, { id -> vm.songById(id) }, unknown) } }
            val index = ui.index
            Box(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
                if (showFull && state.mode == PlayerMode.ART) {
                    nextNow?.let { n ->
                        Box(Modifier.size(artDp).graphicsLayer {
                            place(state.coverOffset(index) - state.swipePitch, false)
                            alpha = if (state.artSwipe.value != 0f || state.swipeTarget >= 0) 1f else 0f
                        }) { TrackCover(n.art, artDp, Modifier.fillMaxSize()) }
                    }
                    prevNow?.let { p ->
                        Box(Modifier.size(artDp).graphicsLayer {
                            place(state.coverOffset(index) + state.swipePitch, false)
                            alpha = if (state.artSwipe.value != 0f || state.swipeTarget >= 0) 1f else 0f
                        }) { TrackCover(p.art, artDp, Modifier.fillMaxSize()) }
                    }
                }
                Box(
                    Modifier
                        .size(artDp)
                        .graphicsLayer { place(state.coverOffset(index), true) }
                        .then(
                            if (showMini) Modifier.clickable(remember { MutableInteractionSource() }, null) {
                                scope.launch { state.expand(motion.reduced) }
                            } else Modifier,
                        ),
                ) {
                    TrackCover(now.art, artDp, Modifier.fillMaxSize()) { bitmap = it }
                }
            }
        }
    }
}

private fun lerpRect(a: Rect, b: Rect, t: Float) = Rect(
    lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t),
)

// The full player's background: the cover blurred (a tiny copy stretched,
// cheap on any phone) under two slowly drifting color glows and a scrim
// that keeps white text readable.
@Composable
fun ArtBackground(colors: ArtColors?, bitmap: Bitmap?, modifier: Modifier = Modifier, animate: Boolean = true) {
    val motion = LocalMotion.current
    val base = MaterialTheme.colorScheme.surfaceContainerLowest
    val c1 by animateColorAsState(colors?.let { Color(it.vibrant) } ?: Brand.Violet, tween(900), label = "c1")
    val c2 by animateColorAsState(colors?.let { Color(it.dominant) } ?: Brand.Pink, tween(900), label = "c2")
    val c3 by animateColorAsState(colors?.let { Color(it.dark) } ?: Color(0xFF1A1033), tween(900), label = "c3")
    val tiny = remember(bitmap) {
        bitmap?.let { runCatching { Bitmap.createScaledBitmap(it, 12, 12, true).asImageBitmap() }.getOrNull() }
    }
    val saving by com.navamusic.app.power.PowerSaver.saving.collectAsState()
    val t = rememberInfiniteTransition(label = "bg")
    val phase by if (animate && !motion.reduced && !saving) t.animateFloat(0f, 1f, infiniteRepeatable(tween(26000, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    else remember { mutableStateOf(0.3f) }
    Box(modifier.background(base)) {
        if (tiny != null) {
            Image(
                tiny, null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.85f },
                contentScale = ContentScale.Crop, filterQuality = FilterQuality.Low,
            )
        }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // A slow mesh: three soft color fields drifting on their own paths.
            val a = phase * 2f * Math.PI.toFloat()
            drawRect(Brush.verticalGradient(listOf(c3.copy(alpha = 0.50f), c3.copy(alpha = 0.80f))))
            fun blob(c: Color, cx: Float, cy: Float, r: Float, alpha: Float) =
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = alpha), c.copy(alpha = alpha * 0.35f), Color.Transparent), center = Offset(cx, cy), radius = r), radius = r, center = Offset(cx, cy))
            blob(c1, w * (0.25f + 0.35f * kotlin.math.sin(a)), h * (0.18f + 0.08f * kotlin.math.cos(a)), w * 1.0f, 0.62f)
            blob(c2, w * (0.85f - 0.30f * kotlin.math.cos(a * 0.7f)), h * (0.62f + 0.10f * kotlin.math.sin(a)), w * 1.05f, 0.50f)
            blob(c1, w * (0.10f + 0.25f * kotlin.math.cos(a * 1.3f)), h * (0.92f - 0.06f * kotlin.math.sin(a)), w * 0.8f, 0.35f)
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.05f), Color.Black.copy(alpha = 0.18f), Color.Black.copy(alpha = 0.50f))))
        }
    }
}

@Composable
private fun MiniBar(vm: MainViewModel, ui: com.navamusic.app.playback.PlayerUi, now: NowItem, modifier: Modifier, onOpen: () -> Unit) {
    val density = LocalDensity.current
    val haptic = rememberHaptic()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var dx by remember { mutableStateOf(0f) }
    val swipe = with(density) { 72.dp.toPx() }
    val pos by rememberPosition(vm.player, ui)
    Box(
        modifier
            .fillMaxWidth()
            .height(MiniHeight)
            .padding(horizontal = MiniMargin)
            .clip(RoundedCornerShape(30.dp))
            .testTag("miniPlayer")
            .clickable(onClick = onOpen)
            .pointerInput(now.key) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (abs(dx) > swipe) {
                            // Same as the big cover: to the right is the next song.
                            val u = vm.player.flow.value
                            val to = PlayerSheetState.neighbour(u.index, vm.player.queue.value.size, u.repeat == androidx.media3.common.Player.REPEAT_MODE_ALL, if (dx > 0) 1 else -1)
                            if (to >= 0) {
                                haptic(HapticFeedbackType.LongPress)
                                vm.player.jumpTo(to)
                            }
                        }
                        dx = 0f
                    },
                    onDragCancel = { dx = 0f },
                ) { _, d -> dx += d }
            },
    ) {
        Row(
            Modifier.fillMaxSize().graphicsLayer { translationX = dx * 0.35f },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(8.dp + MiniArt + 12.dp))
            Column(Modifier.weight(1f)) {
                // One line each; a long title glides instead of being cut.
                androidx.compose.material3.Text(now.title, Modifier.basicMarqueeIfLong(), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                androidx.compose.material3.Text(now.subtitle, Modifier.basicMarqueeIfLong(), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, softWrap = false)
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlayButtonSmall(ui.playWhenReady, ui.buffering) { vm.player.togglePlay() }
                    IconBtn(Ic.next, stringResource(R.string.cd_next)) { vm.player.next() }
                }
            }
        }
        // A hairline of progress along the bottom edge.
        if (ui.durationMs > 0) {
            val accent = MaterialTheme.colorScheme.primary
            Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 1.dp).height(2.dp)) {
                val f = (pos.toFloat() / ui.durationMs).coerceIn(0f, 1f)
                drawRoundRect(Color.Gray.copy(alpha = 0.18f), cornerRadius = CornerRadius(size.height))
                val w = size.width * f
                drawRoundRect(accent, topLeft = Offset(if (rtl) 0f else 0f, 0f), size = Size(w, size.height), cornerRadius = CornerRadius(size.height))
            }
        }
    }
}

@Composable
private fun PlayButtonSmall(playing: Boolean, buffering: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.size(48.dp).pressScale(interaction, 0.84f).clip(RoundedCornerShape(24.dp))
            .clickable(interaction, androidx.compose.material3.ripple(), onClickLabel = stringResource(if (playing) R.string.cd_pause else R.string.cd_play), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering && playing) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(36.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.primary)
        }
        PlayPauseIcon(playing, size = 30.dp)
    }
}

// The sound-bar seek line: bars whose heights come from the song's id (the
// same song always looks the same), filled up to where it plays.
fun waveformHeights(seed: Int, count: Int): FloatArray {
    val r = java.util.Random(seed.toLong())
    val raw = FloatArray(count) { 0.25f + r.nextFloat() * 0.75f }
    // Smooth so it reads like a waveform, not noise.
    return FloatArray(count) { i ->
        val a = raw[(i - 1).coerceAtLeast(0)]
        val b = raw[i]
        val c = raw[(i + 1).coerceAtMost(count - 1)]
        (a + 2 * b + c) / 4f
    }
}
