package io.couchwire.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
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
import io.couchwire.app.ui.rememberNow
import androidx.compose.runtime.remember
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
        // The whole screen: no status bar (a swipe down from the top shows it for a moment).
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
        // Awake while plugged in, when that's on, and while the TV or Spotify plays, when that's on.
        charging.value = isCharging()
        // System broadcasts reach a receiver that isn't exported.
        ContextCompat.registerReceiver(this, power, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        lifecycleScope.launch {
            combine(model.awakeWhileCharging, charging, model.playingAnything, model.wall.state) { on, plugged, playing, wall ->
                (on && plugged) || (playing && wall.awakeWhilePlaying)
            }.collect { awake ->
                if (awake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        setContent {
            // Day or evening colours: the Appearance setting, sunset and sunrise from the weather, or 20:00 and 07:00.
            val wall by model.wall.state.collectAsState()
            val weather by model.wall.weather.collectAsState()
            val now = rememberNow()
            val evening = remember(wall.appearance, weather, now.hour, now.minute) { model.wall.isEvening(now) }
            CouchwireTheme(evening = evening) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Root(model)
                }
            }
        }
    }

    private val charging = MutableStateFlow(false)
    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            charging.value = intent.action == Intent.ACTION_POWER_CONNECTED
        }
    }

    private fun isCharging(): Boolean {
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        return battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    override fun onDestroy() {
        unregisterReceiver(power)
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Dialogs and the PIN screen can bring the status bar back: hide it again.
        if (hasFocus) WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.statusBars())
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

    /** A tap on the notification opens Remote, with what's playing. */
    private fun openFrom(intent: Intent?) {
        // Back from signing in to Spotify.
        intent?.data?.takeIf { it.scheme == "couchwire-spotify" }?.let {
            model.spotify.finish(it)
            intent.data = null
        }
        // Something started playing while the screen was off: light it (the model already says where to go).
        if (intent?.getBooleanExtra(EXTRA_WAKE, false) == true) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) setTurnScreenOn(true)
            else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            if (model.wakeTo.value == null) model.wakeTo.value = AppModel.WakeTo.HOME
            intent.removeExtra(EXTRA_WAKE)
        }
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
        // Turning the screen on is only for the wake that brought it here.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) setTurnScreenOn(false)
        else @Suppress("DEPRECATION") window.clearFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        model.wentToBackground()
    }

    companion object {
        const val EXTRA_NOW_PLAYING = "nowPlaying"
        const val EXTRA_WAKE = "wake"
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
