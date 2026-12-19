package io.couchwire.app.model

import android.content.Context
import android.util.Log
import io.couchwire.app.data.Settings
import io.couchwire.core.tv.TvConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

const val TAG = "Couchwire"

/**
 * The app's state: the TV, and (next milestone) the person's add-ons and library. Decides which screen shows: finding
 * the TV, or the app. Mirrors ios/Couchwire/Model/AppModel.swift.
 */
class AppModel(context: Context) {
    enum class Phase { LOADING, FIND_TV, READY }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = Settings(context.applicationContext)
    val tv = TvConnection(scope, log = { Log.i(TAG, it) })

    private val _phase = MutableStateFlow(Phase.LOADING)
    val phase: StateFlow<Phase> = _phase.asStateFlow()
    private val _tvName = MutableStateFlow<String?>(null)
    val tvName: StateFlow<String?> = _tvName.asStateFlow()

    private var inFront = false
    private var backgroundStop: Job? = null

    init {
        scope.launch {
            val saved = settings.tv()
            tv.ip = saved.ip
            tv.clientKey = saved.clientKey
            tv.macs = saved.macs
            _tvName.value = saved.name
            refreshPhase()
            if (inFront) becameActive()
        }
    }

    private fun refreshPhase() {
        _phase.value = if (tv.ip == null) Phase.FIND_TV else Phase.READY
    }

    // MARK: The TV

    /** The TV to use from now on (its address; the pairing comes when the device first connects). */
    fun useTv(ip: String, name: String?) {
        scope.launch {
            if (ip != tv.ip) {
                tv.stop()
                tv.clientKey = null
                tv.macs = emptyList()
            }
            tv.ip = ip
            _tvName.value = name
            settings.useTv(ip, name)
            refreshPhase()
            becameActive()
        }
    }

    fun forgetTv() {
        scope.launch {
            tv.stop()
            tv.ip = null
            tv.clientKey = null
            tv.macs = emptyList()
            _tvName.value = null
            settings.forgetTv()
            refreshPhase()
        }
    }

    /** The app came to the front: talk to the TV. */
    fun becameActive() {
        inFront = true
        backgroundStop?.cancel()
        if (phase.value != Phase.READY) return
        tv.onNewKey = { key -> scope.launch { settings.saveClientKey(key) } }
        tv.onMacs = { macs -> scope.launch { settings.saveMacs(macs) } }
        tv.start()
    }

    /** The TV's reports keep coming for a little while in the background (a foreground service comes with playback). */
    fun wentToBackground() {
        inFront = false
        backgroundStop?.cancel()
        backgroundStop = scope.launch {
            delay(25_000)
            if (!inFront) tv.stop()
        }
    }
}
