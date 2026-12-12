package com.navamusic.app.benchmark

import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

const val PACKAGE = "com.navamusic.app"

// Labels as the app shows them in Persian (the default language).
private const val SKIP = "رد شدن"
private const val LIBRARY = "کتابخانه"
private const val SONGS = "آهنگ‌ها"
private const val HOME = "خانه"

// First run shows the intro; skip it so every run lands on Home.
fun MacrobenchmarkScope.passIntro() {
    if (device.wait(Until.hasObject(By.text(SKIP)), 1_500) == true) tap(By.text(SKIP))
    device.waitForIdle()
}

fun MacrobenchmarkScope.startAndWait() {
    startActivityAndWait()
    passIntro()
    device.wait(Until.hasObject(By.text(HOME)), 5_000)
}

// Swipes on the screen itself rather than on a found list node: Compose
// rebuilds the node while it scrolls, which makes a held node stale.
fun MacrobenchmarkScope.flingDownAndUp(times: Int = 3) {
    val x = device.displayWidth / 2
    val low = device.displayHeight * 4 / 5
    val high = device.displayHeight / 4
    repeat(times) {
        device.swipe(x, low, x, high, 8)
        device.waitForIdle()
    }
    repeat(times) {
        device.swipe(x, high, x, low, 8)
        device.waitForIdle()
    }
}

// Library and back to Home, through the tab bar.
fun MacrobenchmarkScope.switchTabs() {
    repeat(2) {
        if (tapTab(LIBRARY)) waitUntilLeft(HOME)
        if (tapTab(HOME)) waitUntilLeft(LIBRARY)
    }
}

// Library tab, then the list of every song on the phone.
fun MacrobenchmarkScope.openAllSongs(): Boolean {
    if (!tapTab(LIBRARY)) return false
    waitUntilLeft(HOME)
    if (!tap(By.text(SONGS))) return false
    device.waitForIdle()
    return true
}

// A tab's label is also the large title of its page ("خانه" on Home,
// "کتابخانه" on Library), and the page comes first in the node tree, so a
// plain find can return the title of the page that is just leaving. That
// node is gone a frame later and clicking it throws StaleObjectException.
// The tab bar is at the bottom of the screen, so the lowest match is the tab.
private fun MacrobenchmarkScope.tapTab(label: String): Boolean =
    tap(By.text(label)) { nodes -> nodes.maxByOrNull { it.visibleBounds.bottom } }

// Finds the node right before each click and finds it again when the tree
// changed between the find and the click.
private fun MacrobenchmarkScope.tap(
    selector: BySelector,
    timeoutMs: Long = 5_000,
    pick: (List<UiObject2>) -> UiObject2? = { it.firstOrNull() },
): Boolean {
    val end = SystemClock.uptimeMillis() + timeoutMs
    while (true) {
        val left = end - SystemClock.uptimeMillis()
        if (left <= 0) return false
        device.wait(Until.hasObject(selector), minOf(left, 1_000L))
        try {
            val node = pick(device.findObjects(selector))
            if (node != null) {
                node.click()
                device.waitForIdle(1_000)
                return true
            }
        } catch (e: StaleObjectException) {
            // The node was replaced; look again after a short pause.
        }
        device.waitForIdle(300)
        SystemClock.sleep(100)
    }
}

// After a tab switch, waits until the page that was shown has left, that
// is until its title is gone and only its tab is left with that label.
private fun MacrobenchmarkScope.waitUntilLeft(label: String, timeoutMs: Long = 3_000) {
    val end = SystemClock.uptimeMillis() + timeoutMs
    while (SystemClock.uptimeMillis() < end) {
        if (device.findObjects(By.text(label)).size <= 1) break
        SystemClock.sleep(100)
    }
    device.waitForIdle(1_000)
}
