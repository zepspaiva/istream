package io.couchwire.core.recommend

import io.couchwire.core.model.Card

/**
 * "For you": ranks candidate titles (the add-ons' trending catalogs) by IMDb score, plus points for the cast, directors
 * and writers of titles each person watching has rated.
 *
 * For each person, every name in a title they rated is worth (stars − 3): +2 for a 5-star title, +1 for 4, 0 for 3,
 * −1 for 2, −2 for 1, summed over their ratings. A candidate gets half the worth of each of its names, capped at ±3,
 * per person; the people watching together get the average of their bonuses. A title with no IMDb score counts as 5.
 * Only titles the ratings lift (a bonus above 0) are suggested: trending alone isn't a reason.
 */
object Recommender {
    data class Rated(
        val contentId: String,
        val stars: Int,
        val people: List<String>,
        val name: String = "",
        val profileId: String = "",
    )

    /** One name the title shares with well-rated ones, and those titles (best first). */
    data class Reason(val person: String, val from: List<Rated>)

    data class Pick(
        val card: Card,
        val score: Double,
        val imdb: Double?,
        /** The best-liked names the title shares with well-rated ones, to say why it's here (at most three). */
        val reasons: List<Reason>,
    ) {
        val because: String? get() = reasons.firstOrNull()?.person
    }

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

    /**
     * [candidates] with their people (a card's own, or found on its page); [ratedBy] each person's ratings;
     * [excluded] content ids to leave out (rated or dismissed by someone watching). Best first.
     */
    fun rank(
        candidates: List<Pair<Card, List<String>>>,
        ratedBy: Map<String, List<Rated>>,
        excluded: Set<String>,
    ): List<Pick> {
        val worths = ratedBy.values.map(::affinity)
        val liked = ratedBy.values.flatten().filter { it.stars >= 4 }
        return candidates
            .filter { (card, _) -> card.id !in excluded }
            .map { (card, people) ->
                val names = people.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy(::key)
                val bonuses = worths.map { worth ->
                    (names.sumOf { worth[key(it)] ?: 0.0 } * 0.5).coerceIn(-MAX_BONUS, MAX_BONUS)
                }
                val bonus = if (bonuses.isEmpty()) 0.0 else bonuses.average()
                val imdb = card.rating?.toDoubleOrNull()
                val reasons = names
                    .map { name -> name to worths.sumOf { it[key(name)] ?: 0.0 } }
                    .filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .take(3)
                    .map { (name, _) ->
                        Reason(name, liked.filter { rated -> rated.people.any { key(it) == key(name) } }
                            .sortedByDescending { it.stars }.distinctBy { it.contentId })
                    }
                bonus to Pick(card, (imdb ?: UNKNOWN_SCORE) + bonus, imdb, reasons)
            }
            .filter { (bonus, _) -> bonus > 0 }
            .map { it.second }
            .sortedByDescending { it.score }
    }

    /** Whether a catalog is one of the trending ones: "trending" in its name, any case. */
    fun isTrending(catalogName: String) = catalogName.contains("trending", ignoreCase = true)
}
