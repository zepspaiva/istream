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

    /**
     * Whose library and places the app shows and saves: the profiles watching (several at once: their libraries
     * together, each one's own place saved), or "" before there are profiles. Set by AppModel.
     */
    @Volatile var who: List<String> = listOf("")
        private set

    fun setWho(profiles: List<String>) {
        val next = profiles.ifEmpty { listOf("") }
        if (next == who) return
        who = next
        _libraryVersion.value++
        _progressVersion.value++
    }

    /** The first profile takes what was kept before there were profiles. */
    suspend fun claimForFirstProfile(profileId: String) {
        dao.claimLibrary(profileId)
        dao.claimProgress(profileId)
        dao.claimHidden(profileId)
        _libraryVersion.value++
        _progressVersion.value++
    }

    suspend fun deleteProfileData(profileId: String) {
        dao.deleteLibraryOf(profileId)
        dao.deleteProgressOf(profileId)
        dao.deleteHiddenOf(profileId)
        _libraryVersion.value++
        _progressVersion.value++
    }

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

    /** The libraries of everyone watching, together: each title once, newest first. */
    suspend fun library(): List<LibraryItem> = dao.library(who).distinctBy { it.contentId }
    suspend fun isInLibrary(id: String) = dao.isInLibrary(id, who)

    /** The profiles that saved a title, under any of its [ids]. */
    suspend fun savers(ids: List<String>): Set<String> = dao.savers(ids).toSet()

    /** Added for [profiles]: everyone watching, unless some were chosen. */
    suspend fun addToLibrary(card: Card, profiles: List<String> = who) {
        dao.insertLibrary(profiles.map { LibraryItem.of(card, it) })
        _libraryVersion.value++
    }

    /** Removed for [profiles], under any of the title's [ids]. */
    suspend fun removeFromLibrary(ids: List<String>, profiles: List<String> = who) {
        ids.distinct().forEach { dao.deleteLibrary(it, profiles) }
        _libraryVersion.value++
    }

    // MARK: Progress

    /** A title's places for the people watching: the latest per video when several watched it. */
    suspend fun progress(contentId: String): List<WatchProgress> =
        dao.progress(contentId, who).sortedByDescending { it.updatedAt }.distinctBy { it.videoId }

    suspend fun progressFor(videoId: String, profileId: String) = dao.progressFor(videoId, profileId)
    private val _progressVersion = MutableStateFlow(0)
    /** Goes up whenever a place is saved: Continue watching and title pages reload. */
    val progressVersion: StateFlow<Int> = _progressVersion.asStateFlow()

    /** Puts one profile's place in a video back to [before]; null: they had none. */
    suspend fun restoreProgress(videoId: String, profileId: String, before: WatchProgress?) {
        if (before != null) dao.upsertProgress(listOf(before)) else dao.deleteProgress(videoId, profileId)
        _progressVersion.value++
    }

    suspend fun saveProgress(records: List<WatchProgress>) {
        dao.upsertProgress(records)
        _progressVersion.value++
    }

    /**
     * Continue watching: the latest video per title, newest first. An unfinished one resumes; a finished episode moves
     * on to the next (once it's known); a finished movie drops out, and so does a title taken off until it's watched again.
     */
    suspend fun continueWatching(limit: Int = 20, profiles: List<String> = who): List<Resume> {
        val seen = mutableSetOf<String>()
        val out = mutableListOf<Resume>()
        val hidden = dao.hidden(profiles).associate { (it.profileId to it.contentId) to it.hiddenAt }
        for (record in dao.progressOf(profiles)) {
            if (record.updatedAt <= (hidden[record.profileId to record.contentId] ?: 0L)) continue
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

    /** Takes a title off Continue watching for [profiles]. Their place in it stays, for its page. */
    suspend fun hideFromContinue(contentId: String, profiles: List<String> = who) {
        val now = System.currentTimeMillis()
        dao.hide(profiles.map { ContinueHidden(it, contentId, now) })
        _progressVersion.value++
    }

    /** Which of [profiles] have a title in their Continue watching. */
    suspend fun continuing(contentId: String, profiles: List<String>): Set<String> =
        profiles.filter { p -> continueWatching(Int.MAX_VALUE, listOf(p)).any { it.id == contentId } }.toSet()

    /**
     * Puts a title in one profile's Continue watching: their own place when they have one to carry on from, else the
     * places of [from], who watched it with them.
     */
    suspend fun addToContinue(contentId: String, profileId: String, from: List<String>) {
        dao.unhide(contentId, profileId)
        if (profileId !in continuing(contentId, listOf(profileId))) {
            val own = dao.progress(contentId, listOf(profileId)).associateBy { it.videoId }
            val theirs = dao.progress(contentId, from).sortedByDescending { it.updatedAt }.distinctBy { it.videoId }
            // Their latest counts as watched just now, so it's the one Continue shows; the others only fill the gaps.
            dao.upsertProgress(
                theirs.filterIndexed { i, it -> i == 0 || it.updatedAt > (own[it.videoId]?.updatedAt ?: 0L) }
                    .mapIndexed { i, it -> it.copy(profileId = profileId, updatedAt = if (i == 0) System.currentTimeMillis() else it.updatedAt) },
            )
        }
        _progressVersion.value++
    }

    // MARK: Backup

    /** Everything kept here, as the backup file the iPhone app also reads. */
    suspend fun makeBackup(): CouchwireBackup = CouchwireBackup(
        addons = addonUrls().map { it.manifest },
        library = dao.allLibrary().distinctBy { it.contentId }.map {
            LibraryEntry(it.contentId, it.type, it.name, it.poster, it.background, it.year, Instant.ofEpochMilli(it.addedAt))
        },
        progress = dao.allProgress().distinctBy { it.videoId }.map {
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
            libraryIds = library().map { it.contentId }.toSet(),
            progressUpdatedAt = dao.progressOf(who).associate { it.videoId to Instant.ofEpochMilli(it.updatedAt) },
            parseAddon = { AddonUrl.parse(it)?.base },
        )
        addAddons(plan.newAddons.mapNotNull(AddonUrl::parse))
        // Into the libraries and places of whoever is watching.
        dao.insertLibrary(who.flatMap { profile ->
            plan.newLibrary.map {
                LibraryItem(it.contentId, it.type, it.name, it.poster, it.background, it.year, it.addedAt.toEpochMilli(), profile)
            }
        })
        dao.upsertProgress(who.flatMap { profile -> plan.progress.map { it to profile } }.map { (it, profile) ->
            WatchProgress(
                videoId = it.videoId, contentId = it.contentId, type = it.type, season = it.season, episode = it.episode,
                position = it.position, duration = it.duration, updatedAt = it.updatedAt.toEpochMilli(), name = it.name,
                poster = it.poster, background = it.background, episodeTitle = it.episodeTitle,
                nextVideoId = it.nextVideoId, nextSeason = it.nextSeason, nextEpisode = it.nextEpisode, nextTitle = it.nextTitle,
                profileId = profile,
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
        dao.deleteAllHidden()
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
