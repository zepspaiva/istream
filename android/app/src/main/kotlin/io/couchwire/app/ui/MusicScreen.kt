package io.couchwire.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.MusicModel
import io.couchwire.app.model.SpotifyAccount
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Music: Remote's twin for the tablet's Spotify. The big card has what plays (album art, song, artist, the place in
 * the song, previous, play/pause, next); on the right, the volume and the dark Speakers card (where it plays, the
 * other speakers, Open Spotify, the Jam's code).
 */
@Composable
fun MusicScreen(model: AppModel, open: (Route) -> Unit) {
    val (state, account) = rememberMusic(model)
    val house by model.house.state.collectAsState()
    val now = (state as? MusicModel.State.Playing)?.now
    var showJam by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        CwCard(Modifier.weight(1f).fillMaxHeight(), padding = 14.dp) {
            if (now != null) Playing(model, now, account) else NotPlaying(model, state)
        }
        Column(Modifier.width(372.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            MusicVolume(model, now, Modifier.fillMaxWidth().weight(1f))
            Speakers(model, now, account, house.jamLink, open, jam = { showJam = true }, Modifier.fillMaxWidth().weight(1.15f))
        }
    }
    val jamLink = house.jamLink
    if (showJam && jamLink != null) JamDialog(jamLink) { showJam = false }
}

@Composable
private fun ColumnScope.Playing(model: AppModel, now: MusicModel.NowPlaying, account: SpotifyAccount.State) {
    val music = model.music
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
    // The cover, square: as tall as the card, but never more than half its width, so the song has room beside it.
    val side = minOf(maxHeight, (maxWidth - 26.dp) * 0.5f)
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
        AlbumArt(now, Modifier.size(side).clip(RoundedCornerShape(24.dp)))
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 10.dp, end = 10.dp, bottom = 6.dp)) {
            Row(
                Modifier.clip(RoundedCornerShape(18.dp)).background(palette.inset).padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (now.playing) palette.action else palette.muted))
                Text("Playing on ${where(now, account)}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.weight(1f))
            Text(now.title ?: "Spotify", fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 40.sp, lineHeight = 44.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            now.artist?.let { Text(it, fontSize = 20.sp, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp)) }
            now.album?.let { Text(it, fontSize = 17.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)) }
            Spacer(Modifier.height(24.dp))
            SongTimeline(model, now)
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Icons.Filled.SkipPrevious, "Previous", { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); music.previous() }, Modifier.weight(1f), size = 72.dp, width = Dp.Unspecified, iconSize = 32.dp)
                RoundIconButton(
                    if (now.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (now.playing) "Pause" else "Play",
                    { haptics.performHapticFeedback(HapticFeedbackType.LongPress); music.playPause() },
                    Modifier.weight(1.6f), tone = Tone.SOLID, size = 92.dp, width = Dp.Unspecified, iconSize = 40.dp,
                )
                RoundIconButton(Icons.Filled.SkipNext, "Next", { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); music.next() }, Modifier.weight(1f), size = 72.dp, width = Dp.Unspecified, iconSize = 32.dp)
            }
        }
    }
    }
}

/** The place in the song, to drag, ticking every second while it plays. */
@Composable
private fun SongTimeline(model: AppModel, now: MusicModel.NowPlaying) {
    if (now.duration <= 0) return
    var position by remember { mutableLongStateOf(now.positionNow()) }
    LaunchedEffect(now) {
        while (true) {
            position = now.positionNow()
            if (!now.playing) break
            delay(1_000)
        }
    }
    var scrubAt by remember { mutableStateOf<Long?>(null) }
    val shown = scrubAt ?: position
    val duration = now.duration
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DragBar(
            shown.toFloat() / duration, "${clock(shown / 1000.0)} of ${clock(duration / 1000.0)}", height = 14.dp,
            track = palette.track, fill = palette.action,
            onChange = { f -> scrubAt = (f * duration).toLong() },
            onDone = {
                scrubAt?.let { model.music.seekTo(it); position = it }
                scrubAt = null
            },
        )
        Row {
            Text(clock(shown / 1000.0), color = palette.muted, style = TextStyle(fontSize = 15.sp, fontFeatureSettings = "tnum"))
            Spacer(Modifier.weight(1f))
            Text("-" + clock(((duration - shown) / 1000.0).coerceAtLeast(0.0)), color = palette.muted, style = TextStyle(fontSize = 15.sp, fontFeatureSettings = "tnum"))
        }
    }
}

/** Nothing playing, Spotify not allowed yet, or no Spotify on the tablet. */
@Composable
private fun ColumnScope.NotPlaying(model: AppModel, state: MusicModel.State) {
    val music = model.music
    Column(Modifier.fillMaxWidth().weight(1f).padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        IconDot(Icons.Outlined.MusicNote, size = 72.dp)
        when (state) {
            MusicModel.State.NeedsAccess -> {
                Text("Show Spotify here", fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 40.sp)
                Text(
                    "Turn on Couchwire under Notification access, so it can see and control the Spotify app. If it's greyed out: App info › ⋮ › Allow restricted settings.",
                    fontSize = 17.sp, color = palette.muted,
                )
                PillButton("Allow", music::openAccessSettings, tone = Tone.ACTION, height = 60.dp)
            }
            MusicModel.State.NoSpotify -> {
                Text("No Spotify on this tablet", fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 40.sp)
                Text("Install the Spotify app and sign in; what it plays, anywhere in the house, shows here.", fontSize = 17.sp, color = palette.muted)
            }
            else -> {
                Text("Nothing playing", fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 40.sp)
                Text("Start something in Spotify, here or on a speaker, and it shows here.", fontSize = 17.sp, color = palette.muted)
                PillButton("Open Spotify", music::openSpotify, tone = Tone.ACTION, height = 60.dp)
            }
        }
    }
}

/** Louder, mute, quieter, as on Remote, for Spotify's volume on whichever speaker plays. */
@Composable
private fun MusicVolume(model: AppModel, now: MusicModel.NowPlaying?, modifier: Modifier) {
    val music = model.music
    val haptics = LocalHapticFeedback.current
    // The level before Mute, to bring back.
    var beforeMute by remember { mutableStateOf<Int?>(null) }
    val max = now?.maxVolume ?: 0
    val step = max(1, (max / 10.0).roundToInt())
    fun set(value: Int) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        music.setVolume(value.coerceIn(0, max))
    }
    CwCard(modifier, padding = 14.dp) {
        Row(Modifier.padding(start = 10.dp, top = 4.dp, end = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Volume", Modifier.weight(1f))
            if (now != null && max > 0) Text("${(now.volume * 100f / max).roundToInt()}%", fontSize = 14.sp, color = palette.muted)
        }
        if (now == null || max <= 0) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null, tint = palette.track, modifier = Modifier.size(48.dp))
            }
            return@CwCard
        }
        VolumeButton("Louder", Icons.Outlined.Add, Modifier.weight(1.3f)) { beforeMute = null; set(now.volume + step) }
        Spacer(Modifier.height(10.dp))
        val muted = now.volume == 0 && beforeMute != null
        VolumeButton(if (muted) "Unmute" else "Mute", Icons.AutoMirrored.Outlined.VolumeOff, Modifier.weight(1f), quiet = true) {
            if (muted) { set(beforeMute!!); beforeMute = null } else { beforeMute = now.volume; set(0) }
        }
        Spacer(Modifier.height(10.dp))
        VolumeButton("Quieter", Icons.Outlined.Remove, Modifier.weight(1.3f)) { beforeMute = null; set(now.volume - step) }
    }
}

/** The dark card: where it plays and the other speakers (from the Spotify account), Open Spotify, the Jam. */
@Composable
private fun Speakers(
    model: AppModel, now: MusicModel.NowPlaying?, account: SpotifyAccount.State, jamLink: String?,
    open: (Route) -> Unit, jam: () -> Unit, modifier: Modifier,
) {
    CwCard(modifier, color = palette.darkCard, padding = 18.dp) {
        Column(Modifier.padding(start = 4.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Speakers", fontFamily = Outfit, fontSize = 22.sp, color = palette.onDarkCard)
            Text(
                if (now != null) "Playing on ${where(now, account)}" else "Spotify isn't playing",
                fontSize = 15.sp, color = palette.onDarkCardMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // The one playing first.
        val devices = account.shown?.sortedByDescending { it.active }
        when {
            !account.signedIn -> {
                Text("Sign in to Spotify in Settings to see the speakers and move the music.", fontSize = 15.sp, color = palette.onDarkCardMuted)
                Spacer(Modifier.height(10.dp))
                PillButton("Settings", { open(Route.Settings) }, tone = Tone.ON_DARK, height = 52.dp)
            }
            devices == null -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.action, trackColor = palette.darkChip)
            devices.isEmpty() -> Text("Spotify sees no speakers right now.", fontSize = 15.sp, color = palette.onDarkCardMuted)
            else -> Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                devices.forEach { device ->
                    PillButton(
                        device.name, onClick = {
                            if (!device.active) model.spotify.playOn(device) { problem -> problem?.let(model::notify) }
                        },
                        modifier = Modifier.fillMaxWidth(), tone = if (device.active) Tone.LIGHT_ON_DARK else Tone.ON_DARK,
                        icon = Icons.Outlined.Speaker, height = 52.dp, centered = false, bold = device.active,
                    )
                }
            }
        }
        account.error?.let { Text(it, fontSize = 14.sp, color = palette.onDarkCardMuted, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.weight(0.001f).heightIn(min = 12.dp))
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (model.music.hasSpotify) PillButton("Open Spotify", model.music::openSpotify, Modifier.weight(1f), tone = Tone.ON_DARK, height = 52.dp)
            if (jamLink != null) PillButton("Jam", jam, Modifier.weight(1f), tone = Tone.ON_DARK, icon = Icons.Outlined.QrCode2, height = 52.dp)
        }
    }
}
