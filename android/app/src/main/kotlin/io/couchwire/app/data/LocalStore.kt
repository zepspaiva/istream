package io.couchwire.app.data

import io.couchwire.core.addons.AddonUrl
import io.couchwire.core.model.Card
import io.couchwire.core.model.MediaType
import io.couchwire.core.model.Resume
import io.couchwire.core.backup.CouchwireBackup
import io.couchwire.core.backup.LibraryEntry
import io.couchwire.core.backup.ProgressEntry
import io.couchwire.core.backup.planRestore
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The add-ons, library and progress on this device. Mirrors LocalStore in ios/Couchwire/Model/Store.swift. */
class LocalStore(private val db: CouchwireDatabase) {
    private val dao get() = db.store()

    /** Bumped on every change to the library, so screens showing it reload. */
    private val _libraryVersion = MutableStateFlow(0)
    val libraryVersion: StateFlow<Int> = _libraryVersion.asStateFlow()

    // MARK: Add-ons

    suspend fun addonUrls(): List<AddonUrl> = dao.addons().mapNotNull { AddonUrl.parse(it.url) }

    /** Adds the ones not there yet, at the end, in this order. */
    suspend fun addAddons(urls: List<AddonUrl>) {
        val known = addonUrls().map { it.base }.toMutableSet()
        var position = known.size
        dao.insertAddons(urls.filter { known.add(it.base) }.map { SavedAddon(it.base, position++) })
    }

    suspend fun removeAddon(url: AddonUrl) = dao.deleteAddon(url.base)

    suspend fun moveAddons(order: List<AddonUrl>) {
        val saved = dao.addons()
        dao.upsertAddons(saved.map { item ->
            val index = order.indexOfFirst { it.base == item.url }
            item.copy(position = if (index >= 0) index else order.size)
        })
    }

    // MARK: Library

    suspend fun library(): List<LibraryItem> = dao.library()
    suspend fun isInLibrary(id: String) = dao.isInLibrary(id)

    suspend fun addToLibrary(card: Card) {
        dao.insertLibrary(listOf(LibraryItem.of(card)))
        _libraryVersion.value++
    }

    suspend fun removeFromLibrary(id: String) {
        dao.deleteLibrary(id)
        _libraryVersion.value++
    }

    // MARK: Progress

    suspend fun progress(contentId: String) = dao.progress(contentId)
    suspend fun progressFor(videoId: String) = dao.progressFor(videoId)
    private val _progressVersion = MutableStateFlow(0)
    /** Goes up whenever a place is saved: Continue watching and title pages reload. */
    val progressVersion: StateFlow<Int> = _progressVersion.asStateFlow()

    suspend fun saveProgress(record: WatchProgress) {
        dao.upsertProgress(listOf(record))
        _progressVersion.value++
    }

    /**
     * Continue watching: the latest video per title, newest first. An unfinished one resumes; a finished episode moves
     * on to the next (once it's known); a finished movie drops out.
     */
    suspend fun continueWatching(limit: Int = 20): List<Resume> {
        val seen = mutableSetOf<String>()
        val out = mutableListOf<Resume>()
        for (record in dao.allProgress()) {
            if (record.duration <= 60 || !seen.add(record.contentId)) continue
            val type = MediaType.of(record.type)
            if (!record.finished) {
                if (record.fraction <= 0.02) continue
                out += Resume(
                    id = record.contentId, type = type, name = record.name, poster = record.poster,
                    background = record.background, logo = null, videoId = record.videoId, season = record.season,
                    episode = record.episode, episodeTitle = record.episodeTitle, progress = record.fraction,
                    remainingMs = maxOf(0.0, record.duration - record.position) * 1000,
                )
            } else if (record.nextVideoId != null) {
                out += Resume(
                    id = record.contentId, type = type, name = record.name, poster = record.poster,
                    background = record.background, logo = null, videoId = record.nextVideoId, season = record.nextSeason,
                    episode = record.nextEpisode, episodeTitle = record.nextTitle, progress = 0.0, remainingMs = 0.0,
                )
            }
            if (out.size >= limit) break
        }
        return out
    }

    // MARK: Backup

    /** Everything kept here, as the backup file the iPhone app also reads. */
    suspend fun makeBackup(): CouchwireBackup = CouchwireBackup(
        addons = addonUrls().map { it.manifest },
        library = dao.library().map {
            LibraryEntry(it.contentId, it.type, it.name, it.poster, it.background, it.year, Instant.ofEpochMilli(it.addedAt))
        },
        progress = dao.allProgress().map {
            ProgressEntry(
                contentId = it.contentId, type = it.type, videoId = it.videoId, season = it.season, episode = it.episode,
                position = it.position, duration = it.duration, updatedAt = Instant.ofEpochMilli(it.updatedAt),
                name = it.name, poster = it.poster, background = it.background, episodeTitle = it.episodeTitle,
                nextVideoId = it.nextVideoId, nextSeason = it.nextSeason, nextEpisode = it.nextEpisode, nextTitle = it.nextTitle,
            )
        },
    )

    /** Merges a backup in (the rules are in planRestore): nothing here is removed. Says what it brought in. */
    suspend fun restore(backup: CouchwireBackup): String {
        val plan = planRestore(
            backup,
            addonBases = addonUrls().map { it.base },
            libraryIds = dao.library().map { it.contentId }.toSet(),
            progressUpdatedAt = dao.allProgress().associate { it.videoId to Instant.ofEpochMilli(it.updatedAt) },
            parseAddon = { AddonUrl.parse(it)?.base },
        )
        addAddons(plan.newAddons.mapNotNull(AddonUrl::parse))
        dao.insertLibrary(plan.newLibrary.map {
            LibraryItem(it.contentId, it.type, it.name, it.poster, it.background, it.year, it.addedAt.toEpochMilli())
        })
        dao.upsertProgress(plan.progress.map {
            WatchProgress(
                videoId = it.videoId, contentId = it.contentId, type = it.type, season = it.season, episode = it.episode,
                position = it.position, duration = it.duration, updatedAt = it.updatedAt.toEpochMilli(), name = it.name,
                poster = it.poster, background = it.background, episodeTitle = it.episodeTitle,
                nextVideoId = it.nextVideoId, nextSeason = it.nextSeason, nextEpisode = it.nextEpisode, nextTitle = it.nextTitle,
            )
        })
        _libraryVersion.value++
        _progressVersion.value++
        return restoreSummary(plan.newAddons.size, plan.newLibrary.size, plan.progress.size)
    }

    // MARK: Erasing

    suspend fun eraseAll() {
        dao.deleteAllAddons()
        dao.deleteAllLibrary()
        dao.deleteAllProgress()
        _libraryVersion.value++
        _progressVersion.value++
    }
}

/** "Restored 2 add-ons, 5 titles and 12 watch positions." */
private fun restoreSummary(addons: Int, library: Int, progress: Int): String {
    if (addons + library + progress == 0) return "Nothing new: you already had everything in that backup."
    fun count(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
    val parts = listOfNotNull(
        count(addons, "add-on", "add-ons").takeIf { addons > 0 },
        count(library, "library title", "library titles").takeIf { library > 0 },
        count(progress, "watch position", "watch positions").takeIf { progress > 0 },
    )
    val joined = if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " and " + parts.last()
    return "Restored $joined."
}
