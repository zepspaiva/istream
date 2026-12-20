package io.couchwire.core

import io.couchwire.core.model.MediaType
import io.couchwire.core.people.People
import io.couchwire.core.people.TmdbException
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

/** Cast pages against a made-up TMDB served locally (made-up people and titles). */
class PeopleTests {
    private val server = MockWebServer()
    private val seen = mutableListOf<RecordedRequest>()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seen += request
                val path = request.url.encodedPath
                val body = when {
                    path == "/3/find/tt0000001" -> """{"movie_results":[{"id":11}],"tv_results":[]}"""
                    path == "/3/movie/11/credits" -> """{"cast":[{"id":1,"name":"Ann Example"},{"id":2,"name":"Sam Sample"}]}"""
                    path == "/3/search/person" -> """{"results":[{"id":99,"name":"Sam Sample"}]}"""
                    path == "/3/person/2" -> """{"id":2,"name":"Sam Sample","biography":"An actor.","profile_path":"/p.jpg",
                        "combined_credits":{"cast":[
                          {"id":11,"media_type":"movie","title":"First","release_date":"2001-05-01","character":"Hero","vote_count":500,"poster_path":"/a.jpg"},
                          {"id":12,"media_type":"tv","name":"A Show","first_air_date":"2010-01-01","character":"Lead","vote_count":900,"genre_ids":[18]},
                          {"id":13,"media_type":"tv","name":"Late Talk","first_air_date":"2015-01-01","character":"Guest","genre_ids":[10767]},
                          {"id":14,"media_type":"movie","title":"Docu","release_date":"2020-01-01","character":"Self"},
                          {"id":11,"media_type":"movie","title":"First","release_date":"2001-05-01","character":"Hero (voice)"},
                          {"id":15,"media_type":"movie","title":"Coming","character":"Someone"}]}}"""
                    path == "/3/tv/12/external_ids" -> """{"imdb_id":"tt0000012"}"""
                    else -> return MockResponse.Builder().code(401).body("{}").build()
                }
                return MockResponse.Builder().body(body).build()
            }
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun people(key: String = "abc123") = People(OkHttpClient(), key, server.url("/3/"))

    @Test fun findsTheCastMemberInTheTitlesOwnCredits() = runBlocking {
        assertEquals(2, people().find("sam sample", imdbId = "tt0000001"))
        assertEquals("abc123", seen.first().url.queryParameter("api_key"))
    }

    @Test fun findsByNameWithoutATitle() = runBlocking {
        assertEquals(99, people().find("Sam Sample"))
    }

    @Test fun aPersonsWorkLeavesOutTalkShowsAndThemselves() = runBlocking {
        val person = people().person(2)
        assertEquals("Sam Sample", person.name)
        assertEquals("https://image.tmdb.org/t/p/h632/p.jpg", person.photoUrl)
        assertEquals(listOf("Coming", "A Show", "First"), person.credits.map { it.title })
        assertEquals(listOf("A Show", "First", "Coming"), person.knownFor.map { it.title })
        assertEquals(MediaType.SERIES, person.credits[1].type)
        assertNull(person.credits[0].year)
        assertEquals("tt0000012", people().imdbId(person.credits[1]))
    }

    @Test fun aLongTokenGoesInTheHeader() = runBlocking {
        val token = "ey" + "x".repeat(70) + ".y.z"
        people(token).find("Sam Sample")
        assertEquals("Bearer $token", seen.last().headers["Authorization"])
        assertNull(seen.last().url.queryParameter("api_key"))
    }

    @Test fun aRefusedKeySaysSo() = runBlocking {
        try {
            people().person(404)
            fail("expected an error")
        } catch (e: TmdbException) {
            assertTrue(e.message!!.contains("key"))
        }
    }
}
