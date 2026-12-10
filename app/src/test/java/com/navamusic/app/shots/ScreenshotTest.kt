package com.navamusic.app.shots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import com.github.takahirom.roborazzi.captureRoboImage
import com.navamusic.app.AppSettings
import com.navamusic.app.Nava
import com.navamusic.app.Settings
import com.navamusic.app.art.ArtColors
import com.navamusic.app.art.Artwork
import com.navamusic.app.data.Song
import com.navamusic.app.playback.PlayerUi
import com.navamusic.app.ui.ArtBackground
import com.navamusic.app.ui.ArtModel
import com.navamusic.app.ui.GeneratedCover
import com.navamusic.app.ui.HomeScreen
import com.navamusic.app.ui.MainViewModel
import com.navamusic.app.ui.NavaTheme
import com.navamusic.app.ui.NowItem
import com.navamusic.app.ui.NowPlaying
import com.navamusic.app.ui.Onboarding
import com.navamusic.app.ui.PlayerSheetState
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-w393dp-h851dp-port-xxhdpi")
class ScreenshotTest {
    private val out = System.getProperty("shotsDir") ?: "build/shots"

    private val songs = listOf(
        Song(1, "بالا با توهی", "سامی بیگی", "بالا با توهی", 1, durationMs = 206_000, genre = "Pop", path = "/sdcard/Music/a.m4a", dateAddedSec = 1_765_000_000),
        Song(2, "Behet Ghol Midam", "Mohsen Yeganeh", "Behet Ghol Midam", 2, durationMs = 245_000, genre = "Pop", path = "/sdcard/Music/b.mp3", dateAddedSec = 1_764_000_000),
        Song(3, "نفس", "محسن یگانه", "نفس", 3, durationMs = 231_000, genre = "Pop", path = "/sdcard/Music/c.mp3", dateAddedSec = 1_763_000_000),
        Song(4, "رگ خواب", "محسن یگانه", "نفس", 3, durationMs = 222_000, genre = "Pop", path = "/sdcard/Music/c2.mp3", dateAddedSec = 1_762_000_000),
        Song(5, "تقدیر", "شادمهر عقیلی", "تقدیر", 5, durationMs = 260_000, genre = "Pop", path = "/sdcard/Music/d.mp3", dateAddedSec = 1_761_000_000),
        Song(6, "پاییز طلایی", "سالار عقیلی", "سنتی", 6, durationMs = 300_000, genre = "Traditional", path = "/sdcard/Music/e.mp3", dateAddedSec = 1_760_000_000),
        Song(7, "Shabe Eshgh", "Ebi", "Shabe Eshgh", 7, durationMs = 240_000, genre = "Pop", path = "/sdcard/Music/f.mp3", dateAddedSec = 1_759_000_000),
        Song(8, "مسافر", "شادمهر عقیلی", "تقدیر", 5, durationMs = 210_000, genre = "Pop", path = "/sdcard/Music/g.mp3", dateAddedSec = 1_758_000_000),
        Song(9, "دلتنگی", "محسن یگانه", "نفس", 3, durationMs = 215_000, genre = "Pop", path = "/sdcard/Music/h.mp3", dateAddedSec = 1_757_000_000),
        Song(10, "بی‌تو", "محسن یگانه", "نفس", 3, durationMs = 199_000, genre = "Pop", path = "/sdcard/Music/i.mp3", dateAddedSec = 1_756_000_000),
        Song(11, "Gole Sangam", "Homayoun", "Gole Sangam", 11, durationMs = 330_000, genre = "Traditional", path = "/sdcard/Music/j.mp3", dateAddedSec = 1_755_000_000),
        Song(12, "Ey Iran", "Orchestra", "Anthems", 12, durationMs = 180_000, genre = "Traditional", path = "/sdcard/Music/k.mp3", dateAddedSec = 1_754_000_000),
    )

    @Before
    fun setUp() {
        Locale.setDefault(Locale.forLanguageTag("fa"))
        val ctx = RuntimeEnvironment.getApplication()
        Settings.init(ctx)
        Settings.update { it.copy(onlineCovers = false, onboarded = true) }
        Artwork.init(ctx)
        // No player service under Robolectric: the controller just fails to connect.
        org.robolectric.Shadows.shadowOf(ctx).declareComponentUnbindable(
            android.content.ComponentName(ctx, com.navamusic.app.playback.PlaybackService::class.java),
        )
    }

    @Test
    fun onboarding() {
        captureRoboImage("$out/1-onboarding.png") {
            NavaTheme(AppSettings(reduceMotion = true)) { Onboarding {} }
        }
    }

    @Test
    fun home() {
        val vm = MainViewModel()
        Nava.library.publish(songs)
        captureRoboImage("$out/2-home.png") {
            NavaTheme(AppSettings(reduceMotion = true)) {
                Box(Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                    HomeScreen(vm, {}, {}, {}, {})
                }
            }
        }
    }

    @Test
    fun player() {
        val vm = MainViewModel()
        Nava.library.publish(songs)
        val song = songs[0]
        val now = NowItem(song.title, song.artist, ArtModel.OfSong(song), song = song)
        val ui = PlayerUi(
            connected = true, current = MediaItem.Builder().setMediaId("song:1").build(), index = 0,
            isPlaying = false, playWhenReady = true, durationMs = song.durationMs,
        )
        captureRoboImage("$out/3-player.png") {
            NavaTheme(AppSettings(reduceMotion = true)) {
                Box(Modifier.fillMaxSize()) {
                    ArtBackground(ArtColors(0xFF8B2FD9.toInt(), 0xFFFF5E8A.toInt(), 0xFF2A1050.toInt(), 0xFFE9D5FF.toInt()), null, Modifier.fillMaxSize(), animate = false)
                    NowPlaying(vm, ui, now, PlayerSheetState(), Modifier.fillMaxSize(), {}, {}, {})
                    // The cover sits where the player's shared cover would.
                    Box(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 96.dp).size(330.dp).clip(RoundedCornerShape(22.dp))) {
                        GeneratedCover(now.art, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

