package io.couchwire.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/** An image from the web, filling its frame, with the name while it loads (or when there's none). */
@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, placeholder: String = "") {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (!loaded && placeholder.isNotEmpty()) {
            Text(
                placeholder, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(6.dp),
            )
        }
        if (url != null && url.startsWith("http")) {
            AsyncImage(
                model = url, contentDescription = null, contentScale = ContentScale.Crop,
                onSuccess = { loaded = true }, modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
