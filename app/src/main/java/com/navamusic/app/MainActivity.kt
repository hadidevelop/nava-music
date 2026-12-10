package com.navamusic.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.navamusic.app.library.Links
import com.navamusic.app.library.MediaStoreScanner
import com.navamusic.app.ui.MainScreen
import com.navamusic.app.ui.MainViewModel
import com.navamusic.app.ui.NavaTheme
import com.navamusic.app.ui.Onboarding
import java.util.Locale

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_PLAYER = "open_player"
    }

    private val vm: MainViewModel by viewModels()
    private val openPlayer = mutableIntStateOf(0)
    private val incomingLink = mutableStateOf<String?>(null)

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Nava.library.refresh()
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Lang.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // After a process restart the same intent comes back; it was handled then.
        if (savedInstanceState == null) handle(intent)
        setContent {
            val settings by Settings.flow.collectAsState()
            NavaTheme(settings) {
                if (!settings.onboarded) {
                    Onboarding {
                        Settings.update { it.copy(onboarded = true) }
                        askPermissions()
                    }
                } else {
                    MainScreen(
                        vm,
                        onGrant = { askPermissions() },
                        openPlayer = openPlayer.intValue,
                        incomingLink = incomingLink.value,
                        onLinkUsed = { incomingLink.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // Access may have been granted or taken away in the system settings.
        if (MediaStoreScanner.hasPermission(this) != Nava.library.value.hasPermission) Nava.library.refresh()
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) openPlayer.intValue++
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.toString()?.let { Links.clean(it) }?.let { incomingLink.value = it }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { Links.clean(it) }?.let { incomingLink.value = it }
        }
    }

    private fun askPermissions() {
        val list = buildList {
            add(MediaStoreScanner.audioPermission())
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissions.launch(list.toTypedArray())
    }
}

// The app's language, chosen in the settings, over the phone's.
object Lang {
    fun wrap(base: Context): Context {
        Settings.init(base)
        val tag = when (Settings.value.language) {
            Language.FA -> "fa"
            Language.EN -> "en"
            Language.SYSTEM -> return base
        }
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
