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
            listOf(Recommender.Candidate(card("a", "6.1"), listOf("Sam Holt")), Recommender.Candidate(card("b", "8.0"), emptyList())),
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
                Recommender.Candidate(card("a", "6.0"), listOf("Dana Reed")),
                Recommender.Candidate(card("b", "7.0"), listOf("Sam Holt", "Dana Reed")),
                Recommender.Candidate(card("c", "9.0"), listOf("Nobody")),
            ),
            ratedBy = rated, excluded = emptySet(),
        )
        assertEquals(listOf("b", "a"), picks.map { it.card.id })
        assertEquals(listOf("Sam Holt", "Dana Reed"), picks.first().reasons.map { it.label })
        assertEquals("Made Up One", picks.first().reasons.first().from.single().name)
    }

    @Test fun likedPeopleLiftATitle() {
        val rated = mapOf("ana" to listOf(Rated("x", 5, listOf("Dana Reed", "Sam Holt"))))
        val picks = Recommender.rank(
            listOf(Recommender.Candidate(card("a", "7.0"), listOf("Sam Holt")), Recommender.Candidate(card("b", "7.5"), listOf("Someone Else"))),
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
            listOf(Recommender.Candidate(card("low", "9.0"), listOf("lee park")), Recommender.Candidate(card("high", "5.0"), listOf("Kai Moss"))),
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
            listOf(Recommender.Candidate(card("a", "7.0"), listOf("Sam Holt")), Recommender.Candidate(card("x", "9.9"), emptyList())),
            ratedBy = rated, excluded = setOf("x"),
        )
        assertEquals(listOf("a"), picks.map { it.card.id })
        assertEquals(7.5, picks.first().score, 0.001)
    }

    @Test fun likedGenresCountToo() {
        val rated = mapOf("ana" to listOf(
            Rated("x", 5, emptyList(), name = "Made Up One", profileId = "ana", genres = listOf("Thriller")),
            Rated("y", 1, emptyList(), name = "Made Up Two", profileId = "ana", genres = listOf("Comedy")),
        ))
        val picks = Recommender.rank(
            listOf(
                Recommender.Candidate(card("a", "6.0").copy(genres = listOf("thriller")), emptyList()),
                Recommender.Candidate(card("b", "9.0").copy(genres = listOf("Comedy")), emptyList()),
                Recommender.Candidate(card("c", "7.0"), emptyList(), genres = listOf("Thriller", "Comedy")),
            ),
            ratedBy = rated, excluded = emptySet(),
        )
        assertEquals(listOf("a"), picks.map { it.card.id })
        assertEquals(7.0, picks.single().score, 0.001)
        assertEquals("thriller", picks.single().reasons.single().label)
        assertTrue(picks.single().reasons.single().isGenre)
    }

    @Test fun trendingNames() {
        assertTrue(Recommender.isTrending("TMDB Trending"))
        assertTrue(Recommender.isTrending("trending now"))
        assertEquals(false, Recommender.isTrending("Popular"))
    }
}
