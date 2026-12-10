package com.navamusic.app.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.navamusic.app.Nava
import com.navamusic.app.Settings
import com.navamusic.app.data.LibraryGrouping
import com.navamusic.app.data.Mix
import com.navamusic.app.data.Mixes
import com.navamusic.app.data.PlayStat
import com.navamusic.app.data.Song
import com.navamusic.app.data.Station
import com.navamusic.app.db.FavoriteEntity
import com.navamusic.app.db.PlaylistEntity
import com.navamusic.app.db.PlaylistSummary
import com.navamusic.app.db.StationEntity
import com.navamusic.app.library.LibraryState
import com.navamusic.app.playback.MediaItems
import com.navamusic.app.playback.QueueLogic
import com.navamusic.app.radio.RadioResult
import com.navamusic.app.radio.StationQuery
import com.navamusic.app.radio.Tag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    data object Radio : Screen
    data object Search : Screen
    data object New : Screen
    data class LibSection(val tab: LibTab) : Screen
    data class AlbumDetail(val id: Long) : Screen
    data class ArtistDetail(val name: String) : Screen
    data class FolderDetail(val path: String) : Screen
    data class PlaylistDetail(val id: Long) : Screen
    data class MixDetail(val id: String) : Screen
    data class Smart(val kind: SmartKind) : Screen
    data object SettingsScreen : Screen
    data object Equalizer : Screen

    val isTab get() = this == Home || this == Library || this == Radio || this == Search
}

enum class SmartKind { FAVORITES, RECENT, MOST_PLAYED }

sealed interface RadioSection {
    data object Iran : RadioSection
    data class Country(val code: String) : RadioSection
    data class Genre(val tag: String) : RadioSection
    data class Query(val text: String) : RadioSection
}

@Immutable
data class RadioUi(
    val section: RadioSection = RadioSection.Iran,
    val loading: Boolean = false,
    val stations: List<Station> = emptyList(),
    val fromCache: Boolean = false,
    val failed: Boolean = false,
    val tags: List<Tag> = emptyList(),
)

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

    val favoriteIds: StateFlow<List<Long>> = dao.favoriteIds().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val favoriteSet: StateFlow<Set<Long>> = favoriteIds.map { it.toSet() }.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val stats: StateFlow<Map<Long, PlayStat>> = dao.stats()
        .map { list -> list.associate { it.songId to PlayStat(it.songId, it.playCount, it.lastPlayed) } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val playlists: StateFlow<List<PlaylistSummary>> = dao.playlists().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Mixes change with the library, history and the day.
    val mixes: StateFlow<List<Mix>> = combine(library, stats, favoriteSet) { lib, st, fav ->
        Mixes.build(lib.songs, st, fav, System.currentTimeMillis())
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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

    val favoriteStations: StateFlow<List<Station>> = dao.favoriteStations().map { l -> l.map { it.toStation() } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun playlistSongs(id: Long): Flow<List<Song>> = combine(library, dao.playlistSongIds(id)) { lib, ids -> ids.mapNotNull { lib.byId[it] } }
        .distinctUntilChanged()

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
    fun toggleFavorite(song: Song) = viewModelScope.launch {
        if (song.id in favoriteSet.value) dao.removeFavorite(song.id) else dao.addFavorite(FavoriteEntity(song.id, System.currentTimeMillis()))
    }

    fun toggleStation(station: Station) = viewModelScope.launch {
        if (favoriteStations.value.any { it.uuid == station.uuid }) dao.removeStation(station.uuid)
        else dao.addStation(StationEntity.of(station, System.currentTimeMillis()))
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

    // ---- radio ----
    private val _radio = MutableStateFlow(RadioUi())
    val radio: StateFlow<RadioUi> = _radio
    private var radioJob: Job? = null

    fun loadRadio(section: RadioSection = _radio.value.section, force: Boolean = false) {
        val cur = _radio.value
        if (!force && section == cur.section && cur.stations.isNotEmpty() && !cur.failed) return
        radioJob?.cancel()
        _radio.value = cur.copy(section = section, loading = true, failed = false)
        radioJob = viewModelScope.launch {
            val r = when (section) {
                RadioSection.Iran -> Nava.radio.iranAndPersian()
                is RadioSection.Country -> Nava.radio.stations(StationQuery(countryCode = section.code, limit = 80))
                is RadioSection.Genre -> Nava.radio.stations(StationQuery(tag = section.tag, limit = 80))
                is RadioSection.Query -> Nava.radio.stations(StationQuery(name = section.text, limit = 60))
            }
            _radio.value = when (r) {
                is RadioResult.Ok -> _radio.value.copy(loading = false, stations = r.data, fromCache = r.fromCache, failed = false)
                is RadioResult.Failed -> _radio.value.copy(loading = false, stations = emptyList(), failed = true, fromCache = false)
            }
        }
    }

    // Station search for the search screen (separate from the radio tab).
    private val _stationResults = MutableStateFlow<List<Station>>(emptyList())
    val stationResults: StateFlow<List<Station>> = _stationResults
    private var stationSearchJob: Job? = null

    fun searchStations(q: String) {
        stationSearchJob?.cancel()
        if (q.trim().length < 2) {
            _stationResults.value = emptyList()
            return
        }
        stationSearchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(450)
            val r = Nava.radio.stations(StationQuery(name = q, limit = 12))
            _stationResults.value = (r as? RadioResult.Ok)?.data.orEmpty()
        }
    }

    fun searchLibrary(q: String): LibraryGrouping.SearchResult {
        val lib = library.value
        return LibraryGrouping.search(q, lib.songs, lib.albums, lib.artists)
    }
}
