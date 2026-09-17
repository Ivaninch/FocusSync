cat << 'INNER_EOF' > app/src/main/java/com/example/focussync/MediaListenerService.kt
package com.example.focussync

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.KeyEvent

class MediaListenerService : NotificationListenerService() {

    private val commandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val command = intent?.getStringExtra("COMMAND") ?: return
            Log.d(TAG, "Received media command: \$command")
            executeFallbackChain(command)
        }
    }

    companion object {
        private const val TAG = "MediaListenerService"
        private val NAV_PACKAGES = setOf(
            "ru.yandex.yandexmaps",
            "ru.yandex.yandexnavi",
            "ru.dublgis.dgismobile",
            "ru.yandex.taxi"
        )
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter("com.example.focussync.ACTION_MEDIA_COMMAND")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(commandReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(commandReceiver, filter)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(commandReceiver)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.d(TAG, "Notification listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.d(TAG, "Notification listener disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        sbn?.let {
            if (NAV_PACKAGES.contains(it.packageName)) {
                parseNavigationNotification(it.notification)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        sbn?.let {
            if (NAV_PACKAGES.contains(it.packageName)) {
                NavigationStateManager.updateNavState(null)
            }
        }
    }

    private fun parseNavigationNotification(notification: Notification) {
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

        val fullText = "\$title \$text".lowercase()
        val containsDistanceUnit = listOf("км", "м", "m", "km").any { fullText.contains(it) }

        if (title.isNotEmpty() || text.isNotEmpty()) {
            if (containsDistanceUnit || title.isNotEmpty() || text.isNotEmpty()) {
                val distanceText = if (listOf("км", "м", "m", "km").any { title.lowercase().contains(it) }) {
                    "-> \$title"
                } else {
                    title
                }

                val truncatedText = if (text.length > 20) text.substring(0, 20) else text

                val navState = NavState(
                    distanceText = distanceText,
                    maneuverType = "Вперед",
                    streetOrAlert = truncatedText,
                    distanceMeters = 0
                )
                DebugState.updateNotification(title, text)
                NavigationStateManager.updateNavState(navState)
            }
        }
    }

    private fun executeFallbackChain(command: String) {
        // 2. Secondary Fallback: Notification Action
        try {
            val activeNotifs = activeNotifications
            if (activeNotifs != null) {
                val mediaNotifs = activeNotifs.filter {
                    it.packageName.contains("music", ignoreCase = true) ||
                    it.packageName.contains("yandex", ignoreCase = true) ||
                    it.packageName.contains("spotify", ignoreCase = true)
                }

                for (sbn in mediaNotifs) {
                    val actions = sbn.notification.actions ?: continue
                    for (action in actions) {
                        val title = action.title?.toString()?.lowercase() ?: ""

                        val isMatch = when (command) {
                            "NEXT" -> title.contains("next") || title.contains("след")
                            "PREV" -> title.contains("prev") || title.contains("пред")
                            "PLAY_PAUSE" -> title.contains("play") || title.contains("pause") || title.contains("пауз") || title.contains("игр")
                            else -> false
                        }

                        if (isMatch && action.actionIntent != null) {
                            Log.d(TAG, "Executing secondary notification action: \$title")
                            action.actionIntent.send()
                            return
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error executing secondary fallback", e)
        }

        // 3. Tertiary Fallback: MediaSessionManager
        try {
            val mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val componentName = ComponentName(this, MediaListenerService::class.java)
            val controllers = mediaSessionManager.getActiveSessions(componentName)
            val musicController = controllers.firstOrNull {
                it.packageName.contains("music", ignoreCase = true) ||
                it.packageName.contains("yandex", ignoreCase = true)
            }

            if (musicController != null) {
                Log.d(TAG, "Executing tertiary MediaSession fallback")
                when (command) {
                    "NEXT" -> musicController.transportControls.skipToNext()
                    "PREV" -> musicController.transportControls.skipToPrevious()
                    "PLAY_PAUSE" -> {
                        if (musicController.playbackState?.state == PlaybackState.STATE_PLAYING) {
                            musicController.transportControls.pause()
                        } else {
                            musicController.transportControls.play()
                        }
                    }
                }
                return
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error executing tertiary fallback", e)
        }

        // 4. Quaternary Fallback: AudioManager KeyEvents
        try {
            Log.d(TAG, "Executing quaternary AudioManager fallback")
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val keyCode = when (command) {
                "NEXT" -> KeyEvent.KEYCODE_MEDIA_NEXT
                "PREV" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                "PLAY_PAUSE" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                else -> return
            }
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        } catch (e: Exception) {
            Log.e(TAG, "Error executing quaternary fallback", e)
        }
    }
}
INNER_EOF
