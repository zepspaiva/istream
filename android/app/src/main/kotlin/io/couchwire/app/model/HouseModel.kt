package io.couchwire.app.model

import android.util.Log
import io.couchwire.app.data.Settings
import io.couchwire.core.house.HomeAssistant
import io.couchwire.core.house.House
import io.couchwire.core.house.Routine
import io.couchwire.core.house.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * The House tab: the person's Home Assistant (address and token from Settings), their Alexa routines, what's scheduled
 * on their Echos, and running a routine. An experiment, on its own branch.
 */
class HouseModel(private val scope: CoroutineScope, private val settings: Settings, private val http: OkHttpClient) {
    data class State(
        /** Home Assistant is set up in Settings. */
        val configured: Boolean = false,
        /** The address as saved, to show in Settings ("http://192.168.1.35:8123/"). */
        val address: String? = null,
        val house: House? = null,
        val loading: Boolean = false,
        /** Why the last refresh failed, in words for the person. */
        val error: String? = null,
        /** When the house was last read (ms). */
        val updatedAt: Long = 0,
        /** Routines being run now (entity ids). */
        val running: Set<String> = emptySet(),
    )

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
        _state.value = State(configured = client != null, address = address?.toString())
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

    /** Reads the routines and the schedule again. Quietly keeps the last ones when it fails. */
    fun refresh() {
        val ha = client ?: return
        if (_state.value.loading) return
        _state.update { it.copy(loading = true) }
        scope.launch {
            val result = runCatching { ha.house() }
            _state.update { now ->
                result.fold(
                    { now.copy(house = it, loading = false, error = null, updatedAt = System.currentTimeMillis()) },
                    {
                        Log.w(TAG, "Home Assistant: ${it.message}")
                        now.copy(loading = false, error = it.message ?: "Couldn't reach Home Assistant.")
                    },
                )
            }
        }
    }

    /** Runs a routine; [done] gets null when Home Assistant took it, else what went wrong. */
    fun run(routine: Routine, done: (String?) -> Unit) {
        val ha = client ?: return
        if (routine.entityId in _state.value.running) return
        _state.update { it.copy(running = it.running + routine.entityId) }
        scope.launch {
            val problem = runCatching { ha.run(routine) }.exceptionOrNull()
            _state.update { it.copy(running = it.running - routine.entityId) }
            done(problem?.let { it.message ?: "The routine didn't start." })
        }
    }

    /** Tells an Echo something in words; [done] as for [run]. */
    fun say(speaker: Speaker, text: String, done: (String?) -> Unit) {
        val ha = client ?: return
        scope.launch {
            val problem = runCatching { ha.say(speaker, text) }.exceptionOrNull()
            done(problem?.let { it.message ?: "Alexa didn't get that." })
        }
    }
}
