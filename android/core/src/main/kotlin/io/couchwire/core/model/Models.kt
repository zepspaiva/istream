package io.couchwire.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

// What the screens show. Image and link fields stay strings (an add-on can send an empty or odd value, which must not
// fail the whole answer); the `...Url` properties keep only web links.

enum class MediaType(val raw: String) {
    MOVIE("movie"), SERIES("series");

    companion object {
        fun of(raw: String?) = if (raw == "series") SERIES else MOVIE
    }
}

internal fun link(value: String?): String? = value?.takeIf { it.startsWith("http") }

/** A title on a row, in search results or in the library. */
data class Card(
    val id: String,
    val type: MediaType,
    val name: String,
    val poster: String? = null,
    val posterShape: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val year: String? = null,
    val rating: String? = null,
    val description: String? = null,
    /** Cast, directors and writers, when the catalog lists them (most leave them for the title's page). */
    val people: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
) {
    val posterUrl get() = link(poster)
    val backgroundUrl get() = link(background)
    val logoUrl get() = link(logo)
}

data class Row(
    val addon: String,
    val addonName: String,
    val type: String,
    val catalog: String,
    val title: String,
    val items: List<Card>,
) {
    val id get() = "$addon/$type/$catalog"
}

/** A Continue watching card: where to pick up. */
data class Resume(
    val id: String,
    val type: MediaType,
    val name: String,
    val poster: String?,
    val background: String?,
    val logo: String?,
    val videoId: String,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val progress: Double,
    val remainingMs: Double,
) {
    val posterUrl get() = link(poster)
    val backgroundUrl get() = link(background)
    val card get() = Card(id = id, type = type, name = name, poster = poster, background = background, logo = logo)
}

data class Home(
    val continueWatching: List<Resume>,
    /** null: the add-ons couldn't be reached. */
    val rows: List<Row>?,
)

data class SearchResults(val movies: List<Card>, val series: List<Card>)

data class Video(
    val id: String,
    val season: Int,
    val episode: Int,
    val title: String?,
    val overview: String?,
    val thumbnail: String?,
    val released: String?,
    val progress: Double = 0.0,
    val watched: Boolean = false,
) {
    val thumbnailUrl get() = link(thumbnail)
    val releaseDate: Instant? get() = released?.let(::parseDate)
    val hasAired: Boolean get() = releaseDate?.let { !it.isAfter(Instant.now()) } ?: true
}

internal fun parseDate(text: String): Instant? =
    runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(text) }.getOrNull()
        ?: runCatching { LocalDate.parse(text.take(10)).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()

/** A title's page. */
data class Title(
    val id: String,
    val type: MediaType,
    val name: String,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val year: String? = null,
    val rating: String? = null,
    val description: String? = null,
    val addonName: String? = null,
    val runtime: String? = null,
    val released: String? = null,
    val country: String? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val director: List<String> = emptyList(),
    val writer: List<String> = emptyList(),
    val certification: String? = null,
    val status: String? = null,
    val trailer: String? = null,
    val inLibrary: Boolean = false,
    /** A movie's progress (0..1). */
    val progress: Double? = null,
    val videos: List<Video> = emptyList(),
) {
    val posterUrl get() = link(poster)
    val backgroundUrl get() = link(background)
    val logoUrl get() = link(logo)
    val card
        get() = Card(
            id = id, type = type, name = name, poster = poster, background = background, logo = logo, year = year,
            rating = rating, description = description,
        )

    /** Seasons in order, specials (season 0) last. */
    val seasons: List<Int>
        get() {
            val all = videos.map { it.season }.toSet()
            return all.filter { it > 0 }.sorted() + if (0 in all) listOf(0) else emptyList()
        }

    /** The episode Play means: the one in progress, else the first unwatched one after the last watched, else the first. */
    val nextEpisode: Video?
        get() {
            val aired = videos.filter { it.season > 0 && it.hasAired }
            aired.lastOrNull { it.progress > 0.02 && !it.watched }?.let { return it }
            val lastWatched = aired.indexOfLast { it.watched }
            if (lastWatched >= 0) return aired.getOrNull(lastWatched + 1) ?: aired.firstOrNull()
            return aired.firstOrNull()
        }

    /** The same title with this device's library flag and how far each episode (or the movie) was watched. */
    fun with(inLibrary: Boolean, progress: Map<String, Pair<Double, Boolean>>): Title = copy(
        inLibrary = inLibrary,
        progress = if (type == MediaType.MOVIE) progress[id]?.first else null,
        videos = videos.map { video ->
            video.copy(progress = progress[video.id]?.first ?: 0.0, watched = progress[video.id]?.second ?: false)
        },
    )
}

/** A stream the TV can open, described for the source list. */
data class StreamOption(
    val url: String,
    val addon: String,
    val name: String?,
    val title: String,
    val filename: String?,
    val quality: String?,
    val videoCodec: String?,
    val audioCodec: String?,
    val hdr: String?,
    val size: String?,
    val languages: List<String>,
    val label: String,
) {
    val id get() = url
}

data class Streams(val best: String?, val streams: List<StreamOption>)

/** A TV input with a name of its own (a console's). */
data class TvInput(val id: String, val name: String)
