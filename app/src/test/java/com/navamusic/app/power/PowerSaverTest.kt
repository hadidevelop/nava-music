package com.navamusic.app.power

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerSaverTest {
    @Test fun systemSaverAlwaysSaves() {
        assertTrue(PowerSaver.shouldSave(systemSaver = true, percent = 90, charging = true))
    }

    @Test fun lowBatterySavesUntilCharging() {
        assertTrue(PowerSaver.shouldSave(false, 15, false))
        assertTrue(PowerSaver.shouldSave(false, 3, false))
        assertFalse(PowerSaver.shouldSave(false, 15, true))
        assertFalse(PowerSaver.shouldSave(false, 16, false))
        assertFalse(PowerSaver.shouldSave(false, 100, false))
    }
}
