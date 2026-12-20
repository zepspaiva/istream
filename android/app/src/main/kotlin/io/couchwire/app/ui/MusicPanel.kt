package io.couchwire.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.Tablet
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.MusicModel
import io.couchwire.app.model.SpotifyAccount
import kotlin.math.roundToInt

/** The tablet's Spotify, and which speaker plays (Spotify's answer, every 15 seconds while shown). */
@Composable
fun rememberMusic(model: AppModel): Pair<MusicModel.State, SpotifyAccount.State> {
    val music = model.music
    val account by model.spotify.state.collectAsState()
    LaunchedEffect(account.signedIn) {
        while (account.signedIn) {
            model.spotify.refresh()
            kotlinx.coroutines.delay(15_000)
        }
    }
    // Spotify is followed all the time (to wake the screen when music starts); coming back from Android's settings,
    // where the person may just have allowed it, looks again.
    LifecycleResumeEffect(music) {
        music.start()
        onPauseOrDispose { }
    }
    val state by music.state.collectAsState()
    return state to account
}

/** Where the music plays, in words: Spotify's speaker name when signed in, else what the tablet knows. */
fun where(now: MusicModel.NowPlaying, account: SpotifyAccount.State) = when {
    account.playingOn != null -> account.playingOn!!.name
    now.remote -> "a speaker"
    else -> "this tablet"
}

/**
 * Home's Music card: the tablet's Spotify (album art, what's playing, previous, play/pause, next, the volume) and which
 * speaker plays. The speaker line moves the music to another; ⋯ opens Spotify and the Jam's QR code. Nothing shows
 * without Spotify on the tablet or a Jam link.
 */
@Composable
fun MusicCard(model: AppModel, jamLink: String?, open: (Route) -> Unit, modifier: Modifier = Modifier, goToMusic: (() -> Unit)? = null) {
    val (state, account) = rememberMusic(model)
    val music = model.music
    if (state == MusicModel.State.NoSpotify && jamLink == null) return
    var picking by remember { mutableStateOf(false) }
    var showJam by remember { mutableStateOf(false) }
    // A tap anywhere but its buttons opens the Music tab.
    CwCard(modifier.fillMaxWidth(), onClick = goToMusic) {
        when (val s = state) {
            is MusicModel.State.Playing -> {
                val now = s.now
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    AlbumArt(now, Modifier.size(124.dp).clip(RoundedCornerShape(26.dp)))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            Modifier.clip(CircleShape).clickable { picking = true; model.spotify.refresh() }.padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (account.playingOn == null && !now.remote) Icons.Outlined.Tablet else Icons.Outlined.Speaker,
                                contentDescription = null, tint = palette.sage, modifier = Modifier.size(18.dp),
                            )
                            Text("Playing on ${where(now, account)}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.sage, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(now.title ?: "Spotify", fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 27.sp, lineHeight = 30.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(now.artist, now.album).joinToString(" · "), fontSize = 16.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    MoreMenu(jamLink, music::openSpotify, speakers = { picking = true; model.spotify.refresh() }, jam = { showJam = true })
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundIconButton(Icons.Filled.SkipPrevious, "Previous", music::previous)
                    RoundIconButton(
                        if (now.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (now.playing) "Pause" else "Play",
                        music::playPause, tone = Tone.ACTION, width = 84.dp,
                    )
                    RoundIconButton(Icons.Filled.SkipNext, "Next", music::next)
                    if (now.maxVolume > 0) {
                        Row(Modifier.weight(1f).padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null, tint = palette.muted, modifier = Modifier.size(20.dp))
                            DragBar(
                                now.volume.toFloat() / now.maxVolume, "Music volume", Modifier.weight(1f),
                                onChange = { f -> music.setVolume((f * now.maxVolume).roundToInt()) },
                            )
                        }
                    }
                }
            }
            MusicModel.State.NeedsAccess -> Prompt(
                "Show Spotify here",
                "Turn on Couchwire under Notification access. If it's greyed out: App info › ⋮ › Allow restricted settings.",
                "Allow", music::openAccessSettings, jamLink, jam = { showJam = true },
            )
            MusicModel.State.NoSpotify -> Prompt("Spotify Jam", "Friends scan the code to add songs.", "Show the code", { showJam = true }, null) {}
            else -> Prompt("Nothing playing", "Start something in Spotify and it shows here.", "Open Spotify", music::openSpotify, jamLink, jam = { showJam = true })
        }
    }
    if (picking) SpeakerPicker(model, account, open, close = { picking = false })
    if (showJam && jamLink != null) JamDialog(jamLink) { showJam = false }
}

@Composable
private fun MoreMenu(jamLink: String?, openSpotify: () -> Unit, speakers: () -> Unit, jam: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        RoundIconButton(Icons.Outlined.MoreHoriz, "More", { open = true }, tone = Tone.CLEAR, size = 52.dp, iconTint = palette.muted)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = palette.card, shape = RoundedCornerShape(24.dp)) {
            DropdownMenuItem(text = { Text("Speakers") }, onClick = { open = false; speakers() })
            DropdownMenuItem(text = { Text("Open Spotify") }, onClick = { open = false; openSpotify() })
            if (jamLink != null) DropdownMenuItem(text = { Text("Join the Jam") }, onClick = { open = false; jam() })
        }
    }
}

@Composable
private fun Prompt(title: String, line: String, button: String, action: () -> Unit, jamLink: String?, jam: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDot(Icons.Outlined.MusicNote, size = 56.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 22.sp)
            Text(line, fontSize = 15.sp, color = palette.muted)
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton(button, action, tone = Tone.ACTION)
        if (jamLink != null) PillButton("Join the Jam", jam)
    }
}

/** The album art from Spotify, or abstract art when there's none. */
@Composable
fun AlbumArt(now: MusicModel.NowPlaying, modifier: Modifier) {
    val art = now.art
    if (art != null) {
        Image(art.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Artwork(now.artUri, modifier, now.album ?: now.title.orEmpty())
    }
}

/**
 * The resting screen's music strip: round art, what's playing and where, and one pause button that works without
 * waking the tablet. Nothing when nothing plays.
 */
@Composable
fun MusicStrip(model: AppModel, modifier: Modifier = Modifier) {
    val (state, account) = rememberMusic(model)
    val now = (state as? MusicModel.State.Playing)?.now ?: return
    Row(
        modifier.clip(RoundedCornerShape(40.dp)).background(palette.card).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        AlbumArt(now, Modifier.size(56.dp).clip(CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(now.title ?: "Spotify", fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 20.sp, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(now.artist, where(now, account).replaceFirstChar { it.uppercase() }).joinToString(" · "),
                fontSize = 15.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        RoundIconButton(
            if (now.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (now.playing) "Pause" else "Play",
            model.music::playPause, tone = Tone.SOLID, width = 72.dp,
        )
    }
}

/** Spotify's speakers, big enough to tap from the sofa: the playing one marked; a tap moves the music there. */
@Composable
private fun SpeakerPicker(model: AppModel, account: SpotifyAccount.State, open: (Route) -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        containerColor = palette.card,
        shape = RoundedCornerShape(34.dp),
        title = { Text("Play on", fontFamily = Outfit) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val devices = account.shown
                when {
                    !account.signedIn -> Text("To see and pick Spotify's speakers here, sign in to Spotify in Settings › Spotify.")
                    devices == null -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.action, trackColor = palette.track)
                    devices.isEmpty() -> Text("Spotify sees no speakers right now. Open Spotify on a speaker's app, or ask Alexa to play Spotify.")
                    else -> devices.forEach { device ->
                        PillButton(
                            device.name + if (device.active) " · playing" else "",
                            onClick = {
                                if (!device.active) model.spotify.playOn(device) { problem -> problem?.let(model::notify) }
                                close()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            tone = if (device.active) Tone.ACTION else Tone.INSET,
                            icon = Icons.Outlined.Speaker, height = 64.dp, centered = false,
                        )
                    }
                }
                account.error?.let { Text(it, color = palette.actionText) }
            }
        },
        confirmButton = {
            if (!account.signedIn) TextButton(onClick = { close(); open(Route.Settings) }) { Text("Open Settings", color = palette.actionText) }
            else TextButton(onClick = close) { Text("Close", color = palette.actionText) }
        },
    )
}

@Composable
fun JamDialog(link: String, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        containerColor = palette.card,
        shape = RoundedCornerShape(34.dp),
        title = { Text("Join the Jam", fontFamily = Outfit) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                QrCode(link, Modifier.size(260.dp))
                Text("Scan with your phone's camera to add songs.", color = palette.muted, textAlign = TextAlign.Center)
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("Close", color = palette.actionText) } },
    )
}

/** [text] as a QR code: black on a white square with a quiet margin, so any camera reads it. */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val matrix: BitMatrix? = remember(text) {
        runCatching { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 2)) }.getOrNull()
    }
    if (matrix == null) {
        Text("That link can't be made into a QR code.", color = palette.actionText, modifier = modifier)
        return
    }
    Canvas(modifier.aspectRatio(1f).clip(RoundedCornerShape(22.dp)).background(Color.White)) {
        val cell = size.minDimension / matrix.width
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
        }
    }
}
