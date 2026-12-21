package io.couchwire.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Query
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// Who watches here and what each of them thought: the profiles and their ratings (stars on a title, or a swipe on
// the deck). Library and Continue watching stay shared; taste is per profile. Nothing here leaves the tablet.

@Entity(tableName = "profile")
data class Profile(
    @androidx.room.PrimaryKey val id: String,
    val name: String,
    /** ARGB. */
    val color: Long,
    val position: Int,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * One profile's view of one title (a movie, or a series as a whole). `stars` 1 to 5; 0 = "haven't seen" on the deck
 * (asked, not rated, so it isn't asked again).
 */
@Entity(tableName = "rating", primaryKeys = ["profileId", "contentId"], indices = [Index("contentId")])
data class Rating(
    val profileId: String,
    val contentId: String,
    val type: String,
    val stars: Int,
    /** stars (on the title's page or after watching) or swipe (the deck). */
    val source: String,
    val name: String = "",
    val poster: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Dao
interface TasteDao {
    @Query("SELECT * FROM profile ORDER BY position, createdAt")
    suspend fun profiles(): List<Profile>

    @Upsert
    suspend fun upsertProfiles(profiles: List<Profile>)

    @Query("DELETE FROM profile WHERE id = :id")
    suspend fun deleteProfile(id: String)

    @Query("DELETE FROM rating WHERE profileId = :id")
    suspend fun deleteRatingsOf(id: String)

    @Query("SELECT * FROM rating WHERE contentId = :contentId")
    suspend fun ratingsFor(contentId: String): List<Rating>

    @Query("SELECT * FROM rating WHERE profileId = :profileId ORDER BY updatedAt DESC")
    suspend fun ratingsOf(profileId: String): List<Rating>

    @Query("SELECT * FROM rating")
    suspend fun allRatings(): List<Rating>

    @Upsert
    suspend fun upsertRatings(ratings: List<Rating>)

    @Query("DELETE FROM rating WHERE profileId = :profileId AND contentId = :contentId")
    suspend fun deleteRating(profileId: String, contentId: String)

    @Query("DELETE FROM profile")
    suspend fun deleteAllProfiles()

    @Query("DELETE FROM rating")
    suspend fun deleteAllRatings()
}

/**
 * Version 1 to 2: profiles and ratings added; the library and progress become per profile. What was there is kept, with
 * no profile (""), until the first profile is made and takes it.
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `library_item_new` (`contentId` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                "`name` TEXT NOT NULL, `poster` TEXT, `background` TEXT, `year` TEXT, `addedAt` INTEGER NOT NULL, " +
                "`profileId` TEXT NOT NULL, PRIMARY KEY(`profileId`, `contentId`))",
        )
        db.execSQL(
            "INSERT INTO `library_item_new` (contentId, type, name, poster, background, year, addedAt, profileId) " +
                "SELECT contentId, type, name, poster, background, year, addedAt, '' FROM `library_item`",
        )
        db.execSQL("DROP TABLE `library_item`")
        db.execSQL("ALTER TABLE `library_item_new` RENAME TO `library_item`")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `watch_progress_new` (`videoId` TEXT NOT NULL, `contentId` TEXT NOT NULL, " +
                "`type` TEXT NOT NULL, `season` INTEGER, `episode` INTEGER, `position` REAL NOT NULL, " +
                "`duration` REAL NOT NULL, `updatedAt` INTEGER NOT NULL, `name` TEXT NOT NULL, `poster` TEXT, " +
                "`background` TEXT, `episodeTitle` TEXT, `nextVideoId` TEXT, `nextSeason` INTEGER, `nextEpisode` INTEGER, " +
                "`nextTitle` TEXT, `profileId` TEXT NOT NULL, PRIMARY KEY(`profileId`, `videoId`))",
        )
        db.execSQL(
            "INSERT INTO `watch_progress_new` (videoId, contentId, type, season, episode, position, duration, updatedAt, " +
                "name, poster, background, episodeTitle, nextVideoId, nextSeason, nextEpisode, nextTitle, profileId) " +
                "SELECT videoId, contentId, type, season, episode, position, duration, updatedAt, name, poster, background, " +
                "episodeTitle, nextVideoId, nextSeason, nextEpisode, nextTitle, '' FROM `watch_progress`",
        )
        db.execSQL("DROP TABLE `watch_progress`")
        db.execSQL("ALTER TABLE `watch_progress_new` RENAME TO `watch_progress`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_watch_progress_contentId` ON `watch_progress` (`contentId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_watch_progress_updatedAt` ON `watch_progress` (`updatedAt`)")

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `profile` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `color` INTEGER NOT NULL, " +
                "`position` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `rating` (`profileId` TEXT NOT NULL, `contentId` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                "`stars` INTEGER NOT NULL, `source` TEXT NOT NULL, `name` TEXT NOT NULL, `poster` TEXT, " +
                "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`profileId`, `contentId`))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_rating_contentId` ON `rating` (`contentId`)")
    }
}

/** Titles taken off Continue watching. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `continue_hidden` (`profileId` TEXT NOT NULL, `contentId` TEXT NOT NULL, " +
                "`hiddenAt` INTEGER NOT NULL, PRIMARY KEY(`profileId`, `contentId`))",
        )
    }
}
