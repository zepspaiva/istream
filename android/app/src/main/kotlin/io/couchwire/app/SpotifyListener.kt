package io.couchwire.app

import android.service.notification.NotificationListenerService

/**
 * Lets Couchwire see the tablet's media sessions (what the Spotify app plays, its controls and volume), which Android
 * only shares with apps the person allowed under Notification access. It reads no notifications itself.
 */
class SpotifyListener : NotificationListenerService()
