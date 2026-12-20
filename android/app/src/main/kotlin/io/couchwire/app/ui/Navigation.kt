package io.couchwire.app.ui

import io.couchwire.core.model.Card
import io.couchwire.core.model.Row

/** Where a tap goes inside a tab. */
sealed interface Route {
    data class Title(val card: Card) : Route
    data class Catalog(val row: Row) : Route
    /** An actor's page: found by name (and the title they're in, to pick the right one). */
    data class Person(val name: String, val fromImdbId: String? = null, val tmdbId: Int? = null) : Route
    data object Addons : Route
    data object Settings : Route
}
