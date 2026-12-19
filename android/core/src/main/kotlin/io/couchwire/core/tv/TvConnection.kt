package io.couchwire.core.tv

import io.couchwire.core.model.TvInput
import io.couchwire.core.subs.Cue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

class TvException(message: String) : Exception(message)

/**
 * The device talking to the TV itself: LG's remote control API (a WebSocket on the TV, ports 3000 and 3001) with this
 * device's pairing key, then LG's app-to-app channel into the Couchwire TV app (tv/web/channel.js). Through the channel
 * the device sends what to play and how, and hears what the TV shows; the remote API itself opens apps and inputs,
 * sets the volume and turns the TV off. Waking it is a Wake-on-LAN packet.
 *
 * Mirrors ios/Couchwire/Model/TVConnection.swift. Everything that changes the connection runs on one thread at a time
 * ([confined]); the flows can be read from anywhere.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TvConnection(
    private val scope: CoroutineScope,
    /** Where to reach a TV at this address, in order: ws on 3000, then wss on 3001. Tests point it elsewhere. */
    private val endpoints: (String) -> List<String> = { ip -> listOf("ws://$ip:3000", "wss://$ip:3001") },
    private val log: (String) -> Unit = {},
    private val client: OkHttpClient = tvClient(),
    /** How long the TV may take to answer a registration (the pairing prompt waits for its remote). */
    private val registerTimeoutMs: Long = 60_000,
) {
    enum class Status { UNKNOWN, CONNECTING, OFF, NEEDS_PAIRING, WAITING_FOR_APP, CONNECTED }

    /**
     * What the TV says of its power. In standby an LG TV keeps its remote API open, so being connected doesn't mean
     * it's on: STANDBY is connected but off. UNKNOWN: not connected, or a TV that doesn't say.
     */
    enum class Power { UNKNOWN, ON, STANDBY }

    private val confined = Dispatchers.Default.limitedParallelism(1)

    private val _status = MutableStateFlow(Status.UNKNOWN)
    private val _state = MutableStateFlow<PlayerState?>(null)
    private val _tracks = MutableStateFlow(PlayerTracks.NONE)
    val status: StateFlow<Status> = _status.asStateFlow()
    val state: StateFlow<PlayerState?> = _state.asStateFlow()
    val tracks: StateFlow<PlayerTracks> = _tracks.asStateFlow()
    private val _power = MutableStateFlow(Power.UNKNOWN)
    val power: StateFlow<Power> = _power.asStateFlow()

    val isConnected get() = status.value == Status.CONNECTED
    /** Registered with the TV (it's on), whether or not the Couchwire TV app is open. */
    val isReachable get() = status.value == Status.CONNECTED || status.value == Status.WAITING_FOR_APP
    /** Reachable and not in standby. */
    val isOn get() = isReachable && power.value != Power.STANDBY
    /** Something is open in the TV app's player. */
    val nowPlaying: PlayerState? get() = state.value?.takeIf { isConnected && it.isActive }

    /** The TV's address and the key it gave this device. */
    @Volatile var ip: String? = null
    @Volatile var clientKey: String? = null
    /** The TV's network cards, for waking it (the TV app tells them when the device joins). */
    @Volatile var macs: List<String> = emptyList()
    var onNewKey: ((String) -> Unit)? = null
    var onMacs: ((List<String>) -> Unit)? = null
    var onState: ((PlayerState) -> Unit)? = null
    /** The TV couldn't read a subtitle file itself: read it and send its lines ([sendCues]). */
    var onNeedSubtitle: ((String) -> Unit)? = null

    /** Why the TV last refused the app-to-app channel, if it did (shown when the TV app never answers). */
    @Volatile var appError: String? = null
        private set

    private var socket: WebSocket? = null
    private var reader: Job? = null
    private var monitor: Job? = null
    private var lastAttempt = 0L
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject>>()

    // MARK: Staying connected

    /** While the app is in front: connect, and keep trying every few seconds when the TV is off or its app closed. */
    fun start() {
        scope.launch(confined) {
            if (monitor?.isActive == true) return@launch
            monitor = scope.launch(confined) {
                while (isActive) {
                    connectIfNeeded()
                    delay(4_000)
                }
            }
        }
    }

    fun stop() {
        scope.launch(confined) {
            monitor?.cancel()
            monitor = null
            drop(Status.UNKNOWN)
        }
    }

    /** Now (say right after waking the TV), unless a try is under way or was just made. */
    suspend fun connectIfNeeded() = withContext(confined) {
        if (socket != null || status.value == Status.CONNECTING || ip == null) return@withContext
        if (System.currentTimeMillis() - lastAttempt <= 2_000) return@withContext
        connect()
    }

    private sealed interface Event {
        data class Text(val json: JsonObject) : Event
        data class Closed(val reason: String) : Event
    }

    private suspend fun connect() {
        val ip = ip ?: return
        lastAttempt = System.currentTimeMillis()
        _status.value = Status.CONNECTING
        for (address in endpoints(ip)) {
            val events = Channel<Event>(Channel.UNLIMITED)
            val ws = runCatching { client.newWebSocket(Request.Builder().url(address).build(), Listener(events)) }
                .getOrNull() ?: continue
            try {
                register(ws, events)
                socket = ws
                _status.value = Status.WAITING_FOR_APP
                log("connected to the TV at $address")
                read(ws, events)
                watchPower()
                joinApp()
                return
            } catch (e: Exception) {
                ws.cancel()
                log("TV at $address: ${e.message}")
                if (status.value == Status.NEEDS_PAIRING) return
            }
        }
        _status.value = Status.OFF
    }

    /** LG's handshake: the registration with the saved key (the TV asks on screen when it doesn't know it). */
    private suspend fun register(ws: WebSocket, events: Channel<Event>) {
        val payload = buildJsonObject {
            put("forcePairing", false)
            put("pairingType", "PROMPT")
            put("manifest", SsapManifest.json)
            clientKey?.let { put("client-key", it) }
        }
        send(ws, buildJsonObject { put("type", "register"); put("id", "register"); put("payload", payload) })
        val done = withTimeoutOrNull(registerTimeoutMs) {
            for (event in events) {
                val message = when (event) {
                    is Event.Closed -> throw TvException(event.reason)
                    is Event.Text -> event.json
                }
                val type = message.str("type")
                val body = message["payload"] as? JsonObject
                if (type == "registered") {
                    val key = body?.str("client-key")
                    if (key != null && key != clientKey) {
                        clientKey = key
                        onNewKey?.invoke(key)
                    }
                    return@withTimeoutOrNull true
                }
                if (type == "response" && body?.str("pairingType") == "PROMPT") _status.value = Status.NEEDS_PAIRING
                if (type == "error") throw TvException(message.str("error") ?: "The TV refused this device")
            }
            throw TvException("The TV closed the connection")
        }
        if (done == null) throw TvException("The TV didn't answer")
    }

    /** LG's app-to-app channel into the TV app: answers "waiting" until the app is open, then "connected". */
    private fun joinApp() {
        val ws = socket ?: return
        send(ws, buildJsonObject {
            put("type", "subscribe"); put("id", "app"); put("uri", "ssap://webapp/connectToApp")
            put("payload", buildJsonObject { put("appId", APP_ID) })
        })
    }

    /** The TV's power state, now and whenever it changes (on, standby, screen off). */
    private fun watchPower() {
        val ws = socket ?: return
        send(ws, buildJsonObject {
            put("type", "subscribe"); put("id", "power"); put("uri", "ssap://com.webos.service.tvpower/power/getPowerState")
        })
    }

    private fun read(ws: WebSocket, events: Channel<Event>) {
        reader?.cancel()
        reader = scope.launch(confined) {
            for (event in events) {
                when (event) {
                    is Event.Text -> handle(event.json)
                    is Event.Closed -> {
                        if (socket === ws) {
                            log("the TV closed the connection: ${event.reason}")
                            drop(Status.UNKNOWN)
                        }
                        return@launch
                    }
                }
            }
        }
    }

    private fun handle(message: JsonObject) {
        val type = message.str("type")
        val body = message["payload"] as? JsonObject ?: JsonObject(emptyMap())
        val id = message.str("id")
        if (id != null) {
            pending.remove(id)?.let { waiting ->
                if (type == "error" || body.bool("returnValue") == false) {
                    waiting.completeExceptionally(
                        TvException(message.str("error") ?: body.str("errorText") ?: "The TV said no"),
                    )
                } else {
                    waiting.complete(body)
                }
                return
            }
        }
        if (id == "power") {
            if (type == "error" || body.bool("returnValue") == false) return
            val next = powerFrom(body.str("state"), body.str("processing"))
            if (next != _power.value) log("TV power: ${body.str("state")}${body.str("processing")?.let { " ($it)" } ?: ""}")
            _power.value = next
            return
        }
        if (id == "app") {
            if (type == "error" || body.bool("returnValue") == false) {
                // The TV app closed, isn't installed, or the TV won't let this device in: ask again in a moment.
                appError = message.str("error") ?: body.str("errorText") ?: "refused"
                _status.value = Status.WAITING_FOR_APP
                _state.value = null
                scope.launch(confined) {
                    delay(3_000)
                    joinApp()
                }
                return
            }
            when (body.str("state") ?: "") {
                "CONNECTED" -> {
                    appError = null
                    _status.value = Status.CONNECTED
                    log("joined the Couchwire TV app")
                    sendToApp(buildJsonObject { put("type", "hello") })
                }
                "WAITING_FOR_APP" -> _status.value = Status.WAITING_FOR_APP
                "" -> Unit
                else -> {
                    // DISCONNECTED or anything else: the app went away.
                    _status.value = Status.WAITING_FOR_APP
                    _state.value = null
                }
            }
            return
        }
        if (type == "p2p") {
            when (body.str("type")) {
                "state" -> PlayerState.from(body)?.let { decoded ->
                    _state.value = decoded
                    onState?.invoke(decoded)
                }
                "tracks" -> PlayerTracks.from(body)?.let { _tracks.value = it }
                "needSubtitle" -> body.str("url")?.let { onNeedSubtitle?.invoke(it) }
                "device" -> {
                    val list = (body["macs"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
                    if (list.isNotEmpty() && list != macs) {
                        macs = list
                        onMacs?.invoke(list)
                    }
                }
            }
        }
    }

    private fun drop(next: Status) {
        for (id in pending.keys.toList()) pending.remove(id)?.completeExceptionally(TvException("The TV went away"))
        reader?.cancel()
        reader = null
        socket?.close(1001, null)
        socket = null
        _state.value = null
        _tracks.value = PlayerTracks.NONE
        _power.value = Power.UNKNOWN
        if (status.value != Status.NEEDS_PAIRING || next != Status.UNKNOWN) _status.value = next
    }

    // MARK: Talking to the Couchwire TV app

    private fun sendToApp(payload: JsonObject) {
        val ws = socket ?: return
        val body = JsonObject(payload + mapOf("v" to JsonPrimitive(1), "id" to JsonPrimitive(nextId.getAndIncrement())))
        send(ws, buildJsonObject { put("type", "p2p"); put("to", APP_ID); put("payload", body) })
    }

    /** Plays a video: the params ContentService prepared (the play message). */
    fun play(params: JsonObject) {
        if (!isConnected) throw TvException("The TV app isn't connected")
        sendToApp(buildJsonObject { put("type", "play"); put("params", params) })
    }

    fun togglePause() = control("toggle")
    fun stopVideo() = control("stop")
    fun seekTo(seconds: Double) = control("seek") { put("to", seconds) }
    fun seekBy(seconds: Double) = control("seek") { put("by", seconds) }

    private fun control(action: String, extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) =
        sendToApp(buildJsonObject { put("type", "control"); put("action", action); extra() })

    fun chooseAudio(index: Int) = sendToApp(buildJsonObject { put("type", "audio"); put("index", index) })

    /** -1: off */
    fun chooseSubtitle(index: Int) = sendToApp(buildJsonObject { put("type", "subs"); put("index", index) })

    /** A subtitle's lines for the TV, 250 at a time (the first part replaces, the next ones add). */
    fun sendCues(url: String, cues: List<Cue>) {
        val parts = if (cues.isEmpty()) listOf(emptyList()) else cues.chunked(250)
        for ((index, part) in parts.withIndex()) {
            sendToApp(buildJsonObject {
                put("type", "cues"); put("url", url); put("part", index)
                put("cues", JsonArray(part.map { cue ->
                    buildJsonObject { put("s", cue.s); put("e", cue.e); put("t", cue.t) }
                }))
            })
        }
    }

    // MARK: The TV itself (LG's remote API)

    /** One remote API call ("ssap://..."), answered with its payload. */
    suspend fun request(uri: String, payload: JsonObject = JsonObject(emptyMap()), timeoutMs: Long = 8_000): JsonObject {
        val ws = withContext(confined) { socket } ?: throw TvException("The TV isn't connected")
        val id = "r${nextId.getAndIncrement()}"
        val answer = CompletableDeferred<JsonObject>()
        pending[id] = answer
        send(ws, buildJsonObject { put("type", "request"); put("id", id); put("uri", uri); put("payload", payload) })
        return try {
            withTimeout(timeoutMs) { answer.await() }
        } catch (_: TimeoutCancellationException) {
            pending.remove(id)
            throw TvException("The TV didn't answer")
        }
    }

    suspend fun launch(appId: String) {
        request("ssap://system.launcher/launch", buildJsonObject { put("id", appId) })
    }

    /** The inputs with a name of their own (a console's), as the TV app's shelf shows them. */
    suspend fun inputs(): List<TvInput> {
        val devices = request("ssap://tv/getExternalInputList")["devices"] as? JsonArray ?: return emptyList()
        return devices.mapNotNull { device ->
            val obj = device as? JsonObject ?: return@mapNotNull null
            val appId = obj.str("appId") ?: return@mapNotNull null
            val label = obj.str("label") ?: return@mapNotNull null
            if (plainInput.matches(label.trim())) return@mapNotNull null
            TvInput(appId, label.replace(" Game Console", ""))
        }
    }

    enum class Volume { UP, DOWN, MUTE }

    /** MUTE toggles. */
    suspend fun volume(direction: Volume) {
        when (direction) {
            Volume.UP -> request("ssap://audio/volumeUp")
            Volume.DOWN -> request("ssap://audio/volumeDown")
            Volume.MUTE -> {
                val muted = request("ssap://audio/getStatus").bool("mute") ?: false
                request("ssap://audio/setMute", buildJsonObject { put("mute", !muted) })
            }
        }
    }

    /** Only when it's on: sent to a TV in standby, the same call turns it back on. */
    suspend fun turnOff() {
        if (!isOn) return
        request("ssap://system/turnOff")
        _power.value = Power.STANDBY
    }

    /** What's in front on the TV: an app's id. */
    suspend fun foregroundApp(): String? = request("ssap://com.webos.applicationManager/getForegroundAppInfo").str("appId")

    /** Wake-on-LAN, to the TV's address and as a broadcast. */
    suspend fun wake() {
        val ip = ip ?: return
        val macs = macs
        if (macs.isEmpty()) log("no MAC address known yet: the TV app sends it once it's been opened from this device")
        withContext(Dispatchers.IO) { WakeOnLan.send(macs, ip) }
    }

    /** Wakes the TV until it answers (about 10 s), up to [timeoutMs]. */
    suspend fun turnOn(timeoutMs: Long = 40_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var lastWake = 0L
        while (System.currentTimeMillis() < deadline) {
            if (isOn) return
            if (System.currentTimeMillis() - lastWake > 5_000) {
                lastWake = System.currentTimeMillis()
                wake()
            }
            connectIfNeeded()
            delay(500)
        }
        throw TvException("The TV didn't turn on. Is \"Turn on via Wi-Fi\" on in its settings?")
    }

    /** The Couchwire TV app open and its channel joined: waking the TV and opening the app as needed. */
    suspend fun openTvApp(timeoutMs: Long = 45_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        var lastWake = 0L
        var launched = false
        while (System.currentTimeMillis() < deadline) {
            if (status.value == Status.CONNECTED) return
            if (isOn) {
                if (!launched) {
                    launched = true
                    runCatching { launch(APP_ID) }
                }
            } else {
                if (System.currentTimeMillis() - lastWake > 5_000) {
                    lastWake = System.currentTimeMillis()
                    wake()
                }
                connectIfNeeded()
            }
            delay(400)
        }
        throw TvException(
            when {
                isReachable -> "Couchwire didn't answer on the TV" + (appError?.let { " ($it)" } ?: "")
                status.value == Status.NEEDS_PAIRING -> "Allow this device on the TV first"
                else -> "The TV didn't turn on. Is \"Turn on via Wi-Fi\" on in its settings?"
            },
        )
    }

    // MARK: Plumbing

    private fun send(ws: WebSocket, message: JsonObject) {
        ws.send(message.toString())
    }

    private class Listener(private val events: Channel<Event>) : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            val json = runCatching { tvJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return
            events.trySend(Event.Text(json))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            events.trySend(Event.Closed("closed ($code)"))
            events.close()
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            events.trySend(Event.Closed("closed ($code)"))
            events.close()
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            events.trySend(Event.Closed(t.message ?: t.javaClass.simpleName))
            events.close()
        }
    }

    companion object {
        const val APP_ID = "com.zeeh.couchwire.tv"

            /** As aiowebostv reads it: off in these states, or while it's on its way to one of them. */
        fun powerFrom(state: String?, processing: String?): Power {
            if (state == null) return Power.UNKNOWN
            if (state in setOf("Power Off", "Suspend", "Active Standby")) return Power.STANDBY
            val going = processing?.lowercase().orEmpty()
            if (listOf("power off", "active standby", "suspend").any { it in going }) return Power.STANDBY
            return Power.ON
        }

        private val plainInput = Regex("""^(hdmi|av|component)\s*\d*$""", RegexOption.IGNORE_CASE)

        /**
         * The TV's connection: short timeouts, a ping every 20 s, and the TV's own certificate on port 3001 accepted
         * (it makes it itself). Used for the TV only, never for add-ons or anything on the internet.
         */
        fun tvClient(): OkHttpClient {
            val trustTheTv = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustTheTv), SecureRandom()) }
            return OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .sslSocketFactory(tls.socketFactory, trustTheTv)
                .hostnameVerifier { _, _ -> true }
                .build()
        }
    }
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
