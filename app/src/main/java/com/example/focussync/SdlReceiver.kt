package com.example.focussync

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.smartdevicelink.transport.SdlBroadcastReceiver
import com.smartdevicelink.transport.SdlRouterService

class SdlReceiver : SdlBroadcastReceiver() {
    override fun defineLocalSdlRouterClass(): Class<out SdlRouterService> {
        return com.smartdevicelink.transport.SdlRouterService::class.java
    }

    override fun onSdlEnabled(context: Context, intent: Intent) {
        intent.setClass(context, SdlService::class.java)

        // Starting with Android S (12), SdlService must be started as a Foreground Service.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (e: Exception) {
            Log.e("SdlReceiver", "Failed to start SdlService from background (check battery optimization)", e)
        }
    }
}
