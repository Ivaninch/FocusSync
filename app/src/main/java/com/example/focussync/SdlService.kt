package com.example.focussync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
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
import com.smartdevicelink.proxy.rpc.OnHMIStatus
import com.smartdevicelink.proxy.rpc.Show
import com.smartdevicelink.proxy.rpc.SubscribeButton
import com.smartdevicelink.proxy.rpc.enums.AppHMIType
import com.smartdevicelink.proxy.rpc.enums.ButtonName
import com.smartdevicelink.proxy.rpc.enums.HMILevel
import com.smartdevicelink.proxy.rpc.enums.Language
import com.smartdevicelink.proxy.rpc.enums.TextAlignment
import com.smartdevicelink.proxy.rpc.listeners.OnRPCNotificationListener
import com.smartdevicelink.proxy.rpc.listeners.OnRPCResponseListener
import com.smartdevicelink.transport.BaseTransportConfig
import com.smartdevicelink.transport.MultiplexTransportConfig
import com.smartdevicelink.util.SystemInfo
import java.util.Vector

class SdlService : Service() {
    private var sdlManager: SdlManager? = null

    companion object {
        private const val TAG = "SdlService"
        private const val FOREGROUND_SERVICE_ID = 111
        private const val NOTIFICATION_CHANNEL_ID = "sdl_notification_channel"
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
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (sdlManager == null) {
            val appType = Vector<AppHMIType>()
            appType.add(AppHMIType.MEDIA)

            val transport: BaseTransportConfig = MultiplexTransportConfig(this, "Focus Sync")

            val listener = object : SdlManagerListener {
                override fun onStart() {
                    Log.d(TAG, "SdlManager onStart")

                    // Subscribe to buttons
                    sdlManager?.sendRPC(SubscribeButton(ButtonName.OK))
                    sdlManager?.sendRPC(SubscribeButton(ButtonName.SEEKLEFT))
                    sdlManager?.sendRPC(SubscribeButton(ButtonName.SEEKRIGHT))

                    // Add listeners for button presses
                    sdlManager?.addOnRPCNotificationListener(FunctionID.ON_BUTTON_PRESS, object : OnRPCNotificationListener() {
                        override fun onNotified(notification: RPCNotification) {
                            val onButtonPress = notification as OnButtonPress
                            Log.d(TAG, "Button pressed: ${onButtonPress.buttonName}")
                        }
                    })

                    sdlManager?.addOnRPCNotificationListener(FunctionID.ON_HMI_STATUS, object : OnRPCNotificationListener() {
                        override fun onNotified(notification: RPCNotification) {
                            val hmiStatus = notification as? OnHMIStatus ?: return
                            if (hmiStatus.hmiLevel == HMILevel.HMI_FULL) {
                                sendSyncDisplayUpdate()
                            }
                        }
                    })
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

            sdlManager = builder.build()
            sdlManager?.start()
        }

        return START_STICKY
    }

    private fun sendSyncDisplayUpdate() {
        val show = Show().apply {
            mainField1 = "Ford Focus 3"
            mainField2 = "Sync 1.1 Online"
            alignment = TextAlignment.CENTERED
            setOnRPCResponseListener(object : OnRPCResponseListener() {
                override fun onResponse(correlationId: Int, response: RPCResponse) {
                    if (response.success == true) {
                        Log.i(TAG, "Successfully sent Show RPC")
                    } else {
                        Log.e(TAG, "Failed to send Show RPC: ${response.info}")
                    }
                }
            })
        }
        sdlManager?.sendRPC(show)
    }

    override fun onDestroy() {
        super.onDestroy()
        sdlManager?.dispose()
        sdlManager = null
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
