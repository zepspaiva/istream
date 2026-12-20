package io.couchwire.core

import io.couchwire.core.spotify.Spotify
import io.couchwire.core.spotify.SpotifyException
import io.couchwire.core.spotify.SpotifyTokens
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

/** Speakers, playlists and sign-in against a made-up Spotify served locally (made-up ids, tokens and speakers). */
class SpotifyTests {
    private val server = MockWebServer()
    private val seen = mutableListOf<RecordedRequest>()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                val body = when (request.url.encodedPath) {
                    "/api/token" -> if (request.body!!.utf8().contains("refresh_token=old")) """{"access_token":"a2","expires_in":3600}"""
                        else """{"access_token":"a1","refresh_token":"r1","expires_in":3600}"""
                    "/v1/me/player/devices" -> if (request.headers["Authorization"] == "Bearer expired") return MockResponse.Builder().code(401).build()
                        else """{"devices":[{"id":"k","is_active":true,"name":"Kitchen","type":"Speaker","volume_percent":40},{"id":"e","is_active":false,"name":"Everywhere","type":"CastAudio"}]}"""
                    "/v1/me/player", "/v1/me/player/play" -> return MockResponse.Builder().code(204).build()
                    "/v1/me/playlists" -> if (request.headers["Authorization"] == "Bearer old-scope") return MockResponse.Builder().code(403)
                        .body("""{"error":{"status":403,"message":"Insufficient client scope"}}""").build()
                        else """{"items":[{"id":"p1","name":"Sunday","uri":"spotify:playlist:p1","images":[{"url":"https://img/1"}],"owner":{"display_name":"José"},"items":{"total":12}},
                            {"id":"p2","name":"Old shape","uri":"spotify:playlist:p2","images":null,"tracks":{"total":3}}],"next":null}"""
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().body(body).build()
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun spotify() = Spotify(OkHttpClient(), "client123", server.url("/v1/"), server.url("/"))

    @Test fun signsInWithPkce() = runBlocking {
        val signIn = spotify().signIn()
        val url = signIn.url.toHttpUrl()
        val challenge = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(signIn.verifier.toByteArray()))
        assertEquals(challenge, url.queryParameter("code_challenge"))
        assertEquals(Spotify.REDIRECT_URI, url.queryParameter("redirect_uri"))
        assertEquals("client123", url.queryParameter("client_id"))
        val tokens = spotify().finish("thecode", signIn.verifier)
        assertEquals("a1", tokens.access)
        assertEquals("r1", tokens.refresh)
        assertTrue(seen.last().body!!.utf8().contains("code_verifier=${signIn.verifier}"))
    }

    @Test fun refreshKeepsTheOldRefreshTokenWhenNoneComes() = runBlocking {
        val tokens = spotify().refresh(SpotifyTokens("x", "old", 0))
        assertEquals("a2", tokens.access)
        assertEquals("old", tokens.refresh)
    }

    @Test fun listsSpeakersAndMovesTheMusic() = runBlocking {
        val devices = spotify().devices("a1")
        assertEquals(listOf("Kitchen", "Everywhere"), devices.map { it.name })
        assertTrue(devices[0].active)
        spotify().playOn("a1", devices[1])
        assertEquals("PUT", seen.last().method)
        assertEquals("""{"device_ids":["e"],"play":true}""", seen.last().body!!.utf8())
    }

    @Test fun anExpiredTokenSaysSignedOut() = runBlocking {
        try {
            spotify().devices("expired")
            fail()
        } catch (e: SpotifyException) {
            assertTrue(e.signedOut)
        }
    }

    @Test fun playlistsAndPlayingOne() = runBlocking {
        val list = spotify().playlists("a1")
        assertEquals(listOf("Sunday", "Old shape"), list.map { it.name })
        assertEquals("https://img/1", list[0].image)
        assertEquals(12, list[0].songs)
        assertEquals(3, list[1].songs)
        assertEquals(null, list[1].image)
        spotify().playContext("a1", "spotify:playlist:p1", "k")
        val play = seen.last()
        assertEquals("k", play.url.queryParameter("device_id"))
        assertTrue(play.body!!.utf8().contains("spotify:playlist:p1"))
        try {
            spotify().playlists("old-scope")
            fail()
        } catch (e: SpotifyException) {
            assertTrue(e.needsSignIn)
        }
    }
}
