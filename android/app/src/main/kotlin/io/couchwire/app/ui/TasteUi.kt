package io.couchwire.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.couchwire.app.data.Profile
import io.couchwire.app.data.Rating
import io.couchwire.app.model.AppModel

/** A profile's circle: its colour and initial; dimmed when they aren't watching. */
@Composable
fun ProfileAvatar(profile: Profile, modifier: Modifier = Modifier, size: Dp = 40.dp, on: Boolean = true) {
    Box(
        modifier
            .size(size)
            .alpha(if (on) 1f else 0.4f)
            .background(Color(profile.color), CircleShape)
            .then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            profile.name.take(1).uppercase(), color = Color.Black, fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.45f).sp,
        )
    }
}

/** Who's watching: tap to put people on or off the couch; several at once. At the top of Home. */
@Composable
fun WhoIsWatching(model: AppModel, modifier: Modifier = Modifier) {
    val profiles by model.taste.profiles.collectAsState()
    val watching by model.watching.collectAsState()
    var adding by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (profiles.isEmpty()) "Who's watching? Add yourself to rate titles and get suggestions."
            else "Who's watching",
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(profiles, key = { it.id }) { profile ->
                val on = profile.id in watching
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(64.dp).clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                        model.toggleWatching(profile.id)
                    },
                ) {
                    ProfileAvatar(profile, size = 48.dp, on = on)
                    Text(profile.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp).clickable { adding = true }) {
                    Box(
                        Modifier.size(48.dp).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Add, contentDescription = null) }
                    Text("Add", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    if (adding) NameDialog("Add a profile", "") { name -> adding = false; name?.let(model::addProfile) }
}

/** Who's watching, as a floating card that rows scroll under (Home's sticky header). */
@Composable
fun FloatingWhoIsWatching(model: AppModel) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
        ) {
            WhoIsWatching(model, Modifier.padding(top = 10.dp, bottom = 8.dp))
        }
    }
}

/** A name, typed: done(name), or done(null) when cancelled. */
@Composable
fun NameDialog(title: String, initial: String, done: (String?) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = { done(null) },
        title = { Text(title) },
        text = {
            OutlinedTextField(value = name, onValueChange = { name = it.take(24) }, singleLine = true, label = { Text("Name") })
        },
        confirmButton = { TextButton(onClick = { done(name) }, enabled = name.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = { done(null) }) { Text("Cancel") } },
    )
}

/** 1 to 5 stars; tapping the current one again clears it (0). */
@Composable
fun StarRow(stars: Int, size: Dp = 32.dp, onChange: (Int) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row {
        for (n in 1..5) {
            IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onChange(if (n == stars) 0 else n)
                },
                modifier = Modifier.size(size + 8.dp),
            ) {
                Icon(
                    if (n <= stars) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    contentDescription = "$n stars",
                    tint = if (n <= stars) Color(0xFFFFCC00) else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(size),
                )
            }
        }
    }
}

/**
 * Stars from each person watching (everyone, when nobody is marked as watching) for one title, each with their circle.
 * Used on the title page and in "How was it?".
 */
@Composable
fun RatingsFor(model: AppModel, contentId: String, type: String, name: String, poster: String?) {
    val profiles by model.taste.profiles.collectAsState()
    val watching by model.watching.collectAsState()
    val version by model.taste.ratingsVersion.collectAsState()
    var ratings by remember(contentId) { mutableStateOf<Map<String, Rating>>(emptyMap()) }
    LaunchedEffect(contentId, version) { ratings = model.taste.ratingsFor(contentId) }
    val who = profiles.filter { it.id in watching }.ifEmpty { profiles }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        who.forEach { profile ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProfileAvatar(profile, size = 28.dp)
                if (who.size > 1) Text(profile.name, modifier = Modifier.widthIn(min = 64.dp), maxLines = 1)
                StarRow(ratings[profile.id]?.stars ?: 0, size = 28.dp) { stars ->
                    model.rate(profile.id, contentId, type, name, poster, stars)
                }
            }
        }
    }
}

/** After a film (or an episode) ends: "How was it?", above the playback bar. */
@Composable
fun RatingPromptCard(model: AppModel, modifier: Modifier = Modifier) {
    val prompt by model.askRating.collectAsState()
    val p = prompt ?: return
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(14.dp),
        shadowElevation = 6.dp, tonalElevation = 3.dp,
        modifier = modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("How was ${p.name}?", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = model::dismissRatingPrompt) { Icon(Icons.Filled.Close, contentDescription = "Not now") }
            }
            RatingsFor(model, p.contentId, p.type, p.name, p.poster)
        }
    }
}

/** Settings: the profiles, renamed or removed (with their ratings), and added. */
@Composable
fun ProfilesSettings(model: AppModel) {
    val profiles by model.taste.profiles.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Profile?>(null) }
    var removing by remember { mutableStateOf<Profile?>(null) }
    Column {
        profiles.forEach { profile ->
            ListItem(
                leadingContent = { ProfileAvatar(profile, size = 36.dp) },
                headlineContent = { Text(profile.name) },
                trailingContent = {
                    Row {
                        IconButton(onClick = { renaming = profile }) { Icon(Icons.Outlined.Edit, contentDescription = "Rename") }
                        IconButton(onClick = { removing = profile }) { Icon(Icons.Outlined.Delete, contentDescription = "Remove") }
                    }
                },
            )
        }
        Box(Modifier.padding(horizontal = 16.dp)) {
            FilledTonalButton(onClick = { adding = true }) { Text("Add a profile") }
        }
    }
    if (adding) NameDialog("Add a profile", "") { name -> adding = false; name?.let(model::addProfile) }
    renaming?.let { profile ->
        NameDialog("Rename", profile.name) { name -> renaming = null; name?.let { model.renameProfile(profile.id, it) } }
    }
    removing?.let { profile ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${profile.name}?") },
            text = { Text("Their stars and swipes are deleted from this tablet too.") },
            confirmButton = {
                TextButton(onClick = { removing = null; model.deleteProfile(profile.id) }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}
