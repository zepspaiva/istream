package io.couchwire.core.spotify

import io.couchwire.core.addons.arr
import io.couchwire.core.addons.bool
import io.couchwire.core.addons.int
import io.couchwire.core.addons.lenientJson
import io.couchwire.core.addons.obj
import io.couchwire.core.addons.string
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

// Spotify's Web API, for what the tablet's Spotify app doesn't tell other apps: which speaker (Spotify Connect device)
// it plays on, the other speakers, moving the music to one, and the person's playlists, to start one. Signed in with
// the person's own Spotify developer app (its Client ID, no secret: PKCE), the tokens kept on the tablet.

data class SpotifyDevice(val id: String, val name: String, val type: String, val active: Boolean, val volume: Int?)

/** One of the person's playlists (their own and the ones they follow). */
data class SpotifyPlaylist(val id: String, val name: String, val uri: String, val image: String?, val owner: String?, val songs: Int?)

data class SpotifyTokens(val access: String, val refresh: String, val expiresAt: Long)

class SpotifyException(message: String, val signedOut: Boolean = false, val needsSignIn: Boolean = false) : IOException(message)

class Spotify(
    private val http: OkHttpClient,
    private val clientId: String,
    private val api: HttpUrl = "https://api.spotify.com/v1/".toHttpUrl(),
    private val accounts: HttpUrl = "https://accounts.spotify.com/".toHttpUrl(),
) {
    /** A sign-in in progress: the page to open, and what's needed to finish it when Spotify sends the person back. */
    data class SignIn(val url: String, val verifier: String, val state: String)

    fun signIn(): SignIn {
        val verifier = random(64)
        val state = random(16)
        val challenge = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val url = accounts.newBuilder().addPathSegments("authorize")
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("scope", SCOPES)
            .addQueryParameter("state", state)
            .build()
        return SignIn(url.toString(), verifier, state)
    }

    /** Finishes the sign-in with the code Spotify sent back. */
    suspend fun finish(code: String, verifier: String): SpotifyTokens = token(
        FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", REDIRECT_URI)
            .add("client_id", clientId)
            .add("code_verifier", verifier)
            .build(),
        previousRefresh = null,
    )

    suspend fun refresh(tokens: SpotifyTokens): SpotifyTokens = token(
        FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", tokens.refresh)
            .add("client_id", clientId)
            .build(),
        previousRefresh = tokens.refresh,
    )

    private suspend fun token(form: FormBody, previousRefresh: String?): SpotifyTokens {
        val (code, body) = send(Request.Builder().url(accounts.resolve("api/token")!!).post(form).build())
        val json = runCatching { lenientJson.parseToJsonElement(body).obj }.getOrNull()
        if (code !in 200..299 || json == null) {
            val error = string(json?.get("error"))
            throw SpotifyException(
                "Spotify didn't sign in (${string(json?.get("error_description")) ?: error ?: code}).",
                signedOut = error == "invalid_grant" || error == "invalid_client",
            )
        }
        val access = string(json["access_token"]) ?: throw SpotifyException("Spotify sent no token.")
        // Spotify may send a new refresh token each time; keep the old one when it doesn't.
        val refresh = string(json["refresh_token"]) ?: previousRefresh ?: throw SpotifyException("Spotify sent no refresh token.")
        val seconds = int(json["expires_in"]) ?: 3600
        return SpotifyTokens(access, refresh, System.currentTimeMillis() + (seconds - 60) * 1000L)
    }

    /** Every speaker Spotify can play on now (the active one marked). */
    suspend fun devices(access: String): List<SpotifyDevice> {
        val json = get("me/player/devices", access) ?: return emptyList()
        return json["devices"].arr.mapNotNull { item ->
            val o = item.obj ?: return@mapNotNull null
            SpotifyDevice(
                id = string(o["id"]) ?: return@mapNotNull null,
                name = string(o["name"]) ?: "Speaker",
                type = string(o["type"]) ?: "",
                active = bool(o["is_active"]) == true,
                volume = int(o["volume_percent"]),
            )
        }
    }

    /** Moves the music to [device] and keeps it playing. */
    suspend fun playOn(access: String, device: SpotifyDevice) {
        val body = buildJsonObject {
            put("device_ids", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive(device.id)) })
            put("play", true)
        }
        val (code, text) = send(
            Request.Builder().url(api.resolve("me/player")!!).header("Authorization", "Bearer $access")
                .put(body.toString().toRequestBody(JSON)).build(),
        )
        if (code !in 200..299) throw problem(code, text)
    }

    /** The person's playlists, as Spotify orders them (up to [max]). */
    suspend fun playlists(access: String, max: Int = 100): List<SpotifyPlaylist> {
        val all = mutableListOf<SpotifyPlaylist>()
        var offset = 0
        while (all.size < max) {
            val json = get("me/playlists?limit=50&offset=$offset", access) ?: break
            val page = playlistsPage(json)
            all += page
            if (page.size < 50 || json["next"]?.let(::string) == null) break
            offset += 50
        }
        return all.take(max)
    }

    /** Plays a playlist (or album) from the start, on [deviceId] or wherever Spotify plays now. */
    suspend fun playContext(access: String, uri: String, deviceId: String?) {
        val url = api.resolve("me/player/play")!!.newBuilder().apply { if (deviceId != null) addQueryParameter("device_id", deviceId) }.build()
        val body = buildJsonObject { put("context_uri", uri) }
        val (code, text) = send(
            Request.Builder().url(url).header("Authorization", "Bearer $access").put(body.toString().toRequestBody(JSON)).build(),
        )
        if (code !in 200..299) throw problem(code, text)
    }

    private suspend fun get(path: String, access: String): JsonObject? {
        val (code, text) = send(Request.Builder().url(api.resolve(path)!!).header("Authorization", "Bearer $access").get().build())
        if (code == 204) return null
        if (code !in 200..299) throw problem(code, text)
        return runCatching { lenientJson.parseToJsonElement(text).obj }.getOrNull()
    }

    private fun problem(code: Int, text: String): SpotifyException {
        val message = runCatching { string(lenientJson.parseToJsonElement(text).obj?.get("error").obj?.get("message")) }.getOrNull()
        return when {
            // Signed in before Couchwire asked to read playlists: the sign-in has to be done again.
            code == 403 && message?.contains("scope", ignoreCase = true) == true ->
                SpotifyException("Sign in to Spotify again in Settings, so Couchwire can read your playlists.", needsSignIn = true)
            code == 401 -> SpotifyException("Spotify signed Couchwire out. Sign in again in Settings.", signedOut = true)
            code == 403 -> SpotifyException("Spotify refused: ${message ?: "is your account added under User Management in your developer app?"}")
            code == 404 -> SpotifyException(message?.takeIf { it.contains("device", ignoreCase = true) }?.let { "No speaker is playing: choose one under Speakers." } ?: "That speaker isn't available any more.")
            else -> SpotifyException("Spotify had a problem ($code${message?.let { ": $it" } ?: ""}).")
        }
    }

    private suspend fun send(request: Request): Pair<Int, String> = suspendCancellableCoroutine { continuation ->
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) =
                continuation.resumeWith(Result.failure(SpotifyException("Couldn't reach Spotify.")))
            override fun onResponse(call: Call, response: Response) {
                continuation.resumeWith(response.use { r -> runCatching { r.code to r.body.string() } })
            }
        })
    }

    companion object {
        /** Add this, exactly, to the developer app's Redirect URIs. */
        const val REDIRECT_URI = "couchwire-spotify://callback"
        const val SCOPES = "user-read-playback-state user-modify-playback-state playlist-read-private playlist-read-collaborative"

        /** A page of GET me/playlists. Spotify renamed the playlist's `tracks` to `items` in 2026; both are read. */
        fun playlistsPage(json: JsonObject): List<SpotifyPlaylist> = json["items"].arr.mapNotNull { item ->
            val o = item.obj ?: return@mapNotNull null
            val count = (o["items"].obj ?: o["tracks"].obj)?.let { int(it["total"]) }
            SpotifyPlaylist(
                id = string(o["id"]) ?: return@mapNotNull null,
                name = string(o["name"]) ?: "Playlist",
                uri = string(o["uri"]) ?: return@mapNotNull null,
                image = o["images"].arr.firstNotNullOfOrNull { string(it.obj?.get("url")) },
                owner = string(o["owner"].obj?.get("display_name")),
                songs = count,
            )
        }
        private val JSON = "application/json".toMediaType()

        private fun random(bytes: Int): String {
            val data = ByteArray(bytes).also { SecureRandom().nextBytes(it) }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(data)
        }
    }
}
