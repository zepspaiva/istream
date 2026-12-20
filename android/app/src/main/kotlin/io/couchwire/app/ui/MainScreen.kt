package io.couchwire.app.ui

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.couchwire.core.model.Card
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalView
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.Resume

private enum class Destination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    LIBRARY("Library", Icons.Outlined.BookmarkBorder),
    TV("TV", Icons.Outlined.Tv),
    SEARCH("Search", Icons.Outlined.Search),
}

/**
 * Four destinations (a rail on the tablet, a bottom bar on a phone-sized window), each with its own stack of screens,
 * and the playback bar floating above them.
 */
@Composable
fun MainScreen(model: AppModel) {
    var current by rememberSaveable { mutableStateOf(Destination.HOME) }
    val stacks = remember { Destination.entries.associateWith { mutableStateListOf<Route>() } }
    val home = remember { HomeState() }
    val search = remember { SearchState() }
    val stack: SnapshotStateList<Route> = stacks.getValue(current)
    val activity = LocalActivity.current
    val open: (Route) -> Unit = { route ->
        // Settings and add-ons hold add-on addresses (which can carry keys) and "erase everything": over the lock screen,
        // they ask for the PIN first.
        if ((route == Route.Settings || route == Route.Addons) && activity != null) whenUnlocked(activity) { stack.add(route) } else stack.add(route)
    }
    val back: () -> Unit = { stack.removeLastOrNull() }
    // From Now Playing or the playback bar: the title's page, on top of the open tab (once, if it's already there).
    val openTitle: (Card) -> Unit = { card ->
        model.showNowPlaying.value = false
        val top = stack.lastOrNull()
        if (!(top is Route.Title && top.card.id == card.id)) stack.add(Route.Title(card))
    }

    val view = LocalView.current
    DisposableEffect(model) {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        model.playback.onPlaying = {
            view.performHapticFeedback(if (modern) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS)
        }
        model.playback.onFailed = {
            view.performHapticFeedback(if (modern) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)
        }
        onDispose {
            model.playback.onPlaying = {}
            model.playback.onFailed = {}
        }
    }

    BackHandler(enabled = stack.isNotEmpty(), onBack = back)
    BackHandler(enabled = stack.isEmpty() && current != Destination.HOME) { current = Destination.HOME }

    fun resume(item: Resume) {
        model.playback.play(
            item.type, item.videoId, item.name,
            subtitle = if (item.season != null && item.episode != null) {
                "S${item.season} E${item.episode}" + (item.episodeTitle?.let { " · $it" } ?: "")
            } else "",
            artwork = item.backgroundUrl ?: item.posterUrl,
        )
    }

    val select: (Destination) -> Unit = { destination ->
        // Tapping the open tab again goes back to its top.
        if (current == destination) stacks.getValue(destination).clear() else current = destination
    }
    val content: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize()) {
            when (val route = stack.lastOrNull()) {
                is Route.Title -> key(route) { TitleScreen(model, route.card, open, back) }
                is Route.Catalog -> key(route) { CatalogScreen(model, route.row, open, back) }
                is Route.Person -> key(route) { PersonScreen(model, route, open, back) }
                Route.Addons -> AddonsScreen(model, back)
                Route.Settings -> SettingsScreen(model, open, back)
                null -> when (current) {
                    Destination.HOME -> HomeScreen(model, home, open, ::resume)
                    Destination.LIBRARY -> LibraryScreen(model, open)
                    Destination.TV -> TvScreen(model)
                    Destination.SEARCH -> SearchScreen(model, search, open)
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                RatingPromptCard(model)
                PlaybackBar(model, openTitle)
            }
        }
    }

    // The tabs float on the right edge, over the content, in either orientation.
    Box(Modifier.fillMaxSize()) {
        content()
        FloatingTabs(
            current, select,
            Modifier.align(Alignment.CenterEnd).systemBarsPadding().padding(end = 12.dp),
        )
    }
    val nowPlaying by model.showNowPlaying.collectAsState()
    if (nowPlaying) NowPlayingSheet(model, openTitle) { model.showNowPlaying.value = false }
}


/** The tabs as one see-through floating column: the open one filled in. */
@Composable
private fun FloatingTabs(current: Destination, select: (Destination) -> Unit, modifier: Modifier = Modifier) {
    FloatingSurface(shape = RoundedCornerShape(28.dp), modifier = modifier) {
        Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Destination.entries.forEach { destination ->
                val on = current == destination
                Surface(
                    onClick = { select(destination) },
                    shape = RoundedCornerShape(22.dp),
                    color = if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    contentColor = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.width(68.dp).height(60.dp).semantics { selected = on; role = Role.Tab },
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(destination.icon, contentDescription = null, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(2.dp))
                        Text(destination.label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Runs [then] at once when the tablet is unlocked; otherwise after the person unlocks it (PIN), never if they don't. */
private fun whenUnlocked(activity: Activity, then: () -> Unit) {
    val keyguard = activity.getSystemService(KeyguardManager::class.java)
    if (keyguard == null || !keyguard.isKeyguardLocked) {
        then()
        return
    }
    keyguard.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
        override fun onDismissSucceeded() = then()
    })
}
