package com.navamusic.app.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.navamusic.app.R
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import androidx.compose.foundation.layout.fillMaxSize

// ---------- glass ----------
//
// A glass surface is the content behind it, blurred (Android 12+, through
// Haze and RenderEffect), under one even tint. There is no rim line, no
// highlight band and no sheen: every glass surface (mini player, tab bar,
// selected tab, round buttons, cards) is the same uniform tint from edge to
// edge. Below Android 12, on low-RAM phones, in battery saver and when the
// backdrop is not available it is a nearly opaque fill of the same tint.
// Blur runs on a downscaled copy (0.35x, 0.25x on low-end phones) with a
// modest radius, so a Helio P35-class GPU keeps up while lists scroll
// underneath.

// The app-wide backdrop: the screens under the tab bar and the mini player.
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

// The backdrop the floating bars (tab bar, mini player) blur. Screens
// register their scrolling content in it; inside screens LocalHaze is null,
// because a backdrop must never contain a glass surface that reads it.
val LocalBackdrop = staticCompositionLocalOf<HazeState?> { null }

fun Modifier.backdropSource(state: HazeState?): Modifier = if (state == null) this else hazeSource(state)

// The playing cover's colors, for the player's controls.
val LocalArtColors = staticCompositionLocalOf<com.navamusic.app.art.ArtColors?> { null }

// Whether real blur is used at all.
val LocalGlassBlur = staticCompositionLocalOf { false }

fun glassBlurSupported(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    return am?.isLowRamDevice != true
}

// Phones like the Galaxy A04 (32-bit only, Helio P35 class GPU): no lens
// shader, and a smaller, cheaper blur.
fun isLowEndDevice(context: Context): Boolean {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return true
    if (am.isLowRamDevice) return true
    if (Build.SUPPORTED_64_BIT_ABIS.isEmpty()) return true
    val mem = ActivityManager.MemoryInfo().also { runCatching { am.getMemoryInfo(it) } }
    return mem.totalMem in 1 until 3_500L * 1024 * 1024
}

val LocalLowEnd = staticCompositionLocalOf { false }

@Composable
fun rememberGlassBlur(): Boolean {
    val context = LocalContext.current
    return remember { glassBlurSupported(context) }
}

@OptIn(ExperimentalHazeApi::class)
fun Modifier.glass(
    shape: Shape,
    state: HazeState? = null,
    tint: Color? = null,
    blurRadius: Dp = 24.dp,
): Modifier = composed {
    val extra = LocalExtra.current
    val haze = state ?: LocalHaze.current
    val blur = LocalGlassBlur.current && haze != null
    val lowEnd = LocalLowEnd.current
    val bg = MaterialTheme.colorScheme.background
    val t = tint ?: extra.glassTint
    val fallback = glassFallbackOf(tint, extra.glassFallback)
    val surface = if (blur) {
        Modifier.hazeEffect(haze) {
            backgroundColor = bg
            this.blurRadius = if (lowEnd) blurRadius * 0.7f else blurRadius
            tints = listOf(HazeTint(t))
            fallbackTint = HazeTint(fallback)
            // No grain: it made the glass look uneven.
            noiseFactor = 0f
            inputScale = HazeInputScale.Fixed(if (lowEnd) 0.25f else 0.35f)
        }
    } else Modifier.background(fallback)
    this.clip(shape).then(surface)
}

// The opaque stand-in for a tint when there is no blur.
fun glassFallbackOf(tint: Color?, default: Color): Color =
    tint?.copy(alpha = (tint.alpha + 0.45f).coerceAtMost(0.96f)) ?: default

// Glass over a picture that is already soft (the player, cover cards): one
// even dark tint, no backdrop pass, no rim and no gradient.
fun veilColor(alpha: Float): Color = Color(0xFF1E1E20).copy(alpha = (alpha * 2.2f).coerceIn(0f, 0.6f))

fun Modifier.veil(shape: Shape, alpha: Float = 0.16f): Modifier =
    clip(shape).background(veilColor(alpha))

// A round glass button (44dp to the eye, 48dp to the finger).
@Composable
fun GlassCircle(
    @DrawableRes icon: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    size: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    overArt: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    Box(
        modifier
            .size(48.dp.coerceAtLeast(size))
            .clickable(interaction, null, role = Role.Button, onClickLabel = contentDescription) {
                haptic(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(size).glassPress(interaction)
                .then(if (overArt) Modifier.veil(CircleShape) else Modifier.glass(CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            NIcon(icon, contentDescription, tint = tint, size = iconSize)
        }
    }
}

// ---------- large titles ----------

// 0 while the big title is on screen, 1 once it has scrolled under the bar.
@Composable
fun rememberCollapse(list: LazyListState, distance: Dp = 56.dp): () -> Float {
    val px = with(LocalDensity.current) { distance.toPx() }
    val f by remember(list) {
        derivedStateOf {
            if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / px).coerceIn(0f, 1f)
        }
    }
    return { f }
}

// The big bold title at the top of a tab, with round actions at its end.
@Composable
fun LargeTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    collapse: () -> Float = { 0f },
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = if (LocalTitleUnderBack.current) 56.dp else 40.dp, bottom = 2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        androidx.compose.foundation.layout.Column(
            Modifier.weight(1f).graphicsLayer {
                val c = collapse()
                alpha = 1f - c
                val s = 1f - 0.08f * c
                scaleX = s; scaleY = s
            },
        ) {
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.labelLarge, color = muted)
            FitText(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, maxLines = 2, minSize = 22.sp)
        }
        actions()
    }
}

// What sits at the top of a page: no bar and no small title (the large
// title in the content is the only one). The status bar area is painted in
// the page color so scrolled content never runs under the clock, and detail
// pages keep a small round back button with their actions beside it.
@Composable
fun GlassTopBar(
    title: String,
    collapse: () -> Float,
    state: HazeState?,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box(modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().windowInsetsTopHeight(androidx.compose.foundation.layout.WindowInsets.Companion.statusBars)
                .background(MaterialTheme.colorScheme.background),
        )
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 52.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                GlassCircle(Ic.back, stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.primary, onClick = onBack)
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End, verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

// Large titles move down under a back button when the page has one.
val LocalTitleUnderBack = staticCompositionLocalOf { false }

// Long single-line text scrolls slowly instead of being cut.
fun Modifier.basicMarqueeIfLong(): Modifier = composed {
    if (LocalMotion.current.reduced) this else this.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1800, repeatDelayMillis = 2400)
}

private val Int.sp get() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)

// A tab's page: its list draws under a glass bar that its large title
// shrinks into.
@Composable
fun TabPage(title: String, list: LazyListState, onBack: (() -> Unit)? = null, content: @Composable (collapse: () -> Float) -> Unit) {
    val hz = remember { HazeState() }
    val collapse = rememberCollapse(list, 64.dp)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(hz).backdropSource(LocalBackdrop.current)) {
            androidx.compose.runtime.CompositionLocalProvider(LocalTitleUnderBack provides (onBack != null)) { content(collapse) }
        }
        GlassTopBar(title, collapse, hz, onBack = onBack)
    }
}
