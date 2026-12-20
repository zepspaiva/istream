package io.couchwire.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import io.couchwire.core.model.Card
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.TvInput
import io.couchwire.core.tv.TvConnection
import io.couchwire.core.tv.TvConnection.Status
import kotlinx.coroutines.launch

/**
 * The TV without its remote: what's playing as a big card with its controls, then a few big buttons: on/off,
 * Couchwire, volume, and the TV's inputs (consoles and the like). Made to be used at a glance from the couch. Mirrors ios/Couchwire/Views/TVView.swift.
 */
@Composable
fun TvScreen(model: AppModel, openTitle: (Card) -> Unit) {
    val tv = model.tv
    val status by tv.status.collectAsState()
    val name by model.tvName.collectAsState()
    val power by tv.power.collectAsState()
    val player by tv.state.collectAsState()
    val now = player?.takeIf { status == Status.CONNECTED && it.isActive }
    val reachable = (status == Status.CONNECTED || status == Status.WAITING_FOR_APP) && power != TvConnection.Power.STANDBY
    var inputs by remember { mutableStateOf<List<TvInput>>(emptyList()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(reachable) {
        if (reachable) runCatching { tv.inputs() }.onSuccess { inputs = it }
    }

    fun run(key: String, action: suspend (TvConnection) -> Unit) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        busy = key
        scope.launch {
            message = runCatching { action(tv) }.exceptionOrNull()?.message
            busy = null
        }
    }

    fun launchTarget(target: String) = run(target) {
        if (!it.isOn) it.turnOn()
        it.launch(target)
    }

    fun volume(change: TvConnection.Volume) {
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        scope.launch { runCatching { tv.volume(change) } }
    }

    // With nothing on, the buttons share the whole screen; with something on, it comes first as a big card and the
    // page scrolls.
    val playing = now != null
    Column(
        Modifier.fillMaxSize().systemBarsPadding()
            .then(if (playing) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(start = 16.dp, top = 16.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val share = if (playing) Modifier.height(140.dp) else Modifier.weight(1f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (reachable) Icons.Filled.Tv else Icons.Outlined.Tv, contentDescription = null, modifier = Modifier.size(32.dp),
                tint = if (reachable) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(name ?: "LG TV", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(statusText(status, power), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { model.forgetTv() }) { Text("Use another TV") }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        now?.let { NowPlayingCard(model, it, openTitle, Modifier.fillMaxWidth()) }

        Row(share.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (reachable) {
                BigButton("Turn off", Icons.Outlined.PowerSettingsNew, busy == "off", busy == null, Modifier.weight(1f), danger = true) {
                    run("off") { it.turnOff() }
                }
            } else {
                BigButton("Turn on", Icons.Outlined.PowerSettingsNew, busy == "on", busy == null, Modifier.weight(1f), primary = true) {
                    run("on") { it.turnOn() }
                }
            }
            BigButton("Couchwire", Icons.Filled.Apps, busy == TvConnection.APP_ID, busy == null, Modifier.weight(1f)) {
                launchTarget(TvConnection.APP_ID)
            }
        }
        Row(share.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            BigButton("Quieter", Icons.AutoMirrored.Filled.VolumeDown, false, true, Modifier.weight(1f)) { volume(TvConnection.Volume.DOWN) }
            BigButton("Mute", Icons.AutoMirrored.Filled.VolumeOff, false, true, Modifier.weight(1f)) { volume(TvConnection.Volume.MUTE) }
            BigButton("Louder", Icons.AutoMirrored.Filled.VolumeUp, false, true, Modifier.weight(1f)) { volume(TvConnection.Volume.UP) }
        }
        // The inputs, three to a row.
        for (row in inputs.chunked(3)) {
            Row(share.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                for (input in row) {
                    BigButton(input.name, inputIcon(input.name), busy == input.id, busy == null, Modifier.weight(1f)) {
                        launchTarget(input.id)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private fun statusText(status: Status, power: TvConnection.Power) = if (power == TvConnection.Power.STANDBY) "Off (standby)" else when (status) {
    Status.CONNECTED -> "On, Couchwire is open"
    Status.WAITING_FOR_APP -> "On"
    Status.NEEDS_PAIRING -> "Allow this tablet on the TV (with its remote)"
    Status.OFF -> "Off or not answering"
    Status.CONNECTING -> "Connecting…"
    Status.UNKNOWN -> "—"
}

private fun inputIcon(name: String): ImageVector {
    val lower = name.lowercase()
    return if (listOf("ps", "playstation", "switch", "xbox").any { it in lower }) Icons.Filled.SportsEsports
    else Icons.Filled.Cable
}

/** One of the TV page's big buttons: an icon and a word, filling its share of the screen. */
@Composable
private fun BigButton(
    label: String,
    icon: ImageVector,
    busy: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container = when {
        primary -> colors.primaryContainer
        danger -> colors.errorContainer
        else -> colors.surfaceContainerHigh
    }
    val content = when {
        primary -> colors.onPrimaryContainer
        danger -> colors.onErrorContainer
        else -> colors.onSurface
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(28.dp),
        color = container,
        contentColor = content,
        modifier = modifier.fillMaxHeight(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(12.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(48.dp), color = content, strokeWidth = 3.dp)
            } else {
                Icon(icon, contentDescription = null, modifier = Modifier.size(56.dp))
            }
            Spacer(Modifier.height(12.dp))
            Text(label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
