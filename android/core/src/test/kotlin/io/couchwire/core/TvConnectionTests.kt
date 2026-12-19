package io.couchwire.core

import io.couchwire.core.subs.Cue
import io.couchwire.core.tv.TvConnection
import io.couchwire.core.tv.TvConnection.Status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The TV connection against a scripted fake LG TV (a local WebSocket): pairing, the TV app's channel, its reports,
 * remote calls and a dropped connection.
 */
class TvConnectionTests {
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val received = CopyOnWriteArrayList<JsonObject>()
    @Volatile private var tvSide: WebSocket? = null
    /** Whether the fake TV shows its pairing prompt before registering. */
    @Volatile private var prompt = true
    /** What the fake TV says of its power. */
    @Volatile private var powerState = "Active"

    private val fakeTv = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
            tvSide = webSocket
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val message = Json.parseToJsonElement(text).jsonObject
            received += message
            val id = message["id"]?.jsonPrimitive?.content
            when (message["type"]?.jsonPrimitive?.content) {
                "register" -> {
                    if (prompt) webSocket.send("""{"type":"response","id":"register","payload":{"pairingType":"PROMPT"}}""")
                    webSocket.send("""{"type":"registered","id":"register","payload":{"client-key":"key-1"}}""")
                }
                "subscribe" -> if (id == "power") {
                    webSocket.send("""{"type":"response","id":"power","payload":{"returnValue":true,"subscribed":true,"state":"$powerState"}}""")
                } else {
                    webSocket.send("""{"type":"response","id":"app","payload":{"subscribed":true,"state":"WAITING_FOR_APP"}}""")
                    webSocket.send("""{"type":"response","id":"app","payload":{"subscribed":true,"state":"CONNECTED"}}""")
                }
                "request" -> when (message["uri"]?.jsonPrimitive?.content) {
                    "ssap://tv/getExternalInputList" -> webSocket.send("""{"type":"response","id":"$id","payload":{"returnValue":true,
                        "devices":[{"appId":"com.webos.app.hdmi1","label":"HDMI 1"},{"appId":"com.webos.app.hdmi2","label":"PS5 Game Console"}]}}""")
                    "ssap://audio/getStatus" -> webSocket.send("""{"type":"response","id":"$id","payload":{"returnValue":true,"mute":true}}""")
                    "ssap://system/turnOff" -> webSocket.send("""{"type":"error","id":"$id","error":"401 insufficient permissions","payload":{}}""")
                    else -> webSocket.send("""{"type":"response","id":"$id","payload":{"returnValue":true}}""")
                }
                "p2p" -> {
                    val payload = message["payload"]!!.jsonObject
                    if (payload["type"]?.jsonPrimitive?.content == "hello") {
                        webSocket.send("""{"type":"p2p","from":"tv","payload":{"v":1,"type":"state","screen":"playing","title":"A Film",
                            "position":12,"duration":5400,"url":"https://video.example/a"}}""")
                        webSocket.send("""{"type":"p2p","from":"tv","payload":{"v":1,"type":"tracks","audio":[{"name":"English","lang":"en","on":true}],"subs":[]}}""")
                        webSocket.send("""{"type":"p2p","from":"tv","payload":{"v":1,"type":"device","macs":["a8:23:fe:01:02:03"]}}""")
                        webSocket.send("""{"type":"p2p","from":"tv","payload":{"v":1,"type":"needSubtitle","url":"https://s.example/x.srt"}}""")
                    }
                }
            }
        }
    }

    @Before fun start() {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(fakeTv).build())
        server.start()
    }

    @After fun stop() {
        scope.cancel()
        server.close()
    }

    private fun connection(): TvConnection {
        val url = server.url("/").toString().replace("http://", "ws://")
        return TvConnection(scope, endpoints = { listOf(url) }, registerTimeoutMs = 5_000).apply { ip = "fake" }
    }

    @Test fun pairsJoinsTheAppAndHearsIt() = runBlocking {
        val tv = connection()
        val keys = CopyOnWriteArrayList<String>()
        val macs = CopyOnWriteArrayList<List<String>>()
        val subtitles = CopyOnWriteArrayList<String>()
        tv.onNewKey = { keys += it }
        tv.onMacs = { macs += it }
        tv.onNeedSubtitle = { subtitles += it }
        tv.connectIfNeeded()
        withTimeout(5_000) { tv.status.first { it == Status.CONNECTED } }
        withTimeout(5_000) { tv.state.first { it != null } }
        withTimeout(5_000) { while (subtitles.isEmpty()) delay(20) }

        assertEquals(listOf("key-1"), keys)
        assertEquals("key-1", tv.clientKey)
        assertEquals(listOf(listOf("a8:23:fe:01:02:03")), macs)
        assertEquals("A Film", tv.nowPlaying?.title)
        assertEquals("English", tv.tracks.value.audio.single().name)
        assertEquals(listOf("https://s.example/x.srt"), subtitles)

        val register = received.first { it["type"]?.jsonPrimitive?.content == "register" }["payload"]!!.jsonObject
        assertEquals("PROMPT", register["pairingType"]?.jsonPrimitive?.content)
        assertNull("no key on the first registration", register["client-key"])
        assertTrue(register["manifest"]!!.jsonObject["permissions"].toString().contains("APP_TO_APP"))
        val subscribe = received.first { it["id"]?.jsonPrimitive?.content == "app" }
        assertEquals("ssap://webapp/connectToApp", subscribe["uri"]?.jsonPrimitive?.content)
        assertEquals("com.zeeh.couchwire.tv", subscribe["payload"]!!.jsonObject["appId"]?.jsonPrimitive?.content)
    }

    @Test fun sendsCommandsAndRemoteCalls() = runBlocking {
        val tv = connection()
        tv.connectIfNeeded()
        withTimeout(5_000) { tv.status.first { it == Status.CONNECTED } }

        tv.play(buildJsonObject { put("url", "https://video.example/b"); put("title", "B") })
        tv.seekBy(-10.0)
        tv.chooseSubtitle(-1)
        tv.sendCues("https://s.example/x.srt", List(300) { Cue(it.toDouble(), it + 0.5, "line $it") })
        val inputs = tv.inputs()
        tv.volume(TvConnection.Volume.MUTE)
        val refused = runCatching { tv.turnOff() }.exceptionOrNull()
        withTimeout(5_000) { while (received.count { it["type"]?.jsonPrimitive?.content == "p2p" } < 6) delay(20) }

        assertEquals(listOf("PS5"), inputs.map { it.name })
        assertEquals("401 insufficient permissions", refused?.message)
        val p2p = received.filter { it["type"]?.jsonPrimitive?.content == "p2p" }.map { it["payload"]!!.jsonObject }
        assertTrue(p2p.all { it["v"]?.jsonPrimitive?.content == "1" })
        assertEquals(listOf("hello", "play", "control", "subs", "cues", "cues"), p2p.map { it["type"]?.jsonPrimitive?.content })
        assertEquals("-10.0", p2p[2]["by"]?.jsonPrimitive?.content)
        assertEquals(listOf("0", "1"), p2p.drop(4).map { it["part"]?.jsonPrimitive?.content })
        val setMute = received.first { it["uri"]?.jsonPrimitive?.content == "ssap://audio/setMute" }
        assertEquals("false", setMute["payload"]!!.jsonObject["mute"]?.jsonPrimitive?.content)
    }

    @Test fun aDroppedConnectionResetsAndANewOneUsesTheKey() = runBlocking {
        val tv = connection()
        tv.connectIfNeeded()
        withTimeout(5_000) { tv.state.first { it != null } }
        server.enqueue(MockResponse.Builder().webSocketUpgrade(fakeTv).build())
        tvSide!!.close(1001, "TV off")
        withTimeout(5_000) { tv.status.first { it == Status.UNKNOWN } }
        assertNull(tv.state.value)

        prompt = false
        received.clear()
        delay(2_100) // one attempt per 2 s
        tv.connectIfNeeded()
        withTimeout(5_000) { tv.status.first { it == Status.CONNECTED } }
        val register = received.first { it["type"]?.jsonPrimitive?.content == "register" }["payload"]!!.jsonObject
        assertEquals("key-1", register["client-key"]?.jsonPrimitive?.content)
    }

    @Test fun aTvInStandbyIsOffAndTurnOffLeavesIt() = runBlocking {
        powerState = "Active Standby"
        val tv = connection()
        tv.connectIfNeeded()
        withTimeout(5_000) { tv.power.first { it == TvConnection.Power.STANDBY } }
        assertTrue(tv.isReachable)
        assertTrue(!tv.isOn)
        tv.turnOff()
        assertTrue(received.none { it["uri"]?.jsonPrimitive?.content == "ssap://system/turnOff" })
    }

    @Test fun turningOffGoesToStandby() = runBlocking {
        val tv = connection()
        tv.connectIfNeeded()
        withTimeout(5_000) { tv.power.first { it == TvConnection.Power.ON } }
        assertTrue(tv.isOn)
        runCatching { tv.turnOff() } // the fake TV refuses it, as some do
        withTimeout(5_000) { while (received.none { it["uri"]?.jsonPrimitive?.content == "ssap://system/turnOff" }) delay(20) }
    }

    @Test fun readsPowerStates() {
        assertEquals(TvConnection.Power.ON, TvConnection.powerFrom("Active", null))
        assertEquals(TvConnection.Power.ON, TvConnection.powerFrom("Screen Off", null))
        assertEquals(TvConnection.Power.ON, TvConnection.powerFrom("Active", "Request Screen Saver"))
        assertEquals(TvConnection.Power.STANDBY, TvConnection.powerFrom("Active Standby", null))
        assertEquals(TvConnection.Power.STANDBY, TvConnection.powerFrom("Active", "Request Power Off Logo"))
        assertEquals(TvConnection.Power.UNKNOWN, TvConnection.powerFrom(null, null))
    }

    @Test fun anAddressThatDoesntAnswerIsOff() = runBlocking {
        val tv = TvConnection(scope, endpoints = { listOf("ws://127.0.0.1:9") }).apply { ip = "127.0.0.1" }
        tv.connectIfNeeded()
        assertEquals(Status.OFF, tv.status.value)
    }
}
