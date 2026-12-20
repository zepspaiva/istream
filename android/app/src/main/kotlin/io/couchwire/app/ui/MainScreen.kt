package io.couchwire.app.ui

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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

    // Portrait: the tabs float along the top, slide away as the content scrolls down and come back on the way up.
    // Landscape: a floating rail on the left.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxHeight > maxWidth) {
            FloatingTabsLayout(
                resetKey = current to stack.size,
                tabs = { FloatingTabs(current, select) },
                content = content,
            )
        } else {
            Row(Modifier.fillMaxSize()) {
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.systemBarsPadding().padding(start = 12.dp, top = 12.dp, bottom = 12.dp).fillMaxHeight(),
                ) {
                    NavigationRail(containerColor = Color.Transparent, windowInsets = WindowInsets(0)) {
                        Spacer(Modifier.weight(1f))
                        Destination.entries.forEach { destination ->
                            NavigationRailItem(
                                selected = current == destination,
                                onClick = { select(destination) },
                                icon = { Icon(destination.icon, contentDescription = null) },
                                label = { Text(destination.label) },
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }
                Box(Modifier.weight(1f)) { content() }
            }
        }
    }
    val nowPlaying by model.showNowPlaying.collectAsState()
    if (nowPlaying) NowPlayingSheet(model, openTitle) { model.showNowPlaying.value = false }
}


/** The tabs as one floating pill: the open one filled in. */
@Composable
private fun FloatingTabs(current: Destination, select: (Destination) -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Destination.entries.forEach { destination ->
                val on = current == destination
                Surface(
                    onClick = { select(destination) },
                    shape = CircleShape,
                    color = if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    contentColor = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).height(44.dp).semantics { selected = on; role = Role.Tab },
                ) {
                    Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(destination.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(destination.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * The tabs float over the top of the content. Scrolling down slides them away (the content takes the room); scrolling
 * up brings them back, like a "quick return" bar. They come back whenever the tab or the screen changes.
 */
@Composable
private fun FloatingTabsLayout(resetKey: Any, tabs: @Composable () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    var tabsHeight by remember { mutableIntStateOf(0) }
    // 0 (shown) down to -tabsHeight (hidden), in pixels.
    var offset by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(resetKey) { offset = 0f }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val before = offset
                offset = (before + available.y).coerceIn(-tabsHeight.toFloat(), 0f)
                return Offset(0f, offset - before)
            }
        }
    }
    Box(Modifier.fillMaxSize().nestedScroll(connection)) {
        val top = with(density) { (tabsHeight + offset).coerceAtLeast(0f).toDp() }
        Box(
            Modifier.fillMaxSize().statusBarsPadding().padding(top = top)
                .consumeWindowInsets(WindowInsets.statusBars),
        ) { content() }
        Box(
            Modifier.fillMaxWidth().statusBarsPadding()
                .onSizeChanged { tabsHeight = it.height }
                .graphicsLayer {
                    translationY = offset
                    alpha = if (tabsHeight == 0) 1f else (1f + offset / tabsHeight).coerceIn(0f, 1f)
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) { tabs() }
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
