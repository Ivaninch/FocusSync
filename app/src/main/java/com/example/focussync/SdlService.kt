package com.example.focussync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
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
import android.os.PowerManager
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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.smartdevicelink.proxy.rpc.listeners.OnRPCResponseListener
import com.smartdevicelink.transport.BaseTransportConfig
import com.smartdevicelink.transport.MultiplexTransportConfig
import com.smartdevicelink.util.SystemInfo
import java.util.Vector
import android.provider.CalendarContract
import android.os.BatteryManager
import android.content.IntentFilter
import java.util.Calendar
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

enum class DisplayMode { MUSIC, NAVI, MIX, BRIEFING, MESSAGE }

class SdlService : Service() {
    private var sdlManager: SdlManager? = null

    private var mediaSessionManager: MediaSessionManager? = null
    private var activeMediaController: MediaController? = null
    private var currentHmiLevel: HMILevel = HMILevel.HMI_NONE

    private var currentTrackTitle: String = ""
    private var currentTrackArtist: String = ""
    private var isPlaying: Boolean = false

    private var currentDisplayMode: DisplayMode = DisplayMode.MUSIC
    private var previousDisplayMode: DisplayMode = DisplayMode.MUSIC
    private var briefingJob: Job? = null
    private var briefingWeatherJob: Job? = null
    private var messageTimeoutJob: Job? = null
    private var activeIncomingMessage: IncomingMessage? = null
    private var lastHandledMessageTimestamp: Long = System.currentTimeMillis()
    private var isSpeakingMessage: Boolean = false
    private var ttsHelper: TtsHelper? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)

    private val listenerConnectedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            Log.i(TAG, "NotificationListener connected broadcast received; refreshing MediaSessionManager")
            setupMediaSessionManager()
        }
    }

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
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                setSound(null, null)
                enableVibration(false)
            }
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }

        val notification = buildServiceNotification("Waiting for Ford SYNC connection...")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(FOREGROUND_SERVICE_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(FOREGROUND_SERVICE_ID, notification)
        }

        val listenerFilter = IntentFilter(MediaListenerService.ACTION_LISTENER_CONNECTED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(listenerConnectedReceiver, listenerFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(listenerConnectedReceiver, listenerFilter)
        }

        setupMediaSessionManager()
        NotificationListenerRebinder.ensureConnected(this, serviceScope)
        ttsHelper = TtsHelper(this)

        serviceScope.launch {
            NavigationRepository.navFlow.collect { navData ->
                if (currentDisplayMode == DisplayMode.NAVI || currentDisplayMode == DisplayMode.MIX) {
                    updateDisplay()
                }
            }
        }

        serviceScope.launch {
            MessageRepository.latestMessageFlow.collect { msg ->
                if (msg != null && msg.timestamp > lastHandledMessageTimestamp) {
                    lastHandledMessageTimestamp = msg.timestamp
                    if (currentHmiLevel == HMILevel.HMI_FULL) {
                        showIncomingMessage(msg)
                    }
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

    private fun buildServiceNotification(statusText: String) =
        NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setOngoing(true)
            .setSilent(true)
            .setContentTitle("Focus Sync")
            .setContentText(statusText)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()

    private fun updateServiceNotification(statusText: String) {
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(FOREGROUND_SERVICE_ID, buildServiceNotification(statusText))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to update foreground notification", e)
        }
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "FocusSync::SdlSessionWakeLock"
                ).apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld != true) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L) // 4h safety timeout
                Log.d(TAG, "Acquired PARTIAL_WAKE_LOCK for active Ford SYNC session")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to acquire WakeLock", e)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
                Log.d(TAG, "Released PARTIAL_WAKE_LOCK")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to release WakeLock", e)
        }
    }

    private fun setupMediaSessionManager() {
        try {
            val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            mediaSessionManager?.removeOnActiveSessionsChangedListener(activeSessionsChangedListener)
            mediaSessionManager = manager
            val componentName = ComponentName(this, MediaListenerService::class.java)
            manager.addOnActiveSessionsChangedListener(activeSessionsChangedListener, componentName)

            // Get initial sessions
            val controllers = manager.getActiveSessions(componentName)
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
        NotificationListenerRebinder.ensureConnected(this, serviceScope)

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

                            when (currentHmiLevel) {
                                HMILevel.HMI_FULL, HMILevel.HMI_LIMITED -> {
                                    acquireWakeLock()
                                    updateServiceNotification("Connected to Ford SYNC (${currentHmiLevel.name})")
                                }
                                HMILevel.HMI_BACKGROUND -> {
                                    updateServiceNotification("Ford SYNC in background")
                                }
                                HMILevel.HMI_NONE -> {
                                    releaseWakeLock()
                                    updateServiceNotification("Waiting for Ford SYNC connection...")
                                }
                            }

                            if (currentHmiLevel == HMILevel.HMI_FULL && previousLevel != HMILevel.HMI_FULL) {
                                // Ensure listener & media session are alive as soon as car enters HMI_FULL
                                NotificationListenerRebinder.ensureConnected(this@SdlService, serviceScope)
                                setupMediaSessionManager()

                                // Note: SYNC 1.1 on 4.2" display rejects dynamic graphics, so skip icon upload.

                                val now = Calendar.getInstance()
                                val hour = now.get(Calendar.HOUR_OF_DAY)
                                val isMorning = hour in 6..12
                                val prefs = getSharedPreferences("FocusSyncPrefs", Context.MODE_PRIVATE)
                                val lastDisconnectTimestamp = prefs.getLong("lastDisconnectTimestamp", 0L)
                                val hoursSinceLastTrip = (System.currentTimeMillis() - lastDisconnectTimestamp) / (1000 * 60 * 60)
                                val shouldShowBriefing = isMorning && (hoursSinceLastTrip >= 4 || lastDisconnectTimestamp == 0L)

                                if (shouldShowBriefing) {
                                    currentDisplayMode = DisplayMode.BRIEFING
                                    showBriefing()
                                } else {
                                    updateDisplay()
                                }

                                // Subscribe to buttons when HMI_FULL
                                sdlManager?.sendRPC(SubscribeButton(ButtonName.SEEKRIGHT))
                                sdlManager?.sendRPC(SubscribeButton(ButtonName.SEEKLEFT))
                                sdlManager?.sendRPC(SubscribeButton(ButtonName.OK))
                                sdlManager?.sendRPC(SubscribeButton(ButtonName.CUSTOM_BUTTON))
                            }
                        }
                    })

                    // Add listener for hardware button events (BUTTONUP).
                    // Soft buttons (CUSTOM_BUTTON) are handled in ON_BUTTON_PRESS to avoid duplicate triggers.
                    sdlManager?.addOnRPCNotificationListener(FunctionID.ON_BUTTON_EVENT, object : OnRPCNotificationListener() {
                        override fun onNotified(notification: RPCNotification) {
                            val onButtonEvent = notification as com.smartdevicelink.proxy.rpc.OnButtonEvent
                            if (onButtonEvent.buttonEventMode == com.smartdevicelink.proxy.rpc.enums.ButtonEventMode.BUTTONUP) {
                                Log.d(TAG, "Button event (BUTTONUP): ${onButtonEvent.buttonName}")
                                if (onButtonEvent.buttonName != ButtonName.CUSTOM_BUTTON) {
                                    handleButtonPress(onButtonEvent.buttonName)
                                }
                            }
                        }
                    })

                    registerVoiceCommands()
                }

                override fun onDestroy() {
                    Log.d(TAG, "SdlManager onDestroy")
                    val prefs = getSharedPreferences("FocusSyncPrefs", Context.MODE_PRIVATE)
                    prefs.edit().putLong("lastDisconnectTimestamp", System.currentTimeMillis()).apply()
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

    private fun showBriefing() {
        if (currentHmiLevel != HMILevel.HMI_FULL) return

        val calendarEvent = getNearestCalendarEvent()
        val battery = getBatteryPercentage()
        val initialWeather = WeatherRepository.getCachedWeather(this) ?: "Погода..."

        sendBriefingShow(calendarEvent, battery, initialWeather)

        briefingWeatherJob?.cancel()
        briefingWeatherJob = serviceScope.launch {
            val freshWeather = WeatherRepository.getFreshWeather(this@SdlService)
            if (currentDisplayMode == DisplayMode.BRIEFING && currentHmiLevel == HMILevel.HMI_FULL) {
                val resolvedWeather = freshWeather ?: "Погода н/д"
                if (resolvedWeather != initialWeather) {
                    sendBriefingShow(calendarEvent, battery, resolvedWeather)
                }
            }
        }

        briefingJob?.cancel()
        briefingJob = serviceScope.launch {
            delay(15000)
            if (currentDisplayMode == DisplayMode.BRIEFING) {
                currentDisplayMode = DisplayMode.MUSIC // Or fallback to default
                updateDisplay()
            }
        }
    }

    private fun sendBriefingShow(
        calendarEvent: Triple<String, String, String>?,
        battery: Int,
        weather: String
    ) {
        if (currentHmiLevel != HMILevel.HMI_FULL) return

        val line1: String
        val line2: String

        if (calendarEvent != null) {
            val (title, time, location) = calendarEvent
            line1 = "Встреча $time [${title.take(6)}]".take(20)
            line2 = if (location.isNotEmpty()) {
                location.take(20)
            } else {
                "$weather | АКБ:$battery%".take(20)
            }
        } else {
            line1 = weather.take(20)
            line2 = "АКБ: $battery% | Без встреч".take(20)
        }

        val show = Show()
        show.alignment = TextAlignment.CENTERED
        show.mainField1 = line1
        show.mainField2 = line2

        val sbMusic = SoftButton().apply {
            softButtonID = 101
            text = "Плеер"
            type = SoftButtonType.SBT_TEXT
            systemAction = SystemAction.DEFAULT_ACTION
            isHighlighted = false
        }
        val sbNavi = SoftButton().apply {
            softButtonID = 102
            text = "Нави"
            type = SoftButtonType.SBT_TEXT
            systemAction = SystemAction.DEFAULT_ACTION
            isHighlighted = false
        }
        val sbMix = SoftButton().apply {
            softButtonID = 103
            text = "Микс"
            type = SoftButtonType.SBT_TEXT
            systemAction = SystemAction.DEFAULT_ACTION
            isHighlighted = false
        }

        show.softButtons = listOf(sbMusic, sbNavi, sbMix)

        show.setOnRPCResponseListener(object : OnRPCResponseListener() {
            override fun onResponse(correlationId: Int, response: RPCResponse) {
                if (response.success == true) {
                    Log.i(TAG, "Successfully sent Briefing Show RPC")
                } else {
                    Log.e(TAG, "Failed to send Briefing Show RPC: ${response.info}")
                }
            }
        })

        DebugState.updateLastRpc("Show Briefing: [${show.mainField1} | ${show.mainField2}]")
        sdlManager?.sendRPC(show)
    }

    private fun getNearestCalendarEvent(): Triple<String, String, String>? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return null
        }

        val now = Calendar.getInstance()
        val endOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
        }

        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.EVENT_LOCATION
        )

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(now.timeInMillis.toString())
            .appendPath(endOfDay.timeInMillis.toString())
            .build()

        val selection = "${CalendarContract.Instances.ALL_DAY} = ? AND ${CalendarContract.Instances.BEGIN} >= ?"
        val selectionArgs = arrayOf("0", now.timeInMillis.toString())

        contentResolver.query(uri, projection, selection, selectionArgs, "${CalendarContract.Instances.BEGIN} ASC")?.use { cursor ->
            if (cursor.moveToFirst()) {
                val title = cursor.getString(0) ?: ""
                val begin = cursor.getLong(1)
                val location = cursor.getString(2) ?: ""

                val timeString = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(begin))
                return Triple(title, timeString, location)
            }
        }
        return null
    }

    private fun getBatteryPercentage(): Int {
        val batteryStatus: Intent? = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { ifilter ->
            this.registerReceiver(null, ifilter)
        }
        val level: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level != -1 && scale != -1) {
            (level * 100 / scale.toFloat()).toInt()
        } else {
            0
        }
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

    private fun updateDisplay() {
        if (currentHmiLevel != HMILevel.HMI_FULL) return

        val show = Show()
        show.alignment = TextAlignment.CENTERED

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

        val nav = NavigationRepository.navFlow.value
        val formattedManeuver = nav?.let { NavigationFormatter.formatManeuver(it) } ?: ""
        val formattedStreet = nav?.let { NavigationFormatter.formatStreet(it) } ?: ""

        when (currentDisplayMode) {
            DisplayMode.MUSIC -> {
                show.mainField1 = displayTrackTitle
                show.mainField2 = displayArtist
            }
            DisplayMode.NAVI -> {
                if (nav != null) {
                    show.mainField1 = formattedManeuver
                    show.mainField2 = formattedStreet
                } else {
                    show.mainField1 = "Навигация"
                    show.mainField2 = "Маршрут не задан"
                }
            }
            DisplayMode.MIX -> {
                show.mainField1 = displayTrackTitle
                if (nav != null) {
                    show.mainField2 = formattedManeuver
                } else {
                    show.mainField2 = displayArtist
                }
            }
            DisplayMode.BRIEFING -> {
                // If updateDisplay is called while in briefing mode, we typically just let showBriefing handle it,
                // but to avoid overwriting, we just return here.
                return
            }
            DisplayMode.MESSAGE -> {
                val msg = activeIncomingMessage
                if (msg != null) {
                    show.mainField1 = MessageFormatter.formatDisplayLine1(msg)
                    show.mainField2 = if (isSpeakingMessage) {
                        "Озвучивание..."
                    } else {
                        MessageFormatter.formatDisplayLine2(msg)
                    }
                } else {
                    currentDisplayMode = previousDisplayMode
                    updateDisplay()
                    return
                }
            }
        }

        val displayString = "Show: [${show.mainField1} | ${show.mainField2}]"

        show.softButtons = if (currentDisplayMode == DisplayMode.MESSAGE) {
            val sbRead = SoftButton().apply {
                softButtonID = 104
                text = "Голос"
                type = SoftButtonType.SBT_TEXT
                systemAction = SystemAction.DEFAULT_ACTION
                isHighlighted = isSpeakingMessage
            }
            val sbBack = SoftButton().apply {
                softButtonID = 105
                text = "Назад"
                type = SoftButtonType.SBT_TEXT
                systemAction = SystemAction.DEFAULT_ACTION
                isHighlighted = false
            }
            val sbMix = SoftButton().apply {
                softButtonID = 103
                text = "Микс"
                type = SoftButtonType.SBT_TEXT
                systemAction = SystemAction.DEFAULT_ACTION
                isHighlighted = false
            }
            listOf(sbRead, sbBack, sbMix)
        } else {
            val sbMusic = SoftButton().apply {
                softButtonID = 101
                text = "Плеер"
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
            listOf(sbMusic, sbNavi, sbMix)
        }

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

        try {
            unregisterReceiver(listenerConnectedReceiver)
        } catch (_: Exception) {
        }

        briefingJob?.cancel()
        briefingWeatherJob?.cancel()
        messageTimeoutJob?.cancel()
        ttsHelper?.shutdown()
        ttsHelper = null
        releaseWakeLock()
        serviceJob.cancel()

        activeMediaController?.unregisterCallback(mediaControllerCallback)
        mediaSessionManager?.removeOnActiveSessionsChangedListener(activeSessionsChangedListener)

        sdlManager?.dispose()
        sdlManager = null
        DebugState.updateHmiLevel("Disconnected")
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    private fun showIncomingMessage(msg: IncomingMessage) {
        if (currentDisplayMode != DisplayMode.MESSAGE && currentDisplayMode != DisplayMode.BRIEFING) {
            previousDisplayMode = currentDisplayMode
        }
        briefingJob?.cancel()
        briefingWeatherJob?.cancel()
        messageTimeoutJob?.cancel()
        ttsHelper?.stop()
        isSpeakingMessage = false

        activeIncomingMessage = msg
        currentDisplayMode = DisplayMode.MESSAGE
        updateDisplay()

        messageTimeoutJob = serviceScope.launch {
            delay(12000)
            if (currentDisplayMode == DisplayMode.MESSAGE && !isSpeakingMessage) {
                dismissMessageMode()
            }
        }
    }

    private fun readActiveMessageAloud() {
        val msg = activeIncomingMessage ?: return
        if (isSpeakingMessage) {
            ttsHelper?.stop()
            isSpeakingMessage = false
            dismissMessageMode()
            return
        }

        messageTimeoutJob?.cancel()
        isSpeakingMessage = true
        updateDisplay()

        val spoken = MessageFormatter.buildSpokenText(msg)
        ttsHelper?.speak(spoken) {
            serviceScope.launch {
                isSpeakingMessage = false
                if (currentDisplayMode == DisplayMode.MESSAGE) {
                    dismissMessageMode()
                }
            }
        }
    }

    private fun dismissMessageMode() {
        messageTimeoutJob?.cancel()
        if (isSpeakingMessage) {
            ttsHelper?.stop()
            isSpeakingMessage = false
        }
        activeIncomingMessage = null
        currentDisplayMode = previousDisplayMode
        updateDisplay()
    }

    private fun handleCustomButton(customButtonID: Int?) {
        if (customButtonID == null) return
        DebugState.updateButton("SOFT_BTN_$customButtonID")
        if (currentDisplayMode == DisplayMode.BRIEFING) {
            briefingJob?.cancel()
            briefingWeatherJob?.cancel()
        }
        when (customButtonID) {
            104 -> {
                readActiveMessageAloud()
                return
            }
            105 -> {
                dismissMessageMode()
                return
            }
        }
        val newMode = when (customButtonID) {
            101 -> DisplayMode.MUSIC
            102 -> DisplayMode.NAVI
            103 -> DisplayMode.MIX
            else -> return
        }
        if (currentDisplayMode == DisplayMode.MESSAGE) {
            messageTimeoutJob?.cancel()
            ttsHelper?.stop()
            isSpeakingMessage = false
            activeIncomingMessage = null
        }
        previousDisplayMode = newMode
        if (currentDisplayMode != newMode) {
            currentDisplayMode = newMode
            updateDisplay()
        }
    }

    private fun handleButtonPress(buttonName: ButtonName) {
        DebugState.updateButton(buttonName.name)
        if (currentDisplayMode == DisplayMode.BRIEFING) {
            briefingJob?.cancel()
            briefingWeatherJob?.cancel()
            currentDisplayMode = DisplayMode.MUSIC // Switch back to default
            updateDisplay()
            return // Dismiss briefing on button press and don't execute media actions
        }
        if (currentDisplayMode == DisplayMode.MESSAGE) {
            when (buttonName) {
                ButtonName.OK -> readActiveMessageAloud()
                ButtonName.SEEKLEFT, ButtonName.SEEKRIGHT -> dismissMessageMode()
                else -> {}
            }
            return
        }
        val command = when (buttonName) {
            ButtonName.SEEKRIGHT -> "NEXT"
            ButtonName.SEEKLEFT -> "PREV"
            ButtonName.OK -> "PLAY_PAUSE"
            else -> return
        }

        // 1. Primary: activeMediaController
        val controller = activeMediaController
        if (controller != null) {
            when (command) {
                "NEXT" -> controller.transportControls.skipToNext()
                "PREV" -> controller.transportControls.skipToPrevious()
                "PLAY_PAUSE" -> {
                    if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                        controller.transportControls.pause()
                    } else {
                        controller.transportControls.play()
                    }
                }
            }
            return
        }

        // 2, 3, 4 Fallbacks are handled in MediaListenerService via Broadcast
        val intent = Intent("com.example.focussync.ACTION_MEDIA_COMMAND")
        intent.putExtra("COMMAND", command)
        intent.setPackage(packageName)
        sendBroadcast(intent)
    }
}
