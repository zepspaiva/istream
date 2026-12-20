package io.couchwire.app.ui

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Cottage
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
import androidx.compose.ui.graphics.TransformOrigin
import io.couchwire.core.tv.TvConnection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.couchwire.app.model.Playback
import io.couchwire.core.model.Card
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalView
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.Resume
import kotlinx.coroutines.launch

private enum class Destination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    FOR_YOU("For you", Icons.Outlined.AutoAwesome),
    LIBRARY("Library", Icons.Outlined.BookmarkBorder),
    TV("TV", Icons.Outlined.Tv),
    SEARCH("Search", Icons.Outlined.Search),
    HOUSE("House", Icons.Outlined.Cottage),
}

/**
 * Five destinations, each with its own stack of screens, and the sidebar on the left (settings, who's watching, what's
 * playing, the tabs); the popup while something is being sent to the TV.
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
    // From the TV page's card: the title's page, on top of the open tab (once, if it's already there).
    val openTitle: (Card) -> Unit = { card ->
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
        // Tapping the open tab again goes back to its top; on Search's top, it starts typing.
        when {
            current != destination -> current = destination
            destination == Destination.SEARCH && stack.isEmpty() -> search.focusAsked++
            else -> stacks.getValue(destination).clear()
        }
    }
    // Sending something to the TV is the main thing going on: it shows as a popup in the middle until it plays (or the
    // person tucks it away), then carries on in the sidebar.
    val sending by model.playback.state.collectAsState()
    val tvName by model.tvName.collectAsState()
    var tucked by remember { mutableStateOf(false) }
    LaunchedEffect(sending.phase == Playback.Phase.SENDING, sending.title) {
        if (sending.phase == Playback.Phase.SENDING) tucked = false
    }
    val popup = !tucked && sending.phase in POPUP_PHASES
    BackHandler(enabled = popup) { tucked = true }
    val top = stack.lastOrNull()
    val forYouCount = model.recommendations.picks.collectAsState().value?.size ?: 0

    // The TV page is where what's playing lives (the notification's tap lands there too).
    val goToTv: () -> Unit = {
        current = Destination.TV
        stacks.getValue(Destination.TV).clear()
    }
    val notices = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        model.notices.collect { text ->
            // The newest replaces the one showing, so a quick run of actions doesn't queue up.
            notices.currentSnackbarData?.dismiss()
            launch { notices.showSnackbar(text, withDismissAction = true, duration = SnackbarDuration.Short) }
        }
    }
    val nowPlayingAsked by model.showNowPlaying.collectAsState()
    LaunchedEffect(nowPlayingAsked) {
        if (nowPlayingAsked) {
            goToTv()
            model.showNowPlaying.value = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().padding(start = TABS_ROOM)) {
            when (val route = top) {
                is Route.Title -> key(route) { TitleScreen(model, route.card, open, back) }
                is Route.Catalog -> key(route) { CatalogScreen(model, route.row, open, back) }
                is Route.Person -> key(route) { PersonScreen(model, route, open, back) }
                Route.Addons -> AddonsScreen(model, back)
                Route.Settings -> SettingsScreen(model, open, back)
                null -> when (current) {
                    Destination.HOME -> CatalogRows(model, home, open, ::resume)
                    Destination.FOR_YOU -> ForYouScreen(model, open)
                    Destination.LIBRARY -> LibraryScreen(model, open)
                    Destination.TV -> TvScreen(model, openTitle)
                    Destination.SEARCH -> SearchScreen(model, search, open)
                    Destination.HOUSE -> HomeScreen(model, open, ::resume, goToWatch = { current = Destination.HOME })
                }
            }
            RatingPromptCard(model, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            // What just happened ("The Matrix added to the Library"), for a moment at the top.
            SnackbarHost(notices, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp).widthIn(max = 560.dp))
        }
        // The sidebar stays on every screen, title pages included.
        Sidebar(model, open = open, goToTv = goToTv, back = if (stack.isEmpty()) null else back, tabs = { FloatingTabs(current, select, forYouCount) })
        AnimatedVisibility(
            visible = popup,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            // Off towards the sidebar, where it carries on.
            exit = fadeOut() + scaleOut(targetScale = 0.2f, transformOrigin = TransformOrigin(0f, 0.35f)),
        ) {
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(interactionSource = null, indication = null) { tucked = true },
                contentAlignment = Alignment.Center,
            ) {
                SendingPopup(sending, tvName, tuck = { tucked = true }, cancel = { model.playback.dismiss() })
            }
        }
    }
}


private val POPUP_PHASES = setOf(Playback.Phase.SENDING, Playback.Phase.FOLLOWING, Playback.Phase.FAILED)

/** What's being sent to the TV, big, in the middle of the screen. */
@Composable
private fun SendingPopup(state: Playback.State, tvName: String?, tuck: () -> Unit, cancel: () -> Unit, modifier: Modifier = Modifier) {
    val failed = state.phase == Playback.Phase.FAILED
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.padding(24.dp).widthIn(max = 520.dp).fillMaxWidth()
            // Taps on the card stay on the card (the dark backdrop tucks it away).
            .clickable(interactionSource = null, indication = null) {},
    ) {
        Column {
            Artwork(state.artwork, Modifier.fillMaxWidth().aspectRatio(16f / 9f), state.title)
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(state.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (state.subtitle.isNotEmpty()) {
                        Text(state.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Tv, contentDescription = null, modifier = Modifier.size(18.dp), tint = Accent)
                    Text(
                        if (failed) "Couldn't play on ${tvName ?: "the TV"}" else "Playing on ${tvName ?: "the TV"}",
                        style = MaterialTheme.typography.labelLarge, color = Accent,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (failed) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = palette.actionText)
                    } else {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    }
                    AnimatedContent(targetState = state.step, label = "step") { step ->
                        Text(step, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                    if (failed) {
                        Button(onClick = cancel) { Text("Close") }
                    } else {
                        TextButton(onClick = cancel) { Text("Cancel") }
                        FilledTonalButton(onClick = tuck) { Text("Hide") }
                    }
                }
            }
        }
    }
}

/** The tabs as one see-through floating column: the open one filled in the primary colour. */
@Composable
private fun FloatingTabs(current: Destination, select: (Destination) -> Unit, forYouCount: Int) {
    FloatingSurface(shape = RoundedCornerShape(28.dp), modifier = Modifier.width(SIDEBAR_WIDTH)) {
        Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Destination.entries.forEach { destination ->
                val on = current == destination
                Surface(
                    onClick = { select(destination) },
                    shape = RoundedCornerShape(22.dp),
                    color = if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                    contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().height(60.dp).semantics { selected = on; role = Role.Tab },
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        BadgedBox(badge = {
                            if (destination == Destination.FOR_YOU && forYouCount > 0) {
                                Badge { Text(if (forYouCount > 99) "99+" else "$forYouCount") }
                            }
                        }) {
                            Icon(destination.icon, contentDescription = null, modifier = Modifier.size(22.dp))
                        }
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
