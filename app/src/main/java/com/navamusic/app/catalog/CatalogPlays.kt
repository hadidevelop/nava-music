package com.navamusic.app.catalog

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

// How often each Nava song was played on this phone (kept in the app's
// files; read once in the background, written after each counted play).
class CatalogPlays(context: Context, private val scope: CoroutineScope) {
    private val file = File(context.filesDir, "catalog_plays.json")
    private val state = MutableStateFlow<Map<String, NavaHome.Plays>>(emptyMap())
    val flow: StateFlow<Map<String, NavaHome.Plays>> = state.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            val read = runCatching {
                val o = JSONObject(file.readText())
                o.keys().asSequence().associateWith { k ->
                    val v = o.getJSONObject(k)
                    NavaHome.Plays(v.optInt("c"), v.optLong("t"))
                }
            }.getOrDefault(emptyMap())
            state.value = read + state.value
        }
    }

    fun count(id: String, nowMs: Long) {
        val old = state.value[id]
        state.value = state.value + (id to NavaHome.Plays((old?.count ?: 0) + 1, nowMs))
        val snapshot = state.value
        scope.launch(Dispatchers.IO) {
            runCatching {
                val o = JSONObject()
                snapshot.forEach { (k, p) -> o.put(k, JSONObject().put("c", p.count).put("t", p.lastMs)) }
                val tmp = File(file.path + ".tmp")
                tmp.writeText(o.toString())
                tmp.renameTo(file)
            }
        }
    }
}
