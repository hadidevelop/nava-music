package com.navamusic.app.shots

import android.Manifest
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import com.navamusic.app.MainActivity
import com.navamusic.app.Nava
import com.navamusic.app.Settings
import com.navamusic.app.data.Song
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

// Opens the real activity and walks every screen, so a crash in any of them
// fails here (there is no device in this build environment).
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-w393dp-h851dp-port-xxhdpi")
class SmokeTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val out = "build/shots"

    private val songs = (1..14L).map { i ->
        val artists = listOf("محسن یگانه", "شادمهر عقیلی", "Ebi", "سالار عقیلی")
        Song(
            i, listOf("نفس", "تقدیر", "Shabe Eshgh", "پاییز طلایی", "رگ خواب", "مسافر", "Kish")[(i % 7).toInt()] + " $i",
            artists[(i % 4).toInt()], "آلبوم ${i % 3}", i % 3, durationMs = 200_000 + i * 1000,
            genre = if (i % 2 == 0L) "Pop" else "Traditional", path = "/sdcard/Music/f$i.mp3", dateAddedSec = 1_765_000_000 - i * 86400,
        )
    }

    private fun click(text: String) {
        rule.onAllNodesWithText(text)[0].also { runCatching { it.performScrollTo() } }.performClick()
        rule.waitForIdle()
    }

    private fun clickTab(text: String) {
        rule.onAllNodes(androidx.compose.ui.test.hasText(text) and androidx.compose.ui.test.hasClickAction())[0].performClick()
        rule.waitForIdle()
    }

    @Test
    fun walkAllScreens() {
        Locale.setDefault(Locale.forLanguageTag("fa"))
        val app = RuntimeEnvironment.getApplication()
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        Shadows.shadowOf(app).declareComponentUnbindable(android.content.ComponentName(app, com.navamusic.app.playback.PlaybackService::class.java))
        Settings.init(app)
        Settings.update { it.copy(onboarded = true, reduceMotion = true, onlineCovers = false) }
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.waitForIdle()
            Thread.sleep(800)
            Nava.library.publish(songs)
            rule.waitForIdle()

            clickTab("کتابخانه")
            rule.onRoot().captureRoboImage("$out/4-library.png")
            fun back() { rule.onAllNodesWithContentDescription("بازگشت")[0].performClick(); rule.waitForIdle() }
            click("آلبوم‌ها"); click("آلبوم 1"); back(); back()
            click("هنرمندان"); click("محسن یگانه"); back(); back()
            click("پوشه‌ها"); click("Music"); back(); back()
            click("پلی‌لیست‌ها"); click("پسندیده‌ها"); back(); back()
            click("آهنگ‌ها"); back()

            rule.onAllNodesWithContentDescription("جستجو")[0].performClick(); rule.waitForIdle()
            rule.onAllNodes(hasSetTextAction())[0].performTextInput("محسن")
            rule.waitForIdle()
            Thread.sleep(300)
            rule.waitForIdle()
            rule.onRoot().captureRoboImage("$out/5-search.png")

            clickTab("تازه‌ها")
            rule.waitForIdle()
            clickTab("خانه")
            rule.onAllNodesWithContentDescription("تنظیمات")[0].performClick(); rule.waitForIdle()
            rule.onRoot().captureRoboImage("$out/6-settings.png")
            rule.onAllNodes(androidx.compose.ui.test.hasScrollAction())[0].performTouchInput { swipeUp() }
            rule.waitForIdle()
            click("اکولایزر")
            rule.onAllNodesWithContentDescription("بازگشت")[0].performClick(); rule.waitForIdle()
            // Theme opens its sheet of choices; picking one closes it.
            fun pick(row: String, choice: String) {
                click(row)
                rule.onAllNodes(androidx.compose.ui.test.hasText(choice) and androidx.compose.ui.test.isSelectable())[0].performClick()
                rule.mainClock.advanceTimeBy(1000)
                rule.waitForIdle()
            }
            pick("پوسته", "روشن")
            rule.onRoot().captureRoboImage("$out/7-settings-light.png")
            pick("پوسته", "تیره")

            // The player sheet with a made-up state (no service here).
            val items = songs.take(6).map { com.navamusic.app.playback.MediaItems.of(it) }
            Nava.player.showForTest(
                com.navamusic.app.playback.PlayerUi(connected = true, current = items[0], index = 0, playWhenReady = true, durationMs = songs[0].durationMs),
                items,
            )
            rule.waitForIdle()
            rule.onAllNodes(androidx.compose.ui.test.hasTestTag("miniPlayer"))[0].performClick(); rule.waitForIdle()
            rule.waitForIdle()
            rule.onRoot().captureRoboImage("$out/8-player-sheet.png")
            rule.onAllNodesWithContentDescription("متن ترانه")[0].performClick(); rule.waitForIdle()
            rule.onRoot().captureRoboImage("$out/9-lyrics-empty.png")
            rule.onAllNodesWithContentDescription("صف پخش")[0].performClick(); rule.waitForIdle()
            rule.onRoot().captureRoboImage("$out/10-queue.png")
            rule.onAllNodesWithContentDescription("کوچک کردن پخش‌کننده")[0].performClick(); rule.waitForIdle()
            rule.onRoot().captureRoboImage("$out/11-mini-player.png")
        }
    }
}
