package io.couchwire.app.model

import android.util.Log
import io.couchwire.app.data.Settings
import io.couchwire.core.wall.CalendarEvent
import io.couchwire.core.wall.CalendarReader
import io.couchwire.core.wall.OpenMeteo
import io.couchwire.core.wall.Place
import io.couchwire.core.wall.Weather
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

/**
 * The wall tablet: day or evening colours, the resting screen (its delay, dimming at night, the second clock) and
 * what it shows: the weather (Open-Meteo, every 30 minutes) and the next events of the person's calendars (their
 * secret iCal addresses, every 15 minutes).
 */
class WallModel(private val scope: CoroutineScope, private val settings: Settings, private val http: OkHttpClient) {
    enum class Appearance(val label: String) { AUTO("Auto"), LIGHT("Always light"), DARK("Always dark") }

    /** A calendar from Settings: its name and secret address, shown or not. */
    data class Calendar(val id: String, val name: String, val address: String, val shown: Boolean = true)

    data class State(
        val appearance: Appearance = Appearance.AUTO,
        /** Minutes without a touch before the resting screen; 0 is never. */
        val restMinutes: Int = 2,
        /** The resting screen turns the brightness down in the evening. */
        val dimAtNight: Boolean = true,
        /** No resting screen while the TV or Spotify plays, and the tablet's screen stays on. */
        val awakeWhilePlaying: Boolean = true,
        /** When the TV or Spotify starts playing, the screen turns on (or the resting screen goes) and Remote or Music shows. */
        val wakeOnPlayback: Boolean = true,
        val place: Place? = null,
        /** The second clock's time zone (null: off) and its label. José's family is in Salvador, Bahia. */
        val secondZone: String? = "America/Bahia",
        val secondLabel: String = "Salvador",
        val calendars: List<Calendar> = emptyList(),
    ) {
        val second: ZoneId? get() = secondZone?.let { runCatching { ZoneId.of(it) }.getOrNull() }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private val _weather = MutableStateFlow<Weather?>(null)
    val weather: StateFlow<Weather?> = _weather.asStateFlow()
    private val _weatherProblem = MutableStateFlow<String?>(null)
    val weatherProblem: StateFlow<String?> = _weatherProblem.asStateFlow()
    private val _events = MutableStateFlow<List<CalendarEvent>?>(null)
    val events: StateFlow<List<CalendarEvent>?> = _events.asStateFlow()
    /** Calendars that didn't load, by name, with why. */
    private val _calendarProblems = MutableStateFlow<Map<String, String>>(emptyMap())
    val calendarProblems: StateFlow<Map<String, String>> = _calendarProblems.asStateFlow()

    private val meteo = OpenMeteo(http)
    private var weatherLoop: Job? = null
    private var calendarLoop: Job? = null

    init {
        reload()
    }

    /** Reads the settings again (at start, and after "erase everything") and restarts the refreshes. */
    fun reload() {
        scope.launch {
            _state.value = read(settings.wall(), settings.calendars())
            _weather.value = null
            _events.value = null
            restartWeather()
            restartCalendars()
        }
    }

    // MARK: Day and evening

    /**
     * Evening colours now? Auto follows sunset and sunrise from the weather (today's, in the place's zone); without
     * weather, 20:00 to 07:00.
     */
    fun isEvening(now: ZonedDateTime): Boolean = when (_state.value.appearance) {
        Appearance.LIGHT -> false
        Appearance.DARK -> true
        Appearance.AUTO -> {
            val w = _weather.value
            val rise = w?.sunrise?.atZone(w.zone)?.toInstant()
            val set = w?.sunset?.atZone(w.zone)?.toInstant()
            if (rise != null && set != null && w.sunrise!!.toLocalDate() == now.withZoneSameInstant(w.zone).toLocalDate()) {
                val at = now.toInstant()
                at.isBefore(rise) || !at.isBefore(set)
            } else {
                val t = now.toLocalTime()
                !t.isBefore(LocalTime.of(20, 0)) || t.isBefore(LocalTime.of(7, 0))
            }
        }
    }

    // MARK: Settings

    fun setAppearance(value: Appearance) = change { it.copy(appearance = value) }
    fun setRestMinutes(value: Int) = change { it.copy(restMinutes = value) }
    fun setDimAtNight(value: Boolean) = change { it.copy(dimAtNight = value) }
    fun setAwakeWhilePlaying(value: Boolean) = change { it.copy(awakeWhilePlaying = value) }
    fun setWakeOnPlayback(value: Boolean) = change { it.copy(wakeOnPlayback = value) }
    fun setSecondClock(zone: String?, label: String) = change { it.copy(secondZone = zone, secondLabel = label.trim()) }

    fun setPlace(place: Place?) {
        change { it.copy(place = place) }
        _weather.value = null
        restartWeather()
    }

    /** Places matching what was typed, for Settings to pick from. */
    suspend fun searchPlaces(text: String): List<Place> = meteo.search(text)

    fun addCalendar(name: String, address: String) {
        val calendar = Calendar(UUID.randomUUID().toString(), name.trim().ifEmpty { "Calendar" }, address.trim())
        changeCalendars { it + calendar }
    }

    fun updateCalendar(id: String, change: (Calendar) -> Calendar) = changeCalendars { list -> list.map { if (it.id == id) change(it) else it } }

    fun removeCalendar(id: String) = changeCalendars { list -> list.filterNot { it.id == id } }

    private fun change(edit: (State) -> State) {
        _state.update(edit)
        val json = writeWall(_state.value)
        scope.launch { settings.saveWall(json) }
    }

    private fun changeCalendars(edit: (List<Calendar>) -> List<Calendar>) {
        _state.update { it.copy(calendars = edit(it.calendars)) }
        val json = writeCalendars(_state.value.calendars)
        scope.launch { settings.saveCalendars(json) }
        restartCalendars()
    }

    // MARK: Refreshing

    private fun restartWeather() {
        weatherLoop?.cancel()
        val place = _state.value.place ?: return
        weatherLoop = scope.launch {
            while (true) {
                val result = runCatching { meteo.forecast(place) }
                result.onSuccess { _weather.value = it; _weatherProblem.value = null }
                    .onFailure {
                        Log.w(TAG, "Weather: ${it.message}")
                        _weatherProblem.value = "Couldn't get the weather."
                    }
                delay(if (result.isSuccess) 30 * 60_000L else 5 * 60_000L)
            }
        }
    }

    fun refreshCalendars() = restartCalendars()

    private fun restartCalendars() {
        calendarLoop?.cancel()
        val shown = _state.value.calendars.filter { it.shown && it.address.isNotBlank() }
        if (shown.isEmpty()) {
            _events.value = null
            _calendarProblems.value = emptyMap()
            return
        }
        calendarLoop = scope.launch {
            while (true) {
                val problems = mutableMapOf<String, String>()
                val all = mutableListOf<CalendarEvent>()
                for (calendar in shown) {
                    // Never log the address: it's a secret. A failure says only which calendar and why.
                    try {
                        val text = CalendarReader.fetch(http, calendar.address)
                        all += withContext(Dispatchers.Default) {
                            CalendarReader.upcoming(text, Instant.now(), days = 7, zone = ZoneId.systemDefault(), calendar = calendar.name)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        Log.w(TAG, "Calendar ${calendar.name}: ${e.javaClass.simpleName}")
                        problems[calendar.name] = if (e is java.io.IOException) "Couldn't download it." else "Couldn't read it."
                    }
                }
                _events.value = all.sortedBy { it.start }
                _calendarProblems.value = problems
                delay(15 * 60_000L)
            }
        }
    }

    // MARK: Storage

    private fun writeWall(s: State): String = buildJsonObject {
        put("appearance", s.appearance.name)
        put("restMinutes", s.restMinutes)
        put("dimAtNight", s.dimAtNight)
        put("awakeWhilePlaying", s.awakeWhilePlaying)
        put("wakeOnPlayback", s.wakeOnPlayback)
        s.place?.let { p ->
            put("place", buildJsonObject {
                put("name", p.name)
                p.area?.let { put("area", it) }
                p.country?.let { put("country", it) }
                put("latitude", p.latitude)
                put("longitude", p.longitude)
                p.timezone?.let { put("timezone", it) }
            })
        }
        put("secondZone", s.secondZone ?: "")
        put("secondLabel", s.secondLabel)
    }.toString()

    private fun writeCalendars(list: List<Calendar>): String = buildJsonArray {
        list.forEach { c ->
            add(buildJsonObject {
                put("id", c.id)
                put("name", c.name)
                put("address", c.address)
                put("shown", c.shown)
            })
        }
    }.toString()

    private fun read(wall: String?, calendars: String?): State {
        var state = State()
        val o = wall?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        if (o != null) {
            fun str(key: String, from: JsonObject = o) = (from[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val place = (o["place"] as? JsonObject)?.let { p ->
                val lat = (p["latitude"] as? JsonPrimitive)?.doubleOrNull
                val lon = (p["longitude"] as? JsonPrimitive)?.doubleOrNull
                val name = str("name", p)
                if (lat != null && lon != null && name != null) Place(name, str("area", p), str("country", p), lat, lon, str("timezone", p)) else null
            }
            state = state.copy(
                appearance = str("appearance")?.let { runCatching { Appearance.valueOf(it) }.getOrNull() } ?: state.appearance,
                restMinutes = (o["restMinutes"] as? JsonPrimitive)?.intOrNull ?: state.restMinutes,
                dimAtNight = (o["dimAtNight"] as? JsonPrimitive)?.booleanOrNull ?: state.dimAtNight,
                awakeWhilePlaying = (o["awakeWhilePlaying"] as? JsonPrimitive)?.booleanOrNull ?: state.awakeWhilePlaying,
                wakeOnPlayback = (o["wakeOnPlayback"] as? JsonPrimitive)?.booleanOrNull ?: state.wakeOnPlayback,
                place = place,
                secondZone = str("secondZone")?.let { it.ifEmpty { null } } ?: if (o.containsKey("secondZone")) null else state.secondZone,
                secondLabel = str("secondLabel") ?: state.secondLabel,
            )
        }
        val list = calendars?.let { runCatching { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() }.orEmpty()
        state = state.copy(calendars = list.mapNotNull { item ->
            val c = item as? JsonObject ?: return@mapNotNull null
            fun str(key: String) = (c[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            Calendar(
                id = str("id") ?: return@mapNotNull null,
                name = str("name") ?: "Calendar",
                address = str("address") ?: return@mapNotNull null,
                shown = c["shown"]?.jsonPrimitive?.booleanOrNull ?: true,
            )
        })
        return state
    }

    private companion object {
        const val TAG = "Couchwire"
    }
}
