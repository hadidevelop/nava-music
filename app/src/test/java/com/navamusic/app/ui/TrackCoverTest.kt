package com.navamusic.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// The now-playing cover belongs to one track: a song without a picture after
// one with a picture shows the placeholder, and a late picture for an older
// track never lands on the new one.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrackCoverTest {
    @get:Rule val rule = createComposeRule()

    private val withArt = ArtModel.OfName("Artist", "Song with a cover")
    private val withoutArt = ArtModel.OfName("Artist", "Song without a cover")
    private val picture: Bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)

    @Test fun nextSongWithoutCoverShowsPlaceholder() {
        var model by mutableStateOf<ArtModel>(withArt)
        var reported: Bitmap? = null
        rule.setContent {
            TrackCover(
                model, 100.dp, Modifier.size(100.dp),
                peek = { m, _ -> if (m == withArt) picture else null },
                load = { m, _ -> if (m == withArt) picture else awaitCancellation() },
                onBitmap = { reported = it },
            )
        }
        rule.onNodeWithTag("coverImage").assertExists()
        rule.runOnIdle { assertSame(picture, reported) }

        rule.runOnIdle { model = withoutArt }
        rule.onNodeWithTag("coverImage").assertDoesNotExist()
        rule.onNodeWithTag("coverPlaceholder").assertExists()
        rule.runOnIdle { assertNull(reported) }
    }

    @Test fun lateResultForOldTrackIsDropped() {
        val slow = CompletableDeferred<Bitmap?>()
        val first = ArtModel.OfName("Artist", "Slow cover")
        var model by mutableStateOf<ArtModel>(first)
        var reported: Bitmap? = null
        rule.setContent {
            TrackCover(
                model, 100.dp, Modifier.size(100.dp),
                peek = { _, _ -> null },
                load = { m, _ -> if (m == first) slow.await() else null },
                onBitmap = { reported = it },
            )
        }
        rule.onNodeWithTag("coverPlaceholder").assertExists()
        rule.runOnIdle { model = withoutArt }
        rule.runOnIdle { slow.complete(picture) }
        rule.mainClock.advanceTimeBy(1000)
        rule.waitForIdle()
        rule.onNodeWithTag("coverImage").assertDoesNotExist()
        rule.onNodeWithTag("coverPlaceholder").assertExists()
        rule.runOnIdle { assertNull(reported) }
    }
}
