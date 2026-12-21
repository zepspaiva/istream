package io.couchwire.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Tv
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
import io.couchwire.app.model.namesOf
import io.couchwire.core.model.Card
import io.couchwire.core.model.Resume
import io.couchwire.core.tv.PlayerState
import io.couchwire.core.tv.PlayerTrack
import io.couchwire.core.tv.TvConnection
import kotlin.math.abs

/**
 * Remote: what the TV plays, big (artwork, audio and subtitles, the place in it, pause and ±10 s, stop), the volume,
 * and the TV itself (power, Couchwire, inputs). With nothing playing, the big card shows the TV's state and
 * Continue watching.
 */
@Composable
fun RemoteScreen(model: AppModel, openTitle: (Card) -> Unit, open: (Route) -> Unit, resume: (Resume) -> Unit) {
    val tv = rememberTvControls(model)
    val player by model.tv.state.collectAsState()
    val now = player?.takeIf { tv.status == TvConnection.Status.CONNECTED && it.isActive }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
        CwCard(Modifier.weight(1f).fillMaxHeight(), padding = 14.dp) {
            if (now != null) NowPlaying(model, now, tv, openTitle) else Idle(model, tv, open, resume)
        }
        Column(Modifier.width(372.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CwCard(Modifier.fillMaxWidth().weight(1f), padding = 14.dp) {
                SectionLabel("Volume", Modifier.padding(start = 10.dp, top = 4.dp, bottom = 12.dp))
                VolumeButton("Louder", Icons.Outlined.Add, Modifier.weight(1.3f)) { tv.volume(TvConnection.Volume.UP) }
                Spacer(Modifier.height(10.dp))
                VolumeButton("Mute", Icons.AutoMirrored.Outlined.VolumeOff, Modifier.weight(1f), quiet = true) { tv.volume(TvConnection.Volume.MUTE) }
                Spacer(Modifier.height(10.dp))
                VolumeButton("Quieter", Icons.Outlined.Remove, Modifier.weight(1.3f)) { tv.volume(TvConnection.Volume.DOWN) }
            }
            CwCard(Modifier.fillMaxWidth(), color = palette.darkCard, padding = 18.dp) {
                TvHeader(tv, nameSize = 22)
                Spacer(Modifier.height(14.dp))
                tv.problem?.let { Text(it, fontSize = 14.sp, color = palette.onDarkCardMuted, modifier = Modifier.padding(bottom = 10.dp)) }
                TvSources(tv, columns = 2)
                TextButton(onClick = { model.forgetTv() }, modifier = Modifier.align(Alignment.End).padding(top = 4.dp)) {
                    Text("Use another TV", color = palette.onDarkCardMuted, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
fun VolumeButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, quiet: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(26.dp), color = palette.inset,
        contentColor = if (quiet) palette.muted else palette.text,
        modifier = modifier.fillMaxWidth().heightIn(min = if (quiet) 56.dp else 64.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(if (quiet) 22.dp else 28.dp))
            if (quiet) Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            else Text(label, fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 22.sp)
        }
    }
}

// MARK: Playing

@Composable
private fun ColumnScope.NowPlaying(model: AppModel, now: PlayerState, tv: TvControls, openTitle: (Card) -> Unit) {
    val tracks by model.tv.tracks.collectAsState()
    // Where the tablet last asked the TV to go, shared by the timeline and the ±10 s buttons.
    val sentTo = remember { mutableStateOf<Double?>(null) }
    val card = now.titleCard()
    Box(
        Modifier.fillMaxWidth().weight(1f).heightIn(min = 160.dp).clip(RoundedCornerShape(24.dp))
            .then(if (card != null) Modifier.clickable { openTitle(card) } else Modifier),
    ) {
        Artwork(now.artworkUrl, Modifier.fillMaxSize(), now.name)
        Row(
            Modifier.padding(16.dp).clip(RoundedCornerShape(18.dp)).background(palette.card).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(palette.action))
            val waiting = when {
                now.screen == "intro" -> "Starting on ${tv.title}"
                now.buffering == true -> "Loading on ${tv.title}"
                else -> "Playing on ${tv.title}"
            }
            Text(waiting, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
        }
        Viewers(model, Modifier.align(Alignment.TopEnd).padding(16.dp))
    }
    Spacer(Modifier.height(18.dp))
    Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(now.name, fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 40.sp, lineHeight = 42.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            now.episodeLine?.let { Text(it, fontSize = 17.sp, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        TrackPill("Audio", tracks.audio.firstOrNull { it.on }?.name ?: "Default") { done ->
            if (tracks.audio.isEmpty()) DropdownMenuItem(text = { Text("Only one audio track") }, onClick = done, enabled = false)
            tracks.audio.forEachIndexed { index, track -> TrackItem(track.name, track.on) { model.tv.chooseAudio(index); done() } }
        }
        TrackPill("Subtitles", tracks.subs.firstOrNull { it.on }?.name ?: "Off") { done ->
            TrackItem("Off", tracks.subs.none(PlayerTrack::on)) { model.tv.chooseSubtitle(-1); done() }
            tracks.subs.forEachIndexed { index, track -> TrackItem(track.name, track.on) { model.tv.chooseSubtitle(index); done() } }
        }
    }
    Spacer(Modifier.height(18.dp))
    Timeline(model, now, sentTo)
    Spacer(Modifier.height(18.dp))
    Transport(model, now, sentTo, card, openTitle)
}

/** Who is watching what plays, so whose Continue watching keeps the place; a tap changes it for this video. */
@Composable
private fun Viewers(model: AppModel, modifier: Modifier) {
    val profiles by model.taste.profiles.collectAsState()
    val viewers by model.viewers.collectAsState()
    val who = viewers ?: return
    if (profiles.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.clip(RoundedCornerShape(18.dp)).background(palette.card).clickable { open = true }
                .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Watching: " + namesOf(profiles, who).ifEmpty { "nobody" }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = palette.card, shape = RoundedCornerShape(24.dp)) {
            Text("Keep the place in Continue for", fontSize = 14.sp, color = palette.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            ProfileChecks(profiles, who) { profile, on -> model.setViewer(profile.id, on) }
        }
    }
}

/** The place in the video, to drag. Holds where the tablet asked to go until the TV reports from there. */
@Composable
private fun Timeline(model: AppModel, now: PlayerState, sentTo: MutableState<Double?>) {
    val haptics = LocalHapticFeedback.current
    var scrubAt by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(now.position) {
        val target = sentTo.value
        if (target != null && abs(now.position - target) < 15) sentTo.value = null
    }
    val duration = now.duration.coerceAtLeast(1.0)
    val shown = scrubAt ?: sentTo.value ?: now.position
    Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DragBar(
            (shown / duration).toFloat(), "${clock(shown)} of ${clock(duration)}", height = 14.dp,
            track = palette.track, fill = palette.action,
            onChange = if (now.duration > 0) { f -> scrubAt = f * duration } else null,
            onDone = {
                scrubAt?.let { target ->
                    sentTo.value = target
                    model.tv.seekTo(target)
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                }
                scrubAt = null
            },
        )
        Row {
            Text(clock(shown), color = palette.muted, style = TextStyle(fontSize = 15.sp, fontFeatureSettings = "tnum"))
            Spacer(Modifier.weight(1f))
            Text("-" + clock((duration - shown).coerceAtLeast(0.0)), color = palette.muted, style = TextStyle(fontSize = 15.sp, fontFeatureSettings = "tnum"))
        }
    }
}

@Composable
private fun Transport(model: AppModel, now: PlayerState, sentTo: MutableState<Double?>, card: Card?, openTitle: (Card) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val enabled = now.screen != "intro"
    fun jump(seconds: Double) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        val from = sentTo.value ?: now.position
        sentTo.value = (from + seconds).coerceIn(0.0, now.duration.coerceAtLeast(0.0))
        model.tv.seekBy(seconds)
    }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        RoundIconButton(Icons.Filled.Stop, "Stop", { model.tv.stopVideo() }, size = 72.dp)
        RoundIconButton(Icons.Filled.Replay10, "Back 10 seconds", { jump(-10.0) }, size = 72.dp, width = 110.dp, iconSize = 30.dp, enabled = enabled)
        RoundIconButton(
            if (now.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (now.isPlaying) "Pause" else "Play",
            {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                model.tv.togglePause()
            },
            tone = Tone.SOLID, size = 92.dp, width = 190.dp, iconSize = 40.dp, enabled = enabled,
        )
        RoundIconButton(Icons.Filled.Forward10, "Forward 10 seconds", { jump(10.0) }, size = 72.dp, width = 110.dp, iconSize = 30.dp, enabled = enabled)
        RoundIconButton(Icons.Outlined.Info, "About this title", { card?.let(openTitle) }, size = 72.dp, enabled = card != null)
    }
}

@Composable
private fun TrackPill(title: String, value: String, items: @Composable ColumnScope.(done: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        PillButton("$title · $value", { open = true }, height = 52.dp)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = palette.card, shape = RoundedCornerShape(24.dp)) {
            items { open = false }
        }
    }
}

@Composable
private fun TrackItem(name: String, on: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(name, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal) }, onClick = onClick,
        leadingIcon = { if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = palette.actionText) else Spacer(Modifier.size(24.dp)) },
    )
}

// MARK: Nothing playing

@Composable
private fun ColumnScope.Idle(model: AppModel, tv: TvControls, open: (Route) -> Unit, resume: (Resume) -> Unit) {
    Column(Modifier.fillMaxWidth().weight(1f).padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        IconDot(Icons.Outlined.Tv, size = 72.dp)
        Text("Nothing playing", fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 40.sp)
        Text("${tv.title}: ${tv.statusLine.replaceFirstChar { it.lowercase() }}.", fontSize = 17.sp, color = palette.muted)
    }
    val version by model.store.progressVersion.collectAsState()
    var items by remember { mutableStateOf<List<Resume>>(emptyList()) }
    LaunchedEffect(version) { items = runCatching { model.store.continueWatching(limit = 3) }.getOrDefault(emptyList()) }
    if (items.isNotEmpty()) {
        SectionLabel("Continue watching", Modifier.padding(start = 20.dp, bottom = 12.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items.forEach { ResumeTile(model, it, resume, open, Modifier.weight(1f), color = palette.inset) }
            repeat(3 - items.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

fun clock(seconds: Double): String {
    val total = seconds.toLong()
    val h = total / 3600
    val m = total / 60 % 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
