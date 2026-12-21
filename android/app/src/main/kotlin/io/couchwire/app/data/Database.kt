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

/** A title in one profile's library ("" = from before profiles, until the first profile takes it). */
@Entity(tableName = "library_item", primaryKeys = ["profileId", "contentId"])
data class LibraryItem(
    val contentId: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val year: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val profileId: String = "",
) {
    val card: Card
        get() = Card(id = contentId, type = MediaType.of(type), name = name, poster = poster, background = background, year = year)

    companion object {
        fun of(card: Card, profileId: String) = LibraryItem(
            contentId = card.id, type = card.type.raw, name = card.name, poster = card.poster,
            background = card.background, year = card.year, profileId = profileId,
        )
    }
}

/** Where a movie or an episode got to (seconds), with what Continue watching shows about it. */
/** One profile's place in one video ("" = from before profiles). */
@Entity(
    tableName = "watch_progress",
    primaryKeys = ["profileId", "videoId"],
    indices = [Index("contentId"), Index("updatedAt")],
)
data class WatchProgress(
    val videoId: String,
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
    val profileId: String = "",
) {
    val fraction: Double get() = if (duration > 0) minOf(1.0, position / duration) else 0.0
    val finished: Boolean get() = fraction > 0.92
}

/** A title one profile took off Continue watching at [hiddenAt]; watching it again later brings it back. */
@Entity(tableName = "continue_hidden", primaryKeys = ["profileId", "contentId"])
data class ContinueHidden(val profileId: String, val contentId: String, val hiddenAt: Long)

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

    @Query("SELECT * FROM library_item WHERE profileId IN (:profiles) ORDER BY addedAt DESC")
    suspend fun library(profiles: List<String>): List<LibraryItem>

    @Query("SELECT * FROM library_item")
    suspend fun allLibrary(): List<LibraryItem>

    @Query("SELECT EXISTS(SELECT 1 FROM library_item WHERE contentId = :id AND profileId IN (:profiles))")
    suspend fun isInLibrary(id: String, profiles: List<String>): Boolean

    /** Whose library has a title, under any of its ids. */
    @Query("SELECT DISTINCT profileId FROM library_item WHERE contentId IN (:ids)")
    suspend fun savers(ids: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLibrary(items: List<LibraryItem>)

    @Query("DELETE FROM library_item WHERE contentId = :id AND profileId IN (:profiles)")
    suspend fun deleteLibrary(id: String, profiles: List<String>)

    @Query("SELECT * FROM watch_progress WHERE contentId = :contentId AND profileId IN (:profiles)")
    suspend fun progress(contentId: String, profiles: List<String>): List<WatchProgress>

    @Query("SELECT * FROM watch_progress WHERE videoId = :videoId AND profileId = :profileId")
    suspend fun progressFor(videoId: String, profileId: String): WatchProgress?

    @Query("SELECT * FROM watch_progress WHERE profileId IN (:profiles) ORDER BY updatedAt DESC")
    suspend fun progressOf(profiles: List<String>): List<WatchProgress>

    @Query("SELECT * FROM watch_progress ORDER BY updatedAt DESC")
    suspend fun allProgress(): List<WatchProgress>

    @Query("DELETE FROM watch_progress WHERE videoId = :videoId AND profileId = :profileId")
    suspend fun deleteProgress(videoId: String, profileId: String)

    @Upsert
    suspend fun upsertProgress(records: List<WatchProgress>)

    @Query("SELECT * FROM continue_hidden WHERE profileId IN (:profiles)")
    suspend fun hidden(profiles: List<String>): List<ContinueHidden>

    @Upsert
    suspend fun hide(records: List<ContinueHidden>)

    @Query("DELETE FROM continue_hidden WHERE contentId = :contentId AND profileId = :profileId")
    suspend fun unhide(contentId: String, profileId: String)

    @Query("UPDATE OR IGNORE continue_hidden SET profileId = :profileId WHERE profileId = ''")
    suspend fun claimHidden(profileId: String)

    @Query("DELETE FROM continue_hidden WHERE profileId = :profileId")
    suspend fun deleteHiddenOf(profileId: String)

    @Query("DELETE FROM continue_hidden")
    suspend fun deleteAllHidden()

    /** The first profile takes what was kept before there were profiles. */
    @Query("UPDATE OR IGNORE library_item SET profileId = :profileId WHERE profileId = ''")
    suspend fun claimLibrary(profileId: String)

    @Query("UPDATE OR IGNORE watch_progress SET profileId = :profileId WHERE profileId = ''")
    suspend fun claimProgress(profileId: String)

    @Query("DELETE FROM library_item WHERE profileId = :profileId")
    suspend fun deleteLibraryOf(profileId: String)

    @Query("DELETE FROM watch_progress WHERE profileId = :profileId")
    suspend fun deleteProgressOf(profileId: String)

    @Query("DELETE FROM saved_addon")
    suspend fun deleteAllAddons()

    @Query("DELETE FROM library_item")
    suspend fun deleteAllLibrary()

    @Query("DELETE FROM watch_progress")
    suspend fun deleteAllProgress()
}

@Database(
    entities = [SavedAddon::class, LibraryItem::class, WatchProgress::class, ContinueHidden::class, Profile::class, Rating::class],
    version = 3,
    exportSchema = false,
)
abstract class CouchwireDatabase : RoomDatabase() {
    abstract fun store(): StoreDao
    abstract fun taste(): TasteDao

    companion object {
        fun open(context: Context): CouchwireDatabase =
            Room.databaseBuilder(context.applicationContext, CouchwireDatabase::class.java, "couchwire.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
