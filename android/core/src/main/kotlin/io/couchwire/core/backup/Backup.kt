package io.couchwire.core.backup

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit

// A backup of what this person keeps (add-ons, library, progress) as one JSON file: the iPhone's format
// (ios/Couchwire/Model/Backup.swift), so a file moves between the iPhone and Android both ways. Add-on addresses can
// hold personal keys: the file is private data, never logged and never sent anywhere by the app.

/** ISO 8601 with no fractions, as Swift's `.iso8601` writes it ("2026-12-19T16:00:00Z"); reads fractions too. */
object Iso8601 : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Iso8601", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.truncatedTo(ChronoUnit.SECONDS).toString())
    override fun deserialize(decoder: Decoder): Instant {
        val text = decoder.decodeString()
        return runCatching { Instant.parse(text) }.getOrNull() ?: OffsetDateTime.parse(text).toInstant()
    }
}

@Serializable
data class LibraryEntry(
    val contentId: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val year: String? = null,
    @Serializable(with = Iso8601::class) val addedAt: Instant,
)

@Serializable
data class ProgressEntry(
    val contentId: String,
    val type: String,
    val videoId: String,
    val season: Int? = null,
    val episode: Int? = null,
    val position: Double,
    val duration: Double,
    @Serializable(with = Iso8601::class) val updatedAt: Instant,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val episodeTitle: String? = null,
    val nextVideoId: String? = null,
    val nextSeason: Int? = null,
    val nextEpisode: Int? = null,
    val nextTitle: String? = null,
)

@Serializable
data class CouchwireBackup(
    val format: String = FORMAT_NAME,
    val version: Int = CURRENT_VERSION,
    @Serializable(with = Iso8601::class) val exportedAt: Instant = Instant.now(),
    /** Add-on manifest addresses, in the person's order. */
    val addons: List<String>,
    val library: List<LibraryEntry>? = null,
    val progress: List<ProgressEntry>? = null,
) {
    fun encoded(): String = json.encodeToString(serializer(), this)

    /** "Couchwire backup 2026-12-19" */
    val suggestedFileName: String get() = "Couchwire backup ${exportedAt.toString().take(10)}.json"

    companion object {
        const val FORMAT_NAME = "couchwire-backup"
        const val CURRENT_VERSION = 1

        private val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

        fun decode(text: String): CouchwireBackup {
            val backup = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
            if (backup == null || backup.format != FORMAT_NAME) throw BackupException("That file isn't a Couchwire backup.")
            if (backup.version > CURRENT_VERSION) {
                throw BackupException("That backup comes from a newer Couchwire. Update the app, then try again.")
            }
            return backup
        }
    }
}

class BackupException(message: String) : Exception(message)

/** What a restore brought in. */
data class RestorePlan(
    val newAddons: List<String>,
    val newLibrary: List<LibraryEntry>,
    /** Records to write: the device has none for that video, or the backup's is newer. */
    val progress: List<ProgressEntry>,
)

/**
 * The merge rules (as on the iPhone): nothing on the device is removed; new add-ons go at the end in the backup's
 * order; missing library titles are added; a watch position is taken when the device has none for that video or the
 * backup's is newer.
 */
fun planRestore(
    backup: CouchwireBackup,
    addonBases: List<String>,
    libraryIds: Set<String>,
    progressUpdatedAt: Map<String, Instant>,
    parseAddon: (String) -> String?,
): RestorePlan {
    val known = addonBases.toMutableSet()
    val newAddons = backup.addons.mapNotNull(parseAddon).filter { known.add(it) }
    val seenLibrary = libraryIds.toMutableSet()
    val newLibrary = (backup.library ?: emptyList()).filter { it.contentId.isNotEmpty() && seenLibrary.add(it.contentId) }
    val latest = progressUpdatedAt.toMutableMap()
    val progress = mutableListOf<ProgressEntry>()
    for (entry in backup.progress ?: emptyList()) {
        if (entry.videoId.isEmpty()) continue
        val existing = latest[entry.videoId]
        if (existing != null && !existing.isBefore(entry.updatedAt)) continue
        latest[entry.videoId] = entry.updatedAt
        progress.removeAll { it.videoId == entry.videoId }
        progress += entry
    }
    return RestorePlan(newAddons, newLibrary, progress)
}
