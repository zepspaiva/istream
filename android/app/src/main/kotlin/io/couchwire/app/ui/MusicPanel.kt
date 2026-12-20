package io.couchwire.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import androidx.compose.foundation.Image
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Tablet
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.MusicModel
import kotlin.math.roundToInt

/**
 * The tablet's Spotify at the top of the House tab: the album art, what's playing, play/pause/skip and the volume,
 * wherever it plays; buttons into the Spotify app for the speaker and the Jam. A pasted Jam link shows as a QR code
 * beside it.
 */
@Composable
fun MusicPanel(model: AppModel, jamLink: String?, modifier: Modifier = Modifier) {
    val music = model.music
    LifecycleResumeEffect(music) {
        music.start()
        onPauseOrDispose { music.stop() }
    }
    val state by music.state.collectAsState()
    if (state == MusicModel.State.NoSpotify && jamLink == null) return
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (state != MusicModel.State.NoSpotify) {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (val s = state) {
                    is MusicModel.State.Playing -> PlayingCard(music, s.now)
                    MusicModel.State.NeedsAccess -> Prompt(
                        "Show Spotify here",
                        "Let Couchwire see what the Spotify app plays: turn on Couchwire under Notification access. (If it's greyed out: App info › ⋮ › Allow restricted settings.)",
                        "Allow", music::openAccessSettings,
                    )
                    else -> Prompt("Spotify isn't playing", "Start something in Spotify and it shows here.", "Open Spotify", music::openSpotify)
                }
            }
        }
        if (jamLink != null) {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.width(300.dp).fillMaxHeight()) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Join the Jam", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    QrCode(jamLink, Modifier.size(220.dp))
                    Text(
                        "Scan with your phone's camera to add songs.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun Prompt(title: String, line: String, button: String, action: () -> Unit) {
    Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.MusicNote, contentDescription = null, tint = Accent, modifier = Modifier.size(48.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(line, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalButton(onClick = action) { Text(button) }
    }
}

@Composable
private fun PlayingCard(music: MusicModel, now: MusicModel.NowPlaying) {
    Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        val art = now.art
        if (art != null) {
            Image(
                art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(200.dp).clip(RoundedCornerShape(12.dp)),
            )
        } else {
            Artwork(now.artUri, Modifier.size(200.dp).clip(RoundedCornerShape(12.dp)), now.album.orEmpty())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                now.title ?: "Spotify", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(now.artist, now.album).joinToString(" · "),
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = music::previous, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
                }
                FilledIconButton(onClick = music::playPause, modifier = Modifier.size(64.dp)) {
                    Icon(
                        if (now.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (now.playing) "Pause" else "Play", modifier = Modifier.size(36.dp),
                    )
                }
                IconButton(onClick = music::next, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
                }
                Spacer(Modifier.width(8.dp))
                Icon(if (now.remote) Icons.Outlined.Speaker else Icons.Outlined.Tablet, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    if (now.remote) "On a speaker" else "On this tablet",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (now.maxVolume > 0) VolumeSlider(now.volume, now.maxVolume, music::setVolume)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalButton(onClick = music::openSpotify) {
                    Icon(Icons.Outlined.Speaker, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Speakers")
                }
                FilledTonalButton(onClick = music::openSpotify) {
                    Icon(Icons.Outlined.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Start a Jam")
                }
            }
        }
    }
}

/** The volume in Spotify's own steps, sent as the finger moves. */
@Composable
private fun VolumeSlider(volume: Int, max: Int, set: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.AutoMirrored.Filled.VolumeDown, contentDescription = null)
        Slider(
            value = dragging ?: volume.toFloat(),
            valueRange = 0f..max.toFloat(),
            onValueChange = { value ->
                val step = value.roundToInt()
                if (step != dragging?.roundToInt()) set(step)
                dragging = value
            },
            onValueChangeFinished = { dragging = null },
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
    }
}

/** [text] as a QR code: black on a white square with a quiet margin, so any camera reads it off the dark screen. */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val matrix: BitMatrix? = remember(text) {
        runCatching { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2)) }.getOrNull()
    }
    if (matrix == null) {
        Text("That link can't be made into a QR code.", color = MaterialTheme.colorScheme.error, modifier = modifier)
        return
    }
    Canvas(modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Color.White)) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
