package io.couchwire.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
    val open: (Route) -> Unit = { stack.add(it) }
    val back: () -> Unit = { stack.removeLastOrNull() }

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

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            Destination.entries.forEach { destination ->
                item(
                    selected = current == destination,
                    onClick = {
                        // Tapping the open tab again goes back to its top.
                        if (current == destination) stacks.getValue(destination).clear() else current = destination
                    },
                    icon = { Icon(destination.icon, contentDescription = null) },
                    label = { Text(destination.label) },
                )
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
            when (val route = stack.lastOrNull()) {
                is Route.Title -> key(route) { TitleScreen(model, route.card, back) }
                is Route.Catalog -> key(route) { CatalogScreen(model, route.row, open, back) }
                Route.Addons -> AddonsScreen(model, back)
                Route.Settings -> SettingsScreen(model, open, back)
                null -> when (current) {
                    Destination.HOME -> HomeScreen(model, home, open, ::resume)
                    Destination.LIBRARY -> LibraryScreen(model, open)
                    Destination.TV -> TvScreen(model)
                    Destination.SEARCH -> SearchScreen(model, search, open)
                }
            }
            PlaybackBar(model, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
    }
    val nowPlaying by model.showNowPlaying.collectAsState()
    if (nowPlaying) NowPlayingSheet(model) { model.showNowPlaying.value = false }
}

