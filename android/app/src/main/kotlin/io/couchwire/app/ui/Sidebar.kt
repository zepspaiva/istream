package io.couchwire.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import io.couchwire.app.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.Playback
import io.couchwire.core.tv.PlayerState
import io.couchwire.core.tv.TvConnection
import kotlinx.coroutines.launch

/** How wide the sidebar's panels are; the screens leave [TABS_ROOM] for it. */
val SIDEBAR_WIDTH = 84.dp
val TABS_ROOM = 108.dp

/** Couchwire's icon, at the very top of the sidebar: the launcher icon's artwork on its own background. */
@Composable
private fun Logo() {
    Box(Modifier.width(SIDEBAR_WIDTH), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(colorResource(R.color.ic_launcher_background)),
            contentAlignment = Alignment.Center,
        ) {
            // The adaptive icon's artwork is drawn for 108 dp with the middle 72 dp showing: scale it the same way.
            Image(
                painterResource(R.mipmap.ic_launcher_foreground), contentDescription = "Couchwire",
                modifier = Modifier.requiredSize(96.dp),
            )
        }
    }
}

/** Settings and add-ons, near the top of the sidebar. */
@Composable
fun ActionsPanel(open: (Route) -> Unit) {
    FloatingSurface(shape = RoundedCornerShape(28.dp), modifier = Modifier.width(SIDEBAR_WIDTH)) {
        Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            IconButton(onClick = { open(Route.Settings) }, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Outlined.Settings, contentDescription = "Settings")
            }
            IconButton(onClick = { open(Route.Addons) }, modifier = Modifier.size(52.dp)) {
                Icon(Icons.Outlined.Extension, contentDescription = "Add-ons")
            }
        }
    }
}

/** Who's watching: one circle per profile (ringed in the primary colour when on), and + to add one. */
@Composable
fun ProfilesPanel(model: AppModel) {
    val profiles by model.taste.profiles.collectAsState()
    val watching by model.watching.collectAsState()
    var adding by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    FloatingSurface(shape = RoundedCornerShape(28.dp), modifier = Modifier.width(SIDEBAR_WIDTH)) {
        Column(
            Modifier.padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Watching", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            profiles.forEach { profile ->
                val on = profile.id in watching
                val ring by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, label = "ring")
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(SIDEBAR_WIDTH - 8.dp).clip(RoundedCornerShape(12.dp))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            model.toggleWatching(profile.id)
                        }
                        .semantics { selected = on; role = Role.Switch }
                        .padding(vertical = 2.dp),
                ) {
                    Box(Modifier.border(3.dp, ring, CircleShape).padding(4.dp)) {
                        ProfileAvatar(profile, size = 40.dp, on = on)
                    }
                    Text(
                        profile.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, contentDescription = "Add a profile") }
        }
    }
    if (adding) NameDialog("Add a profile", "") { name -> adding = false; name?.let(model::addProfile) }
}

/**
 * What's on the TV (or being sent to it): the artwork with how far along it is, play/pause and the volume. Tapping the
 * artwork opens the TV page. Hidden when nothing's on.
 */
@Composable
fun NowPlayingPanel(model: AppModel, goToTv: () -> Unit, modifier: Modifier = Modifier) {
    val sending by model.playback.state.collectAsState()
    val player by model.tv.state.collectAsState()
    val status by model.tv.status.collectAsState()
    val now = player?.takeIf { status == TvConnection.Status.CONNECTED && it.isActive }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    fun tv(action: suspend TvConnection.() -> Unit) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        scope.launch { runCatching { model.tv.action() } }
    }
    val showSending = sending.isVisible && sending.phase != Playback.Phase.PLAYING
    AnimatedVisibility(
        visible = showSending || now != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        FloatingSurface(
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.width(SIDEBAR_WIDTH),
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
        ) {
            Column(
                Modifier.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val artwork = if (showSending) sending.artwork else now?.artworkUrl
                Artwork(
                    artwork,
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)).clickable(onClick = goToTv),
                    if (showSending) sending.title else now?.name.orEmpty(),
                )
                when {
                    showSending && sending.phase == Playback.Phase.FAILED -> {
                        Icon(Icons.Filled.Warning, contentDescription = sending.step, tint = palette.actionText)
                        IconButton(onClick = { model.playback.dismiss() }) { Icon(Icons.Filled.Close, contentDescription = "Hide") }
                    }
                    showSending -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            "Sending", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                        )
                        IconButton(onClick = { model.playback.dismiss() }) { Icon(Icons.Filled.Close, contentDescription = "Cancel") }
                    }
                    now != null -> PlayingControls(now, ::tv)
                }
            }
        }
    }
}

@Composable
private fun PlayingControls(now: PlayerState, tv: (suspend TvConnection.() -> Unit) -> Unit) {
    val fraction = if (now.duration > 0) (now.position / now.duration).toFloat().coerceIn(0f, 1f) else 0f
    if (now.screen == "intro" || now.buffering == true) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
    }
    Text(
        clockShort(now.position) + " / " + clockShort(now.duration),
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
    )
    FilledIconButton(onClick = { tv { togglePause() } }, modifier = Modifier.size(52.dp)) {
        Icon(
            if (now.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = if (now.isPlaying) "Pause" else "Play", modifier = Modifier.size(28.dp),
        )
    }
    SideButton(Icons.AutoMirrored.Filled.VolumeUp, "Volume up") { tv { volume(TvConnection.Volume.UP) } }
    SideButton(Icons.AutoMirrored.Filled.VolumeOff, "Mute") { tv { volume(TvConnection.Volume.MUTE) } }
    SideButton(Icons.AutoMirrored.Filled.VolumeDown, "Volume down") { tv { volume(TvConnection.Volume.DOWN) } }
}

@Composable
private fun SideButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) { Icon(icon, contentDescription = label) }
}

/** "1:05" or "1:02:05", whole minutes only above an hour to keep it narrow: "1h02". */
private fun clockShort(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0)
    val h = total / 3600
    val m = total / 60 % 60
    return if (h > 0) "%dh%02d".format(h, m) else "%d:%02d".format(m, total % 60)
}

/**
 * The left column, top to bottom: settings and add-ons, who's watching, what's playing, the tabs, and Back on a
 * screen opened from a tab. On every screen. Scrolls when the screen is too short for all of it.
 */
@Composable
fun Sidebar(
    model: AppModel,
    open: (Route) -> Unit,
    goToTv: () -> Unit,
    back: (() -> Unit)?,
    tabs: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxHeight().verticalScroll(rememberScrollState()).systemBarsPadding().padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Logo()
        ActionsPanel(open)
        ProfilesPanel(model)
        NowPlayingPanel(model, goToTv)
        tabs()
        // Back, under the tabs, on any screen opened from a tab (a title, an actor, Settings…).
        AnimatedVisibility(back != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            FloatingSurface(shape = RoundedCornerShape(28.dp), modifier = Modifier.width(SIDEBAR_WIDTH), onClick = { back?.invoke() }) {
                Column(
                    Modifier.padding(vertical = 10.dp).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(26.dp))
                    Text("Back", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
