package io.couchwire.app.model

import io.couchwire.core.model.Card
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import io.couchwire.app.TvPlaybackService
import android.util.Log
import io.couchwire.app.data.CouchwireDatabase
import io.couchwire.app.data.LocalStore
import io.couchwire.app.data.Rating
import io.couchwire.app.data.TasteStore
import io.couchwire.app.data.Settings
import io.couchwire.core.addons.AddonEngine
import io.couchwire.core.addons.AddonUrl
import io.couchwire.core.backup.CouchwireBackup
import io.couchwire.core.people.People
import io.couchwire.core.tv.PlayerState
import io.couchwire.core.tv.TvConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import io.couchwire.app.data.Profile
import io.couchwire.app.data.WatchProgress
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map

const val TAG = "Couchwire"
const val MAX_RECENT_SEARCHES = 10

/** The names of the profiles in [ids]: "José", "José and Ana", "José, Ana and Rui". */
fun namesOf(profiles: List<Profile>, ids: Collection<String>): String {
    val names = profiles.filter { it.id in ids }.map { it.name }
    return if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString(", ") + " and " + names.last()
}

/**
 * The app's state: the person's add-ons and library (on the device), the TV, what's playing. Decides which screen
 * shows: setting up (add-ons, then the TV) or the app. Mirrors ios/Couchwire/Model/AppModel.swift.
 */
class AppModel(context: Context) {
    private val appContext = context.applicationContext
    enum class Phase { LOADING, ADDONS, FIND_TV, READY }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = Settings(context.applicationContext)
    val tv = TvConnection(scope, log = { Log.i(TAG, it) })
    val http = AddonEngine.defaultClient()
    private val database = CouchwireDatabase.open(context)
    val store = LocalStore(database)
    val taste = TasteStore(database)
    val content = ContentService(store, http)
    val playback = Playback(scope, content, tv)
    val recommendations = Recommendations(scope, content, taste, settings, context.cacheDir)
    val house = HouseModel(scope, settings, http)
    val music = MusicModel(context)
    val spotify = SpotifyAccount(scope, settings, http)
    val wall = WallModel(scope, settings, http)
    val waker = ScreenWaker(context)

    private val _phase = MutableStateFlow(Phase.LOADING)
    val phase: StateFlow<Phase> = _phase.asStateFlow()
    private val _tvName = MutableStateFlow<String?>(null)
    val tvName: StateFlow<String?> = _tvName.asStateFlow()

    private var inFront = false
    val isInFront get() = inFront
    private var serviceStarted = false

    /** The resting screen shows (the wall tablet's clock, weather and calendar, after a while without a touch). */
    val resting = MutableStateFlow(false)
    /** Where the screen goes when something starts playing while the tablet rests or its screen is off. */
    enum class WakeTo { HOME, REMOTE, MUSIC }
    /** Asks the screen to leave the resting screen and go to [WakeTo]; null once done. */
    val wakeTo = MutableStateFlow<WakeTo?>(null)

    /** The TV plays a video now (not paused, not on its start screen). */
    private val tvPlaying: StateFlow<Boolean> = combine(tv.state, tv.status) { player, status ->
        status == TvConnection.Status.CONNECTED && player?.isPlaying == true
    }.stateIn(scope, SharingStarted.Eagerly, false)
    /** Spotify plays now. */
    private val musicPlaying: StateFlow<Boolean> = music.state.map { (it as? MusicModel.State.Playing)?.now?.playing == true }
        .stateIn(scope, SharingStarted.Eagerly, false)

    /** The TV or Spotify plays now (a paused video doesn't count). */
    val playingAnything: StateFlow<Boolean> = combine(tvPlaying, musicPlaying) { a, b -> a || b }
        .stateIn(scope, SharingStarted.Eagerly, false)

    /** Now Playing is open (from the playback bar or the notification). */
    val showNowPlaying = MutableStateFlow(false)
    private var progressSavedAt = 0L
    private var lastScreen = "home"
    private var backgroundStop: Job? = null

    init {
        scope.launch {
            val saved = settings.tv()
            tv.ip = saved.ip
            tv.clientKey = saved.clientKey
            tv.macs = saved.macs
            _tvName.value = saved.name
            _quality.value = settings.quality()
            _tmdbKey.value = settings.tmdbKey()
            _overLockScreen.value = settings.overLockScreen()
            _awakeWhileCharging.value = settings.awakeWhileCharging()
            _recentSearches.value = settings.recentSearches()
            taste.load()
            val known = taste.profiles.value.map { it.id }.toSet()
            _watching.value = settings.watching().filter { it in known }.toSet()
            applyWho()
            content.preferredQuality = _quality.value
            refreshPhase()
            if (inFront) becameActive()
        }
        // Spotify is followed from the start, so music starting can wake the screen.
        scope.launch { music.start() }
        wakeOnPlayback()
        // The notification and lock-screen controls, whenever the TV plays something.
        scope.launch {
            tv.state.collect { state ->
                if (state?.isActive == true && tv.isConnected) startPlaybackService()
            }
        }
    }

    /**
     * When the TV or Spotify starts playing (play after a pause counts; a blip, such as Spotify changing songs, doesn't),
     * the wall shows Remote (the TV) or Music (Spotify): the screen turns on if it was off, the resting screen goes. Not when the person is using the
     * tablet: they started it.
     */
    private fun wakeOnPlayback() {
        watchStarts(tvPlaying, quietMs = 3_000, what = "TV", to = WakeTo.REMOTE)
        watchStarts(musicPlaying, quietMs = 10_000, what = "Spotify", to = WakeTo.MUSIC)
    }

    private fun watchStarts(playing: StateFlow<Boolean>, quietMs: Long, what: String, to: WakeTo) {
        val createdAt = android.os.SystemClock.elapsedRealtime()
        var was = false
        var stoppedAt = 0L
        scope.launch {
            playing.collect { now ->
                val clock = android.os.SystemClock.elapsedRealtime()
                if (!now) {
                    if (was) stoppedAt = clock
                    was = false
                    return@collect
                }
                if (was) return@collect
                was = true
                val screenOn = waker.screenOn
                val why = when {
                    stoppedAt != 0L && clock - stoppedAt < quietMs -> "a blip"
                    // Already playing when the app started: not a start.
                    clock - createdAt < 8_000 -> "playing at start"
                    !wall.state.value.wakeOnPlayback -> "turned off in Settings"
                    inFront && screenOn && !resting.value -> "the tablet is in use"
                    else -> null
                }
                Log.i(TAG, "$what started playing (screen ${if (screenOn) "on" else "off"}, ${if (inFront) "in front" else "behind"}): " + (why?.let { "nothing to do, $it" } ?: "showing ${to.name.lowercase()}"))
                if (why != null) return@collect
                wakeTo.value = to
                if (!screenOn || !inFront) waker.wake()
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun startPlaybackService() {
        if (serviceStarted || !inFront) return
        runCatching { appContext.startService(Intent(appContext, TvPlaybackService::class.java)) }
            .onSuccess { serviceStarted = true }
            .onFailure { Log.w(TAG, "controls service not started: ${it.message}") }
    }

    /** The service stopped itself; the next video starts it again. */
    fun playbackServiceStopped() {
        serviceStarted = false
    }

    private suspend fun refreshPhase() {
        _phase.value = when {
            store.addonUrls().isEmpty() -> Phase.ADDONS
            tv.ip == null -> Phase.FIND_TV
            else -> Phase.READY
        }
    }

    // MARK: Add-ons

    fun addAddons(urls: List<AddonUrl>) {
        scope.launch {
            store.addAddons(urls)
            content.addonsChanged()
            refreshRecommendations(reload = true)
            refreshPhase()
            if (inFront) becameActive()
        }
    }

    fun removeAddon(url: AddonUrl) {
        scope.launch {
            store.removeAddon(url)
            content.addonsChanged()
            refreshRecommendations(reload = true)
        }
    }

    fun moveAddons(order: List<AddonUrl>) {
        scope.launch {
            store.moveAddons(order)
            content.addonsChanged()
            refreshRecommendations(reload = true)
        }
    }

    // MARK: Settings and backup

    private val _quality = MutableStateFlow("auto")
    /** auto, 4K, 1080p or 720p. */
    val quality: StateFlow<String> = _quality.asStateFlow()

    fun setQuality(value: String) {
        _quality.value = value
        content.preferredQuality = value
        scope.launch { settings.saveQuality(value) }
    }

    // MARK: Profiles and ratings

    private val _watching = MutableStateFlow<Set<String>>(emptySet())
    /** Who's on the couch: the profiles suggestions and ratings are for. */
    val watching: StateFlow<Set<String>> = _watching.asStateFlow()

    private val _viewers = MutableStateFlow<Set<String>?>(null)
    /**
     * Who the video on the TV is for: their Continue watching keeps the place. Those picked under Who's watching when
     * it started (everyone when nobody was); from then on only [setViewer] changes it, so looking at someone else's
     * lists on Watch doesn't. Null with nothing playing.
     */
    val viewers: StateFlow<Set<String>?> = _viewers.asStateFlow()
    private var viewedVideo: String? = null
    /** Each profile's place in that video from before it started, for undoing a viewer. */
    private var placesBefore: Map<String, WatchProgress?> = emptyMap()
    /** Places are saved and undone one at a time. */
    private val placeLock = Mutex()

    /** Adds or removes someone watching what the TV plays; removing puts their place back to what it was. */
    fun setViewer(profileId: String, on: Boolean) {
        val current = _viewers.value ?: return
        val video = viewedVideo ?: return
        _viewers.value = if (on) current + profileId else current - profileId
        scope.launch {
            placeLock.withLock {
                // Changed again, or another video, while waiting.
                if (viewedVideo != video || (profileId in _viewers.value.orEmpty()) != on) return@withLock
                runCatching {
                    val state = tv.state.value
                    if (!on) store.restoreProgress(video, profileId, placesBefore[profileId])
                    else if (state?.ref?.videoId == video && state.duration > 60) content.saveProgress(state, listOf(profileId))
                }.onFailure { Log.w(TAG, "viewer not changed: ${it.message}") }
            }
        }
    }

    /** A finished film or show to ask "How was it?" about. */
    data class RatingPrompt(val contentId: String, val type: String, val name: String, val poster: String?)

    private val _askRating = MutableStateFlow<RatingPrompt?>(null)
    val askRating: StateFlow<RatingPrompt?> = _askRating.asStateFlow()
    private val askedAbout = mutableSetOf<String>()

    fun dismissRatingPrompt() {
        _askRating.value = null
    }

    fun toggleWatching(id: String) {
        val next = if (id in _watching.value) _watching.value - id else _watching.value + id
        _watching.value = next
        applyWho()
        scope.launch { settings.saveWatching(next) }
    }

    /**
     * Whose library and places show: the people watching; everyone when nobody is picked; "" (what was kept before
     * profiles) until the first profile.
     */
    private fun applyWho() {
        val all = taste.profiles.value.map { it.id }
        val who = _watching.value.filter { it in all }.ifEmpty { all }
        store.setWho(who)
        // The video playing keeps its viewers, but for profiles that are gone and the time before there were any.
        _viewers.value = _viewers.value?.let { v -> if ("" in v || all.isEmpty()) store.who.toSet() else v.filter { it in all }.toSet() }
        recommendations.refresh(who)
    }

    /** For you, again: [reload] asks the add-ons for their trending lists again. */
    fun refreshRecommendations(reload: Boolean = false) {
        val all = taste.profiles.value.map { it.id }
        recommendations.refresh(_watching.value.filter { it in all }.ifEmpty { all }, reload)
    }

    fun addProfile(name: String) {
        if (name.isBlank()) return
        scope.launch {
            val first = taste.profiles.value.isEmpty()
            val profile = taste.addProfile(name)
            // The first profile takes the library and places kept so far, and is the one watching.
            if (first) {
                store.claimForFirstProfile(profile.id)
                _watching.value = setOf(profile.id)
                settings.saveWatching(_watching.value)
            }
            applyWho()
        }
    }

    fun renameProfile(id: String, name: String) {
        if (name.isBlank()) return
        scope.launch { taste.renameProfile(id, name) }
    }

    fun deleteProfile(id: String) {
        scope.launch {
            taste.deleteProfile(id)
            store.deleteProfileData(id)
            _watching.value = _watching.value - id
            settings.saveWatching(_watching.value)
            applyWho()
        }
    }

    /** Stars (1 to 5) from one profile for a movie or a whole series; 0 clears them. */
    fun rate(profileId: String, contentId: String, type: String, name: String, poster: String?, stars: Int) {
        scope.launch {
            if (stars <= 0) taste.clearRating(profileId, contentId)
            else taste.rate(listOf(Rating(profileId, contentId, type, stars, "stars", name, poster)))
            refreshRecommendations()
            val who = taste.profiles.value.firstOrNull { it.id == profileId }?.name
            notify(
                if (stars <= 0) "Rating of $name cleared" + (who?.let { " for $it" } ?: "")
                else "$name rated ${"★".repeat(stars)}" + (who?.let { " by $it" } ?: ""),
            )
        }
    }

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Short notes on what just happened ("The Matrix saved to To watch"), shown at the top for a moment. */
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    fun notify(text: String) {
        _notices.tryEmit(text)
    }

    /** Saves a title to the Library (for everyone watching) and says so. */
    /** Saves a title to To watch for [profiles]: everyone watching, unless some were chosen. */
    fun addToLibrary(card: Card, profiles: List<String> = store.who) {
        scope.launch {
            runCatching { store.addToLibrary(card, profiles) }
                .onSuccess { notify("${card.name} saved to To watch" + forWhom(profiles)) }
                .onFailure { notify("Couldn't add ${card.name}: ${it.message}") }
        }
    }

    /** Takes a title (under any of its [ids]) off To watch for [profiles]. */
    fun removeFromLibrary(ids: List<String>, name: String, profiles: List<String> = store.who) {
        scope.launch {
            runCatching { store.removeFromLibrary(ids, profiles) }
                .onSuccess { notify("$name removed from To watch" + forWhom(profiles)) }
                .onFailure { notify("Couldn't remove $name: ${it.message}") }
        }
    }

    /**
     * Sets who is watching a title: it's in the Continue of the profiles in [now] and not in the others' ([before]:
     * who had it). For what the TV plays, it's also who the place is saved for from here on.
     */
    fun setContinuing(contentId: String, name: String, before: Set<String>, now: Set<String>) {
        val playing = tv.nowPlaying?.ref?.contentId == contentId
        scope.launch {
            runCatching {
                for (id in now - before) {
                    store.addToContinue(contentId, id, before.toList())
                    if (playing) setViewer(id, true)
                }
                val gone = before - now
                if (playing) gone.forEach { setViewer(it, false) }
                if (gone.isNotEmpty()) store.hideFromContinue(contentId, gone.toList())
            }
                .onSuccess { notify(if (now.isEmpty()) "$name removed from Continue" else "$name is in Continue" + forWhom(now)) }
                .onFailure { notify("Couldn't change $name: ${it.message}") }
        }
    }

    /** Takes a title off Continue for everyone watching. */
    fun removeFromContinue(contentId: String, name: String) {
        val who = store.who
        scope.launch {
            runCatching { store.hideFromContinue(contentId, who) }
                .onSuccess { notify("$name removed from Continue" + forWhom(who)) }
                .onFailure { notify("Couldn't remove $name: ${it.message}") }
        }
    }

    /** " for José and Ana", or nothing before there are profiles. */
    private fun forWhom(ids: Collection<String>): String =
        namesOf(taste.profiles.value, ids).let { if (it.isEmpty()) "" else " for $it" }

    private val _recentSearches = MutableStateFlow<List<String>>(emptyList())
    /** Newest first, at most [MAX_RECENT_SEARCHES]. */
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    /** Keeps a search the person used (opened a result from, or sent with the keyboard). */
    fun rememberSearch(text: String) {
        val query = text.trim().replace(Regex("\\s+"), " ")
        if (query.length < 2) return
        val next = (listOf(query) + _recentSearches.value.filterNot { it.equals(query, ignoreCase = true) }).take(MAX_RECENT_SEARCHES)
        _recentSearches.value = next
        scope.launch { settings.saveRecentSearches(next) }
    }

    fun forgetSearches() {
        _recentSearches.value = emptyList()
        scope.launch { settings.saveRecentSearches(emptyList()) }
    }

    private val _awakeWhileCharging = MutableStateFlow(true)
    /** The screen stays on while Couchwire is open and the tablet is charging (it's on its stand, by the sofa). */
    val awakeWhileCharging: StateFlow<Boolean> = _awakeWhileCharging.asStateFlow()

    fun setAwakeWhileCharging(value: Boolean) {
        _awakeWhileCharging.value = value
        scope.launch { settings.saveAwakeWhileCharging(value) }
    }

    private val _overLockScreen = MutableStateFlow(true)
    /** Couchwire shows on top of the lock screen; the rest of the tablet keeps its PIN. */
    val overLockScreen: StateFlow<Boolean> = _overLockScreen.asStateFlow()

    fun setOverLockScreen(value: Boolean) {
        _overLockScreen.value = value
        scope.launch { settings.saveOverLockScreen(value) }
    }

    private val _tmdbKey = MutableStateFlow<String?>(null)
    /** The person's own TMDB key, for cast pages. */
    val tmdbKey: StateFlow<String?> = _tmdbKey.asStateFlow()

    fun setTmdbKey(value: String?) {
        _tmdbKey.value = value?.trim()?.ifEmpty { null }
        scope.launch { settings.saveTmdbKey(value) }
    }

    /** Cast pages, when there's a TMDB key. */
    fun people(): People? = _tmdbKey.value?.let { People(http, it) }

    /** Merges a backup file's text in; returns what to tell the person. */
    suspend fun restore(text: String): String {
        val message = runCatching { store.restore(CouchwireBackup.decode(text)) }
            .getOrElse { return it.message ?: "That file couldn't be read." }
        content.addonsChanged()
        refreshRecommendations(reload = true)
        refreshPhase()
        if (inFront) becameActive()
        return message
    }

    /** Deletes the add-ons, library, progress, TV pairing and settings, and goes back to Welcome. */
    fun eraseEverything() {
        scope.launch {
            playback.dismiss()
            tv.stop()
            tv.ip = null
            tv.clientKey = null
            tv.macs = emptyList()
            _tvName.value = null
            store.eraseAll()
            taste.eraseAll()
            _watching.value = emptySet()
            applyWho()
            setOverLockScreen(true)
            setAwakeWhileCharging(true)
            settings.eraseAll()
            content.forgetAll()
            recommendations.forget()
            _recentSearches.value = emptyList()
            setQuality("auto")
            _tmdbKey.value = null
            house.forget()
            wall.reload()
            refreshPhase()
        }
    }

    // MARK: The TV

    /** The TV to use from now on (its address; the pairing comes when the device first connects). */
    fun useTv(ip: String, name: String?) {
        scope.launch {
            if (ip != tv.ip) {
                tv.stop()
                tv.clientKey = null
                tv.macs = emptyList()
            }
            tv.ip = ip
            _tvName.value = name
            settings.useTv(ip, name)
            refreshPhase()
            becameActive()
        }
    }

    fun forgetTv() {
        scope.launch {
            tv.stop()
            tv.ip = null
            tv.clientKey = null
            tv.macs = emptyList()
            _tvName.value = null
            settings.forgetTv()
            refreshPhase()
        }
    }

    /** The app came to the front: talk to the TV. */
    fun becameActive() {
        inFront = true
        backgroundStop?.cancel()
        if (phase.value != Phase.READY) return
        tv.onNewKey = { key -> scope.launch { settings.saveClientKey(key) } }
        tv.onMacs = { macs -> scope.launch { settings.saveMacs(macs) } }
        tv.onState = { state -> scope.launch { noteProgress(state) } }
        tv.onNeedSubtitle = { url ->
            scope.launch {
                val cues = content.cues(url)
                Log.i(TAG, "sent ${cues.size} subtitle lines the TV couldn't read")
                tv.sendCues(url, cues)
            }
        }
        tv.start()
        if (tv.nowPlaying != null) startPlaybackService()
        // For you, in case it couldn't load at start (no network yet).
        val all = taste.profiles.value.map { it.id }
        recommendations.refreshIfEmpty(_watching.value.filter { it in all }.ifEmpty { all })
    }

    /** The TV's place is kept every 30 s while playing, and when it pauses or stops. */
    private suspend fun noteProgress(state: PlayerState) {
        val changed = state.screen != lastScreen
        lastScreen = state.screen
        val video = state.ref?.videoId?.takeIf { state.isActive }
        if (video != viewedVideo) {
            // Another video, or none: whoever is picked now watches it.
            viewedVideo = video
            _viewers.value = if (video == null) null else store.who.toSet()
            placeLock.withLock {
                placesBefore = if (video == null) emptyMap()
                else runCatching { store.who.plus(taste.profiles.value.map { it.id }).distinct().associateWith { store.progressFor(video, it) } }.getOrDefault(emptyMap())
            }
        }
        if (state.ref == null || state.duration <= 60 || (state.screen != "playing" && state.screen != "paused")) return
        if (!changed && System.currentTimeMillis() - progressSavedAt <= 30_000) return
        progressSavedAt = System.currentTimeMillis()
        runCatching {
            placeLock.withLock { if (viewedVideo == video) content.saveProgress(state, _viewers.value.orEmpty()) }
        }.onFailure { Log.w(TAG, "progress not saved: ${it.message}") }
        if (state.position / state.duration > 0.92) askAboutFinished(state)
    }

    /** Near the end of a film (or an episode: about the show), once: "How was it?" for whoever is watching. */
    private suspend fun askAboutFinished(state: PlayerState) {
        val ref = state.ref ?: return
        if (_watching.value.isEmpty() || !askedAbout.add(ref.contentId)) return
        val rated = taste.ratingsFor(ref.contentId)
        if (_viewers.value.orEmpty().all { rated[it]?.stars?.let { stars -> stars > 0 } == true }) return
        val type = ref.type ?: if (state.season != null) "series" else "movie"
        _askRating.value = RatingPrompt(ref.contentId, type, state.name, state.poster)
    }

    /**
     * In the background the TV connection stays open while the TV plays (the controls service keeps the app alive),
     * and closes 25 s after it stops playing.
     */
    fun wentToBackground() {
        inFront = false
        backgroundStop?.cancel()
        backgroundStop = scope.launch {
            while (true) {
                delay(25_000)
                if (inFront) return@launch
                // Kept connected when the screen should wake for the TV playing.
                if (tv.nowPlaying == null && !wall.state.value.wakeOnPlayback) {
                    tv.stop()
                    return@launch
                }
            }
        }
    }
}
