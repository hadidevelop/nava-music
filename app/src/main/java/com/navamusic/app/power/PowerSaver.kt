package com.navamusic.app.power

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// Whether the app should go easy on the battery: the phone's own battery
// saver is on, or the battery is low and not charging. The glass then drops
// its blur and lens (a plain tinted fill instead), which is most of the GPU
// work the app does while it is on screen.
object PowerSaver {
    const val LOW_PERCENT = 15

    private val state = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = state.asStateFlow()

    @Volatile private var started = false
    private var systemSaver = false
    private var percent = 100
    private var charging = false

    fun shouldSave(systemSaver: Boolean, percent: Int, charging: Boolean): Boolean =
        systemSaver || (!charging && percent in 0..LOW_PERCENT)

    @Synchronized
    fun init(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
        systemSaver = pm?.isPowerSaveMode == true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> systemSaver = pm?.isPowerSaveMode == true
                    Intent.ACTION_BATTERY_CHANGED -> readBattery(intent)
                }
                publish()
            }
        }
        val filter = IntentFilter().apply {
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        // Battery changes are sticky: the current level comes back at once.
        runCatching { ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }
            .getOrNull()?.let(::readBattery)
        publish()
    }

    private fun readBattery(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        percent = if (level >= 0 && scale > 0) level * 100 / scale else 100
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun publish() {
        state.value = shouldSave(systemSaver, percent, charging)
    }
}
