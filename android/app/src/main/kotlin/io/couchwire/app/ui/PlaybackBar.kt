package io.couchwire.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.Playback
import io.couchwire.core.model.Card
import io.couchwire.core.model.MediaType
import io.couchwire.core.tv.PlayerState
import io.couchwire.core.tv.TvConnection
import kotlinx.coroutines.launch

/**
 * Above the content: what's being sent to the TV, then what the TV is playing. Mirrors PlaybackBar in Components.swift.
 * A tap opens Now Playing; the info button opens the title's page.
 */
@Composable
fun PlaybackBar(model: AppModel, openTitle: (Card) -> Unit, modifier: Modifier = Modifier) {
    val sending by model.playback.state.collectAsState()
    val player by model.tv.state.collectAsState()
    val status by model.tv.status.collectAsState()
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    fun volume(change: TvConnection.Volume) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        scope.launch { runCatching { model.tv.volume(change) } }
    }
    val now = player?.takeIf { status == TvConnection.Status.CONNECTED && it.isActive }

    val shown: Any? = if (sending.isVisible) sending else now
    AnimatedContent(targetState = shown, contentKey = { it?.javaClass }, modifier = modifier, label = "playback") { target ->
        when (target) {
            is Playback.State -> Bar(target.artwork) {
                Column(Modifier.weight(1f)) {
                    Text(target.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (target.subtitle.isEmpty()) target.step else "${target.step} · ${target.subtitle}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                when (target.phase) {
                    Playback.Phase.SENDING, Playback.Phase.FOLLOWING ->
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Playback.Phase.PLAYING -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color(0xFF34C759))
                    Playback.Phase.FAILED -> Icon(Icons.Filled.Warning, contentDescription = null, tint = Color(0xFFFF9F0A))
                    Playback.Phase.IDLE -> Unit
                }
                IconButton(onClick = { model.playback.dismiss() }) {
                    Icon(Icons.Filled.Close, contentDescription = "Hide", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            is PlayerState -> Bar(target.artworkUrl, onClick = { model.showNowPlaying.value = true }) {
                Column(Modifier.weight(1f)) {
                    Text(target.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        target.episodeLine ?: if (target.screen == "intro") "Starting on the TV" else "On the TV",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                target.titleCard()?.let { card ->
                    IconButton(onClick = { openTitle(card) }) {
                        Icon(Icons.Outlined.Info, contentDescription = "About this title", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { volume(TvConnection.Volume.DOWN) }) {
                    Icon(Icons.AutoMirrored.Filled.VolumeDown, contentDescription = "Volume down")
                }
                IconButton(onClick = { volume(TvConnection.Volume.MUTE) }) {
                    Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = "Mute")
                }
                IconButton(onClick = { volume(TvConnection.Volume.UP) }) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Volume up")
                }
                if (target.screen == "intro") {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        model.tv.togglePause()
                    }) {
                        Icon(
                            if (target.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (target.isPlaying) "Pause" else "Play",
                        )
                    }
                }
            }
            else -> Spacer(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Bar(artwork: String?, onClick: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    FloatingSurface(
        shape = RoundedCornerShape(14.dp),
        onClick = onClick,
        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Artwork(artwork, Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)))
            Spacer(Modifier.width(8.dp))
            content()
        }
    }
}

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
