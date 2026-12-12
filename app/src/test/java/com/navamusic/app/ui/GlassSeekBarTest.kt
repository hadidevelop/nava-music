package com.navamusic.app.ui

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.SemanticsMatcher
import com.navamusic.app.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 1.5.1 bug (Galaxy A04, catalog song, lyrics open): the seek line stayed
// empty or full and did not move. Its glide was started once and read the
// song length captured then: 0 while a stream had not reported its length
// yet, or the length of the song before. The line now follows the length
// and the position whatever they were when the player opened.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "fa-w360dp-h800dp-port-xhdpi")
class GlassSeekBarTest {
    @get:Rule val rule = createComposeRule()

    private val duration = mutableLongStateOf(0L)
    private val position = mutableLongStateOf(0L)

    private fun show(startDuration: Long, startPosition: Long) {
        duration.longValue = startDuration
        position.longValue = startPosition
        rule.setContent {
            NavaTheme(AppSettings()) {
                GlassSeekBar(durationMs = duration.longValue, position = position, playing = false, tone = null, onSeek = {})
            }
        }
        rule.waitForIdle()
    }

    private fun shown(): Float {
        val node = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNode()
        return node.config[SemanticsProperties.ProgressBarRangeInfo].current
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
    }

    @Test fun followsALengthThatArrivesLate() {
        // Opened while the stream had no length yet.
        show(0L, 0L)
        assertEquals(0f, shown(), 0.001f)
        duration.longValue = 291_000L
        position.longValue = 145_500L
        settle()
        assertEquals(0.5f, shown(), 0.01f)
        // And keeps moving.
        position.longValue = 218_250L
        settle()
        assertEquals(0.75f, shown(), 0.01f)
    }

    @Test fun nextSongWithAnotherLength() {
        // Opened on a 2:44 song, then a 4:51 song comes on.
        show(164_000L, 4_000L)
        duration.longValue = 291_000L
        position.longValue = 200_000L
        settle()
        // Not stuck full (200 / 164 would be past the end).
        assertEquals(200_000f / 291_000f, shown(), 0.01f)
    }

    @Test fun noLengthShowsNoFalseRemainingTime() {
        show(0L, 12_000L)
        rule.onRoot().assertExists()
        assertEquals(0, rule.onAllNodesWithTextStartingWith("-").size)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextStartingWith(p: String) =
        onAllNodes(SemanticsMatcher("text starts with $p") { n ->
            (n.config.getOrElseNullable(SemanticsProperties.Text) { null })?.any { t -> t.text.startsWith(p) } == true
        }).fetchSemanticsNodes()
}
