package com.navamusic.app.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.navamusic.app.Nava
import com.navamusic.app.Settings
import com.navamusic.app.data.PlayStat
import com.navamusic.app.data.Song
import com.navamusic.app.db.FavoriteEntity
import com.navamusic.app.db.PlaylistEntity
import com.navamusic.app.db.PlaylistSummary
import com.navamusic.app.library.LibraryState
import com.navamusic.app.library.Likes
import com.navamusic.app.catalog.CatalogItem
import com.navamusic.app.playback.MediaItems
import com.navamusic.app.playback.QueueLogic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

// Where the user is. Tabs are the bottom bar; the rest stack on top.
@Immutable
sealed interface Screen {
    data object Home : Screen
    data object Library : Screen
    data object Search : Screen
    data object New : Screen
    data class LibSection(val tab: LibTab) : Screen
    data class CatalogPlaylist(val id: String) : Screen
    data class CatalogArtist(val name: String) : Screen
    data class AlbumDetail(val id: Long) : Screen
    data class ArtistDetail(val name: String) : Screen
    data class PlaylistDetail(val id: Long) : Screen
    // A hashtag mix (catalog songs tagged #...), by its key.
    data class TagMixDetail(val key: String) : Screen
    data class MoodDetail(val key: String) : Screen
    data class Smart(val kind: SmartKind) : Screen
    data object SettingsScreen : Screen
    data object Equalizer : Screen

    val isTab get() = this == Home || this == Library || this == New || this == Search
}

enum class SmartKind { FAVORITES, RECENT, MOST_PLAYED }

// One place in the stack; the id keeps each visit's saved state apart.
data class Entry(val id: Int, val screen: Screen)

class Navigator {
    private var nextId = 1
    val stack = mutableStateListOf(Entry(0, Screen.Home))
    // +1 going deeper, -1 coming back, 0 changing tab: the transition's direction.
    var direction = 1
        private set

    val entry: Entry get() = stack.last()
    val current: Screen get() = stack.last().screen
    val tab: Screen get() = stack.first().screen

    fun push(s: Screen) {
        if (current == s) return
        direction = 1
        stack.add(Entry(nextId++, s))
    }

    fun switchTab(t: Screen) {
        direction = 0
        if (tab == t && stack.size > 1) {
            // Tapping the current tab goes back to its top.
            while (stack.size > 1) stack.removeAt(stack.size - 1)
            return
        }
        if (tab == t) return
        stack.clear()
        stack.add(Entry(nextId++, t))
    }

    // False when there is nowhere to go back to (the app may close).
    fun back(): Boolean {
        direction = -1
        if (stack.size > 1) {
            stack.removeAt(stack.size - 1)
            return true
        }
        if (tab != Screen.Home) {
            stack[0] = Entry(nextId++, Screen.Home)
            return true
        }
        return false
    }
}

class MainViewModel : ViewModel() {
    private val dao = Nava.db.dao()
    val nav = Navigator()
    val player = Nava.player

    val library: StateFlow<LibraryState> = Nava.library.flow

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages
    fun toast(s: String) { _messages.tryEmit(s) }

    private val savedFavoriteIds: StateFlow<List<Long>> = dao.favoriteIds().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val savedCatalogLikes: StateFlow<List<com.navamusic.app.db.CatalogLikeEntity>> =
        dao.catalogLikes().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    // Taps not yet in the database (see Likes): the heart fills at once.
    private val pendingLikes = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    private val savedLikeKeys: StateFlow<Set<String>> = combine(savedFavoriteIds, savedCatalogLikes) { s, c -> Likes.keys(s, c.map { it.catalogId }) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    // Every liked song by its key (Likes.songKey / Likes.catalogKey).
    val liked: StateFlow<Set<String>> = combine(savedLikeKeys, pendingLikes) { saved, pending -> Likes.shown(saved, pending) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val favoriteSet: StateFlow<Set<Long>> = liked.map { k -> k.mapNotNullTo(HashSet()) { Likes.songId(it) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val catalogLikedSet: StateFlow<Set<String>> = liked.map { k -> k.mapNotNullTo(HashSet()) { Likes.catalogId(it) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    // Phone songs first saved first shown; a like not saved yet goes on top.
    val favoriteIds: StateFlow<List<Long>> = combine(savedFavoriteIds, favoriteSet) { saved, set ->
        (set.filter { it !in saved } + saved.filter { it in set })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Liked Aviko Beat songs, newest like first (also those that left the catalog).
    val catalogFavorites: StateFlow<List<CatalogItem>> = combine(
        savedCatalogLikes, catalogLikedSet, com.navamusic.app.Nava.catalog.flow,
    ) { saved, set, cat ->
        val byId = cat.catalog?.byId.orEmpty()
        val lookup: (String) -> CatalogItem? = { byId[it] ?: MediaItems.catalogItems[it] }
        val savedIds = saved.map { it.catalogId }.toSet()
        set.filter { it !in savedIds }.mapNotNull(lookup) + saved.filter { it.catalogId in set }.mapNotNull { Likes.item(it, lookup) }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val stats: StateFlow<Map<Long, PlayStat>> = dao.stats()
        .map { list -> list.associate { it.songId to PlayStat(it.songId, it.playCount, it.lastPlayed) } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val playlists: StateFlow<List<PlaylistSummary>> = dao.playlists().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recent: StateFlow<List<Song>> = combine(library, stats) { lib, st ->
        st.values.sortedByDescending { it.lastPlayedMs }.mapNotNull { lib.byId[it.songId] }.take(40)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val mostPlayed: StateFlow<List<Song>> = combine(library, stats) { lib, st ->
        st.values.filter { it.playCount > 0 }
            .sortedWith(compareByDescending<PlayStat> { it.playCount }.thenByDescending { it.lastPlayedMs })
            .mapNotNull { lib.byId[it.songId] }.take(50)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favorites: StateFlow<List<Song>> = combine(library, favoriteIds) { lib, ids -> ids.mapNotNull { lib.byId[it] } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun playlistSongs(id: Long): Flow<List<Song>> = combine(library, dao.playlistSongIds(id)) { lib, ids -> ids.mapNotNull { lib.byId[it] } }
        .distinctUntilChanged()

    init {
        // The covers of the songs before and after the one playing are made
        // ready (disk, then online) so a skip or a swipe shows them at once.
        viewModelScope.launch {
            combine(player.flow.map { it.index to it.repeat }.distinctUntilChanged(), player.queue) { a, q -> a to q }
                .collectLatest { (a, q) ->
                    kotlinx.coroutines.delay(400)
                    for (step in intArrayOf(1, -1)) {
                        val n = PlayerSheetState.neighbour(a.first, q.size, a.second == androidx.media3.common.Player.REPEAT_MODE_ALL, step)
                        val s = q.getOrNull(n)?.let { songById(MediaItems.songId(it)) } ?: continue
                        runCatching { com.navamusic.app.art.Artwork.song(s, 720, online = true, priority = true) }
                    }
                }
        }
    }

    init {
        Nava.library.refresh()
        player.onConnected = { restoreQueue() }
        player.connect()
    }

    // The last queue comes back (paused) when the app opens with an empty player.
    private var restored = false

    private fun restoreQueue() {
        if (restored) return
        restored = true
        viewModelScope.launch {
            val lib = library.first { !it.loading }
            val snap = QueueLogic.decode(Settings.savedQueue) ?: return@launch
            val r = QueueLogic.restore(snap) { it in lib.byId } ?: return@launch
            player.restore(r.songIds.map { MediaItems.of(lib.byId.getValue(it)) }, r.index, r.positionMs)
        }
    }

    fun songById(id: Long?): Song? = id?.let { library.value.byId[it] }

    // ---- favorites ----
    fun toggleFavorite(song: Song) {
        val on = song.id !in favoriteSet.value
        setPending(Likes.songKey(song.id), on)
        viewModelScope.launch {
            if (on) dao.addFavorite(FavoriteEntity(song.id, System.currentTimeMillis())) else dao.removeFavorite(song.id)
        }
    }

    fun toggleCatalogLike(item: CatalogItem) {
        val on = item.id !in catalogLikedSet.value
        setPending(Likes.catalogKey(item.id), on)
        viewModelScope.launch {
            if (on) dao.addCatalogLike(Likes.entity(item, System.currentTimeMillis())) else dao.removeCatalogLike(item.id)
        }
    }

    // The heart in the player: whichever kind of song is playing.
    fun isLiked(now: NowItem?, keys: Set<String>): Boolean = when {
        now?.song != null -> Likes.songKey(now.song.id) in keys
        now?.catalog != null -> Likes.catalogKey(now.catalog.id) in keys
        else -> false
    }

    fun toggleLike(now: NowItem) {
        now.song?.let { return toggleFavorite(it) }
        now.catalog?.let { toggleCatalogLike(it) }
    }

    private fun setPending(key: String, on: Boolean) {
        pendingLikes.value = pendingLikes.value + (key to on)
    }

    init {
        // Taps the database has caught up with are dropped from the overrides.
        viewModelScope.launch {
            savedLikeKeys.collect { saved -> pendingLikes.value = Likes.settle(saved, pendingLikes.value) }
        }
    }

    // ---- playlists ----
    fun createPlaylist(name: String, songs: List<Song> = emptyList(), done: (Long) -> Unit = {}) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val id = dao.insertPlaylist(PlaylistEntity(name = name.trim(), createdAt = now, updatedAt = now))
        if (songs.isNotEmpty()) dao.addToPlaylist(id, songs.map { it.id }, now)
        done(id)
    }

    fun addToPlaylist(id: Long, songs: List<Song>) = viewModelScope.launch {
        dao.addToPlaylist(id, songs.map { it.id }, System.currentTimeMillis())
    }

    fun renamePlaylist(id: Long, name: String) = viewModelScope.launch { dao.renamePlaylist(id, name.trim(), System.currentTimeMillis()) }

    fun deletePlaylist(id: Long) = viewModelScope.launch { dao.deletePlaylist(id) }

    fun removeFromPlaylist(id: Long, index: Int) = viewModelScope.launch {
        val ids = dao.playlistSongIdsNow(id).toMutableList()
        if (index in ids.indices) {
            ids.removeAt(index)
            dao.setPlaylistSongs(id, ids, System.currentTimeMillis())
        }
    }

    fun movePlaylistSong(id: Long, from: Int, to: Int) = viewModelScope.launch {
        val ids = dao.playlistSongIdsNow(id)
        dao.setPlaylistSongs(id, QueueLogic.move(ids, from, to), System.currentTimeMillis())
    }

    fun clearHistory() = viewModelScope.launch { dao.clearStats() }
}
