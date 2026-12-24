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
            Log.d(TAG, "Received media command: $command")
            executeFallbackChain(command)
        }
    }

    companion object {
        private const val TAG = "MediaListenerService"
        @Volatile
        var isConnected = false
        private val NAV_PACKAGES = setOf(
            "ru.yandex.yandexmaps",
            "ru.yandex.yandexnavi",
            "ru.dublgis.dgismobile",
            "ru.yandex.taxi",
            "com.google.android.apps.maps"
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
        isConnected = true
        DebugState.updateListenerStatus(true)
        Log.d(TAG, "Notification listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
        DebugState.updateListenerStatus(false)
        Log.d(TAG, "Notification listener disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        sbn?.let {
            if (NAV_PACKAGES.contains(it.packageName)) {
                parseNavigationNotification(it.notification, it.packageName)
            } else if (it.packageName == "ru.yandex.music" || it.packageName == "com.spotify.music") {
                val extras = it.notification.extras
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
                val artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

                if (title.isNotEmpty() || artist.isNotEmpty()) {
                    // Check if it's playing based on actions if possible, else assume playing if not null
                    val actions = it.notification.actions
                    var isPlaying = false
                    if (actions != null) {
                        for (action in actions) {
                            val actionTitle = action.title?.toString()?.lowercase() ?: ""
                            if (actionTitle.contains("pause") || actionTitle.contains("пауз")) {
                                isPlaying = true // If pause button is visible, it's playing
                                break
                            }
                        }
                    } else {
                        isPlaying = true
                    }

                    MediaMetadataRepository.mediaFlow.value = MediaData(title, artist, isPlaying)
                }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        sbn?.let {
            if (NAV_PACKAGES.contains(it.packageName)) {
                NavigationRepository.navFlow.value = null
            }
        }
    }

    private fun parseNavigationNotification(notification: Notification, packageName: String) {
        val extras = notification.extras
        val rawTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

        if (rawTitle.isNotEmpty() || rawText.isNotEmpty()) {
            var title = rawTitle.replace("Выезжайте с парковки в этом направлении:", "Выезд с парковки")
                .replace("Маршрут построен", "")
                .replace("Двигайтесь в сторону", "")
                .trim()

            var text = rawText.replace("Выезжайте с парковки в этом направлении:", "Выезд с парковки")
                .replace("Маршрут построен", "")
                .replace("Двигайтесь в сторону", "")
                .trim()

            val fullText = "$title $text".lowercase()
            val arrow = when {
                fullText.contains("разворот") || fullText.contains("разверн") || fullText.contains("u-turn") -> "<U> "
                fullText.contains("налево") || fullText.contains("левее") || fullText.contains("поверните лев") || fullText.contains("left") -> "<- "
                fullText.contains("направо") || fullText.contains("правее") || fullText.contains("поверните прав") || fullText.contains("right") -> "-> "
                else -> "^ "
            }

            var line1 = ""
            var line2 = ""

            if (title.isNotEmpty() && text.isNotEmpty()) {
                line1 = title.trim()
                line2 = text
            } else if (text.isEmpty() && title.isNotEmpty()) {
                val delimiters = listOf(":", ",", "ш.", "ул.")
                var splitIndex = -1
                for (delim in delimiters) {
                    splitIndex = title.indexOf(delim)
                    if (splitIndex != -1) {
                        if (delim == "ш." || delim == "ул.") {
                            // keep the delim in the second part
                            break
                        } else {
                            splitIndex += delim.length
                            break
                        }
                    }
                }

                if (splitIndex != -1 && splitIndex < title.length) {
                    val part1 = title.substring(0, splitIndex).trim(' ', ':', ',')
                    val part2 = title.substring(if (title.substring(splitIndex).startsWith(" ")) splitIndex + 1 else splitIndex).trim()

                    line1 = part1.trim()
                    line2 = part2
                } else {
                    // Try to split on words if it's too long
                    if (title.length > 20) {
                        val lastSpaceBefore20 = title.substring(0, 20).lastIndexOf(' ')
                        if (lastSpaceBefore20 != -1) {
                            line1 = title.substring(0, lastSpaceBefore20).trim()
                            line2 = title.substring(lastSpaceBefore20 + 1).trim()
                        } else {
                            line1 = title.take(18).trim()
                            line2 = title.drop(18).trim()
                        }
                    } else {
                        line1 = title.trim()
                        line2 = ""
                    }
                }
            } else {
                line1 = text.trim()
                line2 = title
            }

            // Clean up to avoid mid-word truncation where possible, limiting strings to roughly ~20
            fun limitClean(s: String): String {
                if (s.length <= 20) return s
                val sub = s.substring(0, 20)
                val lastSpace = sub.lastIndexOf(' ')
                if (lastSpace > 10) { // Don't truncate too short
                    return sub.substring(0, lastSpace)
                }
                return sub
            }

            line1 = limitClean(line1)
            line2 = limitClean(line2)

            NavigationRepository.navFlow.value = NavData(arrow, title, text, line1, line2)
            DebugState.updateNotification(title, text, packageName)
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
                            Log.d(TAG, "Executing secondary notification action: $title")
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
