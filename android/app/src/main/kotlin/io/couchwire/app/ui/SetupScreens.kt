package io.couchwire.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Chair
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.AppModel
import io.couchwire.core.addons.AddonUrl
import io.couchwire.core.addons.InstalledAddon
import kotlinx.coroutines.launch

/** The first screen: what Couchwire is, then "Get started" (add an add-on). Mirrors WelcomeView in Setup.swift. */
@Composable
fun WelcomeScreen(model: AppModel) {
    var started by rememberSaveable { mutableStateOf(false) }
    if (started) {
        FirstAddonScreen(model, onBack = { started = false })
        return
    }
    Column(modifier = Modifier.fillMaxSize().systemBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).widthIn(max = 560.dp).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Chair, contentDescription = null, tint = Accent, modifier = Modifier.size(48.dp))
                Text("Welcome to Couchwire", style = MaterialTheme.typography.headlineLarge)
                Text("Your tablet, instead of the TV remote.", style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            WelcomePoint(Icons.Outlined.TouchApp, "Pick on your tablet",
                "Browse and choose what to watch here, not with the arrow keys.")
            WelcomePoint(Icons.Outlined.Tv, "Your LG TV plays it",
                "The TV wakes up, opens Couchwire and starts playing. No inputs, no menus.")
            WelcomePoint(Icons.Outlined.PlayCircle, "Your tablet is the remote",
                "Pause, skip, and change audio or subtitles from the app.")
            WelcomePoint(Icons.Outlined.Extension, "You bring the add-ons",
                "Couchwire comes with nothing to watch. It shows what the add-ons you add offer: catalogs, details and streams. You add them by their address.")
            Text("Everything stays on this tablet. There's no account to make.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(
            onClick = { started = true },
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        ) { Text("Get started") }
    }
}

@Composable
private fun WelcomePoint(icon: ImageVector, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, contentDescription = null, tint = Accent, modifier = Modifier.size(32.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FirstAddonScreen(model: AppModel, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Your first add-on") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(modifier = Modifier.widthIn(max = 560.dp).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    "Paste the address of an add-on you use. It usually ends in manifest.json. You can add more, and change their order, later.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AddAddon(model)
                HorizontalDivider()
                BackupSection(model, canExport = false)
            }
        }
    }
}

/** Adding an add-on by its address: used by the first run and the add-ons screen. */
@Composable
fun AddAddon(model: AppModel, onAdded: () -> Unit = {}) {
    var address by rememberSaveable { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun add() {
        val url = AddonUrl.parse(address)
        if (url == null) {
            message = "That doesn't look like an add-on's address."
            return
        }
        working = true
        message = null
        scope.launch {
            message = runCatching { model.content.engine.manifest(url, fresh = true) }.fold(
                onSuccess = { manifest ->
                    model.addAddons(listOf(url))
                    address = ""
                    onAdded()
                    "Added ${manifest.name}."
                },
                onFailure = { it.message ?: "That address didn't answer" },
            )
            working = false
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Add by its address", style = MaterialTheme.typography.titleSmall, color = Accent)
        OutlinedTextField(
            value = address, onValueChange = { address = it }, singleLine = true,
            placeholder = { Text("https://…/manifest.json") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onDone = { if (!working && address.isNotBlank()) add() }),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = ::add, enabled = !working && address.isNotBlank()) { Text("Add") }
            if (working) CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Text(
            "An address can include a personal key. Couchwire keeps it on this tablet only.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The add-ons, later: what each serves, remove, and add more. Mirrors AddonsView in Setup.swift. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddonsScreen(model: AppModel, onBack: () -> Unit) {
    var urls by remember { mutableStateOf<List<AddonUrl>>(emptyList()) }
    var addons by remember { mutableStateOf<List<InstalledAddon>>(emptyList()) }
    var version by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(version) {
        urls = model.store.addonUrls()
        addons = model.content.addons()
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Add-ons") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { padding ->
        LazyColumn(modifier = Modifier.padding(padding).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            item {
                Text(
                    "Your add-ons. The order is the order on Home, and which add-on's details win.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(16.dp),
                )
            }
            items(urls, key = { url -> url.base }) { url ->
                val addon = addons.firstOrNull { it.url == url }
                ListItem(
                    headlineContent = { Text(addon?.name ?: url.host, maxLines = 1) },
                    supportingContent = { Text(addon?.let(::summary) ?: "Not answering") },
                    trailingContent = {
                        Row {
                            val index = urls.indexOf(url)
                            IconButton(onClick = {
                                val order = urls.toMutableList().apply { add(index - 1, removeAt(index)) }
                                urls = order
                                model.moveAddons(order)
                            }, enabled = index > 0) { Icon(Icons.Outlined.ArrowUpward, contentDescription = "Move up") }
                            IconButton(onClick = {
                                val order = urls.toMutableList().apply { add(index + 1, removeAt(index)) }
                                urls = order
                                model.moveAddons(order)
                            }, enabled = index < urls.size - 1) { Icon(Icons.Outlined.ArrowDownward, contentDescription = "Move down") }
                            IconButton(onClick = {
                                model.removeAddon(url)
                                urls = urls - url
                                scope.launch { kotlinx.coroutines.delay(300); version++ }
                            }) { Icon(Icons.Outlined.Delete, contentDescription = "Remove") }
                        }
                    },
                    modifier = Modifier.widthIn(max = 640.dp),
                )
            }
            item {
                Box(modifier = Modifier.widthIn(max = 640.dp).padding(16.dp)) {
                    AddAddon(model, onAdded = { scope.launch { kotlinx.coroutines.delay(300); version++ } })
                }
            }
        }
    }
}

private fun summary(addon: InstalledAddon): String = addon.manifest.resources.joinToString(", ") {
    when (it.name) {
        "catalog" -> "catalogs"
        "meta" -> "details"
        "stream" -> "streams"
        "subtitles" -> "subtitles"
        else -> it.name
    }
}
