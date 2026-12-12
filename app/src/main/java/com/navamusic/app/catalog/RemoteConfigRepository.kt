package com.navamusic.app.catalog

import android.content.Context
import com.navamusic.app.net.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Reads catalog/app-config.json through the mirrors (all at once for a few
// seconds, the highest serial wins), keeps the last good copy on disk and applies the
// parts that work below the screens (mirror order). Until a copy arrives
// the saved one is used, or the built-in defaults; nothing waits for it.
class RemoteConfigRepository(context: Context, private val scope: CoroutineScope) {
    private val file = File(File(context.filesDir, "catalog").apply { mkdirs() }, "app-config.json")
    private val prefs = context.getSharedPreferences("nava_remote", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(RemoteConfig.Default)
    val flow: StateFlow<RemoteConfig> = state.asStateFlow()
    val value: RemoteConfig get() = state.value
    private val dismissedState = MutableStateFlow(prefs.getStringSet("dismissed", emptySet()).orEmpty().toSet())
    val dismissed: StateFlow<Set<String>> = dismissedState.asStateFlow()
    private var job: Job? = null
    private var lastFetch = 0L

    // The version the app had before this start (0 on a new install): the
    // changelog is shown once after an update, not on a first install.
    val upgradedFrom: Int = prefs.getInt("seenVersion", 0).also {
        if (it != com.navamusic.app.BuildConfig.VERSION_CODE) prefs.edit().putInt("seenVersion", com.navamusic.app.BuildConfig.VERSION_CODE).apply()
    }

    init {
        // The saved copy, read once at start (small file).
        runCatching { if (file.exists()) RemoteConfigJson.parse(file.readText()) else null }.getOrNull()?.let { publish(it) }
    }

    @androidx.annotation.VisibleForTesting
    fun showForTest(c: RemoteConfig) {
        job?.cancel()
        publish(c)
        lastFetch = System.currentTimeMillis()
    }

    fun refresh(force: Boolean = false) {
        if (job?.isActive == true) return
        if (!force && System.currentTimeMillis() - lastFetch < 5 * 60_000L) return
        job = scope.launch {
            // Like the catalog: a CDN can hold an older copy, so the answers
            // are gathered for a few seconds and the highest serial wins.
            val fresh = Mirrors.raceFreshest(
                Mirrors.CONFIG_URLS + Mirrors.head("catalog/app-config.json"), 12_000, CatalogRepository.WINDOW_MS, 1_500,
                { url ->
                    val ask = { u: String -> Http.text(u, 256 * 1024, 3000, 6000) }
                    if (Mirrors.isHead(url)) Mirrors.atHead(url, ask).first else ask(url)
                },
                { text, _ -> (RemoteConfigJson.parse(text) ?: error("not a config")) to text },
            ) { a, b -> a.first.serial > b.first.serial } ?: return@launch
            lastFetch = System.currentTimeMillis()
            val (cfg, text) = fresh.first
            if (cfg.serial >= state.value.serial) {
                publish(cfg)
                withContext(Dispatchers.IO) {
                    runCatching {
                        val tmp = File(file.parentFile, "app-config.tmp")
                        tmp.writeText(text)
                        tmp.renameTo(file)
                    }
                }
            }
        }
    }

    private fun publish(c: RemoteConfig) {
        Mirrors.applyPolicy(c.mirrorOrder, c.mirrorsDisabled)
        state.value = c
        val hide = !c.flag("explicit")
        if (hide != CatalogRepository.hideExplicit) {
            CatalogRepository.hideExplicit = hide
            runCatching { com.navamusic.app.Nava.catalog.reapply() }
        }
        runCatching { com.navamusic.app.Settings.applyRemoteDefaults(c.defaults) }
    }

    fun dismiss(id: String) {
        val next = dismissedState.value + id
        dismissedState.value = next
        // Ids of messages no longer in the config are dropped.
        val live = state.value.messages.map { it.id }.toSet() + listOf(id)
        prefs.edit().putStringSet("dismissed", next.filter { it in live || it.startsWith("v:") || it.startsWith("cl:") }.toSet()).apply()
    }
}
