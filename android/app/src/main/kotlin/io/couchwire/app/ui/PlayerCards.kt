package io.couchwire.app.ui

import io.couchwire.core.model.Card
import io.couchwire.core.model.MediaType
import io.couchwire.core.tv.PlayerState

/** The title the TV is playing, to open its page; null when the TV didn't say which one (a video sent by another app). */
internal fun PlayerState.titleCard(): Card? = ref?.let {
    Card(
        id = it.contentId,
        type = MediaType.of(it.type ?: if (season != null) "series" else "movie"),
        name = name,
        poster = poster,
        background = backdrop,
    )
}
