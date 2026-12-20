package io.couchwire.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * An image from the web, filling its frame, over the name (seen while it loads, or when there's none). No state of its
 * own, so a loaded image doesn't recompose the poster: that keeps long rows smooth.
 */
@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, placeholder: String = "") {
    // Abstract art in the room's colours while it loads, or when there's none.
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AbstractArt(placeholder.ifEmpty { url.orEmpty() }, Modifier.fillMaxSize())
        if (url != null && url.startsWith("http")) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}
