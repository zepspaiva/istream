package io.couchwire.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Cottage
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.WarningAmber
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
import io.couchwire.app.model.HouseModel
import io.couchwire.core.house.Routine
import io.couchwire.core.house.Scheduled
import io.couchwire.core.house.Speaker
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** How often the House tab reads Home Assistant again while it's open (a wall tablet can sit on it all day). */
private const val REFRESH_MS = 30_000L

/**
 * The house, from the person's Home Assistant: their Alexa routines as big buttons (one tap runs one), what's coming up
 * on their Echos, and a line to tell Alexa something. Made for a tablet on the wall, read from across the room.
 */
@Composable
fun HouseScreen(model: AppModel, open: (Route) -> Unit) {
    val state by model.house.state.collectAsState()
    if (!state.configured) {
        NotSetUp(open)
        return
    }
    // Read again every half minute while the tab is open, and keep the "in 5 min" times moving.
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            model.house.refresh()
            now = Instant.now()
            delay(REFRESH_MS)
        }
    }
    val haptics = LocalHapticFeedback.current
    val run: (Routine) -> Unit = { routine ->
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        model.house.run(routine) { problem ->
            model.notify(problem ?: "${routine.name} started")
            if (problem == null) model.house.refresh()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        val wide = maxWidth > 900.dp
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f)) {
                    Header(state, model.house::refresh)
                    RoutinesGrid(state, run, Modifier.weight(1f))
                }
                Column(
                    Modifier.width(380.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SchedulePanel(state, now)
                    AskAlexa(model, state.house?.speakers.orEmpty())
                }
            }
        } else {
            Column {
                Header(state, model.house::refresh)
                RoutinesGrid(state, run, Modifier.weight(1f)) {
                    SchedulePanel(state, now)
                    Spacer(Modifier.height(16.dp))
                    AskAlexa(model, state.house?.speakers.orEmpty())
                }
            }
        }
    }
}

@Composable
private fun NotSetUp(open: (Route) -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Cottage, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Your house, from Home Assistant", style = MaterialTheme.typography.titleLarge)
            Text(
                "Run your Alexa routines and see what's coming up on your Echos. Add your Home Assistant's address and a token in Settings.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 480.dp),
            )
            Button(onClick = { open(Route.Settings) }) { Text("Set up in Settings") }
        }
    }
}

@Composable
private fun Header(state: HouseModel.State, refresh: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Routines", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (state.loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        IconButton(onClick = refresh) { Icon(Icons.Outlined.Refresh, contentDescription = "Refresh") }
    }
    state.error?.let { error ->
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WarningAmber, contentDescription = null)
                Text(error, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

/** The routines as big tiles; on a narrow screen [below] (the schedule) follows them in the same scroll. */
@Composable
private fun RoutinesGrid(
    state: HouseModel.State,
    run: (Routine) -> Unit,
    modifier: Modifier = Modifier,
    below: (@Composable () -> Unit)? = null,
) {
    val routines = state.house?.routines
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 200.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = BottomBarRoom),
        modifier = modifier,
    ) {
        when {
            routines == null && state.error == null -> item(span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            routines.isNullOrEmpty() && routines != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "No routines yet. Home Assistant's Alexa Devices integration makes a button for each Alexa routine; once it has some, they show here.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp),
                )
            }
            routines != null -> items(routines, key = { it.entityId }) { routine ->
                RoutineTile(routine, running = routine.entityId in state.running, run = { run(routine) })
            }
        }
        if (below != null) item(span = { GridItemSpan(maxLineSpan) }) { Column(Modifier.padding(top = 8.dp)) { below() } }
    }
}

@Composable
private fun RoutineTile(routine: Routine, running: Boolean, run: () -> Unit) {
    Surface(
        onClick = run,
        enabled = !running,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().height(128.dp),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            if (running) {
                CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
            } else {
                Icon(Icons.Outlined.PlayCircle, contentDescription = null, tint = Accent, modifier = Modifier.size(32.dp))
            }
            Text(
                routine.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What's next on the Echos: alarms, timers and reminders, soonest first. */
@Composable
private fun SchedulePanel(state: HouseModel.State, now: Instant) {
    val schedule = state.house?.schedule
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Coming up", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            when {
                schedule == null -> Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                schedule.isEmpty() -> Text("No alarms, timers or reminders on your Echos.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> schedule.forEach { ScheduledRow(it, now) }
            }
        }
    }
}

@Composable
private fun ScheduledRow(item: Scheduled, now: Instant) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(item.kind.icon, contentDescription = null, tint = Accent, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f)) {
            Text(item.label ?: item.kind.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(if (item.label != null) item.kind.label else null, item.device).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(clock(item.at), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(fromNow(item.at, now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val Scheduled.Kind.icon: ImageVector
    get() = when (this) {
        Scheduled.Kind.ALARM -> Icons.Outlined.Alarm
        Scheduled.Kind.TIMER -> Icons.Outlined.Timer
        Scheduled.Kind.REMINDER -> Icons.Outlined.NotificationsNone
    }

/** "18:30", "Tomorrow 07:00" or "Mon 07:00", in the tablet's time zone. */
private fun clock(at: Instant): String {
    val zone = ZoneId.systemDefault()
    val time = at.atZone(zone)
    val hm = time.format(DateTimeFormatter.ofPattern("HH:mm"))
    val today = LocalDate.now(zone)
    return when (time.toLocalDate()) {
        today -> hm
        today.plusDays(1) -> "Tomorrow $hm"
        else -> time.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()) + " " + hm
    }
}

/** "in 5 min", "in 2 h 10 min", "now". */
private fun fromNow(at: Instant, now: Instant): String {
    val minutes = Duration.between(now, at).toMinutes()
    return when {
        minutes <= 0 -> "now"
        minutes < 60 -> "in $minutes min"
        minutes < 24 * 60 -> "in ${minutes / 60} h" + (if (minutes % 60 > 0) " ${minutes % 60} min" else "")
        else -> "in ${minutes / (24 * 60)} d"
    }
}

/** A line to tell an Echo something, as if spoken to it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AskAlexa(model: AppModel, speakers: List<Speaker>) {
    if (speakers.isEmpty()) return
    var chosen by remember(speakers) { mutableStateOf(speakers.first()) }
    var text by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Tell Alexa", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            ExposedDropdownMenuBox(expanded = picking, onExpandedChange = { picking = it }) {
                OutlinedTextField(
                    value = chosen.name, onValueChange = {}, readOnly = true, singleLine = true, label = { Text("On") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(picking) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                    speakers.forEach { speaker ->
                        DropdownMenuItem(text = { Text(speaker.name) }, onClick = { chosen = speaker; picking = false })
                    }
                }
            }
            val send = {
                val words = text.trim()
                if (words.isNotEmpty() && !sending) {
                    sending = true
                    model.house.say(chosen, words) { problem ->
                        sending = false
                        if (problem == null) text = ""
                        model.notify(problem ?: "Sent to ${chosen.name}")
                    }
                }
            }
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                placeholder = { Text("Play some jazz in the living room") },
                trailingIcon = {
                    if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = send, enabled = text.isNotBlank()) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                    }
                },
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { send() }),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
