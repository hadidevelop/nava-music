package com.navamusic.app

import android.app.Application
import com.navamusic.app.db.NavaDatabase
import com.navamusic.app.library.Library
import com.navamusic.app.lyrics.LyricsRepository
import com.navamusic.app.playback.PlayerConnection
import com.navamusic.app.radio.RadioBrowser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class NavaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Nava.init(this)
    }
}

// The app's few long-lived parts, made on first use.
object Nava {
    lateinit var app: Application
        private set
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun init(app: Application) {
        this.app = app
        Settings.init(app)
        com.navamusic.app.art.Artwork.init(app)
    }

    val db: NavaDatabase by lazy { NavaDatabase.create(app) }
    val library: Library by lazy { Library(app, scope) }
    val radio: RadioBrowser by lazy { RadioBrowser(app) }
    val player: PlayerConnection by lazy { PlayerConnection(app, scope) }
    val lyrics: LyricsRepository by lazy { LyricsRepository(app) }
}
