package io.couchwire.app

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import io.couchwire.app.playback.TvPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Runs while the TV plays something: the media notification and lock-screen controls, and it keeps the app (and so
 * the TV connection) alive in the background. Stops itself a minute after the TV stops playing.
 */
@UnstableApi
class TvPlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var idleWatch: Job? = null

    override fun onCreate() {
        super.onCreate()
        val model = (application as CouchwireApplication).model
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_NOW_PLAYING, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, TvPlayer(model)).setSessionActivity(open).build().also { addSession(it) }
        idleWatch = model.scope.launch {
            while (true) {
                delay(60_000)
                if (model.tv.nowPlaying == null && !model.isInFront) {
                    stopSelf()
                    return@launch
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (session?.player?.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        idleWatch?.cancel()
        (application as CouchwireApplication).model.playbackServiceStopped()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
