package io.couchwire.core.house

import io.couchwire.core.addons.arr
import io.couchwire.core.addons.lenientJson
import io.couchwire.core.addons.obj
import io.couchwire.core.addons.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime

// The house, through the person's own Home Assistant, on the home network: their Alexa routines (the alexa_devices
// integration makes one button per routine), what's scheduled on their Echos (next alarm, timer and reminder), and a
// way to tell an Echo something in words. The address and the long-lived access token are typed by the person in
// Settings and kept on the tablet only.

/** An Alexa routine, run by pressing its button in Home Assistant. */
data class Routine(val entityId: String, val name: String)

/** An Echo (an Alexa device in Home Assistant), which can be told something in words. */
data class Speaker(val deviceId: String, val name: String)

/** The next alarm, timer or reminder on one Echo. */
data class Scheduled(
    val entityId: String,
    val kind: Kind,
    val at: Instant,
    val device: String?,
    /** What the person called it ("Bins out"), when Alexa has a label. */
    val label: String?,
) {
    enum class Kind(val label: String) { ALARM("Alarm"), TIMER("Timer"), REMINDER("Reminder") }
}

/** Spotify, through Home Assistant's Spotify integration: what's playing, on which speaker, how loud. */
data class Music(
    val entityId: String,
    /** "playing", "paused", "idle", "off"… */
    val state: String,
    val title: String?,
    val artist: String?,
    /** The cover: an address Home Assistant serves, made absolute. */
    val artwork: String?,
    /** The speaker it plays on (a Spotify Connect device), and the ones it could. */
    val source: String?,
    val sources: List<String>,
    /** 0 to 1. */
    val volume: Double?,
) {
    val isPlaying get() = state == "playing"
}

data class House(
    val routines: List<Routine>,
    val schedule: List<Scheduled>,
    val speakers: List<Speaker>,
    val music: Music? = null,
)

class HomeAssistantException(message: String) : IOException(message)

class HomeAssistant(private val http: OkHttpClient, base: HttpUrl, private val token: String) {
    private val api: HttpUrl = base.newBuilder().encodedPath("/api/").build()

    /** Routines, the schedule and the Echos, in one go: two requests. */
    suspend fun house(): House {
        val entities = alexaEntities()
        val states = states()
        return read(entities, states, api)
    }

    /** Spotify: play/pause, next, previous (Home Assistant's media_player actions without data). */
    suspend fun media(music: Music, action: String) {
        call("services/media_player/$action", buildJsonObject { put("entity_id", music.entityId) })
    }

    /** Moves Spotify to another speaker. */
    suspend fun playOn(music: Music, source: String) {
        call("services/media_player/select_source", buildJsonObject {
            put("entity_id", music.entityId)
            put("source", source)
        })
    }

    /** Spotify's volume, 0 to 1. */
    suspend fun volume(music: Music, level: Double) {
        call("services/media_player/volume_set", buildJsonObject {
            put("entity_id", music.entityId)
            put("volume_level", level.coerceIn(0.0, 1.0))
        })
    }

    /** Runs a routine. */
    suspend fun run(routine: Routine) {
        call("services/button/press", buildJsonObject { put("entity_id", routine.entityId) })
    }

    /** Tells an Echo something, as if spoken to it ("Play jazz in the kitchen"). */
    suspend fun say(speaker: Speaker, text: String) {
        call("services/alexa_devices/send_text_command", buildJsonObject {
            put("device_id", speaker.deviceId)
            put("text_command", text)
        })
    }

    /** Checks the address and token: Home Assistant's own "API running" answer. */
    suspend fun check() {
        send(Request.Builder().url(api).get())
    }

    /**
     * Which entities belong to the Alexa integration, with their device: only Home Assistant's templates know that, so
     * one template writes it out as JSON. Names only, never attribute values, so nothing odd can break the JSON.
     */
    private suspend fun alexaEntities(): List<AlexaEntity> {
        val text = call("template", buildJsonObject { put("template", ENTITIES_TEMPLATE) }).decodeToString()
        val list = runCatching { lenientJson.parseToJsonElement(text.trim()) }.getOrNull()
            ?: throw HomeAssistantException("Home Assistant's answer about the Alexa devices couldn't be read")
        return list.arr.mapNotNull { item ->
            val o = item.obj ?: return@mapNotNull null
            AlexaEntity(
                string(o["id"]) ?: return@mapNotNull null, string(o["device_id"]), string(o["device"]),
                spotify = string(o["integration"]) == "spotify",
            )
        }
    }

    private suspend fun states(): Map<String, JsonObject> {
        val bytes = send(Request.Builder().url(api.resolve("states")!!).get())
        return lenientJson.parseToJsonElement(bytes.decodeToString()).arr
            .mapNotNull { it.obj }
            .mapNotNull { o -> string(o["entity_id"])?.let { it to o } }
            .toMap()
    }

    private suspend fun call(path: String, body: JsonObject): ByteArray = send(
        Request.Builder().url(api.resolve(path)!!).post(body.toString().toRequestBody(JSON)),
    )

    private suspend fun send(request: Request.Builder): ByteArray {
        val built = request.header("Authorization", "Bearer $token").build()
        val response = try {
            http.respond(built)
        } catch (e: IOException) {
            throw HomeAssistantException(explain(e))
        }
        if (response.code in 200..299) return response.body
        // Home Assistant says why in its answer ({"message": "..."} or plain text): pass that on.
        val said = response.body.decodeToString().let { text ->
            runCatching { string(lenientJson.parseToJsonElement(text).obj?.get("message")) }.getOrNull() ?: text
        }.trim().take(300)
        throw HomeAssistantException(explain(IOException("The server said ${response.code}"), said.ifEmpty { null }))
    }

    private class Answer(val code: Int, val body: ByteArray)

    /** One request; any answer, with its code (unlike fetchBytes, which turns non-2xx into a bare error). */
    private suspend fun OkHttpClient.respond(request: Request): Answer = kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) = continuation.resumeWith(Result.failure(e))
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val answer = response.use { r -> runCatching { Answer(r.code, r.body.bytes()) } }
                continuation.resumeWith(answer)
            }
        })
    }

    internal data class AlexaEntity(val id: String, val deviceId: String?, val device: String?, val spotify: Boolean = false)

    companion object {
        private val JSON = "application/json".toMediaType()

        /**
         * The person's address as typed ("192.168.1.35:8123", "http://homeassistant.local:8123/"): http:// unless they
         * said otherwise, port 8123 when there's no port and no scheme. Null when it isn't an address.
         */
        fun address(typed: String): HttpUrl? {
            val text = typed.trim().trimEnd('/')
            if (text.isEmpty()) return null
            val withScheme = if (text.contains("://")) text else {
                val hasPort = Regex(""":\d+$""").containsMatchIn(text.substringBefore('/'))
                "http://" + (if (hasPort) text else "$text:8123")
            }
            return withScheme.toHttpUrlOrNull()?.newBuilder()?.encodedPath("/")?.build()
        }

        // Every entity of the Alexa integration, its device's id and the name the person gave the device; and Spotify's
        // media players.
        internal const val ENTITIES_TEMPLATE = """{% set ns = namespace(items=[]) %}""" +
            """{% for e in integration_entities('alexa_devices') %}""" +
            """{% set d = device_id(e) %}""" +
            """{% set ns.items = ns.items + [{'id': e, 'device_id': d, 'device': (device_attr(d, 'name_by_user') or device_attr(d, 'name')) if d else none}] %}""" +
            """{% endfor %}""" +
            """{% for e in integration_entities('spotify') | select('match', 'media_player\\.') %}""" +
            """{% set ns.items = ns.items + [{'id': e, 'integration': 'spotify'}] %}""" +
            """{% endfor %}{{ ns.items | to_json }}"""

        private val UNSET = setOf("unavailable", "unknown", "none", "")

        internal fun read(entities: List<AlexaEntity>, states: Map<String, JsonObject>, api: HttpUrl? = null): House {
            val music = entities.filter { it.spotify }.mapNotNull { e -> states[e.id]?.let { music(e.id, it, api) } }
                // With several Spotify accounts, the one playing.
                .sortedBy { if (it.isPlaying) 0 else 1 }.firstOrNull()
            val routines = mutableListOf<Routine>()
            val schedule = mutableListOf<Scheduled>()
            val speakers = linkedMapOf<String, Speaker>()
            for (entity in entities.filterNot { it.spotify }) {
                val state = states[entity.id]
                val attributes = state?.get("attributes").obj
                val name = string(attributes?.get("friendly_name")) ?: entity.id.substringAfter('.')
                when (entity.id.substringBefore('.')) {
                    "button" -> if (!isRestart(entity.id, name)) {
                        routines += Routine(entity.id, routineName(name, entity.device))
                    }
                    "sensor" -> {
                        val kind = kindOf(entity.id, string(attributes?.get("device_class"))) ?: continue
                        val at = time(string(state?.get("state"))) ?: continue
                        schedule += Scheduled(entity.id, kind, at, entity.device, label(attributes))
                    }
                    // An Echo has a Speak and an Announce entity: that's how a device that can be talked to shows.
                    "notify" -> if (entity.deviceId != null) {
                        speakers.getOrPut(entity.deviceId) { Speaker(entity.deviceId, entity.device ?: name) }
                    }
                }
            }
            return House(
                routines = routines.distinctBy { it.entityId }.sortedBy { it.name.lowercase() },
                schedule = schedule.sortedBy { it.at },
                speakers = speakers.values.sortedBy { it.name.lowercase() },
                music = music,
            )
        }

        private fun music(id: String, state: JsonObject, api: HttpUrl?): Music {
            val a = state["attributes"].obj
            val picture = string(a?.get("entity_picture"))
            return Music(
                entityId = id,
                state = string(state["state"]) ?: "unknown",
                title = text(a?.get("media_title")),
                artist = text(a?.get("media_artist")),
                // Home Assistant gives its own proxy's path ("/api/media_player_proxy/…?token=…").
                artwork = when {
                    picture == null -> null
                    picture.startsWith("/") && api != null -> api.resolve(picture)?.toString()
                    else -> picture
                },
                source = text(a?.get("source")),
                sources = a?.get("source_list").arr.mapNotNull { string(it) },
                volume = (a?.get("volume_level") as? JsonPrimitive)?.content?.toDoubleOrNull(),
            )
        }

        /** Each Echo also has a Restart button; that isn't a routine. */
        private fun isRestart(id: String, name: String) =
            id.endsWith("_restart") || name.endsWith(" Restart", ignoreCase = true) || name.equals("Restart", ignoreCase = true)

        /** "Kitchen Echo Good morning" → "Good morning" when the button carries its device's name. */
        private fun routineName(name: String, device: String?): String {
            if (device != null && name.startsWith("$device ", ignoreCase = true)) return name.substring(device.length + 1)
            return name
        }

        private fun kindOf(id: String, deviceClass: String?): Scheduled.Kind? {
            if (deviceClass != null && deviceClass != "timestamp") return null
            // Entity ids follow Home Assistant's language: English, Spanish and Portuguese words are known.
            return when {
                id.contains("alarm") -> Scheduled.Kind.ALARM
                id.contains("timer") || id.contains("temporizador") -> Scheduled.Kind.TIMER
                id.contains("reminder") || id.contains("recordatorio") || id.contains("lembrete") -> Scheduled.Kind.REMINDER
                else -> null
            }
        }

        private fun time(state: String?): Instant? {
            if (state == null || state.lowercase() in UNSET) return null
            return runCatching { OffsetDateTime.parse(state).toInstant() }.getOrNull()
                ?: runCatching { Instant.parse(state) }.getOrNull()
        }

        /** The reminder's or alarm's own words, from whichever attribute the integration puts them in. */
        private fun label(attributes: JsonObject?): String? {
            attributes ?: return null
            return LABEL_KEYS.firstNotNullOfOrNull { key -> text(attributes[key]) }
        }

        private val LABEL_KEYS = listOf("label", "reminder_label", "reminder", "alarm_label", "timer_label")

        private fun text(value: JsonElement?): String? =
            (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() !in UNSET }

        private fun explain(e: IOException, detail: String? = null): String {
            val said = e.message.orEmpty()
            val why = detail?.let { ": $it" } ?: "."
            return when {
                said.contains("401") -> "Home Assistant didn't accept the token. Make a new long-lived token in your Home Assistant profile and save it in Settings."
                said.contains("400") -> "Home Assistant refused it (400)$why"
                said.contains("404") -> "Home Assistant doesn't know that (404)$why"
                said.startsWith("The server said") -> "Home Assistant had a problem (${said.removePrefix("The server said ")})$why"
                else -> "Couldn't reach Home Assistant. Is the tablet on the home Wi-Fi, and is the address right?"
            }
        }
    }
}
