package io.couchwire.app.model

import android.util.Log
import io.couchwire.app.data.Settings
import io.couchwire.core.house.HomeAssistant
import io.couchwire.core.house.House
import io.couchwire.core.house.Music
import io.couchwire.core.house.Routine
import io.couchwire.core.house.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.util.UUID

/**
 * The House tab: the person's Home Assistant (address and token from Settings) and the cards they set up in Settings,
 * in their order: Alexa routines from Home Assistant, and their own routines that send Alexa a text command. Each card
 * has their label, a group and a size. One tap runs one. An experiment, on its own branch.
 */
class HouseModel(private val scope: CoroutineScope, private val settings: Settings, private val http: OkHttpClient) {
    data class State(
        /** Home Assistant is set up in Settings. */
        val configured: Boolean = false,
        /** The address as saved, to show in Settings ("http://192.168.1.35:8123/"). */
        val address: String? = null,
        /** Everything Home Assistant has: all routines, the Echos. */
        val house: House? = null,
        val loading: Boolean = false,
        /** Why the last refresh failed, in words for the person. */
        val error: String? = null,
        /** Cards being run now (ids). */
        val running: Set<String> = emptySet(),
        /** The House tab's cards, in order. */
        val tiles: List<Tile> = emptyList(),
        /** The Spotify Jam invite link, shown as a QR code. */
        val jamLink: String? = null,
    )

    /**
     * A card on the House tab: an Alexa routine from Home Assistant ([entityId]), or the person's own routine that tells
     * an Echo [command] in words.
     */
    data class Tile(
        val id: String,
        /** Home Assistant's name for the routine; for a command, the command itself. */
        val name: String,
        val label: String? = null,
        val group: String? = null,
        /** The whole width, or a third of it. */
        val wide: Boolean = true,
        val entityId: String? = null,
        val command: String? = null,
        val deviceId: String? = null,
        val deviceName: String? = null,
    ) {
        val title get() = label?.takeIf { it.isNotBlank() } ?: name
        val isCommand get() = command != null
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var client: HomeAssistant? = null

    init {
        scope.launch { load() }
    }

    private suspend fun load() {
        val saved = settings.homeAssistant()
        val address = saved?.first?.let(HomeAssistant::address)
        client = if (address != null) HomeAssistant(http, address, saved.second) else null
        _state.value = State(configured = client != null, address = address?.toString(), tiles = readTiles(settings.houseRoutines()),
            jamLink = settings.jamLink())
    }

    /**
     * Saves the address and token, then checks them. Returns null when Home Assistant answered, else what went wrong.
     * Nothing is saved when the address can't be read.
     */
    suspend fun connect(typedAddress: String, token: String): String? {
        val address = HomeAssistant.address(typedAddress) ?: return "That doesn't look like an address. Try http://192.168.1.35:8123"
        if (token.isBlank()) return "Paste the long-lived access token."
        val candidate = HomeAssistant(http, address, token.trim())
        val problem = runCatching { candidate.check() }.exceptionOrNull()
        if (problem != null) return problem.message
        settings.saveHomeAssistant(address.toString(), token)
        load()
        refresh()
        return null
    }

    /** The saved address and token, to edit them in Settings. */
    suspend fun saved(): Pair<String, String>? = settings.homeAssistant()

    fun disconnect() {
        scope.launch {
            settings.saveHomeAssistant(null, null)
            load()
        }
    }

    /** After "erase everything" (the settings are already gone). */
    fun forget() {
        client = null
        _state.value = State()
    }

    /** Reads the routines and Echos again. Quietly keeps the last ones when it fails. */
    fun refresh() {
        val ha = client ?: return
        if (_state.value.loading) return
        _state.update { it.copy(loading = true) }
        scope.launch {
            val result = runCatching { ha.house() }
            _state.update { now ->
                result.fold(
                    { house ->
                        // Home Assistant's names follow renames there; the person's labels stay.
                        val names = house.routines.associate { it.entityId to it.name }
                        val tiles = now.tiles.map { t -> t.entityId?.let(names::get)?.let { t.copy(name = it) } ?: t }
                        now.copy(house = house, tiles = tiles, loading = false, error = null)
                    },
                    {
                        Log.w(TAG, "Home Assistant: ${it.message}")
                        now.copy(loading = false, error = it.message ?: "Couldn't reach Home Assistant.")
                    },
                )
            }
        }
    }

    /** Runs a card; [done] gets null when Home Assistant took it, else what went wrong. */
    fun run(tile: Tile, done: (String?) -> Unit) {
        val ha = client ?: return
        if (tile.id in _state.value.running) return
        _state.update { it.copy(running = it.running + tile.id) }
        scope.launch {
            val problem = runCatching {
                val command = tile.command
                val device = tile.deviceId
                when {
                    tile.entityId != null -> ha.run(Routine(tile.entityId, tile.title))
                    command != null && device != null -> ha.say(Speaker(device, tile.deviceName ?: ""), command)
                    else -> error("This card has nothing to run.")
                }
            }.exceptionOrNull()
            _state.update { it.copy(running = it.running - tile.id) }
            done(problem?.let { it.message ?: "That didn't start." })
        }
    }

    // MARK: Spotify

    /** play/pause, next, previous: [action] is Home Assistant's ("media_play_pause", "media_next_track"…). */
    fun media(action: String) = music { ha, m -> ha.media(m, action) }

    fun playOn(source: String) {
        _state.update { s -> s.copy(house = s.house?.let { h -> h.copy(music = h.music?.copy(source = source)) }) }
        music { ha, m -> ha.playOn(m, source) }
    }

    fun volume(level: Double) {
        _state.update { s -> s.copy(house = s.house?.let { h -> h.copy(music = h.music?.copy(volume = level)) }) }
        music { ha, m -> ha.volume(m, level) }
    }

    /** Sends one Spotify action, then reads again (Spotify takes a moment to show the change). */
    private fun music(action: suspend (HomeAssistant, Music) -> Unit) {
        val ha = client ?: return
        val music = _state.value.house?.music ?: return
        scope.launch {
            val problem = runCatching { action(ha, music) }.exceptionOrNull()
            if (problem != null) _state.update { it.copy(error = problem.message) }
            kotlinx.coroutines.delay(1_200)
            refresh()
        }
    }

    fun setJamLink(value: String?) {
        val link = value?.trim()?.ifEmpty { null }
        _state.update { it.copy(jamLink = link) }
        scope.launch { settings.saveJamLink(link) }
    }

    // MARK: Setting up the cards (Settings)

    /** Puts a Home Assistant routine on the House tab (at the end), or takes it off. */
    fun toggle(routine: Routine) = edit { list ->
        if (list.any { it.entityId == routine.entityId }) list.filterNot { it.entityId == routine.entityId }
        else list + Tile(id = routine.entityId, name = routine.name, entityId = routine.entityId)
    }

    /** A routine of the person's own: tells [speaker] [command] in words. */
    fun addCommand(label: String, speaker: Speaker, command: String) = edit { list ->
        list + Tile(
            id = "command:" + UUID.randomUUID(), name = command.trim(), label = label.trim().ifEmpty { null },
            command = command.trim(), deviceId = speaker.deviceId, deviceName = speaker.name,
        )
    }

    fun update(id: String, change: (Tile) -> Tile) = edit { list -> list.map { if (it.id == id) change(it) else it } }

    fun remove(id: String) = edit { list -> list.filterNot { it.id == id } }

    /** Moves a card up (-1) or down (+1) the House tab. */
    fun move(id: String, by: Int) = edit { list ->
        val from = list.indexOfFirst { it.id == id }
        val to = from + by
        if (from < 0 || to !in list.indices) list else list.toMutableList().apply { add(to, removeAt(from)) }
    }

    private fun edit(change: (List<Tile>) -> List<Tile>) {
        _state.update { it.copy(tiles = change(it.tiles)) }
        val json = writeTiles(_state.value.tiles)
        scope.launch { settings.saveHouseRoutines(json) }
    }

    private fun writeTiles(list: List<Tile>): String = buildJsonArray {
        list.forEach { t ->
            add(buildJsonObject {
                put("id", t.id)
                put("name", t.name)
                put("wide", t.wide)
                t.label?.let { put("label", it) }
                t.group?.let { put("group", it) }
                t.entityId?.let { put("entity", it) }
                t.command?.let { put("command", it) }
                t.deviceId?.let { put("device", it) }
                t.deviceName?.let { put("deviceName", it) }
            })
        }
    }.toString()

    private fun readTiles(text: String?): List<Tile> {
        text ?: return emptyList()
        val list = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
        return list.mapNotNull { item ->
            val o = item as? JsonObject ?: return@mapNotNull null
            fun field(key: String) = (o[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
            val id = field("id") ?: return@mapNotNull null
            val command = field("command")
            Tile(
                id = id,
                name = field("name") ?: id,
                label = field("label"),
                group = field("group"),
                wide = (o["wide"] as? JsonPrimitive)?.content != "false",
                // Saved before commands existed: the id was the routine's entity id.
                entityId = field("entity") ?: if (command == null) id else null,
                command = command,
                deviceId = field("device"),
                deviceName = field("deviceName"),
            )
        }
    }
}
