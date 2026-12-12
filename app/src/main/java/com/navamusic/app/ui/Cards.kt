package com.navamusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.navamusic.app.R
import com.navamusic.app.data.Album
import com.navamusic.app.data.Song

// Up to four covers in a grid; one big cover when there are fewer.
@Composable
fun Collage(songs: List<Song>, size: Dp, modifier: Modifier = Modifier) {
    val distinct = remember(songs) { songs.distinctBy { it.albumId }.take(4) }
    Box(modifier.size(size)) {
        if (distinct.size < 4) {
            distinct.firstOrNull()?.let { Cover(ArtModel.OfSong(it), Modifier.fillMaxSize(), RoundedCornerShape(0.dp), size, showTitle = false) }
        } else {
            val half = size / 2
            Column {
                Row {
                    Cover(ArtModel.OfSong(distinct[0]), Modifier.size(half), RoundedCornerShape(0.dp), half, showTitle = false)
                    Cover(ArtModel.OfSong(distinct[1]), Modifier.size(half), RoundedCornerShape(0.dp), half, showTitle = false)
                }
                Row {
                    Cover(ArtModel.OfSong(distinct[2]), Modifier.size(half), RoundedCornerShape(0.dp), half, showTitle = false)
                    Cover(ArtModel.OfSong(distinct[3]), Modifier.size(half), RoundedCornerShape(0.dp), half, showTitle = false)
                }
            }
        }
    }
}

@Composable
fun SquareCard(art: ArtModel, title: String, subtitle: String?, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 140.dp, circle: Boolean = false, onLongClick: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier.width(size).clip(RoundedCornerShape(12.dp))
            .combinedClickable(interaction, null, onClick = onClick, onLongClick = onLongClick)
            .pressScale(interaction),
    ) {
        Cover(art, Modifier.size(size), if (circle) CircleShape else RoundedCornerShape(16.dp), size)
        Spacer(Modifier.size(8.dp))
        FitText(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, minSize = 10.sp)
        if (subtitle != null) FitText(subtitle, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, minSize = 9.sp)
    }
}

@Composable
fun AlbumCard(album: Album, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.clip(RoundedCornerShape(12.dp)).clickable(interaction, null, onClick = onClick).pressScale(interaction).padding(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            album.songs.firstOrNull()?.let { Cover(ArtModel.OfSong(it), Modifier.fillMaxSize(), RoundedCornerShape(16.dp), 180.dp) }
        }
        Spacer(Modifier.size(8.dp))
        FitText(albumName(album.title), style = MaterialTheme.typography.titleSmall, maxLines = 2, minSize = 10.sp)
        FitText(artistName(album.artist), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, minSize = 9.sp)
    }
}

@Composable
fun HeartIcon(isFav: Boolean, onClick: () -> Unit) {
    IconBtn(
        if (isFav) Ic.heartFilled else Ic.heart,
        stringResource(if (isFav) R.string.fav_remove else R.string.fav_add),
        tint = if (isFav) Brand.Pink else muted,
        onClick = onClick,
    )
}

@Composable
fun ArtistRow(name: String, cover: Song?, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(cover?.let { ArtModel.OfSong(it) } ?: ArtModel.OfName(name, name), Modifier.size(52.dp), CircleShape, 52.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            FitText(artistName(name), style = MaterialTheme.typography.titleSmall, maxLines = 2)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = muted)
        }
        NIcon(Ic.chevron, null, tint = muted)
        Spacer(Modifier.width(8.dp))
    }
}
