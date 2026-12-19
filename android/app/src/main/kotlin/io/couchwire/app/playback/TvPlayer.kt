package io.couchwire.app.playback

import android.os.Looper
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.couchwire.app.model.AppModel
import io.couchwire.core.tv.PlayerState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * What the TV is playing, as an Android media player: no sound here, but it gives the notification, the lock screen,
 * and headphone and watch buttons something to show and control. Every command goes to the TV app.
 */
@UnstableApi
class TvPlayer(private val model: AppModel) : SimpleBasePlayer(Looper.getMainLooper()) {
    private val commands = Player.Commands.Builder().addAll(
        COMMAND_PLAY_PAUSE, COMMAND_STOP, COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, COMMAND_SEEK_BACK, COMMAND_SEEK_FORWARD,
        COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_METADATA, COMMAND_GET_TIMELINE,
    ).build()

    // Declared after everything getState() reads: the app's scope runs this at once, inside the constructor.
    private val watcher: Job = model.scope.launch {
        combine(model.tv.state, model.tv.status) { _, _ -> }.collect { invalidateState() }
    }

    override fun getState(): State {
        val builder = State.Builder()
            .setAvailableCommands(commands)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
        val now = model.tv.nowPlaying ?: return builder.setPlaybackState(STATE_IDLE).setPlaylist(emptyList()).build()
        val positionMs = (now.position * 1000).toLong()
        val starting = now.screen == "intro" || now.buffering == true
        return builder
            .setPlaylist(listOf(item(now)))
            .setCurrentMediaItemIndex(0)
            .setPlayWhenReady(now.screen != "paused", PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
            .setPlaybackState(if (starting) STATE_BUFFERING else STATE_READY)
            .setContentPositionMs(
                if (now.isPlaying && !starting) PositionSupplier.getExtrapolating(positionMs, 1f)
                else PositionSupplier.getConstant(positionMs),
            )
            .build()
    }

    private fun item(now: PlayerState): MediaItemData {
        val metadata = MediaMetadata.Builder()
            .setTitle(now.name)
            .setDisplayTitle(now.name)
            .setArtist(now.episodeLine ?: "On the TV")
            .setArtworkUri(now.artworkUrl?.toUri())
            .build()
        val id = now.ref?.videoId ?: now.url ?: "tv"
        return MediaItemData.Builder(id)
            .setMediaItem(MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).build())
            .setMediaMetadata(metadata)
            .setDurationUs(if (now.duration > 0) (now.duration * 1_000_000).toLong() else C.TIME_UNSET)
            .setIsSeekable(now.duration > 0)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        val now = model.tv.nowPlaying
        if (now != null && (now.screen == "paused") == playWhenReady) model.tv.togglePause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        if (positionMs >= 0) model.tv.seekTo(positionMs / 1000.0)
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        if (model.tv.nowPlaying != null) model.tv.stopVideo()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        watcher.cancel()
        return Futures.immediateVoidFuture()
    }
}
