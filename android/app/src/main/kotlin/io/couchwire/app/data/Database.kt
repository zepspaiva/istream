package io.couchwire.app.data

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
import androidx.room.Upsert
import io.couchwire.core.model.Card
import io.couchwire.core.model.MediaType

// What this person keeps on the device: their add-ons, their library and where they got to. The same three kinds of
// record as the iPhone's SwiftData store (ios/Couchwire/Model/Store.swift), so the backup file is the same.

@Entity(tableName = "saved_addon")
data class SavedAddon(
    @PrimaryKey val url: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "library_item")
data class LibraryItem(
    @PrimaryKey val contentId: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val year: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
) {
    val card: Card
        get() = Card(id = contentId, type = MediaType.of(type), name = name, poster = poster, background = background, year = year)

    companion object {
        fun of(card: Card) = LibraryItem(
            contentId = card.id, type = card.type.raw, name = card.name, poster = card.poster,
            background = card.background, year = card.year,
        )
    }
}

/** Where a movie or an episode got to (seconds), with what Continue watching shows about it. */
@Entity(tableName = "watch_progress", indices = [Index("contentId"), Index("updatedAt")])
data class WatchProgress(
    @PrimaryKey val videoId: String,
    val contentId: String,
    val type: String,
    val season: Int? = null,
    val episode: Int? = null,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val updatedAt: Long = System.currentTimeMillis(),
    val name: String = "",
    val poster: String? = null,
    val background: String? = null,
    val episodeTitle: String? = null,
    /** For a finished episode: the next one (found once, from the show's details). */
    val nextVideoId: String? = null,
    val nextSeason: Int? = null,
    val nextEpisode: Int? = null,
    val nextTitle: String? = null,
) {
    val fraction: Double get() = if (duration > 0) minOf(1.0, position / duration) else 0.0
    val finished: Boolean get() = fraction > 0.92
}

@Dao
interface StoreDao {
    @Query("SELECT * FROM saved_addon ORDER BY position")
    suspend fun addons(): List<SavedAddon>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAddons(addons: List<SavedAddon>)

    @Query("DELETE FROM saved_addon WHERE url = :url")
    suspend fun deleteAddon(url: String)

    @Upsert
    suspend fun upsertAddons(addons: List<SavedAddon>)

    @Query("SELECT * FROM library_item ORDER BY addedAt DESC")
    suspend fun library(): List<LibraryItem>

    @Query("SELECT EXISTS(SELECT 1 FROM library_item WHERE contentId = :id)")
    suspend fun isInLibrary(id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLibrary(items: List<LibraryItem>)

    @Query("DELETE FROM library_item WHERE contentId = :id")
    suspend fun deleteLibrary(id: String)

    @Query("SELECT * FROM watch_progress WHERE contentId = :contentId")
    suspend fun progress(contentId: String): List<WatchProgress>

    @Query("SELECT * FROM watch_progress WHERE videoId = :videoId")
    suspend fun progressFor(videoId: String): WatchProgress?

    @Query("SELECT * FROM watch_progress ORDER BY updatedAt DESC")
    suspend fun allProgress(): List<WatchProgress>

    @Upsert
    suspend fun upsertProgress(records: List<WatchProgress>)

    @Query("DELETE FROM saved_addon")
    suspend fun deleteAllAddons()

    @Query("DELETE FROM library_item")
    suspend fun deleteAllLibrary()

    @Query("DELETE FROM watch_progress")
    suspend fun deleteAllProgress()
}

@Database(entities = [SavedAddon::class, LibraryItem::class, WatchProgress::class], version = 1, exportSchema = false)
abstract class CouchwireDatabase : RoomDatabase() {
    abstract fun store(): StoreDao

    companion object {
        fun open(context: Context): CouchwireDatabase =
            Room.databaseBuilder(context.applicationContext, CouchwireDatabase::class.java, "couchwire.db").build()
    }
}
