package io.couchwire.core

import io.couchwire.core.model.Card
import io.couchwire.core.model.MediaType
import io.couchwire.core.recommend.Recommender
import io.couchwire.core.recommend.Recommender.Rated
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "For you" ranking, with made-up titles and people. */
class RecommenderTests {
    private fun card(id: String, rating: String?) = Card(id, MediaType.MOVIE, id, rating = rating)

    @Test fun trendingAloneIsNoReason() {
        val picks = Recommender.rank(
            listOf(card("a", "6.1") to listOf("Sam Holt"), card("b", "8.0") to emptyList()),
            ratedBy = emptyMap(), excluded = emptySet(),
        )
        assertTrue(picks.isEmpty())
    }

    @Test fun backedTitlesByScoreWithReasons() {
        val rated = mapOf("ana" to listOf(
            Rated("x", 5, listOf("Sam Holt"), name = "Made Up One", profileId = "ana"),
            Rated("y", 4, listOf("Dana Reed"), name = "Made Up Two", profileId = "ana"),
        ))
        val picks = Recommender.rank(
            listOf(
                card("a", "6.0") to listOf("Dana Reed"),
                card("b", "7.0") to listOf("Sam Holt", "Dana Reed"),
                card("c", "9.0") to listOf("Nobody"),
            ),
            ratedBy = rated, excluded = emptySet(),
        )
        assertEquals(listOf("b", "a"), picks.map { it.card.id })
        assertEquals(listOf("Sam Holt", "Dana Reed"), picks.first().reasons.map { it.person })
        assertEquals("Made Up One", picks.first().reasons.first().from.single().name)
    }

    @Test fun likedPeopleLiftATitle() {
        val rated = mapOf("ana" to listOf(Rated("x", 5, listOf("Dana Reed", "Sam Holt"))))
        val picks = Recommender.rank(
            listOf(card("a", "7.0") to listOf("Sam Holt"), card("b", "7.5") to listOf("Someone Else")),
            ratedBy = rated, excluded = emptySet(),
        )
        assertEquals("a", picks.first().card.id)
        assertEquals(8.0, picks.first().score, 0.001)
        assertEquals("Sam Holt", picks.first().because)
    }

    @Test fun dislikedPeopleSinkATitleAndBonusIsCapped() {
        val rated = mapOf(
            "ana" to List(5) { Rated("r$it", 1, listOf("Lee Park")) } + List(5) { Rated("g$it", 5, listOf("Kai Moss")) },
        )
        val picks = Recommender.rank(
            listOf(card("low", "9.0") to listOf("lee park"), card("high", "5.0") to listOf("Kai Moss")),
            ratedBy = rated, excluded = emptySet(),
        )
        assertEquals(listOf("high"), picks.map { it.card.id })
        assertEquals(8.0, picks.single().score, 0.001)
    }

    @Test fun groupAveragesAndExcluded() {
        val rated = mapOf(
            "ana" to listOf(Rated("x", 5, listOf("Sam Holt"))),
            "ben" to listOf(Rated("y", 3, listOf("Sam Holt"))),
        )
        val picks = Recommender.rank(
            listOf(card("a", "7.0") to listOf("Sam Holt"), card("x", "9.9") to emptyList()),
            ratedBy = rated, excluded = setOf("x"),
        )
        assertEquals(listOf("a"), picks.map { it.card.id })
        assertEquals(7.5, picks.first().score, 0.001)
    }

    @Test fun trendingNames() {
        assertTrue(Recommender.isTrending("TMDB Trending"))
        assertTrue(Recommender.isTrending("trending now"))
        assertEquals(false, Recommender.isTrending("Popular"))
    }
}
