package io.couchwire.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.couchwire.app.model.AppModel
import io.couchwire.app.ui.CouchwireTheme
import io.couchwire.app.ui.FindTvScreen
import io.couchwire.app.ui.MainScreen
import io.couchwire.app.ui.WelcomeScreen

class MainActivity : ComponentActivity() {
    private val model: AppModel get() = (application as CouchwireApplication).model

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openFrom(intent)
        // On top of the lock screen, when that's on: the tablet is the remote, the rest of it keeps its PIN.
        lifecycleScope.launch { model.overLockScreen.collect(::showOverLockScreen) }
        setContent {
            CouchwireTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Root(model)
                }
            }
        }
    }

    private fun showOverLockScreen(on: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(on)
        } else {
            @Suppress("DEPRECATION")
            if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** A tap on the notification opens Now Playing. */
    private fun openFrom(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_NOW_PLAYING, false) == true) {
            model.showNowPlaying.value = true
            intent.removeExtra(EXTRA_NOW_PLAYING)
        }
    }

    override fun onStart() {
        super.onStart()
        model.becameActive()
    }

    override fun onStop() {
        super.onStop()
        model.wentToBackground()
    }

    companion object {
        const val EXTRA_NOW_PLAYING = "nowPlaying"
    }
}

/** Setting up (an add-on, then the TV) until both are there; then the app. */
@Composable
private fun Root(model: AppModel) {
    val phase by model.phase.collectAsState()
    when (phase) {
        AppModel.Phase.LOADING -> Box(Modifier.fillMaxSize())
        AppModel.Phase.ADDONS -> WelcomeScreen(model)
        AppModel.Phase.FIND_TV -> FindTvScreen(model)
        AppModel.Phase.READY -> MainScreen(model)
    }
}
