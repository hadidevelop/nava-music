package com.navamusic.app.catalog

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// jsDelivr's front doors can serve an older catalog than GitHub (seen:
// cdn and raw at serial 68, fastly at 11, gcore at 40). The stale copy
// often answers first; it must never be the one the app keeps.
class CatalogFreshnessTest {
    private val repo = Mirrors.REPO
    private val cdn = "https://cdn.jsdelivr.net/gh/$repo@main/catalog/catalog.json"
    private val fastly = "https://fastly.jsdelivr.net/gh/$repo@main/catalog/catalog.json"
    private val gcore = "https://gcore.jsdelivr.net/gh/$repo@main/catalog/catalog.json"
    private val raw = "https://raw.githubusercontent.com/$repo/main/catalog/catalog.json"

    private fun cat(serial: Int, updated: String = "2026-12-01", n: Int = 1) =
        Catalog(1, updated, List(n) { CatalogItem(id = "s$it", title = "t$it", artist = "a", audioUrl = "https://x/$it.mp3") }, serial = serial)

    // Each mirror answers its serial after its delay (ms); null = fails.
    private fun race(answers: Map<String, Pair<Long, Int?>>, window: Long = 1_000, settle: Long = 300, limit: Long = 5_000) = runBlocking {
        Mirrors.raceFreshest(
            answers.keys.toList(), limit, window, settle,
            { u -> val (ms, s) = answers.getValue(u); Thread.sleep(ms); s ?: throw java.io.IOException("down") },
            { s, _ -> s },
        ) { a, b -> a > b }
    }

    @Test fun staleFirstArrivalLoses() {
        val r = race(mapOf(fastly to (10L to 11), gcore to (50L to 40), cdn to (400L to 68)), fresh = false)
        assertEquals(68, r?.first)
        assertEquals(cdn, r?.second)
    }

    @Test fun githubAnsweringEndsTheWaitWithTheHighestSerial() {
        val t0 = System.currentTimeMillis()
        val r = race(
            mapOf(fastly to (10L to 11), gcore to (20L to 40), raw to (200L to 68), cdn to (4_000L to 68)),
            window = 3_000,
        )
        assertEquals(68 to raw, r)
        assertTrue("waited for the slow mirror", System.currentTimeMillis() - t0 < 2_500)
    }

    @Test fun staleAnswersAfterGitHubCanNotWin() {
        // GitHub ends the wait; nothing after it is taken.
        val r = race(mapOf(raw to (10L to 68), fastly to (300L to 11)))
        assertEquals(68 to raw, r)
    }

    @Test fun aLateFirstAnswerStillWaitsForANewerOne() {
        // Nothing within the window; the first answer after it gets the
        // settle time, in which the newer copy arrives.
        val r = race(mapOf(fastly to (1_200L to 11), cdn to (1_350L to 68)), window = 1_000, settle = 400)
        assertEquals(68, r?.first)
    }

    @Test fun failuresAndNothingAtAll() {
        assertEquals(40, race(mapOf(fastly to (10L to null), gcore to (30L to 40), raw to (20L to null)))?.first)
        assertNull(race(mapOf(fastly to (10L to null), raw to (20L to null))))
    }

    @Test fun lowerSerialNeverReplacesTheSavedCatalog() {
        val saved = cat(68)
        assertFalse(CatalogRepository.replaces(saved, cat(11)))
        assertFalse(CatalogRepository.replaces(saved, cat(40, updated = "2099-01-01", n = 500)))
        assertTrue(CatalogRepository.replaces(saved, cat(69)))
        assertTrue(CatalogRepository.replaces(saved, cat(68)))
        assertFalse(CatalogRepository.replaces(cat(68, updated = "2026-12-02"), cat(68, updated = "2026-12-01")))
        assertTrue(CatalogRepository.replaces(null, cat(11)))
    }

    @Test fun freshMirrors() {
        assertTrue(Mirrors.isFresh(raw))
        assertTrue(Mirrors.isFresh("https://github.com/$repo/raw/main/catalog/catalog.json"))
        assertTrue(Mirrors.isFresh(Mirrors.head("catalog/catalog.json")))
        assertFalse(Mirrors.isFresh(cdn))
        assertFalse(Mirrors.isFresh(fastly))
    }

    @Test fun mainCommitFromGitRefsOrTheApi() {
        val sha = "fcb5062c1b6497ff67a4989a278c7b59411fe8a8"
        val refs = "001e# service=git-upload-pack\n0000015a$sha HEAD\u0000multi_ack symref=HEAD:refs/heads/main\n" +
            "003f1111111111111111111111111111111111111111 refs/heads/mood-tuning\n003d$sha refs/heads/main\n0000"
        assertEquals(sha, Mirrors.parseHeadCommit(refs))
        assertEquals(sha, Mirrors.parseHeadCommit("{\n  \"sha\": \"$sha\",\n  \"node_id\": \"x\"}"))
        assertNull(Mirrors.parseHeadCommit("<html>blocked</html>"))
    }

    @Test fun theHeadAnswerWinsOverAStaleCdnThatCameFirst() {
        // The CDN copy of main is stale; the file at main's commit is fresh
        // and ends the wait.
        val head = Mirrors.head("catalog/catalog.json")
        val r = race(mapOf(fastly to (10L to 11), cdn to (30L to 63), head to (600L to 68), gcore to (3_000L to 40)), window = 2_000)
        assertEquals(68 to head, r)
    }

    private fun race(answers: Map<String, Pair<Long, Int?>>, fresh: Boolean) = runBlocking {
        Mirrors.raceFreshest(
            answers.keys.toList(), 5_000, 1_000, 300,
            { u -> val (ms, s) = answers.getValue(u); Thread.sleep(ms); s ?: throw java.io.IOException("down") },
            { s, _ -> s },
            fresh = { fresh },
        ) { a, b -> a > b }
    }
}
