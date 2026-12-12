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
import androidx.compose.runtime.collectAsState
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

    // A catalog song: its own cover, known by the song's id and the cover's
    // path in the repo, so every screen shares one copy whatever mirror the
    // url came from.
    @Immutable data class OfCatalog(val id: String, val coverUrl: String, override val title: String, val artist: String) : ArtModel {
        override val key get() = "c:$id|" + com.navamusic.app.catalog.Mirrors.cacheKey(coverUrl)
    }

    // A picture at a url (playlists, artist photos).
    @Immutable data class OfUrl(val url: String, override val title: String) : ArtModel {
        override val key get() = "u:" + com.navamusic.app.catalog.Mirrors.cacheKey(url) + "|$title"
    }

    // A link or anything else known by artist and title.
    @Immutable data class OfName(val artist: String, override val title: String) : ArtModel {
        override val key get() = "n:$artist|$title"
    }
}

fun peekArt(model: ArtModel, px: Int): Bitmap? = when (model) {
    is ArtModel.OfSong -> Artwork.peekSong(model.song.id, px)
    is ArtModel.OfCatalog -> Artwork.peekCatalog(model.id, model.coverUrl, px)
    is ArtModel.OfUrl -> Artwork.peekUrl(model.url, px)
    is ArtModel.OfName -> null
}

suspend fun loadArt(model: ArtModel, px: Int, priority: Boolean = false): Bitmap? = when (model) {
    is ArtModel.OfSong -> Artwork.song(model.song, px, priority = priority)
    // A catalog song without a cover of its own is looked up by name.
    is ArtModel.OfCatalog -> if (model.coverUrl.isNotBlank()) Artwork.catalog(model.id, model.coverUrl, px)
        else Artwork.byName(model.artist, model.title, px)
    is ArtModel.OfUrl -> Artwork.url(model.url, px)
    is ArtModel.OfName -> Artwork.byName(model.artist, model.title, px)
}

// A cover: the real picture when there is one (faded in as it arrives),
// otherwise a quiet placeholder. A missing picture is asked for again when
// Artwork says it is worth it (network back, VPN on, retry time reached).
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
    // A reported or cleared cover makes every cover load again.
    val gen by Artwork.generation.collectAsState()
    val initial = remember(model.key, px, gen) { peekArt(model, px) }
    var bitmap by remember(model.key, px, gen) { mutableStateOf<ImageBitmap?>(initial?.asImageBitmap()) }
    val alpha = remember(model.key, px, gen) { Animatable(if (initial != null) 1f else 0f) }
    val tick by Artwork.retryTick.collectAsState()
    // A row reused for another song never shows the previous song's cover:
    // a load that finishes after the row moved on is dropped.
    val shownKey by androidx.compose.runtime.rememberUpdatedState(model.key)
    LaunchedEffect(model.key, px, gen, if (bitmap == null) tick else -1) {
        if (bitmap != null) {
            if (initial != null) onBitmap?.invoke(initial)
            return@LaunchedEffect
        }
        val asked = model.key
        val b = loadArt(model, px)
        if (asked != shownKey) return@LaunchedEffect
        onBitmap?.invoke(b)
        if (b != null) {
            bitmap = b.asImageBitmap()
            if (motion.reduced) alpha.snapTo(1f) else alpha.animateTo(1f, tween(420))
        }
    }
    Box(modifier.clip(shape)) {
        if (alpha.value < 1f || bitmap == null) {
            GeneratedCover(model, Modifier.fillMaxSize())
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

// The placeholder: a soft wash of two related colors picked from the
// title (so each song keeps its own) and a small note in the middle.
@Composable
fun GeneratedCover(model: ArtModel, modifier: Modifier = Modifier) {
    val title = model.title
    val dark = LocalExtra.current.dark
    val colors = remember(title, dark) {
        val hue = (abs(title.hashCode()) % 360).toFloat()
        Color.hsv(hue, 0.28f, if (dark) 0.44f else 0.80f) to Color.hsv((hue + 28f) % 360f, 0.36f, if (dark) 0.25f else 0.60f)
    }
    BoxWithConstraints(
        modifier.drawBehind {
            drawRect(Brush.radialGradient(listOf(colors.first, colors.second), center = Offset(size.width * 0.3f, size.height * 0.25f), radius = size.maxDimension * 0.95f))
        },
        contentAlignment = Alignment.Center,
    ) {
        NIcon(Ic.note, null, tint = Color.White.copy(alpha = 0.6f), size = (maxWidth * 0.32f).coerceIn(12.dp, 72.dp))
    }
}


fun songArt(song: Song): ArtModel = ArtModel.OfSong(song)

fun catalogArt(item: com.navamusic.app.catalog.CatalogItem): ArtModel = ArtModel.OfCatalog(item.id, item.coverUrl, item.title, item.artist)
