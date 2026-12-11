package com.navamusic.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// A released sheet always ends fully open or fully closed, never in between.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h1100dp-mdpi")
class PlayerSheetSettleTest {
    @get:Rule val rule = createComposeRule()

    @Test fun targets() {
        assertEquals(1f, PlayerSheetState.settleTarget(0.6f, 0f))
        assertEquals(0f, PlayerSheetState.settleTarget(0.4f, 0f))
        assertEquals(1f, PlayerSheetState.settleTarget(0.2f, -2000f))
        assertEquals(0f, PlayerSheetState.settleTarget(0.9f, 2000f))
    }

    // Drags slowly (no fling) from fromY to toY with the sheet at start, lets go.
    private fun drag(fromY: Float, toY: Float, start: Float): Float {
        val state = PlayerSheetState()
        rule.setContent {
            val scope = rememberCoroutineScope()
            Box(Modifier.fillMaxSize().testTag("sheet").sheetDrag(state, { 1000f }, false, scope))
        }
        rule.runOnIdle { kotlinx.coroutines.runBlocking { state.progress.snapTo(start) } }
        rule.onNodeWithTag("sheet").performTouchInput {
            down(Offset(centerX, fromY))
            val steps = 40
            for (i in 1..steps) moveTo(Offset(centerX, fromY + (toY - fromY) * i / steps), delayMillis = 16)
            moveBy(Offset(0f, 0f), delayMillis = 300)
            up()
        }
        rule.mainClock.advanceTimeBy(3000)
        rule.waitForIdle()
        return state.progress.value
    }

    @Test fun releasedPastHalfwayOpens() = assertEquals(1f, drag(900f, 300f, 0f), 0.0001f)

    @Test fun shortDragUpCloses() = assertEquals(0f, drag(900f, 700f, 0f), 0.0001f)

    @Test fun shortDragDownStaysOpen() = assertEquals(1f, drag(200f, 400f, 1f), 0.0001f)

    @Test fun longDragDownCloses() = assertEquals(0f, drag(200f, 800f, 1f), 0.0001f)
}
