package com.navamusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.navamusic.app.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The footer at the end of Settings on a 720px-wide phone (360dp at xhdpi,
// like the Galaxy A04): the dedication stays on one line, never cut.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "fa-w360dp-h800dp-port-xhdpi")
class SettingsFooterTest {
    @get:Rule val rule = createComposeRule()
    private val dedication = "ساخته شده با ❤️ برای مردم ایران زمین"

    private fun show(fontScale: Float) {
        rule.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, fontScale)) {
                NavaTheme(AppSettings()) {
                    Box(Modifier.fillMaxWidth().background(Color(0xFF000000)).padding(vertical = 24.dp)) {
                        IranFooter()
                    }
                }
            }
        }
    }

    private fun layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText(dedication)).performSemanticsActionCompat(results)
        return results.single()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.performSemanticsActionCompat(out: MutableList<TextLayoutResult>) {
        val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult]
        action.action!!.invoke(out)
    }

    @Test fun oneLineAtTwelveSp() {
        show(1f)
        rule.onNode(hasText(dedication)).assertExists()
        // The version comes from the build, so this test does not change each release.
        rule.onNode(hasText("نسخه " + footerVersion(com.navamusic.app.BuildConfig.VERSION_NAME, persian = true))).assertExists()
        val l = layout()
        assertEquals(1, l.lineCount)
        assertFalse(l.hasVisualOverflow)
        assertEquals(12f, l.layoutInput.style.fontSize.value, 0.01f)
        val shots = System.getProperty("shotsDir") ?: "build/shots"
        rule.onRoot().captureRoboImage("$shots/settings-footer.png")
    }

    @Test fun oneLineWithALargeSystemFont() {
        show(1.3f)
        val l = layout()
        assertEquals(1, l.lineCount)
        assertFalse(l.hasVisualOverflow)
        assertTrue(l.size.width > 0)
    }
}
