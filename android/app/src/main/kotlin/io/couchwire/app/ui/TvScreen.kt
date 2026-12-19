package io.couchwire.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.TvInput
import io.couchwire.core.tv.TvConnection
import io.couchwire.core.tv.TvConnection.Status
import kotlinx.coroutines.launch

/** The TV without its remote: what it's doing, its consoles, volume, on and off. Mirrors ios/Couchwire/Views/TVView.swift. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvScreen(model: AppModel) {
    val tv = model.tv
    val status by tv.status.collectAsState()
    val name by model.tvName.collectAsState()
    val power by tv.power.collectAsState()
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

    Scaffold(topBar = { TopAppBar(title = { Text("TV") }) }) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Section {
                    ListItem(
                        leadingContent = {
                            Icon(
                                if (reachable) Icons.Filled.Tv else Icons.Outlined.Tv, contentDescription = null,
                                tint = if (reachable) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        headlineContent = { Text(name ?: "LG TV") },
                        supportingContent = { Text(statusText(status, power)) },
                    )
                    if (!reachable) {
                        ActionRow("Turn on the TV", Icons.Outlined.PowerSettingsNew, busy == "on", enabled = busy == null) {
                            run("on") { it.turnOn() }
                        }
                    }
                }
            }
            item {
                Section("Watch") {
                    for (input in inputs) {
                        ActionRow(input.name, inputIcon(input.name), busy == input.id, enabled = busy == null) {
                            launchTarget(input.id)
                        }
                    }
                    ActionRow("Couchwire on the TV", Icons.Filled.Apps, busy == TvConnection.APP_ID, enabled = busy == null) {
                        launchTarget(TvConnection.APP_ID)
                    }
                }
            }
            item {
                Section("Volume") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        VolumeButton(Icons.AutoMirrored.Filled.VolumeDown, "Volume down") {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            scope.launch { runCatching { tv.volume(TvConnection.Volume.DOWN) } }
                        }
                        VolumeButton(Icons.AutoMirrored.Filled.VolumeOff, "Mute") {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            scope.launch { runCatching { tv.volume(TvConnection.Volume.MUTE) } }
                        }
                        VolumeButton(Icons.AutoMirrored.Filled.VolumeUp, "Volume up") {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            scope.launch { runCatching { tv.volume(TvConnection.Volume.UP) } }
                        }
                    }
                }
            }
            if (reachable) {
                item {
                    Section {
                        ActionRow("Turn off the TV", Icons.Outlined.PowerSettingsNew, busy == "off", enabled = busy == null) {
                            run("off") { it.turnOff() }
                        }
                    }
                }
            }
            message?.let { text ->
                item {
                    Text(
                        text, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp),
                    )
                }
            }
            item {
                TextButton(onClick = { model.forgetTv() }, modifier = Modifier.padding(16.dp)) {
                    Text("Use another TV")
                }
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

@Composable
private fun Section(title: String? = null, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(top = 8.dp)) {
        if (title != null) {
            Text(
                title, style = MaterialTheme.typography.titleSmall, color = Accent,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        content()
        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun ActionRow(label: String, icon: ImageVector, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { if (busy) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp) },
        modifier = if (enabled) Modifier.clickableRow(onClick) else Modifier,
    )
}

@Composable
private fun VolumeButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, modifier = Modifier.size(64.dp)) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(28.dp))
    }
}
