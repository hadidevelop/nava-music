package com.navamusic.app.catalog

import java.util.concurrent.ConcurrentHashMap

// Which of our own mirrors (Mirrors: the build's mirror, jsDelivr's front
// doors cdn / fastly / gcore / testingcf / quantil, raw.githubusercontent.com,
// github.com) worked lately on this network (1.5.2). Every mirror is still
// asked; this only changes the order, so the one that answered last goes
// first and one that just failed (filtered, timed out) goes last for a few
// minutes. Iranian networks differ (MCI, Irancell, Rightel, TCI, Wi-Fi, a
// VPN): the last working mirror is kept across restarts and forgotten when
// the network changes. Only the real network layer reports here (Http,
// MirrorDataSource), never test fakes.
object MirrorHealth {
    const val FAILED_FOR_MS = 5 * 60_000L

    private val failedAt = ConcurrentHashMap<String, Long>()

    // On in the app (Nava.init); off in unit and Robolectric tests, so the
    // mirror order there is always the configured one.
    @Volatile var enabled = false
    @Volatile var lastGood: String? = null
        private set

    // Saves the last working mirror's name (set by Nava; null in unit tests).
    @Volatile var persist: ((String?) -> Unit)? = null

    fun restore(name: String?) {
        lastGood = name?.takeIf { it.isNotBlank() }
    }

    // The mirror name of one of our urls (as in RemoteConfig.MIRRORS), or null.
    fun nameOf(url: String, local: String? = null): String? {
        if (local != null && url.startsWith(local)) return "local"
        val host = url.removePrefix("https://").removePrefix("http://").substringBefore('/')
        return when {
            host == "raw.githubusercontent.com" -> "raw"
            host == "github.com" && "/raw/" in url -> "github"
            host.endsWith(".jsdelivr.net") -> host.removeSuffix(".jsdelivr.net").takeIf { it.isNotEmpty() && '.' !in it }
            else -> null
        }
    }

    fun ok(name: String?) {
        if (name == null || !enabled) return
        failedAt.remove(name)
        if (lastGood != name) {
            lastGood = name
            runCatching { persist?.invoke(name) }
        }
    }

    fun failed(name: String?, now: Long = System.currentTimeMillis()) {
        if (name == null || !enabled) return
        failedAt[name] = now
        if (lastGood == name) lastGood = null
    }

    // A new network (another operator, Wi-Fi, a VPN on or off): start fresh.
    fun networkChanged() {
        failedAt.clear()
        lastGood = null
        runCatching { persist?.invoke(null) }
    }

    // names in the owner's order (remote config), the last working one first,
    // the ones that failed in the last few minutes last (oldest failure first).
    fun order(names: List<String>, now: Long = System.currentTimeMillis()): List<String> {
        if (!enabled) return names
        val bad = names.filter { n -> failedAt[n]?.let { now - it < FAILED_FOR_MS } == true }.sortedBy { failedAt[it] }
        val good = names.filter { it !in bad }
        val first = lastGood?.takeIf { it in good }
        return listOfNotNull(first) + good.filter { it != first } + bad
    }

    @androidx.annotation.VisibleForTesting
    fun reset(enable: Boolean = false) {
        failedAt.clear()
        lastGood = null
        enabled = enable
    }
}
