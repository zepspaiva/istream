package io.couchwire.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cottage
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.HouseModel

/**
 * The house, from the person's Home Assistant: the cards they set up in Settings (Alexa routines and their own Alexa
 * commands), in their groups, full width or a third, with their own labels, readable from across the room. One tap
 * runs one.
 */
@Composable
fun HouseScreen(model: AppModel, open: (Route) -> Unit) {
    val state by model.house.state.collectAsState()
    if (!state.configured) {
        Message("Your house, from Home Assistant", "Run your Alexa routines from here. Add your Home Assistant's address and a token in Settings.", open)
        return
    }
    val music = state.house?.music
    // Spotify changes on its own (someone skips a song on their phone): read it again every 10 seconds while open.
    LaunchedEffect(Unit) {
        while (true) {
            model.house.refresh()
            kotlinx.coroutines.delay(10_000)
        }
    }
    if (state.tiles.isEmpty() && music == null && state.jamLink == null) {
        Message("No routines here yet", "Choose routines for this page, make your own, and give them labels, groups and sizes, in Settings › Home Assistant.", open)
        return
    }
    val haptics = LocalHapticFeedback.current
    val run: (HouseModel.Tile) -> Unit = { tile ->
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        model.house.run(tile) { problem -> model.notify(problem ?: "${tile.title} started") }
    }
    // Groups in the order their first card comes in Settings; cards without a group first.
    val groups = state.tiles.groupBy { it.group?.trim()?.ifEmpty { null } }
        .entries.sortedBy { if (it.key == null) 0 else 1 }
    Scaffold { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = BottomBarRoom),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            state.error?.let { error ->
                item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null)
                            Text(error, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
            if (music != null || state.jamLink != null) {
                item(key = "music", span = { GridItemSpan(maxLineSpan) }) { MusicPanel(model.house, music, state.jamLink) }
            }
            groups.forEach { (group, tiles) ->
                if (group != null) {
                    item(key = "group:$group", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            group, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Accent,
                            modifier = Modifier.padding(top = 12.dp, start = 4.dp),
                        )
                    }
                }
                items(tiles, key = { it.id }, span = { GridItemSpan(if (it.wide) maxLineSpan else 1) }) { tile ->
                    RoutineCard(tile, running = tile.id in state.running, run = { run(tile) }, modifier = Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
private fun Message(title: String, line: String, open: (Route) -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Cottage, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(line, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 480.dp))
            Button(onClick = { open(Route.Settings) }) { Text("Open Settings") }
        }
    }
}

/** One card: the whole width (icon beside the label) or a third (icon above). The label is never cut short. */
@Composable
private fun RoutineCard(tile: HouseModel.Tile, running: Boolean, run: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = run,
        enabled = !running,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth().heightIn(min = if (tile.wide) 140.dp else 180.dp),
    ) {
        val icon = @Composable { size: androidx.compose.ui.unit.Dp ->
            Box(Modifier.size(size), contentAlignment = Alignment.Center) {
                if (running) CircularProgressIndicator(Modifier.size(size - 12.dp), strokeWidth = 4.dp)
                else Icon(
                    if (tile.isCommand) Icons.Outlined.RecordVoiceOver else Icons.Outlined.PlayCircle,
                    contentDescription = null, tint = Accent, modifier = Modifier.size(size),
                )
            }
        }
        if (tile.wide) {
            Row(
                Modifier.padding(horizontal = 28.dp, vertical = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icon(64.dp)
                Text(tile.title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            }
        } else {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                icon(48.dp)
                Text(tile.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}
