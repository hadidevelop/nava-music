package com.navamusic.app.library

import com.navamusic.app.catalog.CatalogItem
import com.navamusic.app.db.CatalogLikeEntity

// Likes (the heart) for both kinds of song, by one key each:
// "song:<MediaStore id>" for a phone song, "cat:<catalog id>" for an
// Aviko Beat catalog song (the same ids the player uses, MediaItems).
//
// 1.5.1 bug: the heart only knew phone songs (a Long id), so for a catalog
// song (no phone id) pressing it did nothing and nothing was saved. Catalog
// likes are now kept in their own table (catalog_likes).
//
// The heart fills on the tap: the tap is kept as an override on top of what
// the database says until the database says the same (LikesTest).
object Likes {
    fun songKey(id: Long) = "song:$id"
    fun catalogKey(id: String) = "cat:$id"

    fun songId(key: String): Long? = key.takeIf { it.startsWith("song:") }?.removePrefix("song:")?.toLongOrNull()
    fun catalogId(key: String): String? = key.takeIf { it.startsWith("cat:") }?.removePrefix("cat:")?.takeIf { it.isNotEmpty() }

    fun keys(songIds: Collection<Long>, catalogIds: Collection<String>): Set<String> =
        songIds.mapTo(LinkedHashSet()) { songKey(it) }.also { s -> catalogIds.forEach { s += catalogKey(it) } }

    // What the heart shows: the saved likes with the taps not yet saved on top.
    fun shown(saved: Set<String>, pending: Map<String, Boolean>): Set<String> {
        if (pending.isEmpty()) return saved
        val out = LinkedHashSet(saved)
        for ((k, on) in pending) if (on) out += k else out -= k
        return out
    }

    // Taps the database has caught up with are dropped.
    fun settle(saved: Set<String>, pending: Map<String, Boolean>): Map<String, Boolean> =
        pending.filter { (k, on) -> (k in saved) != on }

    fun entity(item: CatalogItem, now: Long) = CatalogLikeEntity(
        catalogId = item.id, addedAt = now, title = item.title, artist = item.artist, album = item.album,
        coverUrl = item.coverUrl, audioUrl = item.audioUrl, durationSec = item.durationSec,
    )

    // A liked catalog song: as the catalog has it now, or as it was saved.
    fun item(e: CatalogLikeEntity, lookup: (String) -> CatalogItem?): CatalogItem? =
        lookup(e.catalogId) ?: e.audioUrl.takeIf { it.isNotBlank() }?.let {
            CatalogItem(id = e.catalogId, title = e.title, artist = e.artist, album = e.album, coverUrl = e.coverUrl, audioUrl = it, durationSec = e.durationSec)
        }
}
