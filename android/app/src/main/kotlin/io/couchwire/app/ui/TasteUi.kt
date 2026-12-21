package io.couchwire.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
    // Terracotta with a white initial when they're on the couch; sand with a walnut one when not.
    Box(
        modifier.size(size).background(if (on) palette.action else palette.sand, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            profile.name.take(1).uppercase(), color = if (on) palette.onAction else palette.text,
            fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = (size.value * 0.42f).sp,
        )
    }
}

/**
 * Who's watching, in Home's header: one pill per profile (filled when they're on the couch; tap to toggle, several at
 * once) and a + to add someone.
 */
@Composable
fun WhoIsWatchingHeader(model: AppModel) {
    val profiles by model.taste.profiles.collectAsState()
    val watching by model.watching.collectAsState()
    var adding by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Who's watching", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        profiles.forEach { profile ->
            ProfilePill(profile, on = profile.id in watching) {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                model.toggleWatching(profile.id)
            }
        }
        if (profiles.isEmpty()) {
            TextButton(onClick = { adding = true }) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add yourself")
            }
        } else {
            IconButton(onClick = { adding = true }) { Icon(Icons.Filled.Add, contentDescription = "Add a profile") }
        }
    }
    if (adding) NameDialog("Add a profile", "") { name -> adding = false; name?.let(model::addProfile) }
}

/** A profile as a toggle: filled when on. */
@Composable
fun ProfilePill(profile: Profile, on: Boolean, onClick: () -> Unit) {
    val fill by animateColorAsState(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, label = "pill")
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = fill,
        border = if (on) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.semantics { selected = on },
    ) {
        Row(
            Modifier.padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProfileAvatar(profile, size = 30.dp, on = on)
            Text(
                profile.name, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Every profile as a menu line with a tick; the menu stays open to pick several. */
@Composable
fun ProfileChecks(profiles: List<Profile>, on: Set<String>, toggle: (Profile, Boolean) -> Unit) {
    profiles.forEach { profile ->
        val picked = profile.id in on
        DropdownMenuItem(
            text = { Text(profile.name, fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Normal) },
            onClick = { toggle(profile, !picked) },
            leadingIcon = { ProfileAvatar(profile, size = 30.dp, on = picked) },
            trailingIcon = { if (picked) Icon(Icons.Filled.Check, contentDescription = null, tint = palette.actionText) },
            modifier = Modifier.semantics { selected = picked },
        )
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
                    tint = if (n <= stars) palette.actionText else MaterialTheme.colorScheme.onSurfaceVariant,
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
    val version by model.taste.ratingsVersion.collectAsState()
    var ratings by remember(contentId) { mutableStateOf<Map<String, Rating>>(emptyMap()) }
    LaunchedEffect(contentId, version) { ratings = model.taste.ratingsFor(contentId) }
    // Everyone, watching or not: anyone can rate what they've seen.
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        profiles.forEach { profile ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProfileAvatar(profile, size = 28.dp)
                Text(profile.name, modifier = Modifier.widthIn(min = 72.dp), maxLines = 1)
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
    FloatingSurface(
        shape = RoundedCornerShape(30.dp),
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
