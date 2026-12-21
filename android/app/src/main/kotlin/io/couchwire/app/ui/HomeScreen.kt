package io.couchwire.app.ui

import androidx.compose.foundation.background
import io.couchwire.core.tv.TvConnection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Cottage
import androidx.compose.material.icons.outlined.DoorFront
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.couchwire.app.data.Profile
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.HouseModel
import io.couchwire.core.model.Resume
import kotlinx.coroutines.delay
import io.couchwire.core.wall.whenWords
import kotlin.math.roundToInt

/**
 * Home, the wall tablet's first screen: the clock with the Echos' alarms and timers, the scenes (Alexa routines and
 * the person's own commands, from Settings › Home Assistant), Continue watching, the Music card and the TV card.
 */
@Composable
fun HomeScreen(model: AppModel, open: (Route) -> Unit, resume: (Resume) -> Unit, goToWatch: () -> Unit, goToRemote: () -> Unit, goToMusic: () -> Unit) {
    val state by model.house.state.collectAsState()
    // The Echos' alarms and timers, and the routines' names, read again every minute while Home shows.
    LaunchedEffect(state.configured) {
        while (state.configured) {
            model.house.refresh()
            delay(60_000)
        }
    }
    val now = rememberNow()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Bottom,
        ) {
            Text(now.format(ClockFormat), fontFamily = Outfit, fontWeight = FontWeight.ExtraLight, fontSize = 124.sp, lineHeight = 108.sp, letterSpacing = (-3).sp, color = palette.text)
            Column(Modifier.weight(1f).padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(greeting(now), fontFamily = Outfit, fontSize = 26.sp, color = palette.text)
                Text(now.format(DateFormat), fontSize = 17.sp, color = palette.muted)
            }
            EchoChips(state.house?.schedule, now, modifier = Modifier.padding(bottom = 8.dp))
            WallGlance(model, now, Modifier.padding(bottom = 4.dp))
        }
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(
                Modifier.weight(1.3f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Scenes(model, state, open)
                ContinueWatching(model, resume, open, goToWatch)
                Spacer(Modifier.height(BottomBarRoom))
            }
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                MusicCard(model, state.jamLink, open, goToMusic = goToMusic)
                TvCard(model, goToRemote, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

// MARK: Scenes

@Composable
private fun Scenes(model: AppModel, state: HouseModel.State, open: (Route) -> Unit) {
    val haptics = LocalHapticFeedback.current
    if (!state.configured || state.tiles.isEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionLabel("Scenes", Modifier.padding(horizontal = 6.dp))
            CwCard(Modifier.fillMaxWidth(), radius = 30.dp, padding = 20.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconDot(Icons.Outlined.Cottage, size = 48.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (state.configured) "No scenes yet" else "Your house, from Home Assistant", fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 21.sp)
                        Text(
                            if (state.configured) "Choose Alexa routines or make your own in Settings › Home Assistant."
                            else "Run your Alexa routines from here. Add Home Assistant's address and a token in Settings.",
                            fontSize = 15.sp, color = palette.muted,
                        )
                    }
                    PillButton("Settings", { open(Route.Settings) })
                }
            }
        }
        return
    }
    val run: (HouseModel.Tile) -> Unit = { tile ->
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        model.house.run(tile) { problem -> model.notify(problem ?: "${tile.title} started") }
    }
    state.error?.let { error ->
        CwCard(Modifier.fillMaxWidth(), radius = 30.dp, color = MaterialTheme.colorScheme.errorContainer) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = palette.actionText)
                Text(error, color = palette.text, fontSize = 15.sp)
            }
        }
    }
    // Groups in the order their first card comes in Settings; cards without a group first, under "Scenes".
    val groups = state.tiles.groupBy { it.group?.trim()?.ifEmpty { null } }.entries.sortedBy { if (it.key == null) 0 else 1 }
    for ((group, tiles) in groups) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionLabel(group ?: "Scenes", Modifier.padding(horizontal = 6.dp))
            // Three to a row; a wide card takes a whole row.
            val rows = mutableListOf<List<HouseModel.Tile>>()
            var current = mutableListOf<HouseModel.Tile>()
            for (tile in tiles) {
                if (tile.wide) {
                    if (current.isNotEmpty()) rows += current
                    rows += listOf(tile)
                    current = mutableListOf()
                } else {
                    current += tile
                    if (current.size == 3) { rows += current; current = mutableListOf() }
                }
            }
            if (current.isNotEmpty()) rows += current
            for (row in rows) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (tile in row) {
                        SceneTile(
                            tile, running = tile.id in state.running, on = tile.id == state.lastRun,
                            run = { run(tile) }, modifier = Modifier.weight(1f),
                        )
                    }
                    if (row.size < 3 && !row.first().wide) repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** A guess at a scene's icon from its name, in English, Spanish, Catalan or Portuguese. */
private fun sceneIcon(tile: HouseModel.Tile): ImageVector {
    val name = tile.title.lowercase()
    fun has(vararg words: String) = words.any { it in name }
    return when {
        has("movie", "film", "cine", "tv", "tele", "filme") -> Icons.Outlined.Movie
        has("dinner", "lunch", "breakfast", "cena", "comida", "sopar", "jantar", "almoço") -> Icons.Outlined.Restaurant
        has("read", "light", "lamp", "luz", "llum", "leer", "ler") -> Icons.Outlined.Lightbulb
        has("morning", "wake", "mañana", "bon dia", "bom dia", "buenos días") -> Icons.Outlined.WbTwilight
        has("leav", "away", "out", "salir", "sortir", "sair", "bye") -> Icons.Outlined.DoorFront
        has("night", "sleep", "bed", "noche", "nit", "noite", "dormir") -> Icons.Outlined.Bedtime
        has("music", "music", "spotify", "música", "song") -> Icons.Outlined.MusicNote
        tile.isCommand -> Icons.Outlined.RecordVoiceOver
        else -> Icons.Outlined.PlayCircle
    }
}

/** One scene: an icon on a round tint and the name. The running or last-run one is terracotta. */
@Composable
private fun SceneTile(tile: HouseModel.Tile, running: Boolean, on: Boolean, run: () -> Unit, modifier: Modifier = Modifier) {
    val lit = on || running
    val p = palette
    Surface(
        onClick = run,
        enabled = !running,
        shape = RoundedCornerShape(30.dp),
        color = if (lit) p.action else p.card,
        contentColor = if (lit) p.onAction else p.text,
        modifier = modifier.height(124.dp).semantics { selected = on },
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            if (running) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = p.onAction, strokeWidth = 3.dp)
                }
            } else {
                IconDot(sceneIcon(tile), on = lit)
            }
            Text(
                tile.title, fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 21.sp, lineHeight = 23.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis, color = if (lit) p.onAction else p.text,
            )
        }
    }
}

// MARK: Continue watching

@Composable
private fun ContinueWatching(model: AppModel, resume: (Resume) -> Unit, open: (Route) -> Unit, goToWatch: () -> Unit) {
    val version by model.store.progressVersion.collectAsState()
    var items by remember { mutableStateOf<List<Resume>?>(null) }
    LaunchedEffect(version) { items = runCatching { model.store.continueWatching(limit = 3) }.getOrDefault(emptyList()) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Continue watching", Modifier.weight(1f))
            TextButton(onClick = goToWatch) {
                Text("Browse everything", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = palette.actionText)
            }
        }
        val list = items.orEmpty()
        if (items != null && list.isEmpty()) {
            Text("Nothing half-watched. Pick something in Watch.", fontSize = 15.sp, color = palette.muted, modifier = Modifier.padding(horizontal = 6.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            list.forEach { item -> ResumeTile(model, item, resume, open, Modifier.weight(1f)) }
            repeat(3 - list.size.coerceAtMost(3)) { if (list.isNotEmpty()) Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A half-watched title: its picture, name and how far along. A tap resumes on the TV; a long press opens a menu. */
@Composable
fun ResumeTile(model: AppModel, item: Resume, resume: (Resume) -> Unit, open: (Route) -> Unit, modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = palette.card) {
    var menu by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val profiles by model.taste.profiles.collectAsState()
    Box(modifier) {
        Column(
            Modifier.clip(RoundedCornerShape(30.dp)).background(color)
                .combinedClickableRow(onClick = { resume(item) }, onLongClick = { menu = true })
                .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Artwork(
                item.backgroundUrl ?: item.posterUrl,
                Modifier.fillMaxWidth().aspectRatio(16f / 10f).clip(RoundedCornerShape(22.dp)), item.name,
            )
            Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(item.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ProgressBar(item.progress.toFloat())
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = palette.card, shape = RoundedCornerShape(24.dp)) {
            DropdownMenuItem(text = { Text("Resume on the TV") }, onClick = { menu = false; resume(item) })
            DropdownMenuItem(text = { Text("Details") }, onClick = { menu = false; open(Route.Title(item.card)) })
            if (profiles.size > 1) DropdownMenuItem(text = { Text("Who's watching this…") }, onClick = { menu = false; choosing = true })
            DropdownMenuItem(text = { Text("Remove from Continue") }, onClick = { menu = false; model.removeFromContinue(item.id, item.name) })
        }
        if (choosing) WhoWatches(model, item, profiles) { choosing = false }
    }
}

/** Whose Continue a title is in: ticks for each profile, applied together on Save. */
@Composable
private fun WhoWatches(model: AppModel, item: Resume, profiles: List<Profile>, close: () -> Unit) {
    var before by remember { mutableStateOf<Set<String>?>(null) }
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(item.id) {
        val now = runCatching { model.store.continuing(item.id, profiles.map { it.id }) }.getOrDefault(emptySet())
        picked = now
        before = now
    }
    AlertDialog(
        onDismissRequest = close,
        containerColor = palette.card,
        shape = RoundedCornerShape(34.dp),
        title = { Text("Who's watching ${item.name}?", fontFamily = Outfit) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("It shows in Continue for the people ticked. Someone new starts from the same place.", color = palette.muted, modifier = Modifier.padding(bottom = 10.dp))
                if (before != null) ProfileChecks(profiles, picked) { profile, on -> picked = if (on) picked + profile.id else picked - profile.id }
            }
        },
        confirmButton = {
            TextButton(enabled = before != null && picked != before, onClick = {
                before?.let { model.setContinuing(item.id, item.name, it, picked) }
                close()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}

// MARK: TV

/**
 * The TV, short form: its state, on/off, what it plays (the artwork, big; a tap opens Remote), volume, and Couchwire
 * and the first inputs.
 */
@Composable
private fun TvCard(model: AppModel, goToRemote: () -> Unit, modifier: Modifier = Modifier) {
    val tv = rememberTvControls(model)
    val player by model.tv.state.collectAsState()
    val now = player?.takeIf { tv.status == TvConnection.Status.CONNECTED && it.isActive }
    CwCard(modifier, color = palette.darkCard, padding = 20.dp) {
        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            TvHeader(tv)
            if (now != null) {
                Box(
                    Modifier.fillMaxWidth().weight(1f).padding(top = 14.dp).heightIn(min = 90.dp)
                        .clip(RoundedCornerShape(22.dp)).clickable(onClick = goToRemote),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    Artwork(now.artworkUrl, Modifier.fillMaxSize(), now.name)
                    Column(
                        Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
                            .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 12.dp),
                    ) {
                        Text(now.name, fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 22.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            now.episodeLine ?: if (now.isPlaying) "Playing" else if (now.screen == "paused") "Paused" else "Starting",
                            fontSize = 14.sp, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 14.dp)) {
                tv.problem?.let { Text(it, fontSize = 14.sp, color = palette.onDarkCardMuted, maxLines = 2) }
                TvVolumeRow(tv)
                TvSources(tv, columns = 3, limit = 3)
            }
        }
    }
}

/**
 * The weather and the next event, small, at the right of Home's header; a tap shows the resting screen, where they're
 * big. Nothing when neither is set up.
 */
@Composable
private fun WallGlance(model: AppModel, now: java.time.ZonedDateTime, modifier: Modifier = Modifier) {
    val wall by model.wall.state.collectAsState()
    val weather by model.wall.weather.collectAsState()
    val events by model.wall.events.collectAsState()
    val w = weather.takeIf { wall.place != null }
    val next = events.orEmpty().firstOrNull { (it.end ?: it.start) > now.toInstant() }.takeIf { wall.calendars.any { c -> c.shown } }
    if (w == null && next == null) return
    Row(
        modifier.clip(RoundedCornerShape(30.dp)).background(palette.card).clickable { model.resting.value = true }
            .padding(start = 14.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (w != null) {
            SkyDrawing(w.sky, Modifier.size(width = 56.dp, height = 44.dp))
            Column {
                Text("${w.temperature.roundToInt()}°", fontFamily = Outfit, fontSize = 26.sp, lineHeight = 28.sp, color = palette.text)
                Text(w.condition, fontSize = 13.sp, color = palette.muted, maxLines = 1)
            }
        }
        if (w != null && next != null) Box(Modifier.width(1.dp).height(36.dp).background(palette.track))
        if (next != null) {
            Column(Modifier.widthIn(max = 220.dp)) {
                Text(next.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(whenWords(next, now), fontSize = 13.sp, color = palette.actionText, maxLines = 1)
            }
        }
    }
}
