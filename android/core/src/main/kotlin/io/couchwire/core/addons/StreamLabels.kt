package io.couchwire.core.addons

import io.couchwire.core.model.StreamOption
import kotlinx.serialization.json.JsonElement
import java.util.Locale

// Reading a stream's label (quality, codecs, HDR, size, languages) and picking the one Play starts: the same rules as
// the iPhone app (ios/CouchwireKit/Sources/CouchwireKit/Addons/StreamFormat.swift), so both pick the same stream.

/** A stream as an add-on sent it, with the add-on's name. */
data class RawStream(
    val url: String?,
    val notWebReady: Boolean,
    val name: String?,
    val title: String?,
    val description: String?,
    val addonName: String,
    val fileSize: Double?,
    val filename: String?,
) {
    internal val rawLabel: String get() = listOfNotNull(name, title, description).joinToString("\n")

    internal val flatLabel: String
        get() = (rawLabel + " " + (filename ?: "")).replace(whitespace, " ").trim()

    /** A link the TV can open as it is. */
    val isPlayable: Boolean get() = url != null && !notWebReady

    /** The audio likely plays (no Dolby, DTS or TrueHD without an AAC copy). */
    val audioIsSafe: Boolean
        get() {
            val flat = flatLabel
            if (riskyAudio.none { it.test(flat) }) return true
            return safeAudio.containsMatchIn(flat)
        }

    val quality: String? get() = firstMatch(rawLabel.replace("\n", " "), qualityTokens)

    val size: String?
        get() {
            if (fileSize != null && fileSize > 0) return formatFileSize(fileSize)
            val match = sizePattern.find(flatLabel) ?: return null
            return "${match.groupValues[1]} ${match.groupValues[2].uppercase(Locale.ROOT)}"
        }

    /** The release name, tidied: the file name, else the label's first line with letters in it. */
    val releaseTitle: String
        get() {
            val candidate = filename ?: rawLabel.split("\n").map { it.trim() }.firstOrNull { line ->
                line.isNotEmpty() && line.any { it.isLetterOrDigit() } && !line.startsWith("👤") && !line.startsWith("💾")
            } ?: return addonName
            val cleaned = candidate.replace(videoExtension, "").replace(Regex("[._]"), " ").replace(whitespace, " ").trim()
            return if (cleaned.length > 90) cleaned.take(88) + "…" else cleaned
        }

    val option: StreamOption?
        get() {
            val url = url ?: return null
            val flat = flatLabel
            val raw = rawLabel
            val hdrLabel = when {
                dolbyVision.containsMatchIn(flat) -> "DV"
                hdr10Plus.containsMatchIn(flat) -> "HDR10+"
                hdr.containsMatchIn(flat) -> "HDR"
                else -> null
            }
            val languages = flagPattern.findAll(raw).map { it.value }.distinct().toMutableList()
            if (multi.containsMatchIn(flat)) languages += "MULTI"
            if (dual.containsMatchIn(flat)) languages += "Dual"
            val quality = firstMatch(flat, qualityTokens)
            val videoCodec = firstMatch(flat, videoCodecTokens)
            val audioCodec = firstMatch(flat, audioCodecTokens)
            val size = size
            return StreamOption(
                url = url, addon = addonName, name = name, title = releaseTitle, filename = filename,
                quality = quality, videoCodec = videoCodec, audioCodec = audioCodec, hdr = hdrLabel, size = size,
                languages = languages,
                label = listOfNotNull(quality, videoCodec, audioCodec, size).joinToString(" · "),
            )
        }

    companion object {
        /** Only web links are kept as the stream's address. */
        fun from(json: JsonElement, addonName: String): RawStream? {
            val obj = json.obj ?: return null
            val hints = obj["behaviorHints"].obj
            val link = string(obj["url"])?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            return RawStream(
                url = link,
                notWebReady = bool(hints?.get("notWebReady")) == true,
                name = string(obj["name"]),
                title = string(obj["title"]),
                description = string(obj["description"]),
                addonName = addonName,
                fileSize = number(hints?.get("videoSize")),
                filename = string(hints?.get("filename")),
            )
        }
    }
}

private class Pattern(pattern: String, val label: String) {
    val regex = Regex(pattern, setOf(RegexOption.IGNORE_CASE))
    fun test(text: String) = regex.containsMatchIn(text)
}

private fun firstMatch(text: String, patterns: List<Pattern>) = patterns.firstOrNull { it.test(text) }?.label
private fun regex(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

private val whitespace = Regex("\\s+")
private val videoExtension = regex("""\.(mkv|mp4|avi|m4v|ts|webm)$""")

private val qualityTokens = listOf(
    Pattern("""\b(2160p|4k|uhd)\b""", "4K"), Pattern("""\b1440p\b""", "1440p"), Pattern("""\b1080p\b""", "1080p"),
    Pattern("""\b720p\b""", "720p"), Pattern("""\b480p\b""", "480p"), Pattern("""\b360p\b""", "360p"),
)

private val videoCodecTokens = listOf(
    Pattern("""\b(av1)\b""", "AV1"), Pattern("""\b(x265|hevc|h\.?265)\b""", "HEVC"),
    Pattern("""\b(x264|avc|h\.?264)\b""", "H.264"), Pattern("""\b(xvid|divx|mpeg-?4)\b""", "MPEG-4"),
)

private val audioCodecTokens = listOf(
    Pattern("""\batmos\b""", "Atmos"), Pattern("""\b(true-?hd)\b""", "TrueHD"),
    Pattern("""\b(dts-?hd|dts\s?ma|dts-?x)\b""", "DTS-HD"), Pattern("""\bdts\b""", "DTS"),
    Pattern("""\b(e-?ac-?3|eac3|dd\s?\+|ddp\d?\.?\d?|dolby\s?digital\s?plus)\b""", "DD+"),
    Pattern("""\b(ac-?3|dd\s?[0-9]\.[0-9]|dolby\s?digital)\b""", "DD"), Pattern("""\bflac\b""", "FLAC"),
    Pattern("""\b(opus)\b""", "Opus"), Pattern("""\b(aac|he-?aac|lc-?aac)\b""", "AAC"), Pattern("""\b(mp3)\b""", "MP3"),
    Pattern("""\b(pcm|lpcm)\b""", "PCM"),
)

private val riskyAudio = listOf(
    Pattern("""\b(atmos)\b""", "Atmos"),
    Pattern("""\b(e-?ac-?3|eac3|dd\s?\+|ddp\d?\.?\d?|dolby\s?digital\s?plus)\b""", "EAC3"),
    Pattern("""\b(ac-?3|dd\s?[257]\.[01]|dd\b|dolby\s?digital)\b""", "AC3"),
    Pattern("""\b(dts-?hd|dts-?x|dts-?es|dts\s?ma|dts)\b""", "DTS"), Pattern("""\b(true-?hd|mlp)\b""", "TrueHD"),
    Pattern("""\b(l?pcm)\b""", "PCM"),
)
private val safeAudio = regex("""\b(aac|opus|mp3|vorbis|e-ac-3 to aac|→\s?aac|to aac)\b""")

private val dolbyVision = regex("""\bdolby\s?vision\b|\bdv\b""")
private val hdr10Plus = regex("""\bhdr10\+""")
private val hdr = regex("""\bhdr\b""")
private val multi = regex("""\bmulti(?:-?(?:audio|sub))?\b""")
private val dual = regex("""\bdual[\s-]?audio\b""")
private val sizePattern = regex("""(\d+(?:\.\d+)?)\s?(TB|GB|MB|KB)\b""")
/** Two regional indicator letters: a flag emoji. */
private val flagPattern = Regex("""[\x{1F1E6}-\x{1F1FF}]{2}""")

val qualityRank = mapOf("4K" to 5, "1440p" to 4, "1080p" to 3, "720p" to 2, "480p" to 1, "360p" to 0)

fun formatFileSize(bytes: Double): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = bytes
    var unit = 0
    while (value >= 1024 && unit < units.size - 1) {
        value /= 1024
        unit++
    }
    val format = if (value >= 100 || unit < 2) "%.0f" else "%.1f"
    return String.format(Locale.US, format, value) + " " + units[unit]
}

/** The best stream for a preferred quality ("auto": the add-ons' own order, skipping ones whose audio may not play). */
fun pickPreferred(streams: List<RawStream>, quality: String = "auto"): RawStream? {
    val playable = streams.filter { it.isPlayable }
    if (playable.isEmpty()) return streams.firstOrNull()
    val target = qualityRank[quality] ?: return playable.firstOrNull { it.audioIsSafe } ?: playable.first()
    fun distance(stream: RawStream): Int {
        val rank = stream.quality?.let { qualityRank[it] } ?: return 1
        return if (rank <= target) target - rank else (rank - target) * 2
    }
    return playable.withIndex().minWith(
        compareBy<IndexedValue<RawStream>>({ distance(it.value) }, { if (it.value.audioIsSafe) 0 else 1 }, { it.index }),
    ).value
}
