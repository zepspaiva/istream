package io.couchwire.core.people

import io.couchwire.core.addons.arr
import io.couchwire.core.addons.fetchBytes
import io.couchwire.core.addons.int
import io.couchwire.core.addons.lenientJson
import io.couchwire.core.addons.number
import io.couchwire.core.addons.obj
import io.couchwire.core.addons.string
import io.couchwire.core.model.MediaType
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

// Actors' pages, from TMDB (themoviedb.org) with the person's own key: who they are and what else they were in. Add-ons
// only give a title's cast as names; TMDB knows the people, and the IMDb ids most add-ons use for titles. TMDB asks
// apps to credit it: the person page does.

data class Person(
    val id: Int,
    val name: String,
    val biography: String?,
    val birthday: String?,
    val deathday: String?,
    val placeOfBirth: String?,
    val knownForDepartment: String?,
    val photoUrl: String?,
    /** Their best-known work, most voted first. */
    val knownFor: List<Credit>,
    /** Everything they acted in, newest first. */
    val credits: List<Credit>,
)

data class Credit(
    val tmdbId: Int,
    val type: MediaType,
    val title: String,
    val year: String?,
    val character: String?,
    val posterUrl: String?,
    val votes: Int,
) {
    val key get() = "${type.raw}:$tmdbId"
}

class TmdbException(message: String) : Exception(message)

class People(
    private val http: OkHttpClient,
    private val key: String,
    private val base: HttpUrl = "https://api.themoviedb.org/3/".toHttpUrl(),
) {
    /**
     * The TMDB id of a cast member: looked up in the title's own credits when its IMDb id is known (the right person
     * even with a common name), else the best match for the name.
     */
    suspend fun find(name: String, imdbId: String? = null): Int {
        if (imdbId != null && imdbId.startsWith("tt")) {
            val found = get("find/$imdbId", "external_source" to "imdb_id")
            val movie = found["movie_results"].arr.firstOrNull().obj?.let { int(it["id"]) }
            val show = found["tv_results"].arr.firstOrNull().obj?.let { int(it["id"]) }
            val cast = when {
                movie != null -> get("movie/$movie/credits")["cast"].arr
                show != null -> get("tv/$show/aggregate_credits")["cast"].arr
                else -> emptyList()
            }
            cast.firstOrNull { string(it.obj?.get("name"))?.equals(name, ignoreCase = true) == true }
                ?.let { int(it.obj?.get("id")) }?.let { return it }
        }
        val results = get("search/person", "query" to name)["results"].arr
        return results.firstOrNull()?.let { int(it.obj?.get("id")) } ?: throw TmdbException("TMDB doesn't know $name")
    }

    suspend fun person(id: Int): Person {
        val json = get("person/$id", "append_to_response" to "combined_credits")
        val seen = mutableSetOf<String>()
        val work = json["combined_credits"].obj?.get("cast").arr.mapNotNull { credit(it) }.filter { seen.add(it.key) }
        return Person(
            id = id,
            name = string(json["name"]) ?: "",
            biography = string(json["biography"]),
            birthday = string(json["birthday"]),
            deathday = string(json["deathday"]),
            placeOfBirth = string(json["place_of_birth"]),
            knownForDepartment = string(json["known_for_department"]),
            photoUrl = image(string(json["profile_path"]), "h632"),
            knownFor = work.sortedByDescending { it.votes }.take(10),
            credits = work.sortedWith(compareByDescending<Credit> { it.year ?: "9999" }),
        )
    }

    /** The IMDb id of a credit, to open it through the add-ons (they know titles by it). */
    suspend fun imdbId(credit: Credit): String? {
        val kind = if (credit.type == MediaType.SERIES) "tv" else "movie"
        return string(get("$kind/${credit.tmdbId}/external_ids")["imdb_id"])
    }

    private fun credit(element: JsonElement): Credit? {
        val item = element.obj ?: return null
        val id = int(item["id"]) ?: return null
        // Talk shows and news (TMDB's genres 10767 and 10763), and playing themselves, aren't their work.
        if (item["genre_ids"].arr.any { int(it) == 10767 || int(it) == 10763 }) return null
        if (string(item["character"])?.contains("self", ignoreCase = true) == true) return null
        val type = when (string(item["media_type"])) {
            "movie" -> MediaType.MOVIE
            "tv" -> MediaType.SERIES
            else -> return null
        }
        val title = string(item["title"]) ?: string(item["name"]) ?: return null
        val date = string(item["release_date"]) ?: string(item["first_air_date"])
        return Credit(
            tmdbId = id, type = type, title = title, year = date?.take(4),
            character = string(item["character"]), posterUrl = image(string(item["poster_path"]), "w342"),
            votes = int(item["vote_count"]) ?: number(item["popularity"])?.toInt() ?: 0,
        )
    }

    private fun image(path: String?, size: String) = path?.let { "https://image.tmdb.org/t/p/$size$it" }

    /** One TMDB call. A short key is a v3 API key; a long one (with dots) is a v4 read access token. */
    private suspend fun get(path: String, vararg query: Pair<String, String>): JsonObject {
        val url = base.newBuilder().addEncodedPathSegments(path).apply {
            query.forEach { (name, value) -> addQueryParameter(name, value) }
            if (!isToken) addQueryParameter("api_key", key)
        }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json").apply {
            if (isToken) header("Authorization", "Bearer $key")
        }.build()
        val bytes = try {
            http.fetchBytes(request)
        } catch (e: IOException) {
            throw TmdbException(if (e.message?.contains("401") == true) "TMDB didn't accept the key in Settings" else "TMDB didn't answer")
        }
        return lenientJson.parseToJsonElement(bytes.decodeToString()).obj ?: throw TmdbException("TMDB sent something odd")
    }

    private val isToken get() = key.length > 60 && key.contains('.')
}
