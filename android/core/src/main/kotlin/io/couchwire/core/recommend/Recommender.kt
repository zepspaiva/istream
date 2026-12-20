package io.couchwire.core.recommend

import io.couchwire.core.model.Card

/**
 * "For you": ranks candidate titles (the add-ons' trending catalogs) by IMDb score, plus points from what each person
 * watching has rated.
 *
 * - People: every name (cast, directors, writers) in a title a person rated is worth (stars − 3) to them: +2 for a
 *   5-star title, +1 for 4, 0 for 3, −1 for 2, −2 for 1, summed over their ratings. A candidate gets half the worth of
 *   each of its names.
 * - Genres: each genre is worth the average of (stars − 3) over the person's rated titles in it. A candidate gets half
 *   the average worth of its genres the person has rated.
 *
 * Per person the two add up, capped at ±3; people watching together get the average. A title with no IMDb score counts
 * as 5. Only titles the ratings lift (a bonus above 0) are suggested: trending alone isn't a reason.
 */
object Recommender {
    data class Rated(
        val contentId: String,
        val stars: Int,
        val people: List<String>,
        val name: String = "",
        val profileId: String = "",
        val genres: List<String> = emptyList(),
    )

    /** A person or a genre the title shares with well-rated ones, and those titles (best first). */
    data class Reason(val label: String, val isGenre: Boolean, val from: List<Rated>)

    data class Pick(
        val card: Card,
        val score: Double,
        val imdb: Double?,
        /** Why it's here: up to three people, then the best-liked genre. */
        val reasons: List<Reason>,
    ) {
        val because: String? get() = reasons.firstOrNull()?.label
    }

    data class Candidate(val card: Card, val people: List<String>, val genres: List<String> = card.genres)

    const val UNKNOWN_SCORE = 5.0
    const val MAX_BONUS = 3.0

    private fun key(name: String) = name.trim().lowercase()

    /** Each name's worth for one person. */
    fun affinity(rated: List<Rated>): Map<String, Double> {
        val worth = mutableMapOf<String, Double>()
        for (title in rated) {
            if (title.stars !in 1..5) continue
            for (name in title.people.map(::key).distinct()) {
                worth[name] = (worth[name] ?: 0.0) + (title.stars - 3)
            }
        }
        return worth
    }

    /** Each genre's worth for one person: the average (stars − 3) of their rated titles in it. */
    fun genreAffinity(rated: List<Rated>): Map<String, Double> =
        rated.filter { it.stars in 1..5 }
            .flatMap { title -> title.genres.map(::key).distinct().map { it to (title.stars - 3).toDouble() } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, values) -> values.average() }

    /**
     * [candidates] with their people and genres; [ratedBy] each person's ratings; [excluded] content ids to leave out
     * (rated or dismissed by someone watching). Best first.
     */
    fun rank(candidates: List<Candidate>, ratedBy: Map<String, List<Rated>>, excluded: Set<String>): List<Pick> {
        val worths = ratedBy.values.map(::affinity)
        val genreWorths = ratedBy.values.map(::genreAffinity)
        val liked = ratedBy.values.flatten().filter { it.stars >= 4 }
        return candidates
            .filter { it.card.id !in excluded }
            .mapNotNull { candidate ->
                val names = candidate.people.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy(::key)
                val genres = candidate.genres.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy(::key)
                val bonuses = worths.indices.map { i ->
                    val people = names.sumOf { worths[i][key(it)] ?: 0.0 } * 0.5
                    val known = genres.mapNotNull { genreWorths[i][key(it)] }
                    val genre = if (known.isEmpty()) 0.0 else known.average() * 0.5
                    (people + genre).coerceIn(-MAX_BONUS, MAX_BONUS)
                }
                val bonus = if (bonuses.isEmpty()) 0.0 else bonuses.average()
                if (bonus <= 0) return@mapNotNull null
                val personReasons = names
                    .map { name -> name to worths.sumOf { it[key(name)] ?: 0.0 } }
                    .filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .take(3)
                    .map { (name, _) ->
                        Reason(name, false, liked.filter { rated -> rated.people.any { key(it) == key(name) } }
                            .sortedByDescending { it.stars }.distinctBy { it.contentId })
                    }
                val genreReason = genres
                    .map { genre -> genre to genreWorths.sumOf { it[key(genre)] ?: 0.0 } }
                    .filter { it.second > 0 }
                    .maxByOrNull { it.second }
                    ?.let { (genre, _) ->
                        Reason(genre, true, liked.filter { rated -> rated.genres.any { key(it) == key(genre) } }
                            .sortedByDescending { it.stars }.distinctBy { it.contentId })
                    }
                val imdb = candidate.card.rating?.toDoubleOrNull()
                Pick(candidate.card, (imdb ?: UNKNOWN_SCORE) + bonus, imdb, personReasons + listOfNotNull(genreReason))
            }
            .sortedByDescending { it.score }
    }

    /** Whether a catalog is one of the trending ones: "trending" in its name, any case. */
    fun isTrending(catalogName: String) = catalogName.contains("trending", ignoreCase = true)
}
