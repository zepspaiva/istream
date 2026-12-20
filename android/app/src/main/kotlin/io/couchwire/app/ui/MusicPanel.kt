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
import io.couchwire.app.model.HouseModel
import io.couchwire.core.house.Music

/**
 * Spotify at the top of the House tab: what's playing, play/pause, which speaker, how loud; and the Jam's QR code beside
 * it, for guests to scan. Either shows on its own when the other isn't there.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MusicPanel(house: HouseModel, music: Music?, jamLink: String?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (music != null) {
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Artwork(music.artwork, Modifier.size(180.dp).clip(RoundedCornerShape(12.dp)), music.title.orEmpty())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            music.title ?: "Nothing playing", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        music.artist?.let {
                            Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(onClick = { house.media("media_previous_track") }, modifier = Modifier.size(56.dp)) {
                                Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(36.dp))
                            }
                            FilledIconButton(onClick = { house.media("media_play_pause") }, modifier = Modifier.size(64.dp)) {
                                Icon(
                                    if (music.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (music.isPlaying) "Pause" else "Play", modifier = Modifier.size(36.dp),
                                )
                            }
                            IconButton(onClick = { house.media("media_next_track") }, modifier = Modifier.size(56.dp)) {
                                Icon(Icons.Filled.SkipNext, contentDescription = "Next", modifier = Modifier.size(36.dp))
                            }
                        }
                        music.volume?.let { saved -> VolumeSlider(saved) { house.volume(it) } }
                        if (music.sources.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                music.sources.forEach { source ->
                                    FilterChip(
                                        selected = source == music.source,
                                        onClick = { if (source != music.source) house.playOn(source) },
                                        label = { Text(source, style = MaterialTheme.typography.titleSmall) },
                                        leadingIcon = { Icon(Icons.Outlined.Speaker, contentDescription = null, modifier = Modifier.size(18.dp)) },
                                        modifier = Modifier.heightIn(min = 44.dp),
                                    )
                                }
                            }
                        }
                    }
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

/** The volume, sent when the finger lifts (not on every step of the drag). */
@Composable
private fun VolumeSlider(saved: Double, set: (Double) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.AutoMirrored.Filled.VolumeDown, contentDescription = null)
        Slider(
            value = dragging ?: saved.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { set(it.toDouble()) }; dragging = null },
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
