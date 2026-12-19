package io.couchwire.core

import io.couchwire.core.addons.AddonEngine
import io.couchwire.core.addons.AddonException
import io.couchwire.core.addons.AddonUrl
import io.couchwire.core.model.MediaType
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The engine against a made-up add-on served locally. */
class EngineTests {
    private val server = MockWebServer()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val body = when {
                    path == "/key/manifest.json" -> """
                        {"id":"example","name":"Example","resources":["catalog","meta","stream","subtitles"],
                         "types":["movie","series"],"idPrefixes":["tt"],
                         "catalogs":[{"type":"movie","id":"top","name":"Top","extra":[{"name":"search"},{"name":"skip"}]}]}"""
                    path.contains("/catalog/movie/top/search=") -> """{"metas":[{"id":"tt2","type":"movie","name":"Found"}]}"""
                    path.contains("/catalog/movie/top") -> """{"metas":[{"id":"tt1","type":"movie","name":"One"},
                        {"id":"tt1","type":"movie","name":"One again"},{"name":"no id"}]}"""
                    path.contains("/meta/series/tt9") -> """{"meta":{"id":"tt9","name":"A Show","videos":[
                        {"id":"tt9:1:1","season":1,"episode":1}]}}"""
                    path.contains("/stream/series/tt9%3A1%3A1") -> """{"streams":[
                        {"name":"720p","url":"https://video.example/720"},{"name":"1080p AAC","url":"https://video.example/1080"}]}"""
                    path.contains("/subtitles/") -> """{"subtitles":[{"id":"1","lang":"eng","url":"https://s.example/1.srt"},
                        {"id":"2 SDH","lang":"eng","url":"https://s.example/2.srt"},{"id":"3","lang":"eng","url":"https://s.example/1.srt"}]}"""
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().body(body).build()
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    @Test fun browsesAnAddon() = runBlocking {
        val engine = AddonEngine()
        val addons = engine.load(listOf(AddonUrl.parse(server.url("/key").toString())!!))
        assertEquals(1, addons.size)
        val rows = engine.homeRows(addons)
        assertEquals(listOf("One"), rows.single().items.map { it.name })
        assertEquals(listOf("Found"), engine.search("found it", addons).movies.map { it.name })
        val title = engine.title(MediaType.SERIES, "tt9", addons)!!
        assertEquals("A Show", title.name)
        val (streams, best) = engine.streams(MediaType.SERIES, "tt9:1:1", addons, "auto")
        assertEquals(2, streams.size)
        assertEquals("https://video.example/720", best?.url)
        assertEquals("https://video.example/1080", engine.streams(MediaType.SERIES, "tt9:1:1", addons, "1080p").second?.url)
        val subs = engine.subtitles(MediaType.SERIES, "tt9:1:1", addons, forTv = true)
        assertEquals(2, subs.size)
        assertTrue(subs[1].sdh)
    }

    @Test fun aWrongAddressSaysSo() = runBlocking {
        try {
            AddonEngine().manifest(AddonUrl.parse(server.url("/nothing").toString())!!)
            fail("expected an error")
        } catch (e: AddonException) {
            assertEquals("That address didn't answer", e.message)
        }
    }
}
