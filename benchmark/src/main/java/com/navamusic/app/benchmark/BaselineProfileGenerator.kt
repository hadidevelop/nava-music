package com.navamusic.app.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Writes a baseline profile for the paths people take most: start, scroll
// Home, open the library's song list and scroll it. Needs a rooted emulator
// (API 28 to 32) or Android 13+. The result goes to
// app/src/main/baseline-prof.txt by hand after review.
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startAndWait()
        flingDownAndUp(2)
        if (openAllSongs()) flingDownAndUp(3)
    }
}
