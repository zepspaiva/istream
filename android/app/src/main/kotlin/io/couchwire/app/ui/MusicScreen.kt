package io.couchwire.app.ui

import io.couchwire.core.spotify.SpotifyDevice
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.ui.unit.Dp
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
 * the song, previous, play/pause, next); on the right, the volume, the dark Speakers card (where it plays; a tap
 * opens the other speakers, Open Spotify and the Jam's code) and the person's playlists, to start one.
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
            MusicVolume(model, now)
            Speakers(model, now, account, house.jamLink, open, jam = { showJam = true })
            Playlists(model, account, open, Modifier.fillMaxWidth().weight(1f))
        }
    }
    val jamLink = house.jamLink
    if (showJam && jamLink != null) JamDialog(jamLink) { showJam = false }
}

@Composable
private fun ColumnScope.Playing(model: AppModel, now: MusicModel.NowPlaying, account: SpotifyAccount.State) {
    val music = model.music
    val haptics = LocalHapticFeedback.current
    // The cover on top, square, centred, as big as the card leaves room for; the song and controls below, full width.
    Box(Modifier.fillMaxWidth().weight(1f).heightIn(min = 120.dp), contentAlignment = Alignment.Center) {
        AlbumArt(now, Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(24.dp)))
    }
    Spacer(Modifier.height(18.dp))
    Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(now.title ?: "Spotify", fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 40.sp, lineHeight = 42.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(now.artist, now.album).joinToString(" · "), fontSize = 17.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(
            Modifier.clip(RoundedCornerShape(18.dp)).background(palette.inset).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (now.playing) palette.action else palette.muted))
            Text("Playing on ${where(now, account)}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Spacer(Modifier.height(18.dp))
    Box(Modifier.padding(horizontal = 14.dp)) { SongTimeline(model, now) }
    Spacer(Modifier.height(18.dp))
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIconButton(Icons.Filled.SkipPrevious, "Previous", { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); music.previous() }, size = 72.dp, width = 110.dp, iconSize = 32.dp)
        RoundIconButton(
            if (now.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (now.playing) "Pause" else "Play",
            { haptics.performHapticFeedback(HapticFeedbackType.LongPress); music.playPause() },
            tone = Tone.SOLID, size = 92.dp, width = 190.dp, iconSize = 40.dp,
        )
        RoundIconButton(Icons.Filled.SkipNext, "Next", { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); music.next() }, size = 72.dp, width = 110.dp, iconSize = 32.dp)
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

/** Quieter, mute, louder in one row, for Spotify's volume on whichever speaker plays. */
@Composable
private fun MusicVolume(model: AppModel, now: MusicModel.NowPlaying?) {
    val music = model.music
    val haptics = LocalHapticFeedback.current
    // The level before Mute, to bring back.
    var beforeMute by remember { mutableStateOf<Int?>(null) }
    val max = now?.maxVolume ?: 0
    val step = max(1, (max / 10.0).roundToInt())
    val enabled = now != null && max > 0
    fun set(value: Int) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        music.setVolume(value.coerceIn(0, max))
    }
    CwCard(Modifier.fillMaxWidth(), padding = 14.dp) {
        Row(Modifier.padding(start = 10.dp, top = 2.dp, end = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Volume", Modifier.weight(1f))
            if (enabled) Text("${(now!!.volume * 100f / max).roundToInt()}%", fontSize = 14.sp, color = palette.muted)
        }
        val volume = now?.volume ?: 0
        val muted = volume == 0 && beforeMute != null
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RoundIconButton(Icons.Outlined.Remove, "Quieter", { beforeMute = null; set(volume - step) }, Modifier.weight(1f), size = 64.dp, width = Dp.Unspecified, iconSize = 28.dp, enabled = enabled)
            RoundIconButton(
                Icons.AutoMirrored.Outlined.VolumeOff, if (muted) "Unmute" else "Mute",
                { if (muted) { set(beforeMute!!); beforeMute = null } else { beforeMute = volume; set(0) } },
                Modifier.weight(1f), size = 64.dp, width = Dp.Unspecified, enabled = enabled,
                tone = if (muted) Tone.SOLID else Tone.INSET,
            )
            RoundIconButton(Icons.Outlined.Add, "Louder", { beforeMute = null; set(volume + step) }, Modifier.weight(1f), size = 64.dp, width = Dp.Unspecified, iconSize = 28.dp, enabled = enabled)
        }
    }
}

/**
 * The dark Speakers card: where it plays, folded; a tap opens the speakers (from the Spotify account, those chosen in
 * Settings), Open Spotify and the Jam.
 */
@Composable
private fun Speakers(
    model: AppModel, now: MusicModel.NowPlaying?, account: SpotifyAccount.State, jamLink: String?,
    open: (Route) -> Unit, jam: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    CwCard(Modifier.fillMaxWidth(), color = palette.darkCard, padding = 14.dp) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable {
                expanded = !expanded
                if (expanded) model.spotify.refresh()
            }.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Speaker, contentDescription = null, tint = palette.onDarkCardMuted, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Speakers", fontFamily = Outfit, fontSize = 20.sp, color = palette.onDarkCard)
                Text(
                    if (now != null) "Playing on ${where(now, account)}" else "Spotify isn't playing",
                    fontSize = 14.sp, color = palette.onDarkCardMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = if (expanded) "Fold the speakers" else "Show the speakers", tint = palette.onDarkCard,
            )
        }
        AnimatedVisibility(expanded, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val devices = account.shown?.sortedByDescending { it.active }
                when {
                    !account.signedIn -> {
                        Text("Sign in to Spotify in Settings to see the speakers and move the music.", fontSize = 15.sp, color = palette.onDarkCardMuted)
                        PillButton("Settings", { open(Route.Settings) }, tone = Tone.ON_DARK, height = 52.dp)
                    }
                    devices == null -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.action, trackColor = palette.darkChip)
                    devices.isEmpty() -> Text("Spotify sees no speakers right now.", fontSize = 15.sp, color = palette.onDarkCardMuted)
                    else -> Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        devices.forEach { device ->
                            PillButton(
                                device.name, onClick = {
                                    if (!device.active) model.spotify.playOn(device) { problem -> problem?.let(model::notify) }
                                    expanded = false
                                },
                                modifier = Modifier.fillMaxWidth(), tone = if (device.active) Tone.LIGHT_ON_DARK else Tone.ON_DARK,
                                icon = Icons.Outlined.Speaker, height = 52.dp, centered = false, bold = device.active,
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (model.music.hasSpotify) PillButton("Open Spotify", model.music::openSpotify, Modifier.weight(1f), tone = Tone.ON_DARK, height = 52.dp)
                    if (jamLink != null) PillButton("Jam", jam, Modifier.weight(1f), tone = Tone.ON_DARK, icon = Icons.Outlined.QrCode2, height = 52.dp)
                }
            }
        }
    }
}

/**
 * The person's playlists, two to a row: a tap plays one on the speaker playing now (or the first one shown); a long
 * press chooses the speaker.
 */
@Composable
private fun Playlists(model: AppModel, account: SpotifyAccount.State, open: (Route) -> Unit, modifier: Modifier) {
    LaunchedEffect(account.signedIn) { if (account.signedIn && account.playlists == null) model.spotify.loadPlaylists() }
    val haptics = LocalHapticFeedback.current
    CwCard(modifier, padding = 14.dp) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 2.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Playlists", Modifier.weight(1f))
            if (account.signedIn) RoundIconButton(Icons.Outlined.Refresh, "Read the playlists again", model.spotify::loadPlaylists, tone = Tone.CLEAR, size = 40.dp, iconSize = 20.dp, iconTint = palette.muted)
        }
        val list = account.playlists
        val problem = account.playlistsProblem
        when {
            !account.signedIn -> Column(Modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Sign in to Spotify in Settings to start your playlists from here.", fontSize = 15.sp, color = palette.muted)
                PillButton("Settings", { open(Route.Settings) })
            }
            list == null && problem != null -> Column(Modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(problem, fontSize = 15.sp, color = palette.muted)
                PillButton("Settings", { open(Route.Settings) })
            }
            list == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 10.dp), color = palette.action, trackColor = palette.track)
            list.isEmpty() -> Text("No playlists in your Spotify yet.", fontSize = 15.sp, color = palette.muted, modifier = Modifier.padding(horizontal = 10.dp))
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(list, key = { it.id }) { playlist ->
                    var choosing by remember { mutableStateOf(false) }
                    val play: (SpotifyDevice?) -> Unit = { device ->
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        model.spotify.play(playlist, device) { problem -> model.notify(problem ?: "Playing ${playlist.name}") }
                    }
                    Box {
                        Column(
                            Modifier.clip(RoundedCornerShape(18.dp)).combinedClickableRow(onClick = { play(null) }, onLongClick = {
                                choosing = true
                                model.spotify.refresh()
                            }).padding(4.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Artwork(playlist.image, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)), playlist.name)
                            Text(playlist.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                        }
                        DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }, containerColor = palette.card, shape = RoundedCornerShape(24.dp)) {
                            val devices = account.shown.orEmpty()
                            if (devices.isEmpty()) DropdownMenuItem(text = { Text("No speakers seen") }, onClick = { choosing = false }, enabled = false)
                            devices.forEach { device ->
                                DropdownMenuItem(
                                    text = { Text("Play on ${device.name}") },
                                    leadingIcon = { Icon(Icons.Outlined.Speaker, contentDescription = null) },
                                    onClick = { choosing = false; play(device) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
