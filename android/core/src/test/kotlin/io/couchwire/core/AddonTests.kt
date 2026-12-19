package io.couchwire.core

import io.couchwire.core.addons.AddonEngine
import io.couchwire.core.addons.AddonUrl
import io.couchwire.core.addons.Manifest
import io.couchwire.core.addons.RawStream
import io.couchwire.core.addons.pickPreferred
import io.couchwire.core.model.MediaType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// The add-on engine's reading of what add-ons send, from made-up fixtures (no network, no real add-ons).

private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

class AddonTests {
    @Test fun addonAddressesAsPeoplePasteThem() {
        assertEquals("https://addon.example", AddonUrl.parse("https://addon.example/manifest.json")?.base)
        assertEquals("https://addon.example/key", AddonUrl.parse("stremio://addon.example/key/manifest.json")?.base)
        assertEquals("https://x.example/a/manifest.json", AddonUrl.parse(" https://x.example/a/ ")?.manifest)
        assertEquals("addon.example", AddonUrl.parse("https://addon.example/secret-key")?.host)
        assertNull(AddonUrl.parse("not a url"))
        assertNull(AddonUrl.parse("ftp://addon.example"))
    }

    @Test fun readsAManifest() {
        val manifest = Manifest.from(json("""
        {"id":"example.meta","name":"Example","version":"1.0.0","types":["movie","series"],
         "idPrefixes":["tt"],"resources":["catalog",{"name":"meta","types":["movie","series"],"idPrefixes":["tt"]}],
         "catalogs":[{"type":"movie","id":"top","name":"Popular","extra":[{"name":"genre","options":["Action","Drama"]},
           {"name":"search"},{"name":"skip"}]},
           {"type":"movie","id":"rated","extraRequired":["genre"],"extraSupported":["genre"]}]}
        """))!!
        assertEquals(2, manifest.catalogs.size)
        assertTrue(manifest.catalogs[0].supports("search"))
        assertEquals(listOf("Action", "Drama"), manifest.catalogs[0].genres)
        assertEquals(listOf("genre"), manifest.catalogs[1].required)
        assertTrue(manifest.serves("meta", "series", "tt0000001"))
        assertFalse(manifest.serves("meta", "series", "kitsu:1"))
        assertFalse(manifest.serves("stream", "movie", "tt1"))
        assertNull(Manifest.from(json("""{"id":"x","name":"X","resources":[]}""")))
    }

    @Test fun resourceAddressesEncodeLikeStremio() {
        assertEquals(
            "https://a.b/stream/series/tt0000001%3A2%3A3.json",
            AddonEngine.resourceUrl("https://a.b", "stream", "series", "tt0000001:2:3"),
        )
        assertEquals(
            "https://a.b/catalog/movie/top/search=the%20show&skip=100.json",
            AddonEngine.resourceUrl("https://a.b", "catalog", "movie", "top", listOf("search" to "the show", "skip" to "100")),
        )
        assertEquals("caf%C3%A9!~*'()", AddonEngine.encode("café!~*'()"))
    }

    @Test fun readsAndRanksStreams() {
        val streams = json("""
        [{"name":"Example\n4k DV","title":"Show.S02E03.2160p.WEB-DL.DDP5.1.Atmos.DV.HEVC.mkv\n💾 4.2 GB",
          "url":"https://video.example/a","behaviorHints":{"filename":"Show.S02E03.2160p.WEB-DL.DDP5.1.Atmos.DV.HEVC.mkv"}},
         {"name":"Example\n1080p","title":"Show S02E03 1080p WEB-DL AAC x264\n💾 1.1 GB 🇬🇧",
          "url":"https://video.example/b"},
         {"name":"No link"},
         {"name":"Not a web link","url":"magnet:?xt=1"}]
        """).jsonArray.mapNotNull { RawStream.from(it, "Example") }
        assertEquals(4, streams.size)
        val options = streams.mapNotNull { it.option }
        assertEquals(2, options.size)
        assertEquals("4K", options[0].quality)
        assertEquals("DV", options[0].hdr)
        assertEquals("Atmos", options[0].audioCodec)
        assertEquals("HEVC", options[0].videoCodec)
        assertEquals("1.1 GB", options[1].size)
        assertEquals(listOf("🇬🇧"), options[1].languages)
        assertEquals("1080p · H.264 · AAC · 1.1 GB", options[1].label)
        // "auto" skips the stream whose audio may not play on the TV (Atmos/DD+ with no AAC copy).
        assertEquals("https://video.example/b", pickPreferred(streams)?.url)
        assertEquals("https://video.example/a", pickPreferred(streams, "4K")?.url)
        assertEquals("https://video.example/b", pickPreferred(streams, "720p")?.url)
    }

    @Test fun readsATitleWithEpisodes() {
        val meta = json("""
        {"id":"tt0000001","type":"series","name":"The Show","releaseInfo":"2005–2013","imdbRating":9,
         "genres":["Comedy"],"links":[{"name":"An Actor","category":"Cast"}],
         "videos":[{"id":"tt0000001:2:1","season":2,"episode":1,"name":"Second","released":"2005-09-20T00:00:00.000Z"},
                   {"id":"tt0000001:1:1","season":1,"number":1,"title":"Pilot"},
                   {"id":"tt0000001:1:1","season":1,"episode":1,"title":"Pilot again"},
                   {"id":"tt0000001:0:1","season":0,"episode":1,"title":"Special"}]}
        """).jsonObject
        val title = AddonEngine.title(meta, MediaType.SERIES, requested = "tt0000001", addonName = "Example")
        assertEquals(listOf("An Actor"), title.cast)
        assertEquals("9.0", title.rating)
        assertEquals(listOf("tt0000001:0:1", "tt0000001:1:1", "tt0000001:2:1"), title.videos.map { it.id })
        assertEquals("Second", title.videos[2].title)
        val watched = title.with(inLibrary = true, progress = mapOf("tt0000001:1:1" to (1.0 to true)))
        assertTrue(watched.inLibrary)
        assertEquals("tt0000001:2:1", watched.nextEpisode?.id)
        assertEquals(listOf(1, 2, 0), watched.seasons)
    }

    @Test fun spotsAnotherTitlesDetails() {
        assertTrue(AddonEngine.contradicts(json("""{"id":"tt999"}""").jsonObject, "tt0000001:2:3"))
        assertFalse(AddonEngine.contradicts(json("""{"id":"tt0000001"}""").jsonObject, "tt0000001:2:3"))
        assertFalse(AddonEngine.contradicts(json("""{"id":"kitsu:1"}""").jsonObject, "tt0000001"))
    }
}
