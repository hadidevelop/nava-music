package com.navamusic.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ListSortsTest {
    @Test fun codecRoundTrip() {
        val m = mapOf(ListSorts.PHONE_SONGS to "DATE_ADDED", "other" to "TITLE")
        assertEquals(m, ListSorts.decode(ListSorts.encode(m)))
    }

    @Test fun damagedLinesAreSkipped() {
        assertEquals(mapOf("a" to "B"), ListSorts.decode("garbage\n=x\nempty=\na=B\n"))
    }

    @Test fun unknownOrMissingSortFallsBackToTitle() {
        assertEquals(LibraryGrouping.SongSort.TITLE, ListSorts.songSort(emptyMap()))
        assertEquals(LibraryGrouping.SongSort.TITLE, ListSorts.songSort(mapOf(ListSorts.PHONE_SONGS to "GONE")))
        assertEquals(LibraryGrouping.SongSort.DURATION, ListSorts.songSort(mapOf(ListSorts.PHONE_SONGS to "DURATION")))
    }

    // A choice survives the process: a second store on the same file (as after
    // the app was killed) reads it back before anything is shown.
    @Test fun choiceSurvivesARestart() = runBlocking {
        val dir = Files.createTempDirectory("sorts").toFile()
        val file = File(dir, "datastore/list_sorts.txt")
        val first = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val a = ListSortStore(file, first)
        withTimeout(5000) { a.flow.filterNotNull().first() }
        a.set(ListSorts.PHONE_SONGS, LibraryGrouping.SongSort.DATE_ADDED.name)
        assertEquals(LibraryGrouping.SongSort.DATE_ADDED, ListSorts.songSort(a.flow.value!!))
        withTimeout(5000) { while (a.saved()[ListSorts.PHONE_SONGS] != "DATE_ADDED") kotlinx.coroutines.delay(10) }
        first.cancel()
        kotlinx.coroutines.delay(50)

        val second = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val b = ListSortStore(file, second, readNow = true)
        assertNotNull(b.flow.value)
        assertEquals(LibraryGrouping.SongSort.DATE_ADDED, ListSorts.songSort(b.flow.value!!))
        second.cancel()
        dir.deleteRecursively()
        Unit
    }

    // Before the file is read the state is null (the list waits); with no
    // file it becomes the empty map, which means the default order.
    @Test fun firstStartHasNoSavedChoice() = runBlocking {
        val dir = Files.createTempDirectory("sorts").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val s = ListSortStore(File(dir, "x.txt"), scope)
        val v = withTimeout(5000) { s.flow.filterNotNull().first() }
        assertEquals(LibraryGrouping.SongSort.TITLE, ListSorts.songSort(v))
        scope.cancel()
        dir.deleteRecursively()
        Unit
    }
}
