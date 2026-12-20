package io.couchwire.core

import io.couchwire.core.house.HomeAssistant
import io.couchwire.core.house.HomeAssistantException
import io.couchwire.core.house.Scheduled
import io.couchwire.core.house.Speaker
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.Instant

/** The house panel against a made-up Home Assistant served locally (made-up devices, routines and token). */
class HouseTests {
    private val server = MockWebServer()
    private val seen = mutableListOf<RecordedRequest>()

    private val entities = """[
        {"id":"button.good_morning","device_id":null,"device":null},
        {"id":"button.kitchen_echo_movie_night","device_id":"d1","device":"Kitchen Echo"},
        {"id":"button.kitchen_echo_restart","device_id":"d1","device":"Kitchen Echo"},
        {"id":"sensor.kitchen_echo_next_alarm","device_id":"d1","device":"Kitchen Echo"},
        {"id":"sensor.kitchen_echo_next_timer","device_id":"d1","device":"Kitchen Echo"},
        {"id":"sensor.bedroom_echo_next_reminder","device_id":"d2","device":"Bedroom Echo"},
        {"id":"sensor.kitchen_echo_temperature","device_id":"d1","device":"Kitchen Echo"},
        {"id":"notify.kitchen_echo_speak","device_id":"d1","device":"Kitchen Echo"},
        {"id":"notify.kitchen_echo_announce","device_id":"d1","device":"Kitchen Echo"},
        {"id":"notify.bedroom_echo_speak","device_id":"d2","device":"Bedroom Echo"},
        {"id":"media_player.spotify_someone","integration":"spotify"}
    ]"""

    private val states = """[
        {"entity_id":"button.good_morning","state":"unknown","attributes":{"friendly_name":"Good morning"}},
        {"entity_id":"button.kitchen_echo_movie_night","state":"unknown","attributes":{"friendly_name":"Kitchen Echo Movie night"}},
        {"entity_id":"button.kitchen_echo_restart","state":"unknown","attributes":{"friendly_name":"Kitchen Echo Restart"}},
        {"entity_id":"sensor.kitchen_echo_next_alarm","state":"2026-12-21T07:00:00+00:00","attributes":{"device_class":"timestamp","friendly_name":"Kitchen Echo Next alarm"}},
        {"entity_id":"sensor.kitchen_echo_next_timer","state":"unavailable","attributes":{"device_class":"timestamp"}},
        {"entity_id":"sensor.bedroom_echo_next_reminder","state":"2026-12-20T18:30:00+00:00","attributes":{"device_class":"timestamp","label":"Bins out"}},
        {"entity_id":"sensor.kitchen_echo_temperature","state":"21.5","attributes":{"device_class":"temperature"}},
        {"entity_id":"light.other","state":"on","attributes":{}},
        {"entity_id":"media_player.spotify_someone","state":"playing","attributes":{"media_title":"A Song","media_artist":"A Band",
          "entity_picture":"/api/media_player_proxy/media_player.spotify_someone?token=t&cache=c","source":"Kitchen Echo",
          "source_list":["Kitchen Echo","Everywhere"],"volume_level":0.35}}
    ]"""

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                if (request.headers["Authorization"] != "Bearer test-token") return MockResponse.Builder().code(401).build()
                val body = when (request.url.encodedPath) {
                    "/api/" -> """{"message":"API running."}"""
                    "/api/template" -> entities
                    "/api/states" -> states
                    "/api/services/media_player/media_play_pause" ->
                        return MockResponse.Builder().code(400).body("""{"message":"Entity media_player.spotify_someone does not support this action."}""").build()
                    "/api/services/button/press", "/api/services/alexa_devices/send_text_command",
                    "/api/services/media_player/select_source", "/api/services/media_player/volume_set" -> "[]"
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().body(body).build()
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun ha(token: String = "test-token") = HomeAssistant(OkHttpClient(), server.url("/"), token)

    @Test fun readsRoutinesScheduleAndEchos() = runBlocking {
        val house = ha().house()
        assertEquals(listOf("Good morning", "Movie night"), house.routines.map { it.name })
        assertEquals(2, house.schedule.size)
        val first = house.schedule.first()
        assertEquals(Scheduled.Kind.REMINDER, first.kind)
        assertEquals("Bins out", first.label)
        assertEquals("Bedroom Echo", first.device)
        assertEquals(Instant.parse("2026-12-20T18:30:00Z"), first.at)
        assertEquals(Scheduled.Kind.ALARM, house.schedule[1].kind)
        assertNull(house.schedule[1].label)
        assertEquals(listOf(Speaker("d2", "Bedroom Echo"), Speaker("d1", "Kitchen Echo")), house.speakers)
        assertTrue(seen.first().body!!.utf8().contains("integration_entities('alexa_devices')"))
    }

    @Test fun runsARoutineAndTalksToAnEcho() = runBlocking {
        val house = ha().house()
        seen.clear()
        ha().run(house.routines.first())
        ha().say(house.speakers.first(), "Play some jazz")
        assertEquals("/api/services/button/press", seen[0].url.encodedPath)
        assertEquals("""{"entity_id":"button.good_morning"}""", seen[0].body!!.utf8())
        assertEquals("""{"device_id":"d2","text_command":"Play some jazz"}""", seen[1].body!!.utf8())
    }

    @Test fun readsAndControlsSpotify() = runBlocking {
        val music = ha().house().music!!
        assertEquals("A Song", music.title)
        assertTrue(music.isPlaying)
        assertEquals(listOf("Kitchen Echo", "Everywhere"), music.sources)
        assertEquals(0.35, music.volume!!, 0.001)
        assertEquals(server.url("/api/media_player_proxy/media_player.spotify_someone?token=t&cache=c").toString(), music.artwork)
        seen.clear()
        ha().playOn(music, "Everywhere")
        ha().volume(music, 1.4)
        assertEquals("""{"entity_id":"media_player.spotify_someone","source":"Everywhere"}""", seen[0].body!!.utf8())
        assertEquals("""{"entity_id":"media_player.spotify_someone","volume_level":1.0}""", seen[1].body!!.utf8())
    }

    @Test fun passesOnWhyHomeAssistantRefused() = runBlocking {
        val music = ha().house().music!!
        try {
            ha().media(music, "media_play_pause")
            fail()
        } catch (e: HomeAssistantException) {
            assertEquals("Home Assistant refused it (400): Entity media_player.spotify_someone does not support this action.", e.message)
        }
    }

    @Test fun aWrongTokenSaysSo() = runBlocking {
        try {
            ha("wrong").check()
            fail()
        } catch (e: HomeAssistantException) {
            assertTrue(e.message!!.contains("token"))
        }
    }

    @Test fun readsTypedAddresses() {
        assertEquals("http://192.168.1.35:8123/", HomeAssistant.address("192.168.1.35:8123").toString())
        assertEquals("http://192.168.1.35:8123/", HomeAssistant.address(" 192.168.1.35 ").toString())
        assertEquals("http://homeassistant.local:8123/", HomeAssistant.address("http://homeassistant.local:8123/").toString())
        assertEquals("https://ha.example.com/", HomeAssistant.address("https://ha.example.com/lovelace").toString())
        assertNull(HomeAssistant.address(""))
    }
}
