package io.couchwire.app.model

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import android.util.Log
import io.couchwire.app.data.Settings
import io.couchwire.core.spotify.Spotify
import io.couchwire.core.spotify.SpotifyDevice
import io.couchwire.core.spotify.SpotifyException
import io.couchwire.core.spotify.SpotifyTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient

/**
 * Couchwire signed in to the person's Spotify (with their own developer app's Client ID), for what the Spotify app on
 * the tablet doesn't share: which speaker plays, the other speakers, and moving the music to one.
 */
class SpotifyAccount(private val scope: CoroutineScope, private val settings: Settings, private val http: OkHttpClient) {
    data class State(
        val clientId: String? = null,
        val signedIn: Boolean = false,
        /** The speakers Spotify can play on now; null until read. */
        val devices: List<SpotifyDevice>? = null,
        val error: String? = null,
    ) {
        val playingOn get() = devices?.firstOrNull { it.active }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var tokens: SpotifyTokens? = null
    private val lock = Mutex()

    init {
        scope.launch {
            tokens = settings.spotifyTokens()
            _state.value = State(clientId = settings.spotifyClientId(), signedIn = tokens != null)
        }
    }

    private fun api(): Spotify? = _state.value.clientId?.let { Spotify(http, it) }

    fun setClientId(value: String) {
        scope.launch {
            settings.saveSpotifyClientId(value)
            settings.saveSpotifyTokens(null)
            tokens = null
            _state.value = State(clientId = value.trim().ifEmpty { null })
        }
    }

    /** Opens Spotify's sign-in page in the browser; Spotify sends the person back to [finish]. */
    fun signIn(context: Context) {
        val api = api() ?: return
        val signIn = api.signIn()
        scope.launch {
            settings.saveSpotifyPending("${signIn.state} ${signIn.verifier}")
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, signIn.url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { e -> _state.update { it.copy(error = "No browser to sign in with (${e.message}).") } }
        }
    }

    /** Spotify sent the person back (couchwire-spotify://callback?code=…&state=…). */
    fun finish(uri: Uri) {
        scope.launch {
            val pending = settings.spotifyPending()?.split(" ")
            settings.saveSpotifyPending(null)
            val code = uri.getQueryParameter("code")
            val api = api()
            when {
                uri.getQueryParameter("error") != null ->
                    _state.update { it.copy(error = "Spotify didn't sign in: ${uri.getQueryParameter("error")}.") }
                api == null || code == null || pending?.size != 2 || pending[0] != uri.getQueryParameter("state") ->
                    _state.update { it.copy(error = "That sign-in didn't match. Try Sign in again.") }
                else -> runCatching { api.finish(code, pending[1]) }.fold(
                    { t ->
                        tokens = t
                        settings.saveSpotifyTokens(t)
                        _state.update { it.copy(signedIn = true, error = null) }
                        refresh()
                    },
                    { e -> _state.update { it.copy(error = e.message) } },
                )
            }
        }
    }

    fun signOut() {
        scope.launch {
            tokens = null
            settings.saveSpotifyTokens(null)
            _state.update { State(clientId = it.clientId) }
        }
    }

    /** Reads the speakers again. */
    fun refresh() {
        scope.launch {
            val devices = authorized { api, access -> api.devices(access) } ?: return@launch
            _state.update { it.copy(devices = devices, error = null) }
        }
    }

    /** Moves the music to [device]; [done] gets null when Spotify took it, else what went wrong. */
    fun playOn(device: SpotifyDevice, done: (String?) -> Unit) {
        // Show it at once; the next read confirms.
        _state.update { s -> s.copy(devices = s.devices?.map { it.copy(active = it.id == device.id) }) }
        scope.launch {
            var problem: String? = null
            authorized({ problem = it }) { api, access -> api.playOn(access, device) }
            done(problem)
            kotlinx.coroutines.delay(1_500)
            refresh()
        }
    }

    /** Runs [call] with a fresh token, refreshing it (once more after a 401). Null when it failed (and says why). */
    private suspend fun <T> authorized(failed: (String) -> Unit = {}, call: suspend (Spotify, String) -> T): T? {
        val api = api() ?: return null
        val current = lock.withLock {
            val t = tokens ?: return null
            if (t.expiresAt > System.currentTimeMillis()) t else renew(api, t) ?: return null
        }
        return try {
            call(api, current.access)
        } catch (e: SpotifyException) {
            if (!e.signedOut) return fail(e.message, failed)
            val renewed = lock.withLock { renew(api, current) } ?: return null
            runCatching { call(api, renewed.access) }.getOrElse { fail(it.message, failed) }
        }
    }

    private fun <T> fail(message: String?, failed: (String) -> Unit): T? {
        val text = message ?: "Spotify had a problem."
        Log.w(TAG, "Spotify: $text")
        _state.update { it.copy(error = text) }
        failed(text)
        return null
    }

    private suspend fun renew(api: Spotify, old: SpotifyTokens): SpotifyTokens? = try {
        api.refresh(old).also {
            tokens = it
            settings.saveSpotifyTokens(it)
        }
    } catch (e: SpotifyException) {
        if (e.signedOut) {
            tokens = null
            settings.saveSpotifyTokens(null)
            _state.update { it.copy(signedIn = false, devices = null, error = "Spotify signed Couchwire out. Sign in again in Settings.") }
        } else {
            _state.update { it.copy(error = e.message) }
        }
        null
    }
}
