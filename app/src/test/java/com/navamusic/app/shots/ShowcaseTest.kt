package com.navamusic.app.shots

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import com.navamusic.app.MainActivity
import com.navamusic.app.Nava
import com.navamusic.app.Settings
import com.navamusic.app.ThemeMode
import com.navamusic.app.art.Artwork
import com.navamusic.app.data.Song
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

// The screens with a small made-up library and generated cover art (no
// real album covers), for the screenshots in the release notes.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-w393dp-h851dp-port-xxhdpi")
class ShowcaseTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val out = (System.getProperty("shotsDir") ?: "build/shots") + "/showcase"

    private val dir = File(System.getProperty("java.io.tmpdir"), "nava-showcase/Music").apply { mkdirs() }

    private data class Al(val id: Long, val title: String, val artist: String, val style: Int, val colors: IntArray)

    private val albums = listOf(
        Al(1, "شهر نور", "آوا", 0, intArrayOf(0xFFFF5F6D.toInt(), 0xFFFFC371.toInt(), 0xFF3A1C71.toInt())),
        Al(2, "Afterglow", "Neon Coast", 1, intArrayOf(0xFF00C6FF.toInt(), 0xFF7F00FF.toInt(), 0xFF0B1E3F.toInt())),
        Al(3, "فصل‌ها", "سارا", 2, intArrayOf(0xFF11998E.toInt(), 0xFF38EF7D.toInt(), 0xFF0F2027.toInt())),
        Al(4, "Golden Hour", "Lumen", 3, intArrayOf(0xFFF7971E.toInt(), 0xFFFFD200.toInt(), 0xFF8E2DE2.toInt())),
        Al(5, "آبی", "کیان", 1, intArrayOf(0xFF2193B0.toInt(), 0xFF6DD5ED.toInt(), 0xFF0F3057.toInt())),
        Al(6, "بهار", "نوید", 0, intArrayOf(0xFFEC008C.toInt(), 0xFFFC6767.toInt(), 0xFF2B0B3A.toInt())),
    )

    private val titles = listOf(
        "شب‌های تهران" to 1, "Midnight Drive" to 2, "باران" to 3, "رقص نور" to 1, "Golden Hour" to 4, "دریا" to 5,
        "ستاره‌ها" to 3, "Echoes" to 2, "کوچه‌باغ" to 6, "Velvet Sky" to 4, "پرواز" to 5, "آسمان" to 6, "نسیم" to 1, "Afterglow" to 2,
    )

    private val songs = titles.mapIndexed { i, (t, a) ->
        val al = albums.first { it.id == a.toLong() }
        Song(
            (i + 1).toLong(), t, al.artist, al.title, al.id, durationMs = 185_000L + i * 13_000L, track = i % 5 + 1,
            genre = if (i % 2 == 0) "Pop" else "Electronic", path = File(dir, "s${i + 1}.mp3").path, dateAddedSec = 1_765_000_000L - i * 40_000L,
        )
    }

    private fun art(al: Al): Bitmap {
        val n = 720f
        val b = Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val (c1, c2, c3) = Triple(al.colors[0], al.colors[1], al.colors[2])
        p.shader = LinearGradient(0f, 0f, n, n, c3, c1, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, n, n, p)
        when (al.style) {
            0 -> { // a sun over stripes
                p.shader = RadialGradient(n * 0.5f, n * 0.42f, n * 0.3f, intArrayOf(c2, c1), null, Shader.TileMode.CLAMP)
                c.drawCircle(n * 0.5f, n * 0.42f, n * 0.28f, p)
                p.shader = null
                p.color = c3
                for (k in 0 until 7) c.drawRect(0f, n * (0.5f + k * 0.07f), n, n * (0.5f + k * 0.07f) + n * 0.02f * (k + 1), p)
            }
            1 -> { // soft waves
                for (k in 0 until 6) {
                    p.shader = LinearGradient(0f, 0f, n, 0f, c1, c2, Shader.TileMode.CLAMP)
                    p.alpha = 70 + k * 25
                    val path = android.graphics.Path()
                    val y = n * (0.3f + k * 0.12f)
                    path.moveTo(0f, y)
                    path.cubicTo(n * 0.3f, y - n * 0.18f, n * 0.6f, y + n * 0.18f, n, y - n * 0.05f)
                    path.lineTo(n, n); path.lineTo(0f, n); path.close()
                    c.drawPath(path, p)
                }
            }
            2 -> { // rings
                p.style = Paint.Style.STROKE
                for (k in 8 downTo 1) {
                    p.shader = LinearGradient(0f, 0f, n, n, c2, c1, Shader.TileMode.CLAMP)
                    p.strokeWidth = n * 0.035f
                    p.alpha = 255 - k * 22
                    c.drawCircle(n * 0.62f, n * 0.62f, n * 0.07f * k, p)
                }
                p.style = Paint.Style.FILL
            }
            else -> { // glowing blobs
                for ((x, y, r) in listOf(Triple(0.3f, 0.3f, 0.45f), Triple(0.75f, 0.6f, 0.4f), Triple(0.4f, 0.85f, 0.3f))) {
                    p.shader = RadialGradient(n * x, n * y, n * r, intArrayOf(c2, 0x00000000), null, Shader.TileMode.CLAMP)
                    c.drawCircle(n * x, n * y, n * r, p)
                }
            }
        }
        return b
    }

    private val lrc = """
        [00:00.00]شب‌های تهران، چراغ‌ها روشن
        [00:06.00]صدای تو می‌پیچد در کوچه‌ها
        [00:12.00]باران که می‌بارد، دلم آرام است
        [00:18.00]هر ترانه، راهی به خانه
        [00:24.00]با تو تا صبح، آواز می‌خوانم
        [00:30.00]نورِ ماه روی شانه‌های شهر
        [00:36.00]و ما هنوز بیداریم
    """.trimIndent()

    private fun click(text: String) {
        rule.onAllNodesWithText(text)[0].also { runCatching { it.performScrollTo() } }.performClick()
        rule.waitForIdle()
    }

    private fun tab(text: String) {
        rule.onAllNodes(hasText(text) and hasClickAction())[0].performClick()
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(400)
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("$out/$name.png")
    }

    @Test
    fun showcase() {
        Locale.setDefault(Locale.forLanguageTag("fa"))
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        Shadows.shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, com.navamusic.app.playback.PlaybackService::class.java))
        Settings.init(app)
        Settings.update { it.copy(onboarded = true, reduceMotion = true, onlineCovers = false, theme = ThemeMode.DARK) }
        Artwork.init(app)
        // Other tests in this JVM may have left a fake player state behind.
        Nava.player.showForTest(com.navamusic.app.playback.PlayerUi(), emptyList())
        File(dir, "s1.lrc").writeText(lrc)
        for (s in songs) Artwork.putForTest(s.id, art(albums.first { it.id == s.albumId }))
        // A made-up Nava catalog with generated art (no real songs or covers).
        val catTitles = listOf("نور صبح" to "آوا", "Ocean Light" to "Lumen", "کوچه" to "کیان", "Night Bloom" to "Neon Coast", "ماهِ نو" to "سارا", "Satin" to "Velvet", "باد" to "نوید", "Drift" to "Neon Coast")
        val items = catTitles.mapIndexed { i, (t, a) ->
            val url = "https://cdn.jsdelivr.net/gh/example/demo@main/c$i.jpg"
            Artwork.putUrlForTest(url, art(albums[(i + 2) % albums.size]))
            Artwork.putCatalogForTest("c$i", url, art(albums[(i + 2) % albums.size]))
            com.navamusic.app.catalog.CatalogItem("c$i", t, a, coverUrl = url, audioUrl = "https://example.com/c$i.mp3", durationSec = 180 + i * 7, genre = if (i % 2 == 0) "Pop" else "Chill")
        }
        val playlists = listOf(
            com.navamusic.app.catalog.CatalogPlaylist("p1", "شبانه", "Late night", coverUrl = items[3].coverUrl, itemIds = listOf("c3", "c5", "c7")),
            com.navamusic.app.catalog.CatalogPlaylist("p2", "صبح جمعه", "Friday morning", coverUrl = items[0].coverUrl, itemIds = listOf("c0", "c2", "c4")),
            com.navamusic.app.catalog.CatalogPlaylist("p3", "تمرکز", "Focus", coverUrl = items[5].coverUrl, itemIds = listOf("c1", "c5")),
        )
        val fake = com.navamusic.app.catalog.Catalog(1, "2026-12-10", items, listOf(
            com.navamusic.app.catalog.CatalogSection("feat", "ویژه", "Featured", "featured", listOf("c0", "c1", "c2")),
            com.navamusic.app.catalog.CatalogSection("pl", "پلی‌لیست‌ها", "Playlists", "playlists", playlistIds = listOf("p1", "p2", "p3")),
            com.navamusic.app.catalog.CatalogSection("new", "تازه‌ها", "New", "list", listOf("c4", "c5", "c6", "c7")),
        ), playlists)
        Nava.catalog.showForTest(fake)

        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle()
            Thread.sleep(800)
            Nava.library.publish(songs)
            shot("01-home")
            rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.8f, endY = bottom * 0.25f) }
            shot("01b-home-scrolled")
            tab("تازه‌ها"); shot("02-new")
            tab("کتابخانه"); shot("03-library")
            click("شهر نور"); shot("04-album")

            val items = songs.take(8).map { com.navamusic.app.playback.MediaItems.of(it) }
            Nava.player.showForTest(
                com.navamusic.app.playback.PlayerUi(connected = true, current = items[0], index = 0, playWhenReady = true, durationMs = songs[0].durationMs),
                items,
            )
            shot("05-mini-player")
            rule.onAllNodes(androidx.compose.ui.test.hasTestTag("miniPlayer"))[0].performClick(); rule.waitForIdle()
            shot("06-now-playing")
            rule.onAllNodesWithContentDescription("متن ترانه")[0].performClick(); shot("07-lyrics")
            rule.onAllNodesWithContentDescription("صف پخش")[0].performClick(); shot("08-queue")
            rule.onAllNodesWithContentDescription("کوچک کردن پخش‌کننده")[0].performClick()
            rule.onAllNodesWithContentDescription("بازگشت")[0].performClick()
            rule.waitForIdle()

            Settings.update { it.copy(theme = ThemeMode.LIGHT) }
            tab("خانه"); shot("09-home-light")
            tab("کتابخانه"); shot("10-library-light")
            click("Afterglow"); shot("11-album-light")
            tab("خانه")
            Nava.catalog.showForTest(com.navamusic.app.catalog.Catalog.Empty)
            shot("12-home-empty-catalog-light")
            Settings.update { it.copy(theme = ThemeMode.DARK) }
            Nava.catalog.showForTest(fake)
            Nava.player.showForTest(com.navamusic.app.playback.PlayerUi(), emptyList())
            rule.waitForIdle()
            // The owner's playlists sit below the daily mix, most played and new rows.
            rule.onAllNodes(hasScrollToKeyAction())[0].performScrollToKey("c-pl")
            rule.waitForIdle()
            click("شبانه"); shot("13-nava-playlist")
            rule.onAllNodesWithContentDescription("بازگشت")[0].performClick(); rule.waitForIdle()
            // The end of Settings: the small footer (Iran outline, dedication, version).
            rule.onAllNodes(hasScrollToKeyAction())[0].performScrollToIndex(0); rule.waitForIdle()
            rule.onAllNodesWithContentDescription("تنظیمات", useUnmergedTree = true)[0].performClick(); rule.waitForIdle()
            repeat(8) { rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.85f, endY = bottom * 0.15f) }; rule.waitForIdle() }
            shot("14-settings-end")
            // Home with the glass mini player and tab bar (dark).
            tab("خانه")
            Nava.player.showForTest(
                com.navamusic.app.playback.PlayerUi(connected = true, current = items[0], index = 0, playWhenReady = true, durationMs = songs[0].durationMs),
                items,
            )
            runCatching { rule.onAllNodes(hasScrollToKeyAction())[0].performScrollToIndex(0) }
            shot("15-home-mini-player")
        }
    }
}
