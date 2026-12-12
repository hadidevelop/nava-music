package com.navamusic.app.catalog

import com.navamusic.app.AppSettings
import com.navamusic.app.Settings
import com.navamusic.app.ThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteConfigTest {
    private val apk = "https://github.com/hadidevelop/nava-music/releases/download/v1.4.0/NavaMusic-1.4.0-universal-release.apk"

    private val full = """
    {"schema": 1, "serial": 9, "updated": "2026-12-12T00:00:00Z",
     "update": {"latestVersionCode": 6, "latestVersionName": "1.4.0", "minVersionCode": 3, "apkUrl": "$apk", "notes": "تازه"},
     "maintenance": {"enabled": true, "message": "به‌زودی"},
     "killSwitch": {"enabled": false, "message": ""},
     "flags": {"lyrics": false, "home.mix": false, "bad name": false, "downloads": "no"},
     "defaults": {"theme": "LIGHT", "crossfadeSec": 4, "haptics": false, "language": "KLINGON", "minDurationSec": 500, "unknown": 1},
     "home": {"order": ["shelves", "mix", "nope", "mix"]},
     "mirrors": {"order": ["gcore", "evil", "cdn"], "disabled": ["fastly", "raw", "github"]},
     "coverSources": {"disabled": ["itunes", "wsrv"]},
     "messages": [
       {"id": "b1", "kind": "banner", "title": "سلام", "link": "https://t.me/nava"},
       {"id": "p1", "kind": "popup", "body": "یک‌باره", "start": "2026-12-20T18:00+03:30", "end": "2026-12-27T18:00+03:30"},
       {"id": "a1", "kind": "announcement", "title": "new apps", "minVersionCode": 6},
       {"id": "x1", "kind": "toast", "title": "bad kind"},
       {"id": "x2", "kind": "banner"},
       {"id": "x3", "kind": "banner", "title": "bad time", "start": "tomorrow"},
       {"id": "b1", "kind": "banner", "title": "repeated"},
       {"id": "x4", "kind": "banner", "title": "bad link", "link": "javascript:alert(1)"}
     ],
     "changelog": [{"version": "1.4.0", "notes": ["متن آهنگ", "صفحهٔ خواننده"]}, {"version": "", "notes": ["x"]}]}
    """.trimIndent()

    @After fun reset() = Mirrors.applyPolicy(RemoteConfig.MIRRORS, emptySet())

    @Test fun parsesEverything() {
        val c = RemoteConfigJson.parse(full)!!
        assertEquals(9, c.serial)
        assertEquals(UpdateInfo(6, "1.4.0", 3, apk, "تازه"), c.update)
        assertTrue(c.maintenance.enabled)
        assertEquals("به‌زودی", c.maintenance.message)
        assertFalse(c.killSwitch.enabled)
        assertEquals(mapOf("lyrics" to false, "home.mix" to false), c.flags)
        assertEquals(mapOf("theme" to "LIGHT", "crossfadeSec" to 4, "haptics" to false), c.defaults)
        assertEquals(listOf("shelves", "mix", "featured", "pinned", "most", "added"), c.homeOrder)
        assertEquals(listOf("gcore", "cdn", "local", "fastly", "testingcf", "quantil", "raw", "github"), c.mirrorOrder)
        assertEquals(setOf("fastly"), c.mirrorsDisabled)
        assertEquals(setOf("itunes", "wsrv"), c.coverSourcesDisabled)
        assertEquals(listOf("b1", "p1", "a1", "x4"), c.messages.map { it.id })
        assertEquals("", c.messages.last().link)
        assertEquals(listOf("1.4.0"), c.changelog.map { it.version })
    }

    @Test fun rejectsOtherSchemasAndJunk() {
        assertNull(RemoteConfigJson.parse("""{"schema": 2}"""))
        assertNull(RemoteConfigJson.parse("<html>blocked</html>"))
        assertNull(RemoteConfigJson.parse(""))
        assertNotNull(RemoteConfigJson.parse("""{"schema": 1}"""))
    }

    @Test fun missingFieldsAreDefaults() {
        val c = RemoteConfigJson.parse("""{"schema": 1, "serial": 1}""")!!
        assertEquals(RemoteConfig.Default.copy(serial = 1), c)
        assertTrue(c.flag("lyrics"))
        // The daily mix is a category, off since 1.5.2 (Categorization).
        assertEquals(RemoteConfig.HOME_SECTIONS - "mix", c.visibleHome())
        assertEquals(UpdateState.NONE, c.updateState(1))
    }

    @Test fun apkMustComeFromThisRepo() {
        val c = RemoteConfigJson.parse("""{"schema": 1, "update": {"latestVersionCode": 9, "minVersionCode": 9, "apkUrl": "https://evil.example/nava.apk"}}""")!!
        assertEquals("", c.update.apkUrl)
        assertEquals(UpdateState.NONE, c.updateState(1))
    }

    @Test fun flagsAndHome() {
        val c = RemoteConfigJson.parse(full)!!
        assertFalse(c.flag("lyrics"))
        assertTrue(c.flag("downloads"))
        assertTrue(c.flag("something.new"))
        assertEquals(listOf("shelves", "featured", "pinned", "most", "added"), c.visibleHome())
        assertFalse(c.coverSourceOn("itunes"))
        assertTrue(c.coverSourceOn("deezer"))
    }

    @Test fun updateStates() {
        val c = RemoteConfigJson.parse(full)!!
        assertEquals(UpdateState.FORCED, c.updateState(2))
        assertEquals(UpdateState.SOFT, c.updateState(4))
        assertEquals(UpdateState.NONE, c.updateState(6))
        assertEquals(UpdateState.NONE, c.updateState(7))
    }

    // The Myket build follows only what Myket has, and never the APK link.
    @Test fun myketUpdatesFollowMyketVersions() {
        val c = RemoteConfigJson.parse(full)!!
        // No Myket versions in the config: the Myket build is never asked.
        assertEquals(UpdateState.NONE, c.updateState(2, Store.MYKET))
        val m = RemoteConfigJson.parse("""{"schema": 1, "update": {"latestVersionCode": 9, "minVersionCode": 8, "myket": {"latestVersionCode": 6, "minVersionCode": 4}}}""")!!
        assertEquals("", m.update.apkUrl)
        assertEquals(UpdateState.FORCED, m.updateState(3, Store.MYKET))
        assertEquals(UpdateState.SOFT, m.updateState(5, Store.MYKET))
        assertEquals(UpdateState.NONE, m.updateState(6, Store.MYKET))
        assertEquals(6, m.latestVersionCode(Store.MYKET))
        // Without an APK link the GitHub build offers nothing.
        assertEquals(UpdateState.NONE, m.updateState(3, Store.GITHUB))
    }

    @Test fun messagesByTimeVersionAndDismissal() {
        val c = RemoteConfigJson.parse(full)!!
        val before = IsoTime.parse("2026-12-20T14:29Z")!!
        val during = IsoTime.parse("2026-12-20T14:30Z")!!
        val after = IsoTime.parse("2026-12-27T14:30Z")!!
        assertEquals(listOf("b1", "x4"), c.activeMessages(before, 4).map { it.id })
        assertEquals(listOf("b1", "p1", "x4"), c.activeMessages(during, 4).map { it.id })
        assertEquals(listOf("b1", "x4"), c.activeMessages(after, 4).map { it.id })
        assertEquals(listOf("b1", "p1", "a1", "x4"), c.activeMessages(during, 6).map { it.id })
        assertEquals(listOf("p1", "x4"), c.activeMessages(during, 4, setOf("b1")).map { it.id })
        val off = c.copy(flags = c.flags + ("messages" to false))
        assertTrue(off.activeMessages(during, 6).isEmpty())
    }

    @Test fun isoTime() {
        assertEquals(0L, IsoTime.parse("1970-01-01T00:00Z"))
        assertEquals(1797777000000L, IsoTime.parse("2026-12-20T18:00+03:30"))
        assertEquals(1797777000000L, IsoTime.parse("2026-12-20T14:30:00Z"))
        assertEquals(951782400000L, IsoTime.parse("2000-02-29T00:00Z"))
        assertNull(IsoTime.parse("2026-13-01T00:00Z"))
        assertNull(IsoTime.parse("2026-12-20 18:00"))
    }

    @Test fun mirrorPolicyKeepsGithub() {
        Mirrors.applyPolicy(listOf("gcore", "cdn"), setOf("fastly", "raw", "github", "cdn"))
        val b = Mirrors.bases()
        assertTrue(b.first().startsWith("https://gcore.jsdelivr.net/"))
        assertFalse(b.any { it.contains("fastly.") || it.contains("cdn.jsdelivr") })
        assertTrue(b.any { it.startsWith("https://raw.githubusercontent.com/") })
        assertTrue(b.any { it.startsWith("https://github.com/") })
        assertEquals(b.map { it + "catalog/app-config.json" }, Mirrors.CONFIG_URLS)
        // Every form of a file stays reachable for files already pinned.
        assertTrue(Mirrors.alternatives("https://cdn.jsdelivr.net/gh/hadidevelop/nava-music@abc1234/catalog/media/x.mp3").size >= 2)
    }

    @Test fun settingsTheUserChoseAreTracked() {
        val a = AppSettings()
        assertEquals(setOf("theme", "crossfadeSec"), Settings.changedKeys(a, a.copy(theme = ThemeMode.LIGHT, crossfadeSec = 3, onboarded = true)))
        assertTrue(Settings.changedKeys(a, a).isEmpty())
    }

    @Test fun defaultValuesAreChecked() {
        assertEquals("DARK", RemoteConfigJson.defaultValue("theme", "DARK"))
        assertNull(RemoteConfigJson.defaultValue("theme", "dark"))
        assertNull(RemoteConfigJson.defaultValue("crossfadeSec", 13))
        assertEquals(true, RemoteConfigJson.defaultValue("haptics", true))
        assertNull(RemoteConfigJson.defaultValue("haptics", "true"))
    }
}
