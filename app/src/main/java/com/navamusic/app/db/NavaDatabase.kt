package com.navamusic.app.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "position"],
    indices = [Index("playlistId")],
)
data class PlaylistSongEntity(
    val playlistId: Long,
    val position: Int,
    val songId: Long,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val songId: Long,
    val addedAt: Long,
)

@Entity(tableName = "play_stats", indices = [Index("lastPlayed")])
data class PlayStatEntity(
    @PrimaryKey val songId: Long,
    val playCount: Int,
    val lastPlayed: Long,
)

// Lyrics the user picked from a file for a song.
@Entity(tableName = "lyrics")
data class LyricsEntity(
    @PrimaryKey val songId: Long,
    val text: String,
)

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val count: Int,
    val firstSongId: Long?,
    val updatedAt: Long,
)

@Dao
interface MusicDao {
    // ---- playlists ----
    @Query(
        """SELECT p.id, p.name, p.updatedAt,
           (SELECT COUNT(*) FROM playlist_songs s WHERE s.playlistId = p.id) AS count,
           (SELECT s.songId FROM playlist_songs s WHERE s.playlistId = p.id ORDER BY s.position LIMIT 1) AS firstSongId
           FROM playlists p ORDER BY p.updatedAt DESC""",
    )
    fun playlists(): Flow<List<PlaylistSummary>>

    @Query("SELECT songId FROM playlist_songs WHERE playlistId = :id ORDER BY position")
    fun playlistSongIds(id: Long): Flow<List<Long>>

    @Query("SELECT songId FROM playlist_songs WHERE playlistId = :id ORDER BY position")
    suspend fun playlistSongIdsNow(id: Long): List<Long>

    @Insert
    suspend fun insertPlaylist(p: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name, updatedAt = :now WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String, now: Long)

    @Query("UPDATE playlists SET updatedAt = :now WHERE id = :id")
    suspend fun touchPlaylist(id: Long, now: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylistRow(id: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :id")
    suspend fun clearPlaylist(id: Long)

    @Insert
    suspend fun insertPlaylistSongs(rows: List<PlaylistSongEntity>)

    @Transaction
    suspend fun deletePlaylist(id: Long) {
        clearPlaylist(id)
        deletePlaylistRow(id)
    }

    // Writes the whole order again; playlists are small.
    @Transaction
    suspend fun setPlaylistSongs(id: Long, songIds: List<Long>, now: Long) {
        clearPlaylist(id)
        insertPlaylistSongs(songIds.mapIndexed { i, s -> PlaylistSongEntity(id, i, s) })
        touchPlaylist(id, now)
    }

    @Transaction
    suspend fun addToPlaylist(id: Long, songIds: List<Long>, now: Long) {
        val current = playlistSongIdsNow(id)
        setPlaylistSongs(id, current + songIds.filter { it !in current }, now)
    }

    // ---- favorites ----
    @Query("SELECT songId FROM favorites ORDER BY addedAt DESC")
    fun favoriteIds(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(f: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE songId = :songId")
    suspend fun removeFavorite(songId: Long)

    // ---- play stats ----
    @Query("SELECT * FROM play_stats")
    fun stats(): Flow<List<PlayStatEntity>>

    @Query("SELECT * FROM play_stats WHERE songId = :songId")
    suspend fun stat(songId: Long): PlayStatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putStat(s: PlayStatEntity)

    @Transaction
    suspend fun countPlay(songId: Long, now: Long) {
        val s = stat(songId)
        putStat(PlayStatEntity(songId, (s?.playCount ?: 0) + 1, now))
    }

    @Query("DELETE FROM play_stats")
    suspend fun clearStats()

    // ---- lyrics ----
    @Query("SELECT text FROM lyrics WHERE songId = :songId")
    suspend fun lyrics(songId: Long): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putLyrics(l: LyricsEntity)

    @Query("DELETE FROM lyrics WHERE songId = :songId")
    suspend fun removeLyrics(songId: Long)
}

@Database(
    entities = [PlaylistEntity::class, PlaylistSongEntity::class, FavoriteEntity::class, PlayStatEntity::class, LyricsEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class NavaDatabase : RoomDatabase() {
    abstract fun dao(): MusicDao

    companion object {
        fun create(context: Context): NavaDatabase =
            Room.databaseBuilder(context, NavaDatabase::class.java, "nava.db").addMigrations(DropStations).build()

        // 1.2.0 removed the radio and its saved stations.
        val DropStations = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS favorite_stations")
            }
        }
    }
}
