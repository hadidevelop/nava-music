package com.navamusic.app.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.InputStream
import java.io.OutputStream

// The sort chosen in each list that has a sort menu, kept in a DataStore file
// so it survives leaving or killing the app. One line per list: key=value.
// Plain DataStore with this small text format instead of Preferences
// DataStore: the Preferences variant brings a shaded protobuf library, and the
// release-size check in CI wants the armeabi-v7a APK smaller than 1.3.0.
object ListSorts {
    // Keys of the lists with a sort menu.
    const val PHONE_SONGS = "phoneSongs"

    fun encode(map: Map<String, String>): String =
        map.entries.sortedBy { it.key }.joinToString("") { "${it.key}=${it.value}\n" }

    // Lines that do not look like key=value are skipped, so a damaged file
    // costs at most the choices on those lines.
    fun decode(text: String): Map<String, String> = buildMap {
        for (line in text.lineSequence()) {
            val i = line.indexOf('=')
            if (i <= 0) continue
            val k = line.substring(0, i).trim()
            val v = line.substring(i + 1).trim()
            if (k.isNotEmpty() && v.isNotEmpty()) put(k, v)
        }
    }

    // The saved choice for a list, or the default when none was saved or the
    // saved name is not a known value any more.
    inline fun <reified E : Enum<E>> pick(saved: Map<String, String>, key: String, default: E): E =
        enumValues<E>().firstOrNull { it.name == saved[key] } ?: default

    fun songSort(saved: Map<String, String>): LibraryGrouping.SongSort =
        pick(saved, PHONE_SONGS, LibraryGrouping.SongSort.TITLE)

    object TextSerializer : Serializer<Map<String, String>> {
        override val defaultValue: Map<String, String> = emptyMap()
        override suspend fun readFrom(input: InputStream): Map<String, String> =
            try {
                decode(input.readBytes().toString(Charsets.UTF_8))
            } catch (e: java.io.IOException) {
                throw CorruptionException("list sorts unreadable", e)
            }
        override suspend fun writeTo(t: Map<String, String>, output: OutputStream) {
            output.write(encode(t).toByteArray(Charsets.UTF_8))
        }
    }
}

// The store behind ListSorts. state is null until the file was read once; a
// list with a sort menu waits for it, so it never shows the default order
// first and then jumps to the saved one. The file is a few bytes, read on IO
// right when the app starts, long before the library itself has loaded.
class ListSortStore(
    file: File,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    readNow: Boolean = false,
) {
    private val store: DataStore<Map<String, String>> = DataStoreFactory.create(
        serializer = ListSorts.TextSerializer,
        corruptionHandler = ReplaceFileCorruptionHandler { emptyMap() },
        scope = scope,
        produceFile = { file },
    )
    private val state = MutableStateFlow<Map<String, String>?>(null)
    val flow: StateFlow<Map<String, String>?> = state.asStateFlow()

    init {
        if (readNow) {
            state.value = runBlocking { read() }
        } else {
            scope.launch {
                val saved = read()
                // A choice made before the read finished stays.
                state.compareAndSet(null, saved)
            }
        }
    }

    private suspend fun read(): Map<String, String> =
        runCatching { store.data.first() }.getOrDefault(emptyMap())

    // Shown at once, written to disk in the background.
    fun set(key: String, value: String) {
        val next = (state.value ?: emptyMap()) + (key to value)
        state.value = next
        scope.launch { runCatching { store.updateData { it + (key to value) } } }
    }

    suspend fun saved(): Map<String, String> = read()
}
