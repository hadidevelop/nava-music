package com.navamusic.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.navamusic.app.R
import com.navamusic.app.art.Artwork
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext

// The cover of the track that plays now. All of its state is keyed by the
// track: on a new track the old picture is dropped at once and the
// placeholder shows until this track's own picture arrives (at once when it
// is already in memory). A load still running for the old track is
// cancelled with it, and a result that comes back anyway is thrown away.
@Composable
fun TrackCover(
    model: ArtModel,
    size: Dp,
    modifier: Modifier = Modifier,
    peek: (ArtModel, Int) -> Bitmap? = ::peekArt,
    load: suspend (ArtModel, Int) -> Bitmap? = { m, px -> loadArt(m, px, priority = true) },
    onBitmap: (Bitmap?) -> Unit = {},
) {
    val motion = LocalMotion.current
    val px = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(400)
    val shownKey by rememberUpdatedState(model.key)
    val report by rememberUpdatedState(onBitmap)
    val gen by Artwork.generation.collectAsState()
    key(model.key, px, gen) {
        val trackKey = model.key
        val cached = remember { peek(model, px) }
        var image by remember { mutableStateOf(cached?.asImageBitmap()) }
        val alpha = remember { Animatable(if (cached != null) 1f else 0f) }
        val opaque by remember { derivedStateOf { alpha.value >= 1f } }
        val tick by Artwork.retryTick.collectAsState()
        val arrived by Artwork.arrived.collectAsState()
        // The parent hears about the new track at once: its picture, or none.
        LaunchedEffect(Unit) { report(cached) }
        LaunchedEffect(if (image == null) tick to arrived else null) {
            if (image != null) return@LaunchedEffect
            val b = load(model, px)
            currentCoroutineContext().ensureActive()
            if (b == null || shownKey != trackKey) return@LaunchedEffect
            image = b.asImageBitmap()
            report(b)
            if (motion.reduced) alpha.snapTo(1f) else alpha.animateTo(1f, tween(320))
        }
        Box(modifier) {
            if (image == null || !opaque) GeneratedCover(model, Modifier.fillMaxSize().testTag("coverPlaceholder"))
            image?.let {
                Image(
                    it, stringResource(R.string.cd_cover),
                    Modifier.fillMaxSize().testTag("coverImage").graphicsLayer { this.alpha = alpha.value },
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}
