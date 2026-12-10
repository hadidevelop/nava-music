package com.navamusic.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.navamusic.app.art.Artwork
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Song
import kotlin.math.abs

// What a cover is of.
@Immutable
sealed interface ArtModel {
    val key: String
    val title: String

    @Immutable data class OfSong(val song: Song) : ArtModel {
        override val key get() = "s:${song.id}"
        override val title get() = song.title
    }

    // A picture at a url (catalog songs and playlists).
    @Immutable data class OfUrl(val url: String, override val title: String) : ArtModel {
        override val key get() = "u:$url|$title"
    }

    // A link or anything else known by artist and title.
    @Immutable data class OfName(val artist: String, override val title: String) : ArtModel {
        override val key get() = "n:$artist|$title"
    }
}

private fun peek(model: ArtModel, px: Int): Bitmap? = when (model) {
    is ArtModel.OfSong -> Artwork.peekSong(model.song.id, px)
    is ArtModel.OfUrl -> Artwork.peekUrl(model.url, px)
    is ArtModel.OfName -> null
}

private suspend fun load(model: ArtModel, px: Int): Bitmap? = when (model) {
    is ArtModel.OfSong -> Artwork.song(model.song, px)
    is ArtModel.OfUrl -> Artwork.url(model.url, px)
    is ArtModel.OfName -> Artwork.byName(model.artist, model.title, px)
}

// A cover: the real picture when there is one (faded in as it arrives),
// otherwise a generated one, unique per title.
@Composable
fun Cover(
    model: ArtModel,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
    size: Dp = 56.dp,
    showTitle: Boolean = true,
    onBitmap: ((Bitmap?) -> Unit)? = null,
) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val motion = LocalMotion.current
    val initial = remember(model.key, px) { peek(model, px) }
    var bitmap by remember(model.key, px) { mutableStateOf<ImageBitmap?>(initial?.asImageBitmap()) }
    val alpha = remember(model.key, px) { Animatable(if (initial != null) 1f else 0f) }
    LaunchedEffect(model.key, px) {
        if (initial != null) {
            onBitmap?.invoke(initial)
            return@LaunchedEffect
        }
        val b = load(model, px)
        onBitmap?.invoke(b)
        if (b != null) {
            bitmap = b.asImageBitmap()
            if (motion.reduced) alpha.snapTo(1f) else alpha.animateTo(1f, tween(320))
        }
    }
    Box(modifier.clip(shape)) {
        if (alpha.value < 1f || bitmap == null) {
            GeneratedCover(model, Modifier.fillMaxSize(), showText = showTitle && size >= 100.dp, showInitial = showTitle)
        }
        bitmap?.let {
            Image(
                it, null,
                Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
                contentScale = ContentScale.Crop,
            )
        }
    }
}

// Pairs that look good together, dark enough for white text.
private val palettes = listOf(
    listOf(Color(0xFF7F5AF0), Color(0xFFFF5E8A)),
    listOf(Color(0xFF00A6A6), Color(0xFF2B3A9F)),
    listOf(Color(0xFFFF8A3D), Color(0xFFB5179E)),
    listOf(Color(0xFF3A86FF), Color(0xFF8338EC)),
    listOf(Color(0xFF06D6A0), Color(0xFF118AB2)),
    listOf(Color(0xFFEF476F), Color(0xFF6A0572)),
    listOf(Color(0xFFF77F00), Color(0xFFD62828)),
    listOf(Color(0xFF4361EE), Color(0xFF4CC9F0)),
    listOf(Color(0xFF9D4EDD), Color(0xFF240046)),
    listOf(Color(0xFF2EC4B6), Color(0xFF3D348B)),
    listOf(Color(0xFFE63946), Color(0xFF1D3557)),
    listOf(Color(0xFFFFB703), Color(0xFFFB5607)),
)

// A cover drawn from the title's hash: two colors, one of four patterns,
// and the title itself in AppFont on bigger sizes.
@Composable
fun GeneratedCover(model: ArtModel, modifier: Modifier = Modifier, showText: Boolean = true, showInitial: Boolean = true) {
    val title = model.title
    val h = remember(title) { abs(title.hashCode()) }
    val colors = palettes[h % palettes.size]
    val pattern = (h / 7) % 4
    BoxWithConstraints(
        modifier
            .background(Brush.linearGradient(colors))
            .drawBehind {
                val w = size.width
                val ht = size.height
                val ink = Color.White.copy(alpha = 0.14f)
                when (pattern) {
                    0 -> for (i in 1..6) drawCircle(ink, radius = w * 0.18f * i, center = Offset(w, 0f), style = Stroke(w * 0.035f))
                    1 -> {
                        val step = w / 6
                        for (i in -6..12) drawLine(ink, Offset(i * step, 0f), Offset(i * step + ht, ht), strokeWidth = w * 0.05f)
                    }
                    2 -> {
                        drawCircle(Color.White.copy(alpha = 0.18f), radius = w * 0.45f, center = Offset(w * 0.15f, ht * 0.2f))
                        drawCircle(Color.Black.copy(alpha = 0.16f), radius = w * 0.55f, center = Offset(w * 0.95f, ht * 1.0f))
                    }
                    else -> for (i in 0..5) {
                        val y = ht * (0.2f + i * 0.14f)
                        drawArc(ink, 180f, 180f, false, topLeft = Offset(-w * 0.1f, y - w * 0.1f), size = androidx.compose.ui.geometry.Size(w * 1.2f, w * 0.2f), style = Stroke(w * 0.03f))
                    }
                }
            },
    ) {
        if (title.isBlank() || (!showText && !showInitial)) {
            // nothing to write
        } else if (showText) {
            FitText(
                title,
                Modifier.align(Alignment.BottomStart).padding(maxWidth * 0.09f),
                style = androidx.compose.material3.MaterialTheme.typography.titleLarge.copy(
                    fontFamily = AppFont, fontWeight = FontWeight.Bold,
                    fontSize = (maxWidth.value * 0.13f).coerceIn(12f, 34f).sp,
                    lineHeight = (maxWidth.value * 0.17f).coerceIn(16f, 44f).sp,
                ),
                color = Color.White,
                maxLines = 3,
                minSize = 9.sp,
            )
        } else {
            val initial = remember(title) { firstLetter(title) }
            androidx.compose.material3.Text(
                initial,
                Modifier.align(Alignment.Center),
                color = Color.White.copy(alpha = 0.92f),
                fontFamily = AppFont,
                fontWeight = FontWeight.Bold,
                fontSize = (maxWidth.value * 0.42f).coerceIn(10f, 60f).sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun firstLetter(s: String): String {
    val t = s.trim().trimStart('(', '[', '"', '\'', '-', '.')
    if (t.isEmpty() || LibraryGrouping.isUnknown(t)) return ""
    val cp = t.codePointAt(0)
    return String(Character.toChars(cp)).uppercase()
}

fun songArt(song: Song): ArtModel = ArtModel.OfSong(song)

fun catalogArt(item: com.navamusic.app.catalog.CatalogItem): ArtModel = ArtModel.OfUrl(item.coverUrl, item.title)
