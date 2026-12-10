package com.navamusic.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.navamusic.app.R
import com.navamusic.app.art.Artwork
import com.navamusic.app.data.Album
import com.navamusic.app.data.Song

// The colors a cover gives once it has loaded (Palette), or null.
@Composable
fun rememberArtTone(): Pair<Color?, (Bitmap?) -> Unit> {
    var tone by remember { mutableStateOf<Color?>(null) }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(bmp) {
        val b = bmp ?: return@LaunchedEffect
        tone = runCatching { Artwork.colors("tone:" + System.identityHashCode(b), b) }.getOrNull()?.let {
            // Deep enough for white text, still the cover's own hue.
            lerp(Color(it.dominant), Color.Black, 0.35f)
        }
    }
    return tone to { b: Bitmap? -> bmp = b }
}

// A big square card: the cover on top, and a footer in the cover's own color
// carrying the title in white.
@Composable
fun TopPickCard(
    caption: String,
    title: String,
    subtitle: String,
    art: ArtModel,
    fallback: Color,
    onClick: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 248.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    val (tone, onBitmap) = rememberArtTone()
    val footer = tone ?: fallback
    Column(modifier.width(width)) {
        Text(caption, style = MaterialTheme.typography.labelMedium, color = muted, maxLines = 1, modifier = Modifier.padding(bottom = 6.dp, start = 2.dp))
        Column(
            Modifier
                .pressScale(interaction)
                .shadow(14.dp, RoundedCornerShape(16.dp), ambientColor = footer, spotColor = footer)
                .clip(RoundedCornerShape(16.dp))
                .background(footer)
                .combinedClickable(interaction, null, onClick = onClick, onLongClick = { haptic(HapticFeedbackType.LongPress); onPlay() }),
        ) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                Cover(art, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), width, showTitle = true, onBitmap = onBitmap)
                // The cover melts into the footer color.
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(72.dp).background(Brush.verticalGradient(listOf(Color.Transparent, footer))))
                Box(
                    Modifier.align(Alignment.TopEnd).padding(10.dp).size(36.dp).veil(CircleShape, 0.22f)
                        .combinedClickable(onClick = { haptic(HapticFeedbackType.LongPress); onPlay() }, onClickLabel = stringResource(R.string.action_play)),
                    contentAlignment = Alignment.Center,
                ) { NIcon(Ic.play, stringResource(R.string.action_play), tint = Color.White, size = 20.dp) }
            }
            Column(Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 14.dp)) {
                FitText(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp), color = Color.White, maxLines = 2, minSize = 12.sp)
                FitText(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.78f), maxLines = 2, minSize = 9.sp)
            }
        }
    }
}

// A cover with its title and artist under it, for shelves and grids.
@Composable
fun AlbumTile(art: ArtModel, title: String, subtitle: String?, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 158.dp, onLongClick: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.combinedClickable(interaction, null, onClick = onClick, onLongClick = onLongClick).pressScale(interaction, 0.97f)) {
        Cover(
            art,
            Modifier.fillMaxWidth().aspectRatio(1f).shadow(6.dp, RoundedCornerShape(10.dp), ambientColor = Color.Black.copy(alpha = 0.2f), spotColor = Color.Black.copy(alpha = 0.25f)),
            RoundedCornerShape(10.dp), size,
        )
        Spacer(Modifier.size(7.dp))
        FitText(title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp), maxLines = 1, minSize = 10.sp)
        if (subtitle != null) FitText(subtitle, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, minSize = 9.sp)
    }
}

// Albums, newest additions first.
fun recentlyAdded(albums: List<Album>): List<Album> = albums.sortedByDescending { a -> a.songs.maxOfOrNull { it.dateAddedSec } ?: 0L }

// Two covers per row, for grids inside a list.
@Composable
fun AlbumGridRow(row: List<Album>, onOpen: (Album) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        row.forEach { a ->
            AlbumTile(ArtModel.OfSong(a.songs.first()), albumName(a.title), artistName(a.artist), { onOpen(a) }, Modifier.weight(1f), 180.dp)
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}

// A compact numbered row for charts like "most played".
@Composable
fun ChartRow(index: Int, song: Song, isCurrent: Boolean, isPlaying: Boolean, onClick: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier) {
    SongRow(song, isCurrent, isPlaying, onClick, onMore, modifier, leading = {
        Text(num(index + 1), Modifier.width(28.dp), style = MaterialTheme.typography.titleMedium, color = muted)
    })
}
