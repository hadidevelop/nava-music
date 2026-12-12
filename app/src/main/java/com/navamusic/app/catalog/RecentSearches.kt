package com.navamusic.app.catalog

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

// The last searches, kept on the phone only (SharedPreferences), newest
// first, at most MAX, the same search (folded) once. Clearable.
object RecentSearches {
    const val MAX = 8

    private var prefs: SharedPreferences? = null
    private val state = MutableStateFlow<List<String>>(emptyList())
    val flow: StateFlow<List<String>> = state.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("search", Context.MODE_PRIVATE)
        prefs = p
        state.value = decode(p.getString("recent", null))
    }

    fun add(query: String) = set(added(state.value, query))
    fun remove(query: String) = set(state.value.filter { it != query })
    fun clear() = set(emptyList())

    private fun set(list: List<String>) {
        state.value = list
        prefs?.edit()?.putString("recent", encode(list))?.apply()
    }

    fun added(list: List<String>, query: String): List<String> {
        val q = query.trim().replace(Regex("\\s+"), " ")
        if (q.isEmpty()) return list
        val key = CatalogSearch.normalize(q)
        if (key.isEmpty()) return list
        return (listOf(q) + list.filter { CatalogSearch.normalize(it) != key }).take(MAX)
    }

    fun encode(list: List<String>): String = list.joinToString("\n")
    fun decode(s: String?): List<String> = s.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(MAX)
}
