package io.couchwire.app.model

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import io.couchwire.app.SpotifyListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The Spotify app on this tablet, for Home's Music card and the Music tab: what it plays (with the album art), play/pause/skip and the volume,
 * through Android's media sessions. Wherever Spotify plays (the tablet or a Spotify Connect speaker), its session is
 * here. Needs Notification access for Couchwire, given once in Android's settings.
 */
class MusicModel(context: Context) {
    private val context = context.applicationContext
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(context, SpotifyListener::class.java)
    private val main = Handler(Looper.getMainLooper())

    data class NowPlaying(
        val title: String?,
        val artist: String?,
        val album: String?,
        val art: Bitmap?,
        val artUri: String?,
        val playing: Boolean,
        val volume: Int,
        val maxVolume: Int,
        /** On a Spotify Connect speaker (true) or the tablet itself. */
        val remote: Boolean,
        /** The song's length in ms (0: unknown), and where it was at [positionAt] (SystemClock.elapsedRealtime). */
        val duration: Long = 0,
        val position: Long = 0,
        val positionAt: Long = 0,
        val speed: Float = 1f,
    ) {
        /** Where the song is now, in ms. */
        fun positionNow(): Long {
            if (!playing || positionAt == 0L) return position
            val moved = ((android.os.SystemClock.elapsedRealtime() - positionAt) * speed).toLong()
            return (position + moved).let { if (duration > 0) it.coerceAtMost(duration) else it }
        }
    }

    sealed interface State {
        /** Spotify isn't installed on this tablet. */
        data object NoSpotify : State
        /** Couchwire needs Notification access to see Spotify. */
        data object NeedsAccess : State
        /** Spotify isn't playing anything (or hasn't been opened since the tablet started). */
        data object Idle : State
        data class Playing(val now: NowPlaying) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var watching = false

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) = publish()
        override fun onSessionDestroyed() {
            controller = null
            publish()
        }
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }

    val hasSpotify: Boolean get() = context.packageManager.getLaunchIntentForPackage(SPOTIFY) != null

    private fun hasAccess() = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    /**
     * Starts following Spotify, for good: the Music tab, Home's card, the resting screen and waking the screen when
     * music starts all read it. Call again after the person comes back from settings.
     */
    fun start() {
        when {
            !hasSpotify -> { _state.value = State.NoSpotify; return }
            !hasAccess() -> { _state.value = State.NeedsAccess; return }
        }
        if (!watching) {
            runCatching {
                sessions.addOnActiveSessionsChangedListener(sessionsChanged, listener, main)
                watching = true
            }.onFailure { Log.w(TAG, "media sessions: ${it.message}") }
        }
        pick(runCatching { sessions.getActiveSessions(listener) }.getOrDefault(emptyList()))
    }

    fun stop() {
        if (watching) runCatching { sessions.removeOnActiveSessionsChangedListener(sessionsChanged) }
        watching = false
        controller?.unregisterCallback(callback)
        controller = null
    }

    private fun pick(list: List<MediaController>) {
        val spotify = list.firstOrNull { it.packageName == SPOTIFY }
        if (spotify?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = spotify
            spotify?.registerCallback(callback, main)
        }
        publish()
    }

    private fun publish() {
        val c = controller
        val metadata = c?.metadata
        if (c == null || metadata == null) {
            _state.value = if (hasAccess()) State.Idle else State.NeedsAccess
            return
        }
        val info = c.playbackInfo
        _state.value = State.Playing(
            NowPlaying(
                title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE),
                artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST),
                album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM),
                art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART),
                artUri = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI) ?: metadata.getString(MediaMetadata.METADATA_KEY_ART_URI),
                playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
                volume = info?.currentVolume ?: 0,
                maxVolume = info?.maxVolume ?: 0,
                remote = info?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE,
                duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
                position = c.playbackState?.position?.coerceAtLeast(0) ?: 0,
                positionAt = c.playbackState?.lastPositionUpdateTime ?: 0,
                speed = c.playbackState?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            ),
        )
    }

    fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }

    fun next() = controller?.transportControls?.skipToNext()
    fun seekTo(ms: Long) = controller?.transportControls?.seekTo(ms.coerceAtLeast(0))
    fun previous() = controller?.transportControls?.skipToPrevious()

    /** Spotify's volume, on whichever speaker it plays (0..maxVolume). */
    fun setVolume(value: Int) {
        controller?.setVolumeTo(value, 0)
    }

    /** Opens the Spotify app: to pick the speaker, start a Jam, choose what to play. */
    fun openSpotify() {
        val intent = context.packageManager.getLaunchIntentForPackage(SPOTIFY) ?: return
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Android's Notification access page, where the person lets Couchwire see Spotify. */
    fun openAccessSettings() {
        val intent = if (android.os.Build.VERSION.SDK_INT >= 30) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener.flattenToString())
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    companion object {
        const val SPOTIFY = "com.spotify.music"
    }
}
