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
import com.navamusic.app.data.Mix
import com.navamusic.app.data.Song
import com.navamusic.app.data.Station

@Composable
fun mixTitle(m: Mix): String = when (m.kind) {
    Mix.Kind.DAILY -> stringResource(R.string.mix_daily)
    Mix.Kind.ON_REPEAT -> stringResource(R.string.mix_on_repeat)
    Mix.Kind.ARTIST -> stringResource(R.string.mix_artist, m.subject)
    Mix.Kind.GENRE -> stringResource(R.string.mix_genre, m.subject)
    Mix.Kind.FRESH -> stringResource(R.string.mix_fresh)
    Mix.Kind.REDISCOVER -> stringResource(R.string.mix_rediscover)
}

@Composable
fun mixSubtitle(m: Mix): String = when (m.kind) {
    Mix.Kind.DAILY -> stringResource(R.string.mix_daily_sub)
    Mix.Kind.ON_REPEAT -> stringResource(R.string.mix_on_repeat_sub)
    Mix.Kind.ARTIST -> stringResource(R.string.mix_artist_sub, m.subject)
    Mix.Kind.GENRE -> stringResource(R.string.mix_genre_sub)
    Mix.Kind.FRESH -> stringResource(R.string.mix_fresh_sub)
    Mix.Kind.REDISCOVER -> stringResource(R.string.mix_rediscover_sub)
}

internal fun mixColors(m: Mix): List<Color> = when (m.kind) {
    Mix.Kind.DAILY -> listOf(Color(0xFF8B5CFF), Color(0xFFFF5E8A))
    Mix.Kind.ON_REPEAT -> listOf(Color(0xFFFF8A3D), Color(0xFFE0336A))
    Mix.Kind.ARTIST -> listOf(Color(0xFF3A86FF), Color(0xFF8338EC))
    Mix.Kind.GENRE -> listOf(Color(0xFF06D6A0), Color(0xFF118AB2))
    Mix.Kind.FRESH -> listOf(Color(0xFFFFB703), Color(0xFFFB5607))
    Mix.Kind.REDISCOVER -> listOf(Color(0xFF2EC4B6), Color(0xFF3D348B))
}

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
fun MixCard(mix: Mix, onClick: () -> Unit, onPlay: () -> Unit, modifier: Modifier = Modifier, size: Dp = 168.dp) {
    val interaction = remember { MutableInteractionSource() }
    val haptic = rememberHaptic()
    Column(modifier.width(size)) {
        Box(
            Modifier
                .size(size)
                .pressScale(interaction)
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(mixColors(mix)))
                .combinedClickable(interaction, androidx.compose.material3.ripple(), onClick = onClick, onLongClick = {
                    haptic(HapticFeedbackType.LongPress); onPlay()
                }),
        ) {
            Collage(mix.songs, size, Modifier.padding(0.dp))
            // A color veil from the mix's colors, title on it.
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, mixColors(mix)[1].copy(alpha = 0.55f), Color.Black.copy(alpha = 0.75f)))))
            FitText(
                mixTitle(mix),
                Modifier.align(Alignment.BottomStart).padding(12.dp),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                color = Color.White, maxLines = 2,
            )
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(40.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.35f))
                .clickable(onClickLabel = stringResource(R.string.action_play)) { haptic(HapticFeedbackType.LongPress); onPlay() },
                contentAlignment = Alignment.Center) {
                NIcon(Ic.play, stringResource(R.string.action_play), tint = Color.White, size = 22.dp)
            }
        }
        Spacer(Modifier.size(6.dp))
        FitText(mixSubtitle(mix), style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 2, minSize = 9.sp)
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
fun StationRow(station: Station, isCurrent: Boolean, isPlaying: Boolean, isFav: Boolean, onClick: () -> Unit, onFav: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Cover(ArtModel.OfStation(station), Modifier.size(52.dp), RoundedCornerShape(14.dp), 52.dp)
            if (isCurrent) Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                PlayingBars(isPlaying, color = Color.White)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            FitText(station.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            val meta = listOfNotNull(
                station.country.takeIf { it.isNotBlank() },
                station.tags.take(2).joinToString(" · ").takeIf { it.isNotBlank() },
                station.bitrate.takeIf { it > 0 }?.let { stringResource(R.string.radio_bitrate, num(it)) },
            ).joinToString(" · ")
            if (meta.isNotBlank()) FitText(meta, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, minSize = 9.sp)
        }
        HeartIcon(isFav, onFav)
    }
}

@Composable
fun HeartIcon(isFav: Boolean, onClick: () -> Unit) {
    IconBtn(
        if (isFav) Ic.heartFilled else Ic.heart,
        stringResource(if (isFav) R.string.radio_remove_fav else R.string.radio_add_fav),
        tint = if (isFav) Brand.Pink else muted,
        onClick = onClick,
    )
}

@Composable
fun StationCard(station: Station, onClick: () -> Unit, modifier: Modifier = Modifier) {
    SquareCard(ArtModel.OfStation(station), station.name, station.tags.firstOrNull() ?: station.country, onClick, modifier, size = 120.dp)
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
