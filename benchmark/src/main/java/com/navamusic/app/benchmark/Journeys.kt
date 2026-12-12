package com.navamusic.app.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

const val PACKAGE = "com.navamusic.app"

// Labels as the app shows them in Persian (the default language).
private const val SKIP = "رد شدن"
private const val LIBRARY = "کتابخانه"
private const val SONGS = "آهنگ‌ها"
private const val HOME = "خانه"

// First run shows the intro; skip it so every run lands on Home.
fun MacrobenchmarkScope.passIntro() {
    device.wait(Until.hasObject(By.text(SKIP)), 1_500)
    device.findObject(By.text(SKIP))?.click()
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
        device.findObject(By.text(LIBRARY))?.click()
        device.waitForIdle()
        device.findObject(By.text(HOME))?.click()
        device.waitForIdle()
    }
}

// Library tab, then the list of every song on the phone.
fun MacrobenchmarkScope.openAllSongs(): Boolean {
    device.findObject(By.text(LIBRARY))?.click() ?: return false
    device.wait(Until.hasObject(By.text(SONGS)), 3_000)
    device.findObject(By.text(SONGS))?.click() ?: return false
    device.waitForIdle()
    return true
}
