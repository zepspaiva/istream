package io.couchwire.core.subs

import io.couchwire.core.addons.fetchBytes
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream
import kotlin.math.roundToLong

/** A timed subtitle line, as the TV draws it: start and end in seconds, and the text. */
@Serializable
data class Cue(val s: Double, val e: Double, val t: String)

/**
 * Subtitles the TV couldn't read itself: the device downloads the file (SRT or WebVTT, any common encoding, maybe
 * gzipped) and turns it into lines, for the TV's `cues` message.
 */
object SubtitleReader {
    suspend fun cues(url: String, client: OkHttpClient): List<Cue> {
        val request = Request.Builder().url(url).header("User-Agent", "Couchwire/1.0").build()
        return parse(decode(client.fetchBytes(request)))
    }

    /** Text from the file's bytes: gunzipped when it's gzip, UTF-8 when it is, else Windows-1252. */
    fun decode(raw: ByteArray): String {
        var data = raw
        if (data.size > 2 && data[0] == 0x1f.toByte() && data[1] == 0x8b.toByte()) {
            runCatching { GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() } }.getOrNull()?.let { data = it }
        }
        if (data.size >= 3 && data[0] == 0xef.toByte() && data[1] == 0xbb.toByte() && data[2] == 0xbf.toByte()) {
            data = data.copyOfRange(3, data.size)
        }
        val utf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            utf8.decode(ByteBuffer.wrap(data)).toString()
        } catch (_: CharacterCodingException) {
            String(data, Charset.forName("windows-1252"))
        }
    }

    private val cueLine = Regex(
        """(?:(\d+):)?(\d{1,2}):(\d{1,2})[,.](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{1,2})[,.](\d{1,3})""",
    )
    private val tags = Regex("""<[^>]*>|\{\\[^}]*\}""")

    /** SRT and WebVTT alike: every block with a "start --> end" line; the lines after it are the text. */
    fun parse(text: String): List<Cue> {
        val cues = mutableListOf<Cue>()
        val blocks = mutableListOf<MutableList<String>>()
        var current = mutableListOf<String>()
        for (line in text.replace("\r\n", "\n").split("\n")) {
            if (line.isBlank()) {
                if (current.isNotEmpty()) blocks += current
                current = mutableListOf()
            } else {
                current += line
            }
        }
        if (current.isNotEmpty()) blocks += current
        for (lines in blocks) {
            for ((index, line) in lines.withIndex()) {
                val match = cueLine.find(line) ?: continue
                fun seconds(first: Int): Double {
                    val g = match.groups
                    val h = g[first]?.value?.toDoubleOrNull() ?: 0.0
                    val m = g[first + 1]?.value?.toDoubleOrNull() ?: 0.0
                    val s = g[first + 2]?.value?.toDoubleOrNull() ?: 0.0
                    val ms = ((g[first + 3]?.value ?: "0") + "00").take(3).toDouble()
                    return h * 3600 + m * 60 + s + ms / 1000
                }
                val start = seconds(1)
                val end = seconds(5)
                val body = lines.drop(index + 1).joinToString("\n") { tags.replace(it, "").trim() }.trim()
                if (body.isNotEmpty() && end > start) {
                    cues += Cue(round3(start), round3(end), body.take(400))
                }
                break
            }
        }
        return cues.sortedBy { it.s }
    }

    private fun round3(value: Double) = (value * 1000).roundToLong() / 1000.0
}
