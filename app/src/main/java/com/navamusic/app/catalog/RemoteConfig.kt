package com.navamusic.app.catalog

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

// catalog/app-config.json: what the owner can change in the app without a
// new version (update prompt, maintenance, features, mirror order, in-app
// messages). Read like the catalog, through the mirrors; nothing is sent.
// The format is described in docs/app-config.md.

@Immutable
data class UpdateInfo(
    val latestVersionCode: Int = 0,
    val latestVersionName: String = "",
    val minVersionCode: Int = 0,
    val apkUrl: String = "",
    val notes: String = "",
    // The Myket build updates through Myket only: its own version numbers
    // (what Myket has published), never an APK link.
    val myketLatestVersionCode: Int = 0,
    val myketMinVersionCode: Int = 0,
)

// Where this build came from, and so where its updates come from.
object Store {
    const val GITHUB = "github"
    const val MYKET = "myket"
    const val MYKET_DETAILS = "myket://details?id=com.navamusic.app"
    const val MYKET_WEB = "https://myket.ir/app/com.navamusic.app"
}

@Immutable
data class Notice(val enabled: Boolean = false, val message: String = "")

@Immutable
data class InAppMessage(
    val id: String,
    // banner, announcement or popup
    val kind: String,
    val title: String = "",
    val body: String = "",
    val link: String = "",
    val linkText: String = "",
    val startMs: Long? = null,
    val endMs: Long? = null,
    val minVersionCode: Int = 0,
    val maxVersionCode: Int? = null,
)

@Immutable
data class ChangelogEntry(val version: String, val notes: List<String>)

enum class UpdateState { NONE, SOFT, FORCED }

@Immutable
data class RemoteConfig(
    val serial: Int = 0,
    val update: UpdateInfo = UpdateInfo(),
    val maintenance: Notice = Notice(),
    val killSwitch: Notice = Notice(),
    val flags: Map<String, Boolean> = emptyMap(),
    val defaults: Map<String, Any> = emptyMap(),
    val homeOrder: List<String> = HOME_SECTIONS,
    val mirrorOrder: List<String> = MIRRORS,
    val mirrorsDisabled: Set<String> = emptySet(),
    val coverSourcesDisabled: Set<String> = emptySet(),
    val messages: List<InAppMessage> = emptyList(),
    val changelog: List<ChangelogEntry> = emptyList(),
) {
    // A feature is on unless the config turns it off.
    fun flag(name: String): Boolean = flags[name] ?: true

    fun coverSourceOn(name: String): Boolean = name !in coverSourcesDisabled

    // The GitHub build offers the release APK; the Myket build sends the
    // person to the app's page in Myket, by the versions Myket has.
    fun updateState(versionCode: Int, store: String = Store.GITHUB): UpdateState =
        if (store == Store.MYKET) when {
            versionCode < update.myketMinVersionCode -> UpdateState.FORCED
            versionCode < update.myketLatestVersionCode -> UpdateState.SOFT
            else -> UpdateState.NONE
        } else when {
            update.apkUrl.isEmpty() -> UpdateState.NONE
            versionCode < update.minVersionCode -> UpdateState.FORCED
            versionCode < update.latestVersionCode -> UpdateState.SOFT
            else -> UpdateState.NONE
        }

    fun latestVersionCode(store: String = Store.GITHUB): Int =
        if (store == Store.MYKET) update.myketLatestVersionCode else update.latestVersionCode

    // The messages to show now, newest rules: inside their time window, for
    // this version, and not dismissed on this phone.
    fun activeMessages(nowMs: Long, versionCode: Int, dismissed: Set<String> = emptySet()): List<InAppMessage> =
        if (!flag("messages")) emptyList()
        else messages.filter { m ->
            m.id !in dismissed &&
                (m.startMs == null || m.startMs <= nowMs) &&
                (m.endMs == null || nowMs < m.endMs) &&
                versionCode >= m.minVersionCode &&
                (m.maxVersionCode == null || versionCode <= m.maxVersionCode)
        }

    // Home's sections in order, without the ones turned off.
    fun visibleHome(): List<String> = homeOrder.filter { flag("home.$it") && (Categorization.enabled || it !in Categorization.HOME_SECTIONS) }

    fun changelogFor(versionName: String): ChangelogEntry? = changelog.firstOrNull { it.version == versionName }

    companion object {
        const val SCHEMA = 1
        val HOME_SECTIONS = listOf("featured", "pinned", "mix", "most", "added", "shelves")
        val MIRRORS = listOf("local", "cdn", "fastly", "gcore", "testingcf", "quantil", "raw", "github")
        // Never disabled, so a phone always has a way to the repo.
        val ALWAYS_ON = setOf("raw", "github")
        val Default = RemoteConfig()
    }
}

object RemoteConfigJson {
    private val APK_PREFIX = "https://github.com/${Mirrors.RELEASE_REPO}/releases/download/"
    private val flagName = Regex("^[A-Za-z][A-Za-z0-9_.-]{0,40}$")
    private val idRe = Regex("^[A-Za-z0-9_-]{1,40}$")
    private val linkRe = Regex("^(https://\\S+|nava://[a-z]+(/\\S*)?)$")

    // null when the text is not a config this app understands. Single bad
    // values are dropped instead of failing the whole file.
    fun parse(text: String): RemoteConfig? {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (o.optInt("schema", -1) != RemoteConfig.SCHEMA) return null
        val up = o.optJSONObject("update")
        val apk = up?.optString("apkUrl").orEmpty().trim().takeIf { it.startsWith(APK_PREFIX) && it.endsWith(".apk") }.orEmpty()
        val update = UpdateInfo(
            latestVersionCode = up?.optInt("latestVersionCode", 0)?.coerceAtLeast(0) ?: 0,
            latestVersionName = up?.optString("latestVersionName").orEmpty().trim(),
            minVersionCode = up?.optInt("minVersionCode", 0)?.coerceAtLeast(0) ?: 0,
            apkUrl = apk,
            notes = up?.optString("notes").orEmpty().trim(),
            myketLatestVersionCode = up?.optJSONObject("myket")?.optInt("latestVersionCode", 0)?.coerceAtLeast(0) ?: 0,
            myketMinVersionCode = up?.optJSONObject("myket")?.optInt("minVersionCode", 0)?.coerceAtLeast(0) ?: 0,
        )
        fun notice(name: String): Notice = o.optJSONObject(name)?.let { Notice(it.optBoolean("enabled", false), it.optString("message").trim()) } ?: Notice()
        val flags = HashMap<String, Boolean>()
        o.optJSONObject("flags")?.let { f ->
            f.keys().forEach { k -> val v = f.opt(k); if (v is Boolean && flagName.matches(k)) flags[k] = v }
        }
        val defaults = HashMap<String, Any>()
        o.optJSONObject("defaults")?.let { d ->
            d.keys().forEach { k -> defaultValue(k, d.opt(k))?.let { defaults[k] = it } }
        }
        fun names(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
        val home = names(o.optJSONObject("home")?.optJSONArray("order")).filter { it in RemoteConfig.HOME_SECTIONS }.distinct()
        val mirrors = o.optJSONObject("mirrors")
        val mOrder = names(mirrors?.optJSONArray("order")).filter { it in RemoteConfig.MIRRORS }.distinct()
        val mOff = names(mirrors?.optJSONArray("disabled")).filter { it in RemoteConfig.MIRRORS && it !in RemoteConfig.ALWAYS_ON }.toSet()
        val covers = names(o.optJSONObject("coverSources")?.optJSONArray("disabled")).toSet()
        val msgs = o.optJSONArray("messages")?.let { arr ->
            (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::message) }.distinctBy { it.id }
        }.orEmpty()
        val changelog = o.optJSONArray("changelog")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val c = arr.optJSONObject(i) ?: return@mapNotNull null
                val v = c.optString("version").trim()
                val notes = names(c.optJSONArray("notes"))
                if (v.isEmpty() || notes.isEmpty()) null else ChangelogEntry(v, notes)
            }
        }.orEmpty()
        return RemoteConfig(
            serial = o.optInt("serial", 0),
            update = update,
            maintenance = notice("maintenance"),
            killSwitch = notice("killSwitch"),
            flags = flags,
            defaults = defaults,
            homeOrder = home + RemoteConfig.HOME_SECTIONS.filter { it !in home },
            mirrorOrder = mOrder + RemoteConfig.MIRRORS.filter { it !in mOrder },
            mirrorsDisabled = mOff,
            coverSourcesDisabled = covers,
            messages = msgs,
            changelog = changelog,
        )
    }

    private fun message(m: JSONObject): InAppMessage? {
        val id = m.optString("id").trim()
        val kind = m.optString("kind").trim()
        if (!idRe.matches(id) || kind !in setOf("banner", "announcement", "popup")) return null
        val title = m.optString("title").trim()
        val body = m.optString("body").trim()
        if (title.isEmpty() && body.isEmpty()) return null
        val link = m.optString("link").trim().takeIf { linkRe.matches(it) }.orEmpty()
        val start = m.optString("start").trim().takeIf { it.isNotEmpty() }
        val end = m.optString("end").trim().takeIf { it.isNotEmpty() }
        val startMs = start?.let { IsoTime.parse(it) ?: return null }
        val endMs = end?.let { IsoTime.parse(it) ?: return null }
        return InAppMessage(
            id, kind, title.take(200), body.take(2000), link, m.optString("linkText").trim().take(40), startMs, endMs,
            m.optInt("minVersionCode", 0).coerceAtLeast(0), if (m.has("maxVersionCode")) m.optInt("maxVersionCode") else null,
        )
    }

    // The settings a config may give defaults for, with their allowed values.
    fun defaultValue(key: String, v: Any?): Any? = when (key) {
        "theme" -> (v as? String)?.takeIf { it in setOf("DARK", "LIGHT", "SYSTEM") }
        "language" -> (v as? String)?.takeIf { it in setOf("FA", "EN", "SYSTEM") }
        "artColors", "haptics", "onlineCovers", "reduceMotion" -> v as? Boolean
        "crossfadeSec" -> (v as? Int)?.takeIf { it in 0..12 }
        "minDurationSec" -> (v as? Int)?.takeIf { it in 0..120 }
        else -> null
    }
}

// "2026-12-20T18:00+03:30" or "...Z" to epoch milliseconds, without
// java.time (the app runs on Android 7).
object IsoTime {
    private val re = Regex("^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?(Z|([+-])(\\d{2}):(\\d{2}))$")

    fun parse(s: String): Long? {
        val m = re.matchEntire(s.trim()) ?: return null
        val g = m.groupValues
        val y = g[1].toInt(); val mo = g[2].toInt(); val d = g[3].toInt()
        val h = g[4].toInt(); val mi = g[5].toInt(); val se = g[6].ifEmpty { "0" }.toInt()
        if (mo !in 1..12 || d !in 1..31 || h > 23 || mi > 59 || se > 59) return null
        val days = daysFromCivil(y, mo, d)
        var ms = ((days * 24 + h) * 60 + mi) * 60_000L + se * 1000L
        if (g[7] != "Z") {
            val off = (g[9].toInt() * 60 + g[10].toInt()) * 60_000L
            ms -= if (g[8] == "+") off else -off
        }
        return ms
    }

    // Days since 1970-01-01 (proleptic Gregorian).
    private fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = Math.floorDiv(y, 400)
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }
}
