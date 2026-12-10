package com.navamusic.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.navamusic.app.R

// Material Symbols Rounded (Apache-2.0) as vector drawables; no emoji anywhere.
object Ic {
    val play = R.drawable.ic_play_arrow_filled
    val moreH = R.drawable.ic_more_horiz
    val grid = R.drawable.ic_grid
    val gridFilled = R.drawable.ic_grid_filled
    val output = R.drawable.ic_output
    val lyricsQuote = R.drawable.ic_quote
    val autoplay = R.drawable.ic_infinity
    val pause = R.drawable.ic_pause_filled
    val next = R.drawable.ic_skip_next_filled
    val prev = R.drawable.ic_skip_previous_filled
    val shuffle = R.drawable.ic_shuffle
    val repeat = R.drawable.ic_repeat
    val repeatOne = R.drawable.ic_repeat_one
    val heart = R.drawable.ic_favorite
    val heartFilled = R.drawable.ic_favorite_filled
    val queue = R.drawable.ic_queue_music
    val library = R.drawable.ic_library_music
    val libraryFilled = R.drawable.ic_library_music_filled
    val album = R.drawable.ic_album
    val person = R.drawable.ic_person
    val folder = R.drawable.ic_folder
    val playlistAdd = R.drawable.ic_playlist_add
    val playlistPlay = R.drawable.ic_playlist_play
    val playlistRemove = R.drawable.ic_playlist_remove
    val more = R.drawable.ic_more_vert
    val radio = R.drawable.ic_radio
    val radioFilled = R.drawable.ic_radio_filled
    val home = R.drawable.ic_home
    val homeFilled = R.drawable.ic_home_filled
    val search = R.drawable.ic_search
    val searchFilled = R.drawable.ic_search_filled
    val settings = R.drawable.ic_settings
    val equalizer = R.drawable.ic_equalizer
    val sleep = R.drawable.ic_bedtime
    val speed = R.drawable.ic_speed
    val lyrics = R.drawable.ic_lyrics
    val drag = R.drawable.ic_drag_handle
    val down = R.drawable.ic_keyboard_arrow_down
    val history = R.drawable.ic_history
    val trending = R.drawable.ic_trending_up
    val note = R.drawable.ic_music_note
    val delete = R.drawable.ic_delete
    val add = R.drawable.ic_add
    val close = R.drawable.ic_close
    val check = R.drawable.ic_check
    val offline = R.drawable.ic_wifi_off
    val cloudOff = R.drawable.ic_cloud_off
    val language = R.drawable.ic_language
    val dark = R.drawable.ic_dark_mode
    val light = R.drawable.ic_light_mode
    val sort = R.drawable.ic_sort
    val wave = R.drawable.ic_graphic_eq
    val back = R.drawable.ic_arrow_back
    val chevron = R.drawable.ic_chevron_right
    val playNext = R.drawable.ic_queue_play_next
    val edit = R.drawable.ic_edit
    val info = R.drawable.ic_info
    val refresh = R.drawable.ic_refresh
    val globe = R.drawable.ic_public
    val tag = R.drawable.ic_sell
    val lock = R.drawable.ic_lock
    val shield = R.drawable.ic_shield
    val fresh = R.drawable.ic_new_releases
    val sparkle = R.drawable.ic_auto_awesome
    val contrast = R.drawable.ic_contrast
    val vibration = R.drawable.ic_vibration
    val timer = R.drawable.ic_timer
    val file = R.drawable.ic_upload_file
    val live = R.drawable.ic_sensors
    val tower = R.drawable.ic_cell_tower
    val link = R.drawable.ic_link
    val download = R.drawable.ic_download
    val paste = R.drawable.ic_content_paste
    val motion = R.drawable.ic_motion_photos_off
    val image = R.drawable.ic_image
}

@Composable
fun NIcon(@DrawableRes id: Int, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current, size: Dp = 24.dp) {
    Icon(painterResource(id), contentDescription, modifier.size(size), tint = tint)
}

// Play that morphs into pause: the triangle splits into two halves that
// straighten into the two bars. progress 0 = play, 1 = pause.
@Composable
fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, size: Dp = 32.dp) {
    val motion = LocalMotion.current
    val t by animateFloatAsState(if (playing) 1f else 0f, motion.spring(stiffness = 600f), label = "playpause")
    val path = remember { Path() }
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        // Drawing box inset so the shapes sit like the Material glyphs.
        val left = w * 0.24f
        val top = h * 0.2f
        val bw = w * 0.56f
        val bh = h * 0.6f
        fun p(x: Float, y: Float) = Offset(left + x * bw, top + y * bh)
        fun lerp(a: Offset, b: Offset) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        // Play: a triangle nudged right to look centered.
        val shift = 0.08f * (1 - t)
        val playL = listOf(p(0.05f + shift, 0f), p(0.55f + shift, 0.27f), p(0.55f + shift, 0.73f), p(0.05f + shift, 1f))
        val playR = listOf(p(0.55f + shift, 0.27f), p(1f + shift, 0.5f), p(1f + shift, 0.5f), p(0.55f + shift, 0.73f))
        val pauseL = listOf(p(0.08f, 0f), p(0.38f, 0f), p(0.38f, 1f), p(0.08f, 1f))
        val pauseR = listOf(p(0.62f, 0f), p(0.92f, 0f), p(0.92f, 1f), p(0.62f, 1f))
        path.reset()
        for ((a, b) in listOf(playL to pauseL, playR to pauseR)) {
            val pts = a.indices.map { lerp(a[it], b[it]) }
            path.moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) path.lineTo(pts[i].x, pts[i].y)
            path.close()
        }
        drawPath(path, color)
        // A round stroke on top softens the corners.
        drawPath(path, color, style = Stroke(width = w * 0.07f, join = StrokeJoin.Round))
    }
}
