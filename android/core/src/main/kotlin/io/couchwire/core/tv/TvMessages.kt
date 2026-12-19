package io.couchwire.core.tv

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

// What the Couchwire TV app tells the device over LG's app-to-app channel (tv/web/channel.js).

internal val tvJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

/** What the device knows the video as: for saving the place. */
@Serializable
data class PlayerRef(val type: String? = null, val contentId: String, val videoId: String)

/** What the TV shows. `screen`: home, intro (the start screen), playing or paused. */
@Serializable
data class PlayerState(
    val screen: String,
    val title: String? = null,
    val show: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val label: String? = null,
    val url: String? = null,
    val ref: PlayerRef? = null,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val buffering: Boolean? = null,
) {
    val isActive get() = screen == "intro" || screen == "playing" || screen == "paused"
    val isPlaying get() = screen == "playing"
    val artworkUrl: String? get() = listOf(backdrop, poster).firstOrNull { it != null && it.startsWith("http") }
    val name: String get() = show ?: title ?: ""

    /** "S2 E3 · Office Olympics" */
    val episodeLine: String?
        get() {
            if (season == null || episode == null) return null
            return "S$season E$episode" + (episodeTitle?.let { " · $it" } ?: "")
        }

    companion object {
        /** Parses one of the channel's messages (`type: "state"`). */
        fun from(payload: JsonObject): PlayerState? =
            runCatching { tvJson.decodeFromJsonElement(serializer(), payload) }.getOrNull()
    }
}

@Serializable
data class PlayerTrack(val name: String, val lang: String? = null, val on: Boolean = false)

@Serializable
data class PlayerTracks(val audio: List<PlayerTrack> = emptyList(), val subs: List<PlayerTrack> = emptyList()) {
    companion object {
        val NONE = PlayerTracks()

        /** Parses one of the channel's messages (`type: "tracks"`). */
        fun from(payload: JsonObject): PlayerTracks? =
            runCatching { tvJson.decodeFromJsonElement(serializer(), payload) }.getOrNull()
    }
}
