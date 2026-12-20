package io.couchwire.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.couchwire.app.model.AppModel
import io.couchwire.core.model.TvInput
import io.couchwire.core.tv.TvConnection
import io.couchwire.core.tv.TvConnection.Status
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** LG's own app for the aerial and cable channels. */
const val LIVE_TV_APP = "com.webos.app.livetv"

/**
 * The TV without its remote, shared by Home's TV card and the Remote page: whether it's on, its inputs, and the
 * buttons' actions (power, open an app or input, volume). One button works at a time.
 */
class TvControls internal constructor(
    private val model: AppModel,
    private val scope: CoroutineScope,
    private val haptic: () -> Unit,
    private val statusState: State<Status>,
    private val powerState: State<TvConnection.Power>,
    private val nameState: State<String?>,
) {
    val status get() = statusState.value
    val power get() = powerState.value
    val name get() = nameState.value
    var inputs by mutableStateOf<List<TvInput>>(emptyList())
        internal set
    /** The button working now: "power", an app's id or an input's. */
    var busy by mutableStateOf<String?>(null)
        private set
    /** Why the last button didn't work. */
    var problem by mutableStateOf<String?>(null)
        private set

    val reachable get() = (status == Status.CONNECTED || status == Status.WAITING_FOR_APP) && power != TvConnection.Power.STANDBY
    val title get() = name ?: "LG TV"

    /** "Off, ready to wake", "On · Couchwire". */
    val statusLine: String
        get() = if (power == TvConnection.Power.STANDBY) "Off, ready to wake" else when (status) {
            Status.CONNECTED -> "On · Couchwire"
            Status.WAITING_FOR_APP -> "On"
            Status.NEEDS_PAIRING -> "Allow this tablet on the TV, with its remote"
            Status.OFF -> "Off, ready to wake"
            Status.CONNECTING -> "Connecting…"
            Status.UNKNOWN -> "Looking for it…"
        }

    private fun run(key: String, action: suspend (TvConnection) -> Unit) {
        if (busy != null) return
        haptic()
        busy = key
        scope.launch {
            problem = runCatching { action(model.tv) }.exceptionOrNull()?.message
            busy = null
        }
    }

    fun togglePower() = if (reachable) run("power") { it.turnOff() } else run("power") { it.turnOn() }

    /** Opens an app or an input, turning the TV on first. */
    fun open(target: String) = run(target) {
        if (!it.isOn) it.turnOn()
        it.launch(target)
    }

    fun volume(change: TvConnection.Volume) {
        haptic()
        scope.launch { runCatching { model.tv.volume(change) } }
    }
}

@Composable
fun rememberTvControls(model: AppModel): TvControls {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val status = model.tv.status.collectAsState()
    val power = model.tv.power.collectAsState()
    val name = model.tvName.collectAsState()
    val controls = remember(model, status, power, name) {
        TvControls(model, scope, { haptics.performHapticFeedback(HapticFeedbackType.ContextClick) }, status, power, name)
    }
    val reachable = controls.reachable
    LaunchedEffect(reachable) {
        if (reachable) runCatching { model.tv.inputs() }.onSuccess { controls.inputs = it }
    }
    return controls
}

/** The TV's name and state, and the light Turn on / Turn off pill, on the dark card. */
@Composable
fun TvHeader(tv: TvControls, nameSize: Int = 24) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(tv.title, fontFamily = Outfit, fontSize = nameSize.sp, color = palette.onDarkCard, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tv.statusLine, fontSize = 15.sp, color = palette.onDarkCardMuted, maxLines = 2)
        }
        PillButton(
            if (tv.reachable) "Turn off" else "Turn on", onClick = tv::togglePower, tone = Tone.LIGHT_ON_DARK,
            icon = Icons.Outlined.PowerSettingsNew, busy = tv.busy == "power", enabled = tv.busy == null,
        )
    }
}

/** Quieter, mute, louder: three wide round buttons on the dark card. */
@Composable
fun TvVolumeRow(tv: TvControls) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        RoundIconButton(Icons.Outlined.Remove, "Quieter", { tv.volume(TvConnection.Volume.DOWN) }, Modifier.weight(1f), tone = Tone.ON_DARK, size = 60.dp, width = Dp.Unspecified)
        RoundIconButton(Icons.AutoMirrored.Outlined.VolumeOff, "Mute", { tv.volume(TvConnection.Volume.MUTE) }, Modifier.weight(1f), tone = Tone.ON_DARK, size = 60.dp, width = Dp.Unspecified)
        RoundIconButton(Icons.Outlined.Add, "Louder", { tv.volume(TvConnection.Volume.UP) }, Modifier.weight(1f), tone = Tone.ON_DARK, size = 60.dp, width = Dp.Unspecified)
    }
}

/** What the TV can show: Couchwire, Live TV and its inputs, [columns] to a row; the one showing now is light. */
@Composable
fun TvSources(tv: TvControls, columns: Int, limit: Int = Int.MAX_VALUE) {
    val sources = buildList {
        add(TvConnection.APP_ID to "Couchwire")
        add(LIVE_TV_APP to "Live TV")
        tv.inputs.forEach { add(it.id to it.name) }
    }.take(limit)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in sources.chunked(columns)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((id, label) in row) {
                    val showing = id == TvConnection.APP_ID && tv.status == Status.CONNECTED
                    PillButton(
                        label, onClick = { tv.open(id) }, modifier = Modifier.weight(1f),
                        tone = if (showing) Tone.LIGHT_ON_DARK else Tone.ON_DARK, height = 52.dp,
                        busy = tv.busy == id, enabled = tv.busy == null, bold = showing,
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
