package io.couchwire.app.model

import android.util.Log
import io.couchwire.app.data.Settings
import io.couchwire.app.data.TasteStore
import io.couchwire.core.model.Card
import io.couchwire.core.model.MediaType
import io.couchwire.core.recommend.Recommender
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** What's kept on disk about a title: its cast, directors and writers, and its genres. */
@Serializable
data class TitleFacts(val people: List<String> = emptyList(), val genres: List<String> = emptyList())

/**
 * The For you tab: the add-ons' trending titles ranked for the people watching (see [Recommender]), less what they
 * rated or dismissed. The trending lists are kept for a few hours; each title's people and genres are kept on disk,
 * since they don't change.
 */
class Recommendations(
    private val scope: CoroutineScope,
    private val content: ContentService,
    private val taste: TasteStore,
    private val settings: Settings,
    cacheDir: File,
) {
    private val _picks = MutableStateFlow<List<Recommender.Pick>?>(null)
    /** Best first; null until the first load. */
    val picks: StateFlow<List<Recommender.Pick>?> = _picks.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    private var profiles: List<String> = listOf("")
    private var trending: List<Card>? = null
    private var trendingAt = 0L
    private var job: Job? = null

    private val peopleFile = File(cacheDir, "title-facts.json")
    private var people: MutableMap<String, TitleFacts>? = null
    /** About texts found on title pages, for cards whose catalog had none (this run only). */
    private val abouts = mutableMapOf<String, String>()

    /** Ranks again for [forProfiles] (the people watching; [""] before any profile exists). */
    fun refresh(forProfiles: List<String>, reload: Boolean = false) {
        profiles = forProfiles.ifEmpty { listOf("") }
        job?.cancel()
        job = scope.launch {
            _loading.value = true
            try {
                rank(reload)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "For you: ${e.message}")
            } finally {
                _loading.value = false
            }
        }
    }

    /** Takes a title off For you for everyone watching. */
    fun dismiss(contentId: String) {
        _picks.value = _picks.value?.filterNot { it.card.id == contentId }
        val keys = profiles.map { "$it|$contentId" }
        scope.launch { settings.dismiss(keys) }
    }

    fun forget() {
        job?.cancel()
        trending = null
        people = mutableMapOf()
        _picks.value = null
        scope.launch(Dispatchers.IO) { peopleFile.delete() }
    }

    private suspend fun rank(reload: Boolean) {
        val now = System.currentTimeMillis()
        val cards = trending?.takeIf { !reload && now - trendingAt < KEEP_TRENDING_MS }
            ?: content.trending().also { trending = it; trendingAt = now }
        val who = profiles
        val ratings = taste.allRatings().filter { it.profileId in who && it.stars in 1..5 }
        val dismissed = settings.dismissed()
        val excluded = ratings.map { it.contentId }.toSet() +
            dismissed.mapNotNull { key -> key.substringAfter('|').takeIf { key.substringBefore('|') in who } }
        val known = loadPeople()

        fun pass() = Recommender.rank(
            candidates = cards.map { card ->
                val facts = known[card.id]
                Recommender.Candidate(
                    card.copy(description = card.description ?: abouts[card.id]),
                    people = card.people.ifEmpty { facts?.people.orEmpty() },
                    genres = card.genres.ifEmpty { facts?.genres.orEmpty() },
                )
            },
            ratedBy = who.associateWith { profile ->
                ratings.filter { it.profileId == profile }.map {
                    val facts = known[it.contentId]
                    Recommender.Rated(it.contentId, it.stars, facts?.people.orEmpty(), it.name, it.profileId, facts?.genres.orEmpty())
                }
            },
            excluded = excluded,
        )

        // Without ratings there's nothing to back a suggestion.
        if (ratings.isEmpty()) {
            _picks.value = emptyList()
            return
        }
        _picks.value = pass()
        val missing = (ratings.map { MediaType.of(it.type) to it.contentId } +
            cards.filter { it.people.isEmpty() || it.genres.isEmpty() }.map { it.type to it.id })
            .distinctBy { it.second }
            .filter { it.second !in known }
        if (missing.isEmpty()) return
        val gate = Semaphore(6)
        val found = coroutineScope {
            missing.map { (type, id) ->
                async { gate.withPermit { id to runCatching { content.titleInfo(type, id) }.getOrNull() } }
            }.awaitAll()
        }
        for ((id, title) in found) {
            known[id] = TitleFacts(
                people = title?.let { (it.cast + it.director + it.writer).distinct() }.orEmpty(),
                genres = title?.genres.orEmpty(),
            )
            title?.description?.let { abouts[id] = it }
        }
        savePeople(known)
        _picks.value = pass()
    }

    private suspend fun loadPeople(): MutableMap<String, TitleFacts> {
        people?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString<Map<String, TitleFacts>>(peopleFile.readText()) }.getOrDefault(emptyMap())
        }
        return loaded.toMutableMap().also { people = it }
    }

    private suspend fun savePeople(map: Map<String, TitleFacts>) {
        val text = json.encodeToString(map.toMap())
        withContext(Dispatchers.IO) { runCatching { peopleFile.writeText(text) } }
    }

    private companion object {
        const val KEEP_TRENDING_MS = 3 * 60 * 60 * 1000L
        val json = Json { ignoreUnknownKeys = true }
    }
}
