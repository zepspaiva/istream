package io.couchwire.core

import io.couchwire.core.backup.CouchwireBackup
import io.couchwire.core.backup.ProgressEntry
import io.couchwire.core.backup.BackupException
import io.couchwire.core.backup.planRestore
import io.couchwire.core.model.MediaType
import io.couchwire.core.model.Title
import io.couchwire.core.model.Video
import io.couchwire.core.subs.Cue
import io.couchwire.core.subs.SubtitleReader
import io.couchwire.core.tv.PlayerState
import io.couchwire.core.tv.PlayerTracks
import io.couchwire.core.tv.WakeOnLan
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.zip.GZIPOutputStream

class ModelTests {
    @Test fun nextEpisodeIsTheOneAfterTheLastWatched() {
        fun video(s: Int, e: Int, watched: Boolean = false, progress: Double = 0.0) =
            Video("x:$s:$e", s, e, null, null, null, "2005-01-01T00:00:00.000Z", progress, watched)
        val title = Title(
            id = "x", type = MediaType.SERIES, name = "Show",
            videos = listOf(video(0, 1), video(1, 1, watched = true), video(1, 2), video(2, 1)),
        )
        assertEquals(listOf(1, 2, 0), title.seasons)
        assertEquals("x:1:2", title.nextEpisode?.id)
        val started = title.copy(videos = title.videos.map { if (it.id == "x:2:1") it.copy(progress = 0.4) else it })
        assertEquals("x:2:1", started.nextEpisode?.id)
        val future = Video("x:3:1", 3, 1, null, null, null, "2999-01-01", 0.0, false)
        assertFalse(future.hasAired)
    }

    @Test fun readsSubtitles() {
        val srt = "1\r\n00:00:01,000 --> 00:00:02,500\r\n<i>Hello</i> there\r\nsecond {\\an8}line\r\n\r\n2\r\n00:00:03.2 --> 00:00:04,000\r\nBye\r\n"
        assertEquals(listOf(Cue(1.0, 2.5, "Hello there\nsecond line"), Cue(3.2, 4.0, "Bye")), SubtitleReader.parse(srt))
        assertEquals(
            listOf(Cue(61.0, 62.0, "VTT line")),
            SubtitleReader.parse("WEBVTT\n\n00:01:01.000 --> 00:01:02.000 align:start\nVTT line\n"),
        )
        // Windows-1252 (an older Spanish file): "canción"
        assertEquals("canción", SubtitleReader.decode(byteArrayOf(0x63, 0x61, 0x6e, 0x63, 0x69, 0xf3.toByte(), 0x6e)))
        val zipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write("ñ".toByteArray()) } }
        assertEquals("ñ", SubtitleReader.decode(zipped.toByteArray()))
    }

    @Test fun decodesTheTvsState() {
        val state = PlayerState.from(Json.parseToJsonElement("""
            {"type":"state","v":1,"screen":"playing","title":"The Show","show":"The Show","season":2,"episode":3,
             "episodeTitle":"Olympics","poster":null,"backdrop":"https://x/b.jpg","label":"1080p","url":"https://x/v.mkv",
             "position":125,"duration":1320,"buffering":false,
             "ref":{"type":"series","contentId":"tt0000001","videoId":"tt0000001:2:3"}}
        """).jsonObject)!!
        assertTrue(state.isPlaying)
        assertEquals("S2 E3 · Olympics", state.episodeLine)
        assertEquals("tt0000001:2:3", state.ref?.videoId)
        assertEquals("https://x/b.jpg", state.artworkUrl)
        assertEquals(1320.0, state.duration, 0.0)
    }

    @Test fun decodesTheTvsHomeScreen() {
        val state = PlayerState.from(
            Json.parseToJsonElement("""{"type":"state","screen":"home","title":null,"position":0,"duration":0}""").jsonObject,
        )!!
        assertFalse(state.isActive)
    }

    @Test fun decodesTracks() {
        val tracks = PlayerTracks.from(Json.parseToJsonElement("""
            {"type":"tracks","audio":[{"name":"English","lang":"en","on":true}],"subs":[{"name":"Spanish","lang":"es","on":false}]}
        """).jsonObject)!!
        assertTrue(tracks.audio.first().on)
        assertEquals(1, tracks.subs.size)
    }

    @Test fun magicPacket() {
        val packet = WakeOnLan.packet("a8:23:fe:01:02:03")!!
        assertEquals(102, packet.size)
        assertTrue(packet.take(6).all { it == 0xFF.toByte() })
        assertEquals(0xa8.toByte(), packet[6])
        assertEquals(0x03.toByte(), packet[101])
        assertNull(WakeOnLan.packet("nope"))
    }

    /** A file the iPhone wrote (Swift's JSONEncoder, .iso8601) reads, and ours reads back the same. */
    @Test fun backupFromTheIphone() {
        val swift = """
        {
          "addons" : [ "https://addon.example/manifest.json" ],
          "exportedAt" : "2026-12-19T16:00:00Z",
          "format" : "couchwire-backup",
          "library" : [ { "addedAt" : "2026-12-01T10:00:00Z", "contentId" : "tt0000001", "name" : "The Show", "type" : "series" } ],
          "progress" : [ { "contentId" : "tt0000001", "duration" : 1320, "name" : "The Show", "position" : 600,
            "season" : 1, "episode" : 2, "type" : "series", "updatedAt" : "2026-12-18T21:00:00Z", "videoId" : "tt0000001:1:2" } ],
          "version" : 1
        }
        """
        val backup = CouchwireBackup.decode(swift)
        assertEquals("The Show", backup.library!!.single().name)
        assertEquals(Instant.parse("2026-12-18T21:00:00Z"), backup.progress!!.single().updatedAt)
        val again = CouchwireBackup.decode(backup.encoded())
        assertEquals(backup, again)
        assertTrue(backup.encoded().contains("\"exportedAt\": \"2026-12-19T16:00:00Z\""))
        assertFalse(backup.encoded().contains("poster"))
        assertThrows(BackupException::class.java) { CouchwireBackup.decode("""{"format":"other","addons":[]}""") }
        assertThrows(BackupException::class.java) {
            CouchwireBackup.decode("""{"format":"couchwire-backup","version":2,"exportedAt":"2026-12-19T16:00:00Z","addons":[]}""")
        }
    }

    @Test fun restoreMergesWithoutRemoving() {
        fun progress(video: String, at: String) = ProgressEntry(
            contentId = "c", type = "series", videoId = video, position = 1.0, duration = 100.0,
            updatedAt = Instant.parse(at), name = "Show",
        )
        val backup = CouchwireBackup(
            addons = listOf("https://a.example/manifest.json", "https://b.example", "bad"),
            progress = listOf(progress("v1", "2026-12-10T00:00:00Z"), progress("v2", "2026-12-10T00:00:00Z")),
        )
        val plan = planRestore(
            backup,
            addonBases = listOf("https://a.example"),
            libraryIds = emptySet(),
            progressUpdatedAt = mapOf("v1" to Instant.parse("2026-12-11T00:00:00Z"), "v2" to Instant.parse("2026-12-01T00:00:00Z")),
            parseAddon = { io.couchwire.core.addons.AddonUrl.parse(it)?.base },
        )
        assertEquals(listOf("https://b.example"), plan.newAddons)
        assertEquals(listOf("v2"), plan.progress.map { it.videoId })
    }
}
