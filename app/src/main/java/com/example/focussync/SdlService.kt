package com.example.focussync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.smartdevicelink.managers.SdlManager
import com.smartdevicelink.managers.SdlManagerListener
import com.smartdevicelink.managers.lifecycle.LifecycleConfigurationUpdate
import com.smartdevicelink.protocol.enums.FunctionID
import com.smartdevicelink.proxy.RPCNotification
import com.smartdevicelink.proxy.RPCResponse
import com.smartdevicelink.proxy.rpc.OnButtonPress
import com.smartdevicelink.proxy.rpc.AddCommand
import com.smartdevicelink.proxy.rpc.OnCommand
import com.smartdevicelink.proxy.rpc.OnHMIStatus
import com.smartdevicelink.proxy.rpc.Show
import com.smartdevicelink.proxy.rpc.SubscribeButton
import com.smartdevicelink.proxy.rpc.enums.AppHMIType
import com.smartdevicelink.proxy.rpc.enums.ButtonName
import com.smartdevicelink.proxy.rpc.enums.FileType
import com.smartdevicelink.proxy.rpc.enums.HMILevel
import com.smartdevicelink.proxy.rpc.enums.Language
import com.smartdevicelink.proxy.rpc.enums.TextAlignment
import com.smartdevicelink.proxy.rpc.SoftButton
import com.smartdevicelink.proxy.rpc.enums.SoftButtonType
import com.smartdevicelink.proxy.rpc.enums.SystemAction
import com.smartdevicelink.proxy.rpc.listeners.OnRPCNotificationListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.smartdevicelink.proxy.rpc.listeners.OnRPCResponseListener
import com.smartdevicelink.transport.BaseTransportConfig
import com.smartdevicelink.transport.MultiplexTransportConfig
import com.smartdevicelink.util.SystemInfo
import android.net.Uri
import com.smartdevicelink.managers.file.filetypes.SdlArtwork
import com.smartdevicelink.managers.file.MultipleFileCompletionListener
import android.service.notification.NotificationListenerService
import java.util.Vector
import android.os.Handler
import android.os.Looper
import com.smartdevicelink.proxy.rpc.Image
import com.smartdevicelink.proxy.rpc.enums.ImageType

enum class DisplayMode { MUSIC, NAVI, MIX }

class SdlService : Service() {
    private var sdlManager: SdlManager? = null

    private var mediaSessionManager: MediaSessionManager? = null
    private var activeMediaController: MediaController? = null
    private var currentHmiLevel: HMILevel = HMILevel.HMI_NONE

    private var currentTrackTitle: String = ""
    private var currentTrackArtist: String = ""
    private var isPlaying: Boolean = false

    private var currentDisplayMode: DisplayMode = DisplayMode.MUSIC

    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)

    private val activeSessionsChangedListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        updateActiveMediaController(controllers)
    }

    private val mediaControllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            super.onMetadataChanged(metadata)
            metadata?.let {
                val title = it.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
                val artist = it.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""

                if (title.isNotEmpty() || artist.isNotEmpty()) {
                    val newTitle = title.take(20)
                    if (currentTrackTitle != newTitle || currentTrackArtist != artist) {
                        currentTrackTitle = newTitle
                        currentTrackArtist = artist

                        DebugState.updatePlayer(if (currentTrackTitle.isEmpty()) "Ford Focus 3" else currentTrackTitle,
                                                if (currentTrackArtist.isEmpty()) "Sync 1.1 Online" else currentTrackArtist)

                        if (currentDisplayMode == DisplayMode.MUSIC || currentDisplayMode == DisplayMode.MIX) {
                            updateDisplay()
                        }
                    }
                }
            }
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            super.onPlaybackStateChanged(state)
            val wasPlaying = isPlaying
            isPlaying = state?.state == PlaybackState.STATE_PLAYING
            if (wasPlaying != isPlaying) {
                if (currentDisplayMode == DisplayMode.MUSIC || currentDisplayMode == DisplayMode.MIX) {
                    updateDisplay()
                }
            }
        }
    }

    companion object {
        private const val TAG = "SdlService"
        private const val FOREGROUND_SERVICE_ID = 111
        private const val NOTIFICATION_CHANNEL_ID = "sdl_notification_channel"

        private const val CMD_NEXT_ID = 1
        private const val CMD_PREV_ID = 2
        private const val CMD_PAUSE_ID = 3
        private const val CMD_PLAY_ID = 4
    }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Focus Sync Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setOngoing(true)
            .setContentTitle("Focus Sync")
            .setContentText("Connected to Ford SYNC / Waiting for connection")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(FOREGROUND_SERVICE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(FOREGROUND_SERVICE_ID, notification)
        }

        setupMediaSessionManager()

        serviceScope.launch {
            NavigationRepository.navFlow.collect { navData ->
                if (currentDisplayMode == DisplayMode.NAVI || currentDisplayMode == DisplayMode.MIX) {
                    updateDisplay()
                }
            }
        }

        serviceScope.launch {
            MediaMetadataRepository.mediaFlow.collect { mediaData ->
                if (mediaData != null && activeMediaController == null) {
                    val newTitle = mediaData.title.take(20)
                    if (currentTrackTitle != newTitle || currentTrackArtist != mediaData.artist || isPlaying != mediaData.isPlaying) {
                        currentTrackTitle = newTitle
                        currentTrackArtist = mediaData.artist
                        isPlaying = mediaData.isPlaying

                        DebugState.updatePlayer(if (currentTrackTitle.isEmpty()) "Ford Focus 3" else currentTrackTitle,
                                                if (currentTrackArtist.isEmpty()) "Sync 1.1 Online" else currentTrackArtist)

                        if (currentDisplayMode == DisplayMode.MUSIC || currentDisplayMode == DisplayMode.MIX) {
                            updateDisplay()
                        }
                    }
                }
            }
        }
    }

    private fun setupMediaSessionManager() {
        try {
            mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val componentName = ComponentName(this, MediaListenerService::class.java)
            mediaSessionManager?.addOnActiveSessionsChangedListener(activeSessionsChangedListener, componentName)

            // Get initial sessions
            val controllers = mediaSessionManager?.getActiveSessions(componentName)
            updateActiveMediaController(controllers)
        } catch (e: SecurityException) {
            Log.e(TAG, "Notification listener permission not granted", e)
        }
    }

    private fun updateActiveMediaController(controllers: List<MediaController>?) {
        activeMediaController?.unregisterCallback(mediaControllerCallback)

        if (!controllers.isNullOrEmpty()) {
            activeMediaController = controllers.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: controllers.first()

            activeMediaController?.registerCallback(mediaControllerCallback)

            // Trigger initial metadata
            mediaControllerCallback.onMetadataChanged(activeMediaController?.metadata)
        } else {
            activeMediaController = null
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!MediaListenerService.isConnected) {
            try {
                val componentName = ComponentName(this, MediaListenerService::class.java)
                NotificationListenerService.requestRebind(componentName)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        if (sdlManager == null) {
            val appType = Vector<AppHMIType>()
            appType.add(AppHMIType.MEDIA)

            val transport: BaseTransportConfig = MultiplexTransportConfig(this, "Focus Sync")

            val listener = object : SdlManagerListener {
                override fun onStart() {
                    Log.d(TAG, "SdlManager onStart")

                    // Subscribe to buttons

                    // Add listeners for button presses
                    sdlManager?.addOnRPCNotificationListener(FunctionID.ON_BUTTON_PRESS, object : OnRPCNotificationListener() {
                        override fun onNotified(notification: RPCNotification) {
                            val onButtonPress = notification as OnButtonPress
                            Log.d(TAG, "Button press received (short/long): ${onButtonPress.buttonPressMode}")
                            if (onButtonPress.buttonName == ButtonName.CUSTOM_BUTTON) {
                                handleCustomButton(onButtonPress.customButtonID)
                            }
                            // We process the actual track skipping in ON_BUTTON_EVENT (BUTTONUP) to prevent double-skipping.
                        }
                    })

                    // Register voice commands listener
                    sdlManager?.addOnRPCNotificationListener(FunctionID.ON_COMMAND, object : OnRPCNotificationListener() {
                        override fun onNotified(notification: RPCNotification) {
                            val onCommand = notification as OnCommand
                            Log.d(TAG, "Voice command received: ${onCommand.cmdID}")

                            when (onCommand.cmdID) {
                                CMD_NEXT_ID -> activeMediaController?.transportControls?.skipToNext()
                                CMD_PREV_ID -> activeMediaController?.transportControls?.skipToPrevious()
                                CMD_PAUSE_ID -> activeMediaController?.transportControls?.pause()
                                CMD_PLAY_ID -> activeMediaController?.transportControls?.play()
                            }
                        }
                    })

                    sdlManager?.addOnRPCNotificationListener(FunctionID.ON_HMI_STATUS, object : OnRPCNotificationListener() {
                        override fun onNotified(notification: RPCNotification) {
                            val hmiStatus = notification as? OnHMIStatus ?: return
                            val previousLevel = currentHmiLevel
                            currentHmiLevel = hmiStatus.hmiLevel
                            DebugState.updateHmiLevel(currentHmiLevel.name)

                            if (currentHmiLevel == HMILevel.HMI_FULL && previousLevel != HMILevel.HMI_FULL) {
                                uploadManeuverIcons()
                                updateDisplay()

                                // Subscribe to buttons when HMI_FULL
                                sdlManager?.sendRPC(SubscribeButton(ButtonName.SEEKRIGHT))
                                sdlManager?.sendRPC(SubscribeButton(ButtonName.SEEKLEFT))
                                sdlManager?.sendRPC(SubscribeButton(ButtonName.OK))
                                sdlManager?.sendRPC(SubscribeButton(ButtonName.CUSTOM_BUTTON))
                            }
                        }
                    })

                    // Add listener for button events (BUTTONUP)
                    sdlManager?.addOnRPCNotificationListener(FunctionID.ON_BUTTON_EVENT, object : OnRPCNotificationListener() {
                        override fun onNotified(notification: RPCNotification) {
                            val onButtonEvent = notification as com.smartdevicelink.proxy.rpc.OnButtonEvent
                            if (onButtonEvent.buttonEventMode == com.smartdevicelink.proxy.rpc.enums.ButtonEventMode.BUTTONUP) {
                                Log.d(TAG, "Button event (BUTTONUP): ${onButtonEvent.buttonName}")
                                if (onButtonEvent.buttonName == ButtonName.CUSTOM_BUTTON) {
                                    handleCustomButton(onButtonEvent.customButtonID)
                                } else {
                                    handleButtonPress(onButtonEvent.buttonName)
                                }
                            }
                        }
                    })

                    registerVoiceCommands()
                }

                override fun onDestroy() {
                    Log.d(TAG, "SdlManager onDestroy")
                    this@SdlService.stopSelf()
                }

                override fun onError(info: String, e: Exception) {
                    Log.e(TAG, "SdlManager onError: $info", e)
                }

                override fun managerShouldUpdateLifecycle(language: Language, hmiLanguage: Language): LifecycleConfigurationUpdate {
                    return LifecycleConfigurationUpdate()
                }

                override fun onSystemInfoReceived(systemInfo: SystemInfo): Boolean {
                    return true
                }
            }

            val builder = SdlManager.Builder(this, "Focus Sync", "Focus Sync", listener)
            builder.setAppTypes(appType)
            builder.setTransportType(transport)
            builder.setShortAppName("FocusSync")
            builder.setLanguage(Language.EN_US)

            val lockScreenConfig = com.smartdevicelink.managers.lockscreen.LockScreenConfig()
            lockScreenConfig.setDisplayMode(com.smartdevicelink.managers.lockscreen.LockScreenConfig.DISPLAY_MODE_NEVER)
            builder.setLockScreenConfig(lockScreenConfig)

            sdlManager = builder.build()
            sdlManager?.start()
        }

        return START_STICKY
    }

    private fun registerVoiceCommands() {
        val nextCmd = AddCommand().apply {
            cmdID = CMD_NEXT_ID
            vrCommands = listOf("Next", "Next track", "Дальше", "Следующий")
        }
        val prevCmd = AddCommand().apply {
            cmdID = CMD_PREV_ID
            vrCommands = listOf("Previous", "Previous track", "Назад", "Предыдущий")
        }
        val pauseCmd = AddCommand().apply {
            cmdID = CMD_PAUSE_ID
            vrCommands = listOf("Pause", "Stop", "Пауза", "Стоп")
        }
        val playCmd = AddCommand().apply {
            cmdID = CMD_PLAY_ID
            vrCommands = listOf("Play", "Resume", "Играть", "Старт")
        }

        sdlManager?.sendRPCs(listOf(nextCmd, prevCmd, pauseCmd, playCmd), null)
    }

    private fun uploadManeuverIcons() {
        val icons = ManeuverIconGenerator.generateIcons(this)
        val artworks = icons.map { (name, file) ->
            SdlArtwork(name, FileType.GRAPHIC_PNG, Uri.fromFile(file), true)
        }

        sdlManager?.fileManager?.uploadArtworks(artworks, object : MultipleFileCompletionListener {
            override fun onComplete(errors: Map<String, String>?) {
                if (errors != null && errors.isNotEmpty()) {
                    Log.e(TAG, "Failed to upload some maneuver icons: $errors")
                } else {
                    Log.i(TAG, "Successfully uploaded all maneuver icons")
                }
            }
        })
    }

    private fun updateDisplay() {
        if (currentHmiLevel != HMILevel.HMI_FULL) return

        val show = Show()
        show.alignment = TextAlignment.CENTERED

        var displayString = ""

        val displayTrackTitle = if (currentTrackTitle.isEmpty()) {
            "Ford Focus 3"
        } else {
            if (isPlaying || activeMediaController?.playbackState?.state == PlaybackState.STATE_PLAYING) {
                currentTrackTitle.take(20)
            } else {
                ("[II] " + currentTrackTitle).take(20)
            }
        }
        val displayArtist = if (currentTrackArtist.isEmpty()) "Sync 1.1 Online" else currentTrackArtist.take(20)

        when (currentDisplayMode) {
            DisplayMode.MUSIC -> {
                show.mainField1 = displayTrackTitle
                show.mainField2 = displayArtist
            }
            DisplayMode.NAVI -> {
                val nav = NavigationRepository.navFlow.value
                val arrow = if (nav != null) {
                    val fullText = "${nav.distance} ${nav.street}".lowercase()
                    when {
                        fullText.contains("разворот") -> "<U> "
                        fullText.contains("левее") -> "\\< "
                        fullText.contains("налев") -> "<- "
                        fullText.contains("правее") -> "/> "
                        fullText.contains("прав") -> "-> "
                        else -> "^ "
                    }
                } else {
                    "^ "
                }

                val navDistance = nav?.distance ?: ""
                val navStreet = nav?.street ?: ""

                show.mainField1 = if (nav != null) (arrow + navDistance).take(20) else "Навигация"
                show.mainField2 = if (nav != null) (navStreet.ifEmpty { "Налево" }).take(20) else "Маршрут не задан"
            }
            DisplayMode.MIX -> {
                val nav = NavigationRepository.navFlow.value
                val arrow = if (nav != null) {
                    val fullText = "${nav.distance} ${nav.street}".lowercase()
                    when {
                        fullText.contains("разворот") -> "<U> "
                        fullText.contains("левее") -> "\\< "
                        fullText.contains("налев") -> "<- "
                        fullText.contains("правее") -> "/> "
                        fullText.contains("прав") -> "-> "
                        else -> "^ "
                    }
                } else {
                    "^ "
                }

                val navDistance = nav?.distance ?: ""
                val navStreet = nav?.street ?: ""

                show.mainField1 = displayTrackTitle
                show.mainField2 = if (nav != null) (arrow + navDistance + (if (navStreet.isNotEmpty()) " $navStreet" else "")).take(20) else displayArtist
            }
        }

        displayString = "Show: [${show.mainField1} | ${show.mainField2}]"

        val sbMusic = SoftButton().apply {
            softButtonID = 101
            text = "Музыка"
            type = SoftButtonType.SBT_TEXT
            systemAction = SystemAction.DEFAULT_ACTION
            isHighlighted = (currentDisplayMode == DisplayMode.MUSIC)
        }
        val sbNavi = SoftButton().apply {
            softButtonID = 102
            text = "Нави"
            type = SoftButtonType.SBT_TEXT
            systemAction = SystemAction.DEFAULT_ACTION
            isHighlighted = (currentDisplayMode == DisplayMode.NAVI)
        }
        val sbMix = SoftButton().apply {
            softButtonID = 103
            text = "Микс"
            type = SoftButtonType.SBT_TEXT
            systemAction = SystemAction.DEFAULT_ACTION
            isHighlighted = (currentDisplayMode == DisplayMode.MIX)
        }

        show.softButtons = listOf(sbMusic, sbNavi, sbMix)

        show.setOnRPCResponseListener(object : OnRPCResponseListener() {
            override fun onResponse(correlationId: Int, response: RPCResponse) {
                if (response.success == true) {
                    Log.i(TAG, "Successfully sent Show RPC")
                } else {
                    Log.e(TAG, "Failed to send Show RPC: ${response.info}")
                }
            }
        })

        DebugState.updateLastRpc(displayString)
        sdlManager?.sendRPC(show)
    }

    override fun onDestroy() {
        super.onDestroy()

        activeMediaController?.unregisterCallback(mediaControllerCallback)
        mediaSessionManager?.removeOnActiveSessionsChangedListener(activeSessionsChangedListener)

        sdlManager?.dispose()
        sdlManager = null
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private fun handleCustomButton(customButtonID: Int?) {
        if (customButtonID == null) return
        val newMode = when (customButtonID) {
            101 -> DisplayMode.MUSIC
            102 -> DisplayMode.NAVI
            103 -> DisplayMode.MIX
            else -> return
        }
        if (currentDisplayMode != newMode) {
            currentDisplayMode = newMode
            updateDisplay()
        }
    }

    private fun handleButtonPress(buttonName: ButtonName) {
        DebugState.updateButton(buttonName.name)
        val command = when (buttonName) {
            ButtonName.SEEKRIGHT -> "NEXT"
            ButtonName.SEEKLEFT -> "PREV"
            ButtonName.OK -> "PLAY_PAUSE"
            else -> return
        }

        var handled = false

        // 1. Primary: activeMediaController
        if (activeMediaController != null) {
            when (command) {
                "NEXT" -> activeMediaController?.transportControls?.skipToNext()
                "PREV" -> activeMediaController?.transportControls?.skipToPrevious()
                "PLAY_PAUSE" -> {
                    if (activeMediaController?.playbackState?.state == PlaybackState.STATE_PLAYING) {
                        activeMediaController?.transportControls?.pause()
                    } else {
                        activeMediaController?.transportControls?.play()
                    }
                }
            }
            handled = true
        }

        // 2. Secondary: Broadcast to MediaListenerService
        if (!handled) {
            val intent = Intent("com.example.focussync.ACTION_MEDIA_COMMAND")
            intent.putExtra("COMMAND", command)
            intent.setPackage(packageName)
            sendBroadcast(intent)
            handled = true // Assume broadcast will handle it
        }

        // 2, 3, 4 Fallbacks are handled in MediaListenerService via Broadcast
        if (!handled) {
            val intent = Intent("com.example.focussync.ACTION_MEDIA_COMMAND")
            intent.putExtra("COMMAND", command)
            intent.setPackage(packageName)
            sendBroadcast(intent)
        }
    }
}
