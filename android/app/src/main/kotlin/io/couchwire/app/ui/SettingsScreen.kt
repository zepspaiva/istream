package io.couchwire.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.couchwire.app.BuildConfig
import io.couchwire.app.model.AppModel
import io.couchwire.app.model.HouseModel
import io.couchwire.core.house.Speaker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val qualities = listOf("auto" to "Automatic", "4K" to "4K", "1080p" to "1080p", "720p" to "720p")

/** Add-ons, stream quality, backup, erase everything. Mirrors SettingsView in Setup.swift. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(model: AppModel, open: (Route) -> Unit, onBack: () -> Unit) {
    val quality by model.quality.collectAsState()
    var confirmingErase by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Settings", fontFamily = Outfit, fontWeight = androidx.compose.ui.text.font.FontWeight.Light, fontSize = 44.sp) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = palette.ground),
        )
    }) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = BottomBarRoom),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(bottom = 32.dp)) {
                ListItem(
                    headlineContent = { Text("Add-ons") },
                    supportingContent = { Text("Add, remove and order them") },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
                    modifier = Modifier.clickableRow { open(Route.Addons) },
                )
                SectionTitle("Appearance")
                AppearanceSettings(model)

                SectionTitle("Resting screen")
                RestingSettings(model)
                SecondClockSettings(model)

                SectionTitle("Weather")
                WeatherSettings(model)

                SectionTitle("Calendars")
                CalendarSettings(model)

                SectionTitle("Stream quality")
                qualities.forEach { (value, label) ->
                    ListItem(
                        headlineContent = { Text(label) },
                        leadingContent = { RadioButton(selected = quality == value, onClick = null) },
                        modifier = Modifier.selectable(quality == value, role = Role.RadioButton) { model.setQuality(value) },
                    )
                }
                Footer("Automatic keeps your add-ons' order and skips streams whose sound may not play on the TV.")

                SectionTitle("Profiles")
                ProfilesSettings(model)
                Footer("Each person's stars are their own; the library and Continue watching are shared. Choose who's watching at the top of Watch.")

                SectionTitle("Cast pages")
                TmdbKeyField(model)

                SectionTitle("Home Assistant")
                HomeAssistantSettings(model)

                SectionTitle("Spotify")
                SpotifySettings(model)

                SectionTitle("Backup")
                BackupSection(model, canExport = true)

                SectionTitle("This tablet")
                HomeScreenSettings()
                val overLock by model.overLockScreen.collectAsState()
                ListItem(
                    headlineContent = { Text("Show over the lock screen") },
                    supportingContent = { Text("Couchwire works without unlocking; the rest of the tablet, and these settings, still need the PIN. After a restart the PIN is needed once.") },
                    trailingContent = { Switch(checked = overLock, onCheckedChange = null) },
                    modifier = Modifier.selectable(overLock, role = Role.Switch) { model.setOverLockScreen(!overLock) },
                )
                val awake by model.awakeWhileCharging.collectAsState()
                ListItem(
                    headlineContent = { Text("Keep the screen on while charging") },
                    supportingContent = { Text("While Couchwire is open and the tablet is plugged in, the screen doesn't go to sleep, so a tap is all it takes.") },
                    trailingContent = { Switch(checked = awake, onCheckedChange = null) },
                    modifier = Modifier.selectable(awake, role = Role.Switch) { model.setAwakeWhileCharging(!awake) },
                )

                SectionTitle("Erase")
                Box(Modifier.padding(horizontal = 16.dp)) {
                    FilledTonalButton(
                        onClick = { confirmingErase = true },
                        colors = ButtonDefaults.filledTonalButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Erase everything") }
                }
                Footer("Deletes your add-ons, library, watch progress, the paired TV and your settings from this tablet, and goes back to the welcome page. Back up to a file first if you might want them again.")

                ListItem(headlineContent = { Text("Version") }, trailingContent = { Text(BuildConfig.VERSION_NAME) })
            }
        }
    }
    if (confirmingErase) {
        AlertDialog(
            onDismissRequest = { confirmingErase = false },
            title = { Text("Erase everything?") },
            text = { Text("Your add-ons, library, watch progress and TV pairing will be deleted from this tablet. This can't be undone, unless you have a backup file.") },
            confirmButton = {
                TextButton(onClick = { confirmingErase = false; model.eraseEverything() }) {
                    Text("Erase everything", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmingErase = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    SectionLabel(text, Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 6.dp))
}

@Composable
private fun Footer(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

/**
 * "Back up to a file" and "Restore from a file", in the iPhone's format, saved wherever the person picks (Downloads,
 * Drive...). The first run shows only the restore.
 */
@Composable
fun BackupSection(model: AppModel, canExport: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var prepared by remember { mutableStateOf<String?>(null) }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val text = prepared
        prepared = null
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        scope.launch {
            message = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
                }
                "Backup saved."
            }.getOrElse { it.message ?: "The backup couldn't be saved." }
        }
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
                }
            }.getOrNull()
            message = if (text == null) "That file couldn't be read." else model.restore(text)
        }
    }

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (canExport) {
                FilledTonalButton(onClick = {
                    scope.launch {
                        val backup = model.store.makeBackup()
                        prepared = backup.encoded()
                        message = null
                        saver.launch(backup.suggestedFileName)
                    }
                }) { Text("Back up to a file") }
            }
            FilledTonalButton(onClick = { opener.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
                Text("Restore from a file")
            }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(
            if (canExport) "Saves your add-ons, library and watch progress in one file, wherever you choose. The iPhone app reads the same file. Add-on addresses can include personal keys, so keep the file private. Restoring adds what's missing and keeps what's already here."
            else "Moving from the iPhone or another tablet? Restore the backup file you made there.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The person's own TMDB key: typed here, kept on this tablet only, never shown again in full. */
@Composable
private fun TmdbKeyField(model: AppModel) {
    val saved by model.tmdbKey.collectAsState()
    var typing by remember { mutableStateOf("") }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (saved != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("TMDB key saved (…${saved!!.takeLast(4)})", modifier = Modifier.weight(1f))
                FilledTonalButton(onClick = { model.setTmdbKey(null) }) { Text("Remove") }
            }
        } else {
            OutlinedTextField(
                value = typing, onValueChange = { typing = it }, singleLine = true,
                label = { Text("TMDB API key or read access token") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { model.setTmdbKey(typing); typing = "" }, enabled = typing.isNotBlank()) { Text("Save") }
        }
        Text(
            "Tap an actor on a title's page to see who they are and what else they were in. That comes from TMDB (themoviedb.org) with your own free key, from your account's API settings there. It stays on this tablet.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Couchwire as the tablet's home screen, for a tablet that is mostly the remote: Android's own Home app setting, and a
 * way out to the tablet's settings and other apps, which a home screen otherwise hides.
 */
@Composable
private fun HomeScreenSettings() {
    val context = LocalContext.current
    val isHome = remember {
        val home = context.packageManager.resolveActivity(
            android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0,
        )
        home?.activityInfo?.packageName == context.packageName
    }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (isHome) "Couchwire is this tablet's home screen." else "Make Couchwire the home screen, so it opens when the tablet starts and when Home is pressed.")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = {
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS)) }
                    .onFailure { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS)) }
            }) { Text(if (isHome) "Change home app" else "Choose home app") }
            FilledTonalButton(onClick = {
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS))
            }) { Text("Tablet settings") }
        }
        Text(
            "Android asks which home app to use; pick Couchwire and Always. To leave, choose the tablet's own launcher here again.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The person's Home Assistant, for Home's Scenes: its address and a long-lived token, typed here, checked, and kept on
 * this tablet only. Edit shows them again, the token hidden until the eye is tapped.
 */
@Composable
private fun HomeAssistantSettings(model: AppModel) {
    val state by model.house.state.collectAsState()
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var showToken by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.configured && !editing) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Connected to ${state.address}", modifier = Modifier.weight(1f))
                FilledTonalButton(onClick = {
                    scope.launch {
                        model.house.saved()?.let { (a, t) -> address = a; token = t }
                        showToken = false
                        problem = null
                        editing = true
                    }
                }) { Text("Edit") }
                FilledTonalButton(onClick = { model.house.disconnect() }) { Text("Disconnect") }
            }
        } else {
            OutlinedTextField(
                value = address, onValueChange = { address = it }, singleLine = true,
                label = { Text("Address") }, placeholder = { Text("http://192.168.1.35:8123") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = token, onValueChange = { token = it }, singleLine = true,
                label = { Text("Long-lived access token") },
                visualTransformation = if (showToken) androidx.compose.ui.text.input.VisualTransformation.None
                    else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showToken = !showToken }) {
                        Icon(
                            if (showToken) Icons.Outlined.VisibilityOff
                            else Icons.Outlined.Visibility,
                            contentDescription = if (showToken) "Hide token" else "Show token",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = {
                        checking = true
                        problem = null
                        scope.launch {
                            problem = model.house.connect(address, token)
                            checking = false
                            if (problem == null) { address = ""; token = ""; editing = false; showToken = false }
                        }
                    },
                    enabled = !checking && address.isNotBlank() && token.isNotBlank(),
                ) { Text(if (editing) "Save" else "Connect") }
                if (editing) {
                    TextButton(onClick = { editing = false; address = ""; token = ""; problem = null; showToken = false }) { Text("Cancel") }
                }
                if (checking) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (state.configured && !editing) ChooseRoutines(model, state)
        Text(
            "Home's Scenes run the Alexa routines you add here and your own Alexa commands, through Home Assistant's Alexa Devices integration. Make a token in Home Assistant under your profile › Security › Long-lived access tokens. It stays on this tablet; Edit shows it again (Settings needs the PIN when the tablet is locked).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Home's scenes: each with a label, a group, a size and its place; Home Assistant's routines to add; and the
 * person's own routines, which tell an Echo something in words.
 */
@Composable
private fun ChooseRoutines(model: AppModel, state: HouseModel.State) {
    LaunchedEffect(Unit) { model.house.refresh() }
    val all = state.house?.routines
    val tiles = state.tiles
    val known = all.orEmpty().map { it.entityId }.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
        Text("In Home's Scenes", style = MaterialTheme.typography.titleMedium)
        if (tiles.isEmpty()) Text("Nothing yet: add routines below.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        val groups = tiles.mapNotNull { it.group?.trim()?.ifEmpty { null } }.distinct()
        tiles.forEachIndexed { index, tile ->
            key(tile.id) {
                TileEditor(
                    model, tile, groups,
                    missing = all != null && tile.entityId != null && tile.entityId !in known,
                    canUp = index > 0, canDown = index < tiles.size - 1,
                )
            }
        }

        Text("Alexa routines", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        val added = tiles.mapNotNull { it.entityId }.toSet()
        val rest = all.orEmpty().filter { it.entityId !in added }
        when {
            all == null && state.error != null -> Text(state.error, color = MaterialTheme.colorScheme.error)
            all == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            all.isEmpty() -> Text("Home Assistant has no Alexa routines.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            rest.isEmpty() -> Text("All of them are in Home's Scenes.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        rest.forEach { routine ->
            key(routine.entityId) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(routine.name, modifier = Modifier.weight(1f))
                    FilledTonalButton(onClick = { model.house.toggle(routine) }) { Text("Add") }
                }
            }
        }

        Text("Your own routines", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        NewCommand(model, state.house?.speakers.orEmpty())

    }
}

/** One card in Home's Scenes, in Settings: label, group, size, and for a command of the person's own, the words. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TileEditor(model: AppModel, tile: HouseModel.Tile, groups: List<String>, missing: Boolean, canUp: Boolean, canDown: Boolean) {
    var label by remember { mutableStateOf(tile.label.orEmpty()) }
    var group by remember { mutableStateOf(tile.group.orEmpty()) }
    var command by remember { mutableStateOf(tile.command.orEmpty()) }
    Surface(shape = RoundedCornerShape(30.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tile.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            missing -> "No longer in Home Assistant"
                            tile.isCommand -> "Tells ${tile.deviceName ?: "an Echo"} in words"
                            else -> "Alexa routine: ${tile.name}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (missing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { model.house.move(tile.id, -1) }, enabled = canUp) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Move up")
                }
                IconButton(onClick = { model.house.move(tile.id, 1) }, enabled = canDown) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Move down")
                }
                IconButton(onClick = { model.house.remove(tile.id) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Take out of Home's Scenes")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = label, singleLine = true, label = { Text("Label") }, placeholder = { Text(tile.name) },
                    onValueChange = { label = it; model.house.update(tile.id) { t -> t.copy(label = it.ifBlank { null }) } },
                    modifier = Modifier.weight(1f),
                )
                var picking by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = picking && groups.isNotEmpty(), onExpandedChange = { picking = it }, modifier = Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = group, singleLine = true, label = { Text("Group") }, placeholder = { Text("None") },
                        onValueChange = { group = it; model.house.update(tile.id) { t -> t.copy(group = it.ifBlank { null }) } },
                        trailingIcon = { if (groups.isNotEmpty()) ExposedDropdownMenuDefaults.TrailingIcon(picking) },
                        modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
                    )
                    ExposedDropdownMenu(expanded = picking && groups.isNotEmpty(), onDismissRequest = { picking = false }) {
                        (listOf("") + groups).forEach { name ->
                            DropdownMenuItem(text = { Text(name.ifEmpty { "None" }) }, onClick = {
                                group = name
                                picking = false
                                model.house.update(tile.id) { t -> t.copy(group = name.ifBlank { null }) }
                            })
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Card", color = MaterialTheme.colorScheme.onSurfaceVariant)
                SingleChoiceSegmentedButtonRow {
                    listOf(true to "Full width", false to "1/3").forEachIndexed { index, (wide, text) ->
                        SegmentedButton(
                            selected = tile.wide == wide,
                            onClick = { model.house.update(tile.id) { t -> t.copy(wide = wide) } },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                        ) { Text(text) }
                    }
                }
            }
            if (tile.isCommand) {
                OutlinedTextField(
                    value = command, singleLine = true, label = { Text("Tell Alexa") },
                    onValueChange = { command = it; if (it.isNotBlank()) model.house.update(tile.id) { t -> t.copy(command = it.trim(), name = it.trim()) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** A routine of the person's own: a label, which Echo, and what to tell it ("Play jazz on Spotify in the living room"). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewCommand(model: AppModel, speakers: List<Speaker>) {
    if (speakers.isEmpty()) {
        Text("Your own routines tell an Echo something in words; none of your Echos showed up in Home Assistant yet.",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    var label by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var speaker by remember(speakers) { mutableStateOf(speakers.first()) }
    var picking by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(value = label, onValueChange = { label = it }, singleLine = true, label = { Text("Label") },
                placeholder = { Text("Christmas music") }, modifier = Modifier.weight(1f))
            ExposedDropdownMenuBox(expanded = picking, onExpandedChange = { picking = it }, modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = speaker.name, onValueChange = {}, readOnly = true, singleLine = true, label = { Text("Echo") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(picking) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                    speakers.forEach { s -> DropdownMenuItem(text = { Text(s.name) }, onClick = { speaker = s; picking = false }) }
                }
            }
        }
        OutlinedTextField(
            value = command, onValueChange = { command = it }, singleLine = true, label = { Text("Tell Alexa") },
            placeholder = { Text("Play jingle bell rock in the living room on Spotify") }, modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { model.house.addCommand(label, speaker, command); label = ""; command = "" },
            enabled = command.isNotBlank(),
        ) { Text("Add to Home's Scenes") }
    }
}

/**
 * Which of Spotify's speakers the Music tab and Home's speaker list offer: a switch each. Spotify lists a speaker
 * only while it's reachable, so one that's off now shows here only once it's been chosen.
 */
@Composable
private fun ChooseSpeakers(model: AppModel, account: io.couchwire.app.model.SpotifyAccount.State) {
    LaunchedEffect(Unit) { model.spotify.refresh() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 8.dp)) {
        Text("Speakers in the app", style = MaterialTheme.typography.titleMedium)
        Text(
            "Choose the speakers to show on Music and Home. Spotify only lists speakers that are on now: if one is missing, turn it on or play something on it, then come back.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val choices = account.choices
        when {
            account.devices == null && choices.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth())
            choices.isEmpty() -> Text("Spotify sees no speakers right now.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        choices.forEach { speaker ->
            key(speaker.id) {
                val on = account.chosen?.any { it.id == speaker.id || it.name == speaker.name } ?: true
                val seen = account.devices?.any { speaker.matches(it) } == true
                ListItem(
                    headlineContent = { Text(speaker.name) },
                    supportingContent = if (seen) null else ({ Text("Not on now") }),
                    trailingContent = { Switch(checked = on, onCheckedChange = null) },
                    colors = ListItemDefaults.colors(containerColor = palette.ground),
                    modifier = Modifier.selectable(on, role = Role.Switch) { model.spotify.setChosen(speaker, !on) },
                )
            }
        }
        TextButton(onClick = model.spotify::refresh) { Text("Look again") }
    }
}

/**
 * Spotify: sign in with the person's own developer app (to see and pick its speakers in Home's Scenes), and a Jam link
 * to show as a QR code.
 */
@Composable
private fun SpotifySettings(model: AppModel) {
    val account by model.spotify.state.collectAsState()
    val house by model.house.state.collectAsState()
    val context = LocalContext.current
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Music and Home show what the Spotify app on this tablet plays, with its controls and volume. To see which speaker it plays on and move it to another, sign in here with your Spotify developer app.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        var clientId by remember(account.clientId) { mutableStateOf(account.clientId.orEmpty()) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = clientId, onValueChange = { clientId = it }, singleLine = true,
                label = { Text("Client ID of your Spotify developer app") }, modifier = Modifier.weight(1f),
            )
            Button(onClick = { model.spotify.setClientId(clientId) }, enabled = clientId.trim() != account.clientId.orEmpty()) { Text("Save") }
        }
        if (account.clientId != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (account.signedIn) "Signed in to Spotify." else "Not signed in.", modifier = Modifier.weight(1f))
                if (account.signedIn) FilledTonalButton(onClick = model.spotify::signOut) { Text("Sign out") }
                else Button(onClick = { model.spotify.signIn(context) }) { Text("Sign in to Spotify") }
            }
        }
        account.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (account.signedIn) ChooseSpeakers(model, account)
        Text(
            "In your app at developer.spotify.com, add this Redirect URI exactly: ${io.couchwire.core.spotify.Spotify.REDIRECT_URI}. The Client ID isn't secret; nothing else is needed. The sign-in stays on this tablet.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val state = house
        var jam by remember(state.jamLink) { mutableStateOf(state.jamLink.orEmpty()) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = jam, onValueChange = { jam = it }, singleLine = true,
                label = { Text("Jam invite link") }, placeholder = { Text("https://spotify.link/…") },
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { model.house.setJamLink(jam) }, enabled = jam.trim() != state.jamLink.orEmpty()) { Text("Save") }
        }
        Text(
            "Start a Jam in Spotify on your phone, tap Invite › Share link, and paste it here: Home shows it as a QR code for guests. Clear it to hide the code.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
