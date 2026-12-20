package io.couchwire.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.WallModel
import io.couchwire.core.wall.Place
import io.couchwire.core.wall.offsetWords
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** Pills to pick one of a few: the chosen one walnut. */
@Composable
private fun <T> Choice(options: List<Pair<T, String>>, chosen: T, pick: (T) -> Unit) {
    FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            PillButton(label, { pick(value) }, tone = if (value == chosen) Tone.SOLID else Tone.CARD, height = 52.dp)
        }
    }
}

@Composable
private fun Line(text: String) {
    Text(text, fontSize = 14.sp, color = palette.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
}

/** Day and evening colours: Auto (sunset and sunrise), always light, always dark. */
@Composable
fun AppearanceSettings(model: AppModel) {
    val state by model.wall.state.collectAsState()
    Choice(WallModel.Appearance.entries.map { it to it.label }, state.appearance, model.wall::setAppearance)
    Line("Auto turns to the evening colours at sunset and back at sunrise, from the weather's city; without one, at 20:00 and 07:00.")
}

/** When the resting screen comes, and whether it dims in the evening. */
@Composable
fun RestingSettings(model: AppModel) {
    val state by model.wall.state.collectAsState()
    Choice(listOf(0 to "Off", 1 to "After 1 minute", 2 to "2 minutes", 5 to "5 minutes", 10 to "10 minutes"), state.restMinutes, model.wall::setRestMinutes)
    ListItem(
        headlineContent = { Text("Dim in the evening") },
        supportingContent = { Text("The resting screen turns the brightness down after sunset; a touch brings it back.") },
        trailingContent = { Switch(checked = state.dimAtNight, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = palette.ground),
        modifier = Modifier.selectable(state.dimAtNight, role = Role.Switch) { model.wall.setDimAtNight(!state.dimAtNight) },
    )
    ListItem(
        headlineContent = { Text("Stay awake while something plays") },
        supportingContent = { Text("No resting screen while the TV or Spotify plays, and the tablet's screen stays on.") },
        trailingContent = { Switch(checked = state.awakeWhilePlaying, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = palette.ground),
        modifier = Modifier.selectable(state.awakeWhilePlaying, role = Role.Switch) { model.wall.setAwakeWhilePlaying(!state.awakeWhilePlaying) },
    )
    ListItem(
        headlineContent = { Text("Wake up when something starts") },
        supportingContent = { Text("When someone starts watching on the TV or plays music on Spotify, the screen turns on and shows Remote or Music.") },
        trailingContent = { Switch(checked = state.wakeOnPlayback, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = palette.ground),
        modifier = Modifier.selectable(state.wakeOnPlayback, role = Role.Switch) { model.wall.setWakeOnPlayback(!state.wakeOnPlayback) },
    )
    if (state.wakeOnPlayback) WakeAccess(model)
}

/** The two Android permissions that turning the screen on needs, each with a button to its settings page. */
@Composable
private fun WakeAccess(model: AppModel) {
    val waker = model.waker
    // Read again on coming back from Android's settings.
    var front by remember { mutableStateOf(waker.canComeToFront) }
    LifecycleResumeEffect(waker) {
        front = waker.canComeToFront
        onPauseOrDispose { }
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Android asks for two permissions for this, once: Display over other apps (to come to the front while the screen is off)" +
                if (waker.needsScreenAccess) " and Turn screen on." else ".",
            fontSize = 14.sp, color = palette.muted,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!front) PillButton("Display over other apps", waker::openFrontAccessSettings, tone = Tone.ACTION)
            else PillButton("Display over other apps: allowed", {}, tone = Tone.INSET, enabled = false, bold = false)
            if (waker.needsScreenAccess) PillButton("Turn screen on", waker::openScreenAccessSettings, tone = Tone.CARD)
        }
    }
}

/** Type a city, pick it from Open-Meteo's matches. */
@Composable
private fun PlacePicker(model: AppModel, label: String, placeholder: String, picked: (Place) -> Unit, cancel: (() -> Unit)? = null) {
    var typing by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun look() {
        if (typing.isBlank()) return
        scope.launch {
            runCatching { model.wall.searchPlaces(typing) }
                .onSuccess { found = it; problem = if (it.isEmpty()) "No place by that name." else null }
                .onFailure { problem = "Couldn't look it up. Is the tablet online?" }
        }
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                typing, { typing = it }, singleLine = true, label = { Text(label) }, placeholder = { Text(placeholder) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { look() }),
                modifier = Modifier.weight(1f),
            )
            PillButton("Find", ::look, tone = Tone.ACTION, enabled = typing.isNotBlank())
            if (cancel != null) PillButton("Cancel", cancel, tone = Tone.CLEAR)
        }
        problem?.let { Text(it, color = palette.actionText, fontSize = 14.sp) }
        found.orEmpty().forEach { place ->
            PillButton(place.description, { picked(place); found = null; typing = "" }, modifier = Modifier.fillMaxWidth(), tone = Tone.CARD, centered = false, bold = false)
        }
    }
}

/** The weather's city, looked up once (no location permission), and Open-Meteo's credit. */
@Composable
fun WeatherSettings(model: AppModel) {
    val state by model.wall.state.collectAsState()
    val problem by model.wall.weatherProblem.collectAsState()
    var changing by remember { mutableStateOf(false) }
    val place = state.place
    if (place != null && !changing) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(place.description, modifier = Modifier.weight(1f))
            PillButton("Change", { changing = true })
            PillButton("Remove", { model.wall.setPlace(null) }, tone = Tone.CLEAR)
        }
        problem?.let { Line(it) }
    } else {
        PlacePicker(model, "City", "Barcelona", picked = { model.wall.setPlace(it); changing = false }, cancel = if (changing) ({ changing = false }) else null)
    }
    Line("Weather data by Open-Meteo.com (CC BY 4.0), fetched every 30 minutes. Shown on the resting screen in °C, km/h and mm.")
}

/** The resting screen's second clock: a city's time zone and a label, or off. */
@Composable
fun SecondClockSettings(model: AppModel) {
    val state by model.wall.state.collectAsState()
    var changing by remember { mutableStateOf(false) }
    val zone = state.second
    ListItem(
        headlineContent = { Text("Second clock") },
        supportingContent = {
            Text(
                if (zone == null) "Off" else "${state.secondLabel} · ${zone.id} · " +
                    offsetWords(zone, ZoneId.systemDefault(), Instant.now()).replaceFirstChar { it.lowercase() },
            )
        },
        trailingContent = { Switch(checked = zone != null, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = palette.ground),
        modifier = Modifier.selectable(zone != null, role = Role.Switch) {
            if (zone != null) model.wall.setSecondClock(null, state.secondLabel) else changing = true
        },
    )
    if (zone != null && !changing) {
        var label by remember(state.secondLabel) { mutableStateOf(state.secondLabel) }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(label, { label = it }, singleLine = true, label = { Text("Label") }, modifier = Modifier.weight(1f))
            PillButton("Save", { model.wall.setSecondClock(zone.id, label) }, enabled = label.isNotBlank() && label != state.secondLabel)
            PillButton("Another city", { changing = true })
        }
    }
    if (changing) {
        PlacePicker(model, "City for the second clock", "Salvador", picked = { place ->
            model.wall.setSecondClock(place.timezone ?: return@PlacePicker, place.name)
            changing = false
        }, cancel = { changing = false })
    }
}

/**
 * The calendars: each one's name, its secret address (hidden; typed or pasted on the tablet, kept only here), shown
 * or not. Google Calendar › Settings › the calendar › Integrate calendar › Secret address in iCal format.
 */
@Composable
fun CalendarSettings(model: AppModel) {
    val state by model.wall.state.collectAsState()
    val problems by model.wall.calendarProblems.collectAsState()
    state.calendars.forEach { calendar ->
        ListItem(
            headlineContent = { Text(calendar.name) },
            supportingContent = { Text(problems[calendar.name] ?: if (calendar.shown) "On the resting screen" else "Hidden") },
            leadingContent = { Switch(checked = calendar.shown, onCheckedChange = { on -> model.wall.updateCalendar(calendar.id) { it.copy(shown = on) } }) },
            trailingContent = {
                RoundIconButton(Icons.Outlined.Close, "Remove ${calendar.name}", { model.wall.removeCalendar(calendar.id) }, tone = Tone.CLEAR, iconTint = palette.muted)
            },
            colors = ListItemDefaults.colors(containerColor = palette.ground),
        )
    }
    var name by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, placeholder = { Text("Shared") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            address, { address = it }, singleLine = true, label = { Text("Secret address in iCal format") },
            placeholder = { Text("https://calendar.google.com/calendar/ical/…/basic.ics") },
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            trailingIcon = {
                IconButton(onClick = { show = !show }) {
                    Icon(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, contentDescription = if (show) "Hide the address" else "Show the address")
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        val valid = address.trim().let { it.startsWith("https://") || it.startsWith("webcal://") || it.startsWith("webcals://") }
        PillButton("Add calendar", {
            model.wall.addCalendar(name, address)
            name = ""; address = ""; show = false
        }, tone = Tone.ACTION, enabled = valid)
    }
    Line("In Google Calendar on a computer: Settings › your calendar › Integrate calendar › Secret address in iCal format. Anyone with the address can read the calendar, so it stays on this tablet only: never in the backup file. The next three events in the coming week show on the resting screen, read every 15 minutes.")
}
