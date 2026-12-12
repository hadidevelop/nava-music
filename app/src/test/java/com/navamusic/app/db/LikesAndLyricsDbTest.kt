package com.navamusic.app.db

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import org.robolectric.RuntimeEnvironment
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// 1.5.2: catalog songs can be liked and given lyrics. An app updated from
// 1.5.1 (database version 2) keeps what it had, and what is saved now is
// still there after the app is closed and opened again.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LikesAndLyricsDbTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private fun open(name: String) = Room.databaseBuilder(context, NavaDatabase::class.java, name)
        .addMigrations(*NavaDatabase.MIGRATIONS).allowMainThreadQueries().build()

    // The 1.5.1 tables, as Room made them.
    private fun makeVersion2(name: String) {
        val f = context.getDatabasePath(name)
        f.parentFile?.mkdirs()
        f.delete()
        val db = SQLiteDatabase.openOrCreateDatabase(f, null)
        db.execSQL("CREATE TABLE IF NOT EXISTS `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `playlist_songs` (`playlistId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `songId` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `position`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_playlist_songs_playlistId` ON `playlist_songs` (`playlistId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `favorites` (`songId` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`songId`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `play_stats` (`songId` INTEGER NOT NULL, `playCount` INTEGER NOT NULL, `lastPlayed` INTEGER NOT NULL, PRIMARY KEY(`songId`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_play_stats_lastPlayed` ON `play_stats` (`lastPlayed`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `lyrics` (`songId` INTEGER NOT NULL, `text` TEXT NOT NULL, PRIMARY KEY(`songId`))")
        db.execSQL("INSERT INTO favorites VALUES (77, 1000)")
        db.execSQL("INSERT INTO lyrics VALUES (77, '[00:01.00]hi')")
        db.version = 2
        db.close()
    }

    @Test fun updateFrom151KeepsLikesAndAddsCatalogOnes() = runBlocking {
        val name = "migrate-test.db"
        makeVersion2(name)
        val db = open(name)
        val dao = db.dao()
        assertEquals(listOf(77L), dao.favoriteIds().first())
        assertEquals("[00:01.00]hi", dao.lyrics(77))
        dao.addCatalogLike(CatalogLikeEntity("morteza-baz-mano-kashti", 2000, "Baz Mano Kashti", "Morteza", "Gol Agha", "https://h/c.jpg", "https://h/a.m4a", 291))
        dao.putCatalogLyrics(CatalogLyricsEntity("morteza-baz-mano-kashti", "باز منو کشتی", 3000))
        db.close()

        // Closed and opened again (an app restart).
        val again = open(name)
        val d2 = again.dao()
        assertEquals(listOf("morteza-baz-mano-kashti"), d2.catalogLikes().first().map { it.catalogId })
        assertEquals("باز منو کشتی", d2.catalogLyrics("morteza-baz-mano-kashti"))
        assertEquals(listOf(77L), d2.favoriteIds().first())
        d2.removeCatalogLike("morteza-baz-mano-kashti")
        d2.removeCatalogLyrics("morteza-baz-mano-kashti")
        assertEquals(emptyList<String>(), d2.catalogLikeIdsNow())
        assertNull(d2.catalogLyrics("morteza-baz-mano-kashti"))
        again.close()
    }
}
