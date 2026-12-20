package io.couchwire.app.model

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import io.couchwire.app.MainActivity

/**
 * Turns the tablet's screen on and brings Couchwire's Home to the front, when the TV or Spotify starts playing.
 *
 * Android allows it only with the person's say-so, given once in its settings: "Turn screen on" (Android 14 and
 * later) to light the screen, and "Display over other apps" to come to the front while the screen was off or another
 * app showed.
 */
class ScreenWaker(context: Context) {
    private val context = context.applicationContext
    private val power = context.getSystemService(PowerManager::class.java)

    val screenOn: Boolean get() = power?.isInteractive ?: true

    /** Android's "Display over other apps" switch for Couchwire. */
    val canComeToFront: Boolean get() = Settings.canDrawOverlays(context)

    /** Android 14 and later keep apps from lighting the screen unless allowed. */
    val needsScreenAccess: Boolean get() = Build.VERSION.SDK_INT >= 34

    fun wake() {
        Log.i(TAG, "waking the screen (come to front allowed: $canComeToFront)")
        // Lights the screen for a few seconds; the activity, asking to turn the screen on, keeps it lit.
        runCatching {
            @Suppress("DEPRECATION")
            power?.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "Couchwire:playback",
            )?.acquire(5_000)
        }.onFailure { Log.w(TAG, "screen not woken: ${it.message}") }
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EXTRA_WAKE, true),
            )
        }.onFailure { Log.w(TAG, "not brought to the front: ${it.message}") }
    }

    // The list of apps, not Couchwire's own page: on some tablets (a Lenovo Tab, for one) the Settings app crashes
    // opening the page for one app straight away.
    fun openScreenAccessSettings() = openSettings("android.settings.TURN_SCREEN_ON_SETTINGS", forApp = false)

    fun openFrontAccessSettings() = openSettings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)

    private fun openSettings(action: String, forApp: Boolean = true) {
        val app = if (forApp) Intent(action, android.net.Uri.parse("package:${context.packageName}")) else Intent(action)
        runCatching { context.startActivity(app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .recoverCatching { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.w(TAG, "settings page $action not found") }
    }
}
