package com.navamusic.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.navamusic.app.R
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import java.util.Locale

// ---------- formatting ----------

fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, s)
    else String.format(Locale.getDefault(), "%d:%02d", m, s)
}

fun num(n: Number): String = String.format(Locale.getDefault(), "%d", n.toLong())

@Composable
fun artistName(s: String) = if (LibraryGrouping.isUnknown(s)) stringResource(R.string.unknown_artist) else s

@Composable
fun albumName(s: String) = if (LibraryGrouping.isUnknown(s)) stringResource(R.string.unknown_album) else s

@Composable
fun totalTime(ms: Long): String {
    val min = ms / 60000
    return if (min >= 60) stringResource(R.string.duration_h_m, num(min / 60), num(min % 60))
    else stringResource(R.string.duration_m, num(min))
}

// ---------- motion helpers ----------

// Shrinks a little under the finger, springs back.
fun Modifier.pressScale(interaction: MutableInteractionSource, scale: Float = 0.96f): Modifier = composed {
    val pressed by interaction.collectIsPressedAsState()
    val motion = LocalMotion.current
    val s by animateFloatAsState(if (pressed) scale else 1f, motion.bouncy(), label = "press")
    graphicsLayer { scaleX = s; scaleY = s }
}

// List items rise and fade in the first time a screen shows them; only the
// first dozen, so long lists scroll at full speed.
class EnterTracker {
    private val seen = HashSet<Any>()
    fun firstTime(key: Any): Boolean = seen.add(key)
}

@Composable
fun rememberEnterTracker() = remember { EnterTracker() }

fun Modifier.enterAnim(tracker: EnterTracker, key: Any, index: Int): Modifier = composed {
    val motion = LocalMotion.current
    val animate = remember(key) { tracker.firstTime(key) && index < 12 && !motion.reduced }
    val p = remember(key) { Animatable(if (animate) 0f else 1f) }
    if (animate) {
        LaunchedEffect(key) {
            kotlinx.coroutines.delay(index * 28L)
            p.animateTo(1f, tween(360, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }
    graphicsLayer {
        alpha = p.value
        translationY = (1f - p.value) * 24.dp.toPx()
    }
}

// ---------- building blocks ----------

@Composable
fun IconBtn(
    @DrawableRes icon: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    size: Dp = 24.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    Box(
        modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .pressScale(interaction, 0.86f)
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(bounded = true),
                enabled = enabled,
                role = Role.Button,
                onClickLabel = contentDescription,
            ) {
                haptic(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        NIcon(icon, contentDescription, tint = if (enabled) tint else tint.copy(alpha = 0.38f), size = size)
    }
}

// Animated bars for the song that plays now.
@Composable
fun PlayingBars(playing: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val motion = LocalMotion.current
    val t = rememberInfiniteTransition(label = "bars")
    val phase by if (playing && !motion.reduced) t.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    else remember { androidx.compose.runtime.mutableFloatStateOf(0.25f) }
    Canvas(modifier.size(18.dp)) {
        val w = size.width / 5
        for (i in 0 until 3) {
            val v = 0.3f + 0.7f * (0.5f + 0.5f * kotlin.math.sin((phase * 2 * Math.PI + i * 2.1).toFloat()))
            val bh = size.height * v
            drawRoundRect(
                color,
                topLeft = androidx.compose.ui.geometry.Offset(i * 2 * w, size.height - bh),
                size = androidx.compose.ui.geometry.Size(w, bh),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(w / 2),
            )
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FitText(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2)
        if (action != null && onAction != null) {
            Box(
                Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(onClick = onAction).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
fun SongRow(
    song: Song,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    showCover: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .combinedClickable(
                interactionSource = interaction,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick,
                onLongClick = {
                    haptic(HapticFeedbackType.LongPress)
                    onMore()
                },
            )
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        if (showCover) {
            Box(contentAlignment = Alignment.Center) {
                Cover(songArt(song), Modifier.size(52.dp), RoundedCornerShape(10.dp), 52.dp)
                if (isCurrent) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                        PlayingBars(isPlaying, color = Color.White)
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            FitText(
                song.title,
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
            )
            FitText(
                artistName(song.artist),
                style = MaterialTheme.typography.bodySmall,
                color = muted,
                maxLines = 1,
                minSize = 9.sp,
            )
        }
        trailing?.invoke(this)
        IconBtn(Ic.more, stringResource(R.string.action_more), tint = muted, onClick = onMore)
    }
}

@Composable
fun EmptyState(
    @DrawableRes icon: Int,
    title: String,
    body: String?,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val motion = LocalMotion.current
    val t = rememberInfiniteTransition(label = "float")
    val y by if (motion.reduced) remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    else t.animateFloat(-6f, 6f, infiniteRepeatable(tween(2200), RepeatMode.Reverse), label = "y")
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .graphicsLayer { translationY = y * density }
                .size(112.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(Brand.Violet.copy(alpha = 0.35f), Brand.Pink.copy(alpha = 0.25f)))),
            contentAlignment = Alignment.Center,
        ) {
            NIcon(icon, null, tint = Color.White, size = 48.dp)
        }
        Spacer(Modifier.size(20.dp))
        FitText(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 3)
        if (body != null) {
            Spacer(Modifier.size(8.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = muted, textAlign = TextAlign.Center)
        }
        if (action != null && onAction != null) {
            Spacer(Modifier.size(20.dp))
            GradientButton(action, onClick = onAction)
        }
    }
}

@Composable
fun GradientButton(text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    Row(
        modifier
            .heightIn(min = 52.dp)
            .pressScale(interaction)
            .clip(RoundedCornerShape(26.dp))
            .background(Brand.gradient)
            .clickable(interaction, androidx.compose.material3.ripple(color = Color.White), role = Role.Button) {
                haptic(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            NIcon(icon, null, tint = Color.White, size = 22.dp)
            Spacer(Modifier.width(8.dp))
        }
        FitText(text, style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 2, textAlign = TextAlign.Center)
    }
}

@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .heightIn(min = 52.dp)
            .pressScale(interaction)
            .clip(RoundedCornerShape(26.dp))
            .background(LocalExtra.current.cardStrong)
            .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            NIcon(icon, null, size = 22.dp)
            Spacer(Modifier.width(8.dp))
        }
        FitText(text, style = MaterialTheme.typography.titleSmall, maxLines = 2, textAlign = TextAlign.Center)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, onClick: () -> Unit) {
    val motion = LocalMotion.current
    val bg by androidx.compose.animation.animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else LocalExtra.current.card, motion.tween(200), label = "chip",
    )
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp)
            .pressScale(interaction)
            .clip(RoundedCornerShape(20.dp))
            .background(bg)
            .then(if (selected) Modifier else Modifier.border(1.dp, LocalExtra.current.hairline, RoundedCornerShape(20.dp)))
            .clickable(interaction, androidx.compose.material3.ripple(), role = Role.Tab, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            NIcon(icon, null, tint = fg, size = 18.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, softWrap = false)
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconBtn(Ic.back, stringResource(R.string.action_back), onClick = onBack)
        else Spacer(Modifier.width(16.dp))
        FitText(title, Modifier.weight(1f).padding(horizontal = 4.dp), style = MaterialTheme.typography.titleLarge, maxLines = 2)
        actions()
    }
}

val ScreenBottomPadding = PaddingValues(bottom = 180.dp)
