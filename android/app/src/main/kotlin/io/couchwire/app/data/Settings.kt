package io.couchwire.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** The TV in use and the app's settings, in the app's private storage (DataStore). */
class Settings(private val context: Context) {
    data class Tv(val ip: String?, val name: String?, val clientKey: String?, val macs: List<String>)

    private object Key {
        val tvIp = stringPreferencesKey("tvIP")
        val tvName = stringPreferencesKey("tvName")
        val tvClientKey = stringPreferencesKey("tvClientKey")
        val tvMacs = stringPreferencesKey("tvMACs")
        val quality = stringPreferencesKey("preferredQuality")
        val tmdbKey = stringPreferencesKey("tmdbKey")
        val watching = stringPreferencesKey("watching")
        val overLockScreen = booleanPreferencesKey("overLockScreen")
        val awakeWhileCharging = booleanPreferencesKey("awakeWhileCharging")
        val dismissed = stringSetPreferencesKey("dismissedPicks")
        val recentSearches = stringPreferencesKey("recentSearches")
        val houseAddress = stringPreferencesKey("homeAssistantAddress")
        val houseToken = stringPreferencesKey("homeAssistantToken")
        val houseRoutines = stringPreferencesKey("houseRoutines")
        val jamLink = stringPreferencesKey("spotifyJamLink")
        val spotifyClientId = stringPreferencesKey("spotifyClientId")
        val spotifyAccess = stringPreferencesKey("spotifyAccess")
        val spotifyRefresh = stringPreferencesKey("spotifyRefresh")
        val spotifyExpiresAt = stringPreferencesKey("spotifyExpiresAt")
        val spotifyPending = stringPreferencesKey("spotifyPendingSignIn")
        val wall = stringPreferencesKey("wall")
        val spotifySpeakers = stringPreferencesKey("spotifySpeakers")
        val calendars = stringPreferencesKey("calendars")
    }

    /** The wall tablet's settings (appearance, resting screen, weather place, second clock), as JSON. */
    /** The Spotify speakers the app shows, as JSON ([{"id","name"}]); null: all of them. */
    suspend fun spotifySpeakers(): String? = context.settingsStore.data.first()[Key.spotifySpeakers]
    suspend fun saveSpotifySpeakers(json: String?) = context.settingsStore.edit {
        if (json == null) it.remove(Key.spotifySpeakers) else it[Key.spotifySpeakers] = json
    }

    suspend fun wall(): String? = context.settingsStore.data.first()[Key.wall]
    suspend fun saveWall(json: String) = context.settingsStore.edit { it[Key.wall] = json }

    /** The calendars' names and secret iCal addresses, as JSON. Kept only here: never logged, never in the backup file. */
    suspend fun calendars(): String? = context.settingsStore.data.first()[Key.calendars]
    suspend fun saveCalendars(json: String) = context.settingsStore.edit { it[Key.calendars] = json }

    suspend fun tv(): Tv {
        val prefs = context.settingsStore.data.first()
        return Tv(
            ip = prefs[Key.tvIp],
            name = prefs[Key.tvName],
            clientKey = prefs[Key.tvClientKey],
            macs = prefs[Key.tvMacs]?.split(",")?.filter { it.isNotBlank() }.orEmpty(),
        )
    }

    /** A new TV: its address and name; the key and MACs of any other TV are forgotten. */
    suspend fun useTv(ip: String, name: String?) = context.settingsStore.edit { prefs ->
        if (prefs[Key.tvIp] != ip) {
            prefs.remove(Key.tvClientKey)
            prefs.remove(Key.tvMacs)
        }
        prefs[Key.tvIp] = ip
        name?.let { prefs[Key.tvName] = it } ?: prefs.remove(Key.tvName)
    }

    suspend fun forgetTv() = context.settingsStore.edit { prefs ->
        listOf(Key.tvIp, Key.tvName, Key.tvClientKey, Key.tvMacs).forEach { prefs.remove(it) }
    }

    suspend fun saveClientKey(key: String) = context.settingsStore.edit { it[Key.tvClientKey] = key }
    suspend fun saveMacs(macs: List<String>) = context.settingsStore.edit { it[Key.tvMacs] = macs.joinToString(",") }

    suspend fun quality(): String = context.settingsStore.data.first()[Key.quality] ?: "auto"
    suspend fun saveQuality(quality: String) = context.settingsStore.edit { it[Key.quality] = quality }

    /** The person's own TMDB key (cast pages); typed by them, kept only here. */
    suspend fun tmdbKey(): String? = context.settingsStore.data.first()[Key.tmdbKey]
    suspend fun saveTmdbKey(value: String?) = context.settingsStore.edit {
        if (value.isNullOrBlank()) it.remove(Key.tmdbKey) else it[Key.tmdbKey] = value.trim()
    }

    /** The person's Home Assistant: its address and their long-lived token, typed by them, kept only here. */
    suspend fun homeAssistant(): Pair<String, String>? {
        val prefs = context.settingsStore.data.first()
        val address = prefs[Key.houseAddress] ?: return null
        val token = prefs[Key.houseToken] ?: return null
        return address to token
    }
    suspend fun saveHomeAssistant(address: String?, token: String?) = context.settingsStore.edit {
        if (address.isNullOrBlank() || token.isNullOrBlank()) {
            it.remove(Key.houseAddress)
            it.remove(Key.houseToken)
        } else {
            it[Key.houseAddress] = address.trim()
            it[Key.houseToken] = token.trim()
        }
    }

    /** The scenes on Home, in order, as JSON ([HouseModel.Chosen]). */
    suspend fun houseRoutines(): String? = context.settingsStore.data.first()[Key.houseRoutines]
    suspend fun saveHouseRoutines(json: String) = context.settingsStore.edit { it[Key.houseRoutines] = json }

    /** The Spotify Jam invite link pasted by the person, shown as a QR code from Home's Music card. */
    suspend fun jamLink(): String? = context.settingsStore.data.first()[Key.jamLink]
    suspend fun saveJamLink(value: String?) = context.settingsStore.edit {
        if (value.isNullOrBlank()) it.remove(Key.jamLink) else it[Key.jamLink] = value.trim()
    }

    /** The person's Spotify developer app (its Client ID, not a secret) and the tokens from signing in, kept only here. */
    suspend fun spotifyClientId(): String? = context.settingsStore.data.first()[Key.spotifyClientId]
    suspend fun saveSpotifyClientId(value: String?) = context.settingsStore.edit {
        if (value.isNullOrBlank()) it.remove(Key.spotifyClientId) else it[Key.spotifyClientId] = value.trim()
    }

    suspend fun spotifyTokens(): io.couchwire.core.spotify.SpotifyTokens? {
        val prefs = context.settingsStore.data.first()
        return io.couchwire.core.spotify.SpotifyTokens(
            access = prefs[Key.spotifyAccess] ?: return null,
            refresh = prefs[Key.spotifyRefresh] ?: return null,
            expiresAt = prefs[Key.spotifyExpiresAt]?.toLongOrNull() ?: 0,
        )
    }
    suspend fun saveSpotifyTokens(tokens: io.couchwire.core.spotify.SpotifyTokens?) = context.settingsStore.edit {
        if (tokens == null) {
            listOf(Key.spotifyAccess, Key.spotifyRefresh, Key.spotifyExpiresAt).forEach { key -> it.remove(key) }
        } else {
            it[Key.spotifyAccess] = tokens.access
            it[Key.spotifyRefresh] = tokens.refresh
            it[Key.spotifyExpiresAt] = tokens.expiresAt.toString()
        }
    }

    /** A sign-in waiting for Spotify to send the person back: "state verifier". */
    suspend fun spotifyPending(): String? = context.settingsStore.data.first()[Key.spotifyPending]
    suspend fun saveSpotifyPending(value: String?) = context.settingsStore.edit {
        if (value == null) it.remove(Key.spotifyPending) else it[Key.spotifyPending] = value
    }

    /** The profiles on the couch now (ids). */
    suspend fun watching(): Set<String> =
        context.settingsStore.data.first()[Key.watching]?.split(",")?.filter { it.isNotBlank() }?.toSet().orEmpty()
    suspend fun saveWatching(ids: Set<String>) = context.settingsStore.edit { it[Key.watching] = ids.joinToString(",") }

    /** Couchwire on top of the lock screen (everything else still needs the PIN). On unless turned off. */
    suspend fun overLockScreen(): Boolean = context.settingsStore.data.first()[Key.overLockScreen] ?: true
    suspend fun saveOverLockScreen(value: Boolean) = context.settingsStore.edit { it[Key.overLockScreen] = value }

    suspend fun awakeWhileCharging(): Boolean = context.settingsStore.data.first()[Key.awakeWhileCharging] ?: true
    suspend fun saveAwakeWhileCharging(value: Boolean) = context.settingsStore.edit { it[Key.awakeWhileCharging] = value }

    /** Titles dismissed from For you, as "profileId|contentId". */
    suspend fun dismissed(): Set<String> = context.settingsStore.data.first()[Key.dismissed].orEmpty()
    suspend fun dismiss(keys: Collection<String>) = context.settingsStore.edit {
        it[Key.dismissed] = it[Key.dismissed].orEmpty() + keys
    }

    /** The last searches, newest first. */
    suspend fun recentSearches(): List<String> =
        context.settingsStore.data.first()[Key.recentSearches]?.split("\n")?.filter { it.isNotBlank() }.orEmpty()
    suspend fun saveRecentSearches(list: List<String>) = context.settingsStore.edit {
        if (list.isEmpty()) it.remove(Key.recentSearches) else it[Key.recentSearches] = list.joinToString("\n")
    }

    suspend fun eraseAll() = context.settingsStore.edit { it.clear() }
}
