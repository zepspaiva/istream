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
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.SettingsRemote
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Weekend
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.sp
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import kotlinx.coroutines.delay
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

private enum class Destination(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    WATCH("Watch", Icons.Outlined.SmartDisplay),
    REMOTE("Remote", Icons.Outlined.SettingsRemote),
    MUSIC("Music", Icons.Outlined.MusicNote),
}

/**
 * Four destinations (Home, Watch, Remote, Music), each with its own stack of pages, and the rail on the left (logo,
 * the four, Back on a page, Settings); the popup while something is being sent to the TV.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainScreen(model: AppModel) {
    var current by rememberSaveable { mutableStateOf(Destination.HOME) }
    val stacks = remember { Destination.entries.associateWith { mutableStateListOf<Route>() } }
    val watch = remember { WatchState() }
    val stack: SnapshotStateList<Route> = stacks.getValue(current)
    val activity = LocalActivity.current
    val open: (Route) -> Unit = { route ->
        // Settings and add-ons hold add-on addresses (which can carry keys) and "erase everything": over the lock screen,
        // they ask for the PIN first.
        if ((route == Route.Settings || route == Route.Addons) && activity != null) whenUnlocked(activity) { stack.add(route) } else stack.add(route)
    }
    val back: () -> Unit = { stack.removeLastOrNull() }
    // From Remote's card: the title's page, on top of the open tab (once, if it's already there).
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
        // Tapping the open one again goes back to its top; on Watch's top, it starts typing a search.
        when {
            current != destination -> current = destination
            destination == Destination.WATCH && stacks.getValue(destination).isEmpty() -> watch.search.focusAsked++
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

    // Remote is where what's playing lives (the notification's tap lands there too).
    val goToTv: () -> Unit = {
        current = Destination.REMOTE
        stacks.getValue(Destination.REMOTE).clear()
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

    val player by model.tv.state.collectAsState()
    val tvStatus by model.tv.status.collectAsState()
    val playing = tvStatus == TvConnection.Status.CONNECTED && player?.isActive == true
    val music by model.music.state.collectAsState()
    val musicPlaying = (music as? io.couchwire.app.model.MusicModel.State.Playing)?.now?.playing == true
    val playingAnything by model.playingAnything.collectAsState()

    // The resting screen: after the set minutes without a touch, never while typing, on Settings or add-ons (where
    // the setup happens), while something is being sent to the TV, or (when that's on) while the TV or Spotify plays.
    val wall by model.wall.state.collectAsState()
    var lastTouch by remember { mutableLongStateOf(SystemClock.uptimeMillis()) }
    val resting by model.resting.collectAsState()
    val typing = WindowInsets.isImeVisible
    val setup = top == Route.Settings || top == Route.Addons
    val stayAwake = playingAnything && wall.awakeWhilePlaying
    LaunchedEffect(wall.restMinutes, lastTouch, typing, setup, popup, resting, stayAwake) {
        if (resting || wall.restMinutes <= 0 || typing || setup || popup || stayAwake) return@LaunchedEffect
        val wait = wall.restMinutes * 60_000L - (SystemClock.uptimeMillis() - lastTouch)
        if (wait > 0) delay(wait)
        model.resting.value = true
    }
    val wake: () -> Unit = {
        model.resting.value = false
        lastTouch = SystemClock.uptimeMillis()
        // Back to Home, at its top.
        current = Destination.HOME
        stacks.getValue(Destination.HOME).clear()
    }
    // Something started playing while the tablet rested or its screen was off: Remote for the TV, Music for Spotify.
    val wakeTo by model.wakeTo.collectAsState()
    LaunchedEffect(wakeTo) {
        val to = wakeTo ?: return@LaunchedEffect
        wake()
        val destination = when (to) {
            AppModel.WakeTo.HOME -> Destination.HOME
            AppModel.WakeTo.REMOTE -> Destination.REMOTE
            AppModel.WakeTo.MUSIC -> Destination.MUSIC
        }
        current = destination
        stacks.getValue(destination).clear()
        model.wakeTo.value = null
    }
    BackHandler(enabled = resting, onBack = wake)
    // In the evening the resting screen turns the brightness down; waking gives the tablet's own back.
    val evening = palette.dark
    val window = activity?.window
    DisposableEffect(resting, evening, wall.dimAtNight, window) {
        if (window != null) {
            window.attributes = window.attributes.apply {
                screenBrightness = if (resting && evening && wall.dimAtNight) 0.05f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
    }

    Box(
        Modifier.fillMaxSize().background(palette.ground).pointerInput(Unit) {
            // Every touch, seen before anything handles it, restarts the wait.
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    lastTouch = SystemClock.uptimeMillis()
                }
            }
        },
    ) {
        // No margin at the bottom for the pages that scroll (Watch, a title's page…): their lists run to the screen's
        // edge and keep their own room under the last row. Home and Remote, which don't scroll, keep the margin.
        val scrolls = top != null || current == Destination.WATCH
        Row(Modifier.fillMaxSize().padding(start = EdgeRoom, top = EdgeRoom, end = EdgeRoom), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Rail(current, select, back = if (stack.isEmpty()) null else back, settings = { open(Route.Settings) }, playing = playing, musicPlaying = musicPlaying, modifier = Modifier.padding(bottom = EdgeRoom))
            Box(Modifier.weight(1f).fillMaxHeight().padding(bottom = if (scrolls) 0.dp else EdgeRoom)) {
                when (val route = top) {
                    is Route.Title -> key(route) { TitleScreen(model, route.card, open, back) }
                    is Route.Catalog -> key(route) { CatalogScreen(model, route.row, open, back) }
                    is Route.Person -> key(route) { PersonScreen(model, route, open, back) }
                    Route.Addons -> AddonsScreen(model, back)
                    Route.Settings -> SettingsScreen(model, open, back)
                    null -> when (current) {
                        Destination.HOME -> HomeScreen(model, open, ::resume, goToWatch = { select(Destination.WATCH) }, goToRemote = goToTv, goToMusic = { select(Destination.MUSIC) })
                        Destination.WATCH -> WatchScreen(model, watch, open, ::resume)
                        Destination.REMOTE -> RemoteScreen(model, openTitle, open, ::resume)
                        Destination.MUSIC -> MusicScreen(model, open)
                    }
                }
                RatingPromptCard(model, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
                // What just happened ("The Matrix added to the Library"), for a moment at the top.
                SnackbarHost(notices, Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp)) { data ->
                    Snackbar(
                        data, shape = RoundedCornerShape(26.dp), containerColor = palette.darkCard,
                        contentColor = palette.onDarkCard, dismissActionContentColor = palette.onDarkCardMuted,
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = popup,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            // Off towards the sidebar, where it carries on.
            exit = fadeOut() + scaleOut(targetScale = 0.2f, transformOrigin = TransformOrigin(0f, 0.35f)),
        ) {
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(interactionSource = null, indication = null) { tucked = true },
                contentAlignment = Alignment.Center,
            ) {
                SendingPopup(sending, tvName, tuck = { tucked = true }, cancel = { model.playback.dismiss() })
            }
        }
        AnimatedVisibility(visible = resting, enter = fadeIn(), exit = fadeOut()) {
            RestingScreen(model, wake)
        }
    }
}


private val POPUP_PHASES = setOf(Playback.Phase.SENDING, Playback.Phase.FOLLOWING, Playback.Phase.FAILED)

/** What's being sent to the TV, big, in the middle of the screen. */
@Composable
private fun SendingPopup(state: Playback.State, tvName: String?, tuck: () -> Unit, cancel: () -> Unit, modifier: Modifier = Modifier) {
    val failed = state.phase == Playback.Phase.FAILED
    Surface(
        shape = RoundedCornerShape(34.dp),
        color = palette.card,
        modifier = modifier.padding(24.dp).widthIn(max = 520.dp).fillMaxWidth()
            // Taps on the card stay on the card (the dark backdrop tucks it away).
            .clickable(interactionSource = null, indication = null) {},
    ) {
        Column {
            Artwork(state.artwork, Modifier.padding(12.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(24.dp)), state.title)
            Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(state.title, fontFamily = Outfit, fontWeight = FontWeight.Medium, fontSize = 30.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (state.subtitle.isNotEmpty()) {
                        Text(state.subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Tv, contentDescription = null, modifier = Modifier.size(18.dp), tint = palette.actionText)
                    Text(
                        if (failed) "Couldn't play on ${tvName ?: "the TV"}" else "Playing on ${tvName ?: "the TV"}",
                        style = MaterialTheme.typography.labelLarge, color = palette.actionText,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (failed) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = palette.actionText)
                    } else {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp, color = palette.action, trackColor = palette.track)
                    }
                    AnimatedContent(targetState = state.step, label = "step") { step ->
                        Text(step, style = MaterialTheme.typography.titleMedium)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                    if (failed) {
                        PillButton("Close", cancel, tone = Tone.ACTION)
                    } else {
                        PillButton("Cancel", cancel, tone = Tone.CLEAR)
                        PillButton("Hide", tuck)
                    }
                }
            }
        }
    }
}

/**
 * The rail: the logo, Home, Watch, Remote and Music (the open one filled walnut; a terracotta dot on Remote while the
 * TV plays, on Music while Spotify does), Back on a page opened from one, and Settings at the bottom.
 */
@Composable
private fun Rail(current: Destination, select: (Destination) -> Unit, back: (() -> Unit)?, settings: () -> Unit, playing: Boolean, musicPlaying: Boolean, modifier: Modifier = Modifier) {
    val p = palette
    Column(
        modifier.width(76.dp).fillMaxHeight().clip(RoundedCornerShape(38.dp)).background(p.card).padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.padding(bottom = 14.dp).size(48.dp).clip(CircleShape).background(p.walnut).semantics { contentDescription = "Couchwire" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Weekend, contentDescription = null, tint = if (p.dark) p.card else p.card, modifier = Modifier.size(26.dp))
        }
        Destination.entries.forEach { destination ->
            val on = current == destination
            Box {
                RoundIconButton(
                    destination.icon, destination.label, { select(destination) },
                    tone = if (on) Tone.SOLID else Tone.CLEAR,
                    modifier = Modifier.semantics { selected = on; role = Role.Tab },
                )
                if ((destination == Destination.REMOTE && playing) || (destination == Destination.MUSIC && musicPlaying)) {
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(12.dp).clip(CircleShape).background(p.card).padding(2.dp).clip(CircleShape).background(p.action))
                }
            }
        }
        AnimatedVisibility(back != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            RoundIconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", { back?.invoke() }, tone = Tone.INSET, modifier = Modifier.padding(top = 10.dp))
        }
        Spacer(Modifier.weight(1f))
        RoundIconButton(Icons.Outlined.Tune, "Settings", settings, tone = Tone.CLEAR, iconTint = p.muted)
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
