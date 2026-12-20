package io.couchwire.app.model

import io.couchwire.core.recommend.Recommender
import io.couchwire.app.data.LocalStore
import io.couchwire.app.data.WatchProgress
import io.couchwire.core.addons.AddonEngine
import io.couchwire.core.addons.AddonException
import io.couchwire.core.addons.AddonUrl
import io.couchwire.core.addons.InstalledAddon
import io.couchwire.core.model.Card
import io.couchwire.core.model.Home
import io.couchwire.core.model.MediaType
import io.couchwire.core.model.StreamOption
import io.couchwire.core.model.Row
import io.couchwire.core.model.SearchResults
import io.couchwire.core.model.Streams
import io.couchwire.core.model.Title
import io.couchwire.core.subs.Cue
import io.couchwire.core.subs.SubtitleReader
import io.couchwire.core.tv.PlayerState
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient

/**
 * What the screens ask for (home, a catalog, search, a title, streams, the library), answered on the device: the
 * person's add-ons through [AddonEngine], and their library and progress from [LocalStore]. Mirrors
 * ios/Couchwire/Model/ContentService.swift.
 */
class ContentService(private val store: LocalStore, private val http: OkHttpClient) {
    var engine = AddonEngine(http)
        private set
    private var installed: List<InstalledAddon>? = null
    private var installedFor: List<AddonUrl> = emptyList()
    private val lock = Mutex()

    /** Which quality Play picks ("auto" keeps the add-ons' order). */
    @Volatile var preferredQuality = "auto"

    /** The person's add-ons, their manifests loaded (again when the list changed). */
    suspend fun addons(): List<InstalledAddon> = lock.withLock {
        val urls = store.addonUrls()
        installed?.takeIf { urls == installedFor }?.let { return@withLock it }
        val loaded = engine.load(urls)
        installed = loaded
        installedFor = urls
        loaded
    }

    fun addonsChanged() {
        installed = null
    }

    /** Erase everything: a fresh engine (no manifests kept in memory). */
    fun forgetAll() {
        installed = null
        installedFor = emptyList()
        engine = AddonEngine(http)
    }

    // MARK: Browsing

    suspend fun home(): Home {
        val addons = addons()
        val rows = engine.homeRows(addons)
        // null: there are add-ons, and none of them answered.
        val unreachable = store.addonUrls().isNotEmpty() && addons.isEmpty()
        return Home(continueWatching = store.continueWatching(), rows = if (unreachable) null else rows)
    }

    suspend fun catalog(row: Row, skip: Int): List<Card> = engine.more(row, addons(), skip)

    suspend fun search(text: String): SearchResults = engine.search(text, addons())

    /** What the add-ons' catalogs show without a search, for a genre or all of them. */
    suspend fun browse(genre: String?): SearchResults = engine.browse(addons(), genre)

    suspend fun browsableGenres(): List<String> = engine.browsableGenres(addons())

    suspend fun title(type: MediaType, id: String): Title {
        val title = engine.title(type, id, addons()) ?: throw AddonException("None of your add-ons knows this title")
        val records = store.progress(title.id) + if (title.id == id) emptyList() else store.progress(id)
        val progress = records.associate { it.videoId to (it.fraction to it.finished) }
        return title.with(inLibrary = store.isInLibrary(title.id) || store.isInLibrary(id), progress = progress)
    }

    /** Every add-on catalog with "trending" in its name, first pages together. */
    suspend fun trending(): List<Card> = engine.catalogsNamed(addons(), Recommender::isTrending)

    /** A title's page as the add-ons describe it (no progress or library): null when none knows it. */
    suspend fun titleInfo(type: MediaType, id: String): Title? = engine.title(type, id, addons())

    suspend fun streams(type: MediaType, videoId: String): Streams {
        val (streams, best) = engine.streams(type, videoId, addons(), preferredQuality)
        return Streams(best = best?.url, streams = streams)
    }

    // MARK: Library

    suspend fun library(): List<Card> = store.library().map { it.card }
    suspend fun addToLibrary(card: Card) = store.addToLibrary(card)
    suspend fun removeFromLibrary(id: String) = store.removeFromLibrary(id)

    // MARK: Playing

    data class PlayParams(val params: JsonObject, val title: String, val label: String)

    /**
     * What the TV app needs to play a movie or an episode (the play message's params): the stream (the chosen one,
     * else the best), the title's details for its start screen, the subtitles with their addresses, and what the device
     * knows the video as.
     */
    suspend fun playParams(type: MediaType, videoId: String, chosen: StreamOption? = null): PlayParams = coroutineScope {
        val addons = addons()
        val parts = videoId.split(":")
        val isEpisode = type == MediaType.SERIES && parts.size >= 3
        val contentId = if (isEpisode) parts.dropLast(2).joinToString(":") else videoId
        val season = if (isEpisode) parts[parts.size - 2].toIntOrNull() else null
        val episode = if (isEpisode) parts[parts.size - 1].toIntOrNull() else null

        val titleTask = async { engine.title(type, contentId, addons) }
        val subtitlesTask = async { engine.subtitles(type, videoId, addons, forTv = true) }
        // A source picked in the list is used as it is: asking the add-ons again can give new addresses (many sign
        // theirs per request), and then the picked one wouldn't be found and the best one would play instead.
        val stream = chosen ?: engine.streams(type, videoId, addons, preferredQuality).second
        val url = stream?.url ?: throw AddonException("None of your add-ons has a stream the TV can play for this")
        val title = titleTask.await()
        val subtitles = subtitlesTask.await()
        val video = title?.videos?.firstOrNull { it.id == videoId }
        val name = title?.name ?: contentId
        val meta = buildJsonObject {
            put("show", name)
            season?.let { put("season", it) }
            episode?.let { put("episode", it) }
            video?.title?.let { put("episodeTitle", it) }
            (video?.overview ?: title?.description)?.let { put("description", it) }
            title?.background?.let { put("backdrop", it) }
            title?.logo?.let { put("logo", it) }
            title?.year?.let { put("year", it) }
            title?.runtime?.let { put("runtime", it) }
            title?.country?.let { put("country", it) }
        }
        val params = buildJsonObject {
            put("url", url)
            put("title", name)
            put("label", stream?.label ?: "")
            put("meta", meta)
            put("subtitles", JsonArray(subtitles.map { sub ->
                buildJsonObject { put("lang", sub.lang); put("url", sub.url); put("sdh", sub.sdh); put("addon", sub.addon) }
            }))
            put("session", buildJsonObject { put("type", type.raw); put("contentId", contentId); put("videoId", videoId) })
            (title?.poster ?: title?.background)?.let { put("poster", it) }
        }
        PlayParams(params, name, stream?.label ?: "")
    }

    /** Where the TV got to, kept for Continue watching and the title page; a finished episode looks up the next one. */
    suspend fun saveProgress(state: PlayerState) {
        val ref = state.ref ?: return
        val type = ref.type ?: if (state.season != null) "series" else "movie"
        // Each person watching keeps their own place; the next episode is looked up once for all of them.
        var next: WatchProgress? = null
        val records = store.who.map { profile ->
            val existing = store.progressFor(ref.videoId, profile)
            var record = (existing ?: WatchProgress(videoId = ref.videoId, contentId = ref.contentId, type = type, profileId = profile)).copy(
                position = state.position,
                duration = state.duration,
                updatedAt = System.currentTimeMillis(),
                season = state.season,
                episode = state.episode,
                episodeTitle = state.episodeTitle,
                name = state.name,
                poster = state.poster ?: existing?.poster,
                background = state.backdrop ?: existing?.background,
            )
            if (record.finished && type == "series" && record.nextVideoId == null) {
                val found = next ?: findNext(record).also { next = it }
                record = record.copy(
                    nextVideoId = found.nextVideoId, nextSeason = found.nextSeason,
                    nextEpisode = found.nextEpisode, nextTitle = found.nextTitle,
                )
            }
            record
        }
        store.saveProgress(records)
    }

    private suspend fun findNext(record: WatchProgress): WatchProgress {
        val title = runCatching { engine.title(MediaType.SERIES, record.contentId, addons()) }.getOrNull() ?: return record
        val index = title.videos.indexOfFirst { it.id == record.videoId }
        if (index < 0) return record
        val next = title.videos.drop(index + 1).firstOrNull { it.season > 0 && it.hasAired } ?: return record
        return record.copy(nextVideoId = next.id, nextSeason = next.season, nextEpisode = next.episode, nextTitle = next.title)
    }

    /** For the TV's own subtitle request: the file's lines. */
    suspend fun cues(url: String): List<Cue> = runCatching { SubtitleReader.cues(url, http) }.getOrDefault(emptyList())
}
