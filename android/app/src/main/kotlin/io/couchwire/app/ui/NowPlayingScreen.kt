package io.couchwire.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.Card
import io.couchwire.core.tv.PlayerState
import io.couchwire.core.tv.PlayerTrack
import io.couchwire.core.tv.TvConnection
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * What the TV is playing, as the TV page's big top card: the artwork (tap for the title's page), the place, pause and
 * ±10 s, audio and subtitles, and stop. Mirrors NowPlayingView.swift; volume and power are the TV page's own buttons.
 */
@Composable
fun NowPlayingCard(model: AppModel, now: PlayerState, openTitle: (Card) -> Unit, modifier: Modifier = Modifier) {
    val tracks by model.tv.tracks.collectAsState()
    // Where the tablet last asked the TV to go, shared by the timeline and the ±10 s buttons.
    val sentTo = remember { mutableStateOf<Double?>(null) }
    val card = now.titleCard()
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier) {
        BoxWithConstraints {
            val wide = maxWidth > 720.dp
            val artwork = @Composable { m: Modifier ->
                val shape = Modifier.aspectRatio(16f / 9f).clip(RoundedCornerShape(18.dp))
                Artwork(now.artworkUrl, m.then(if (card != null) shape.clickable { openTitle(card) } else shape), now.name)
            }
            val controls = @Composable { m: Modifier ->
                Column(m, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Heading(now)
                    Timeline(model, now, sentTo)
                    Transport(model, now, sentTo)
                    Choices(model, tracks.audio, tracks.subs)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (card != null) {
                            FilledTonalButton(onClick = { openTitle(card) }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (card.type == io.couchwire.core.model.MediaType.SERIES) "About this show" else "About this movie")
                            }
                        }
                        OutlinedButton(
                            onClick = { model.tv.stopVideo() },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.weight(1f).height(48.dp),
                        ) {
                            Icon(Icons.Filled.Stop, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Stop")
                        }
                    }
                }
            }
            if (wide) {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    artwork(Modifier.weight(1f))
                    controls(Modifier.weight(1f))
                }
            } else {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    artwork(Modifier.fillMaxWidth())
                    controls(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun Heading(now: PlayerState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(now.name, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        now.episodeLine?.let {
            Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val waiting = when {
            now.screen == "intro" -> "Starting on the TV"
            now.buffering == true -> "Loading…"
            else -> null
        }
        waiting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** The place in the video. Holds where the tablet asked to go until the TV reports from there, so it doesn't jump back. */
@Composable
private fun Timeline(model: AppModel, now: PlayerState, sentTo: MutableState<Double?>) {
    val haptics = LocalHapticFeedback.current
    var scrubAt by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(now.position) {
        val target = sentTo.value
        if (target != null && abs(now.position - target) < 15) sentTo.value = null
    }
    val duration = now.duration.coerceAtLeast(1.0)
    val shown = scrubAt?.toDouble() ?: sentTo.value ?: now.position
    Column {
        Slider(
            value = shown.coerceIn(0.0, duration).toFloat(),
            valueRange = 0f..duration.toFloat(),
            enabled = now.duration > 0,
            onValueChange = { scrubAt = it },
            onValueChangeFinished = {
                scrubAt?.let { target ->
                    sentTo.value = target.toDouble()
                    model.tv.seekTo(target.toDouble())
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                }
                scrubAt = null
            },
        )
        val digits = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
        Row {
            Text(clock(shown), style = digits, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("-" + clock((duration - shown).coerceAtLeast(0.0)), style = digits, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Transport(model: AppModel, now: PlayerState, sentTo: MutableState<Double?>) {
    val haptics = LocalHapticFeedback.current
    val enabled = now.screen != "intro"
    fun jump(seconds: Double) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        val from = sentTo.value ?: now.position
        sentTo.value = (from + seconds).coerceIn(0.0, now.duration.coerceAtLeast(0.0))
        model.tv.seekBy(seconds)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { jump(-10.0) }, enabled = enabled, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.Replay10, contentDescription = "Back 10 seconds", modifier = Modifier.size(34.dp))
        }
        IconButton(onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            model.tv.togglePause()
        }, enabled = enabled, modifier = Modifier.size(80.dp)) {
            Icon(
                if (now.isPlaying) Icons.Filled.PauseCircle else Icons.Filled.PlayCircle,
                contentDescription = if (now.isPlaying) "Pause" else "Play",
                tint = Accent, modifier = Modifier.size(76.dp),
            )
        }
        IconButton(onClick = { jump(10.0) }, enabled = enabled, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Filled.Forward10, contentDescription = "Forward 10 seconds", modifier = Modifier.size(34.dp))
        }
    }
}

@Composable
private fun Choices(model: AppModel, audio: List<PlayerTrack>, subs: List<PlayerTrack>) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TrackMenu(
            Icons.Outlined.GraphicEq, "Audio", audio.firstOrNull { it.on }?.name ?: "Default", Modifier.weight(1f),
        ) { done ->
            if (audio.isEmpty()) DropdownMenuItem(text = { Text("Only one audio track") }, onClick = done, enabled = false)
            audio.forEachIndexed { index, track ->
                TrackItem(track.name, track.on) { model.tv.chooseAudio(index); done() }
            }
        }
        TrackMenu(
            Icons.Outlined.ClosedCaption, "Subtitles", subs.firstOrNull { it.on }?.name ?: "Off", Modifier.weight(1f),
        ) { done ->
            TrackItem("Off", subs.none { it.on }) { model.tv.chooseSubtitle(-1); done() }
            subs.forEachIndexed { index, track ->
                TrackItem(track.name, track.on) { model.tv.chooseSubtitle(index); done() }
            }
        }
    }
}

@Composable
private fun TrackItem(name: String, on: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(name) }, onClick = onClick,
        leadingIcon = { if (on) Icon(Icons.Filled.Check, contentDescription = null) else Spacer(Modifier.size(24.dp)) },
    )
}

@Composable
private fun TrackMenu(
    icon: ImageVector,
    title: String,
    value: String,
    modifier: Modifier,
    items: @Composable ColumnScope.(done: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            onClick = { open = true },
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(icon, contentDescription = null)
                Column {
                    Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                }
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { items { open = false } }
    }
}


private fun clock(seconds: Double): String {
    val total = seconds.toLong()
    val h = total / 3600
    val m = total / 60 % 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
