package io.couchwire.app.model

import io.couchwire.core.model.MediaType
import io.couchwire.core.model.StreamOption
import io.couchwire.core.tv.TvConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Sending something to the TV and following it there: finding the best stream, waking the TV, opening Couchwire on
 * it, loading the stream, playing. Shown as the bar above the tabs until the TV's own reports take over. Mirrors
 * ios/Couchwire/Model/Playback.swift.
 */
class Playback(private val scope: CoroutineScope, private val content: ContentService, private val tv: TvConnection) {
    enum class Phase { IDLE, SENDING, FOLLOWING, PLAYING, FAILED }

    data class State(
        val phase: Phase = Phase.IDLE,
        val title: String = "",
        val subtitle: String = "",
        val step: String = "",
        val artwork: String? = null,
    ) {
        val isVisible get() = phase != Phase.IDLE
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    /** Fires once when a video starts on the TV, and once when sending fails (for haptics). */
    var onPlaying: () -> Unit = {}
    var onFailed: () -> Unit = {}
    private var task: Job? = null

    /** Plays a movie, or an episode by its video id, on the TV. */
    fun play(
        type: MediaType,
        videoId: String,
        title: String,
        subtitle: String = "",
        artwork: String? = null,
        stream: StreamOption? = null,
    ) {
        task?.cancel()
        _state.value = State(Phase.SENDING, title, subtitle, "Finding the best stream", artwork)
        task = scope.launch {
            try {
                // The stream and the TV at the same time: the TV takes a few seconds to wake.
                val prepared = async { content.playParams(type, videoId, stream) }
                val opened = async { openTv() }
                val params = prepared.await()
                if (_state.value.subtitle.isEmpty() && params.label.isNotEmpty()) {
                    _state.update { it.copy(subtitle = params.label) }
                }
                opened.await()
                // Another source for what's on now: carry on from the same place.
                val now = tv.nowPlaying
                val sendParams = if (stream != null && now?.ref?.videoId == videoId && now.position > 5) {
                    JsonObject(params.params + ("start" to JsonPrimitive(now.position)))
                } else params.params
                tv.play(sendParams)
                _state.update { it.copy(phase = Phase.FOLLOWING, step = "Loading the stream") }
                follow((params.params["url"] as? JsonPrimitive)?.content)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(phase = Phase.FAILED, step = e.message ?: "Something went wrong") }
                onFailed()
            }
        }
    }

    private suspend fun openTv() {
        if (tv.isConnected) return
        _state.update { it.copy(step = if (tv.isOn) "Opening Couchwire on the TV" else "Waking the TV") }
        val watcher = scope.launch {
            while (true) {
                delay(300)
                if (_state.value.phase != Phase.SENDING) continue
                when {
                    tv.status.value == TvConnection.Status.NEEDS_PAIRING ->
                        _state.update { it.copy(step = "Allow this tablet on the TV") }
                    tv.isOn -> _state.update { it.copy(step = "Opening Couchwire on the TV") }
                }
            }
        }
        try {
            tv.openTvApp()
        } finally {
            watcher.cancel()
        }
    }

    /** The TV's own reports, until this video plays. */
    private suspend fun follow(url: String?) {
        val deadline = System.currentTimeMillis() + 90_000
        while (System.currentTimeMillis() < deadline) {
            delay(500)
            val now = tv.state.value ?: continue
            if (url != null && now.url != url) continue
            if (now.isPlaying) {
                playing()
                return
            }
        }
        _state.update { it.copy(phase = Phase.PLAYING, step = "Sent to the TV") }
    }

    private fun playing() {
        _state.update { it.copy(phase = Phase.PLAYING, step = "On the TV") }
        onPlaying()
        // The TV's own Now Playing bar takes over in a moment.
        scope.launch {
            delay(2_000)
            if (_state.value.phase == Phase.PLAYING && tv.nowPlaying != null) _state.value = State()
        }
    }

    fun dismiss() {
        task?.cancel()
        _state.value = State()
    }
}
