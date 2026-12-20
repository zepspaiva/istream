package io.couchwire.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import io.couchwire.app.BuildConfig
import io.couchwire.app.model.AppModel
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
            title = { Text("Settings") },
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
                Footer("Each person's stars and swipes are their own; the library and Continue watching are shared. Choose who's watching at the top of Home.")

                SectionTitle("Cast pages")
                TmdbKeyField(model)

                SectionTitle("Home Assistant")
                HomeAssistantSettings(model)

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
                    OutlinedButton(
                        onClick = { confirmingErase = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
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
    Text(text, style = MaterialTheme.typography.titleSmall, color = Accent,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp))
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
            OutlinedButton(onClick = { opener.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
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
                OutlinedButton(onClick = { model.setTmdbKey(null) }) { Text("Remove") }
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
            OutlinedButton(onClick = {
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
 * The person's Home Assistant, for the House tab: its address and a long-lived token, typed here, checked, and kept on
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
                OutlinedButton(onClick = { model.house.disconnect() }) { Text("Disconnect") }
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
        Text(
            "The House tab runs your Alexa routines and shows what's coming up on your Echos, through Home Assistant's Alexa Devices integration. Make a token in Home Assistant under your profile › Security › Long-lived access tokens. It stays on this tablet; Edit shows it again (Settings needs the PIN when the tablet is locked).",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
