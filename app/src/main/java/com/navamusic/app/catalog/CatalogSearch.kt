package com.navamusic.app.catalog

import com.navamusic.app.data.LibraryGrouping

// Search looks only at Aviko Beat's own catalog: the songs the owner
// published. Phone files, online lookups and every other source are left
// out on purpose. Matching is the app's usual one: every word in the title,
// artist or album, or a sound-alike in the other script (SoundSearch).
object CatalogSearch {
    const val LIMIT = 50

    fun search(query: String, catalog: Catalog?, limit: Int = LIMIT): List<CatalogItem> {
        if (catalog == null || query.isBlank()) return emptyList()
        val m = LibraryGrouping.Matcher(query)
        if (m.isEmpty) return emptyList()
        return catalog.items.asSequence()
            .filter { m.matches(it.title, it.artist, it.album) }
            .sortedBy { m.rank(it.title, it.artist, it.album) }
            .take(limit)
            .toList()
    }
}
