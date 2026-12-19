package io.couchwire.app.ui

import io.couchwire.core.model.Card
import io.couchwire.core.model.Row

/** Where a tap goes inside a tab. */
sealed interface Route {
    data class Title(val card: Card) : Route
    data class Catalog(val row: Row) : Route
    data object Addons : Route
    data object Settings : Route
}
