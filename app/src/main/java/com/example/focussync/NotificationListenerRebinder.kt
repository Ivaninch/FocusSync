package com.example.focussync

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object NotificationListenerRebinder {
    private const val TAG = "ListenerRebinder"
    private const val TOGGLE_COOLDOWN_MS = 15_000L

    @Volatile
    private var lastToggleTimestamp = 0L

    fun isPermissionGranted(context: Context): Boolean {
        return NotificationManagerCompat
            .getEnabledListenerPackages(context)
            .contains(context.packageName)
    }

    fun requestRebindOnly(context: Context) {
        if (!isPermissionGranted(context)) return
        try {
            val componentName = ComponentName(context, MediaListenerService::class.java)
            NotificationListenerService.requestRebind(componentName)
            Log.d(TAG, "Requested NotificationListener rebind")
        } catch (e: Exception) {
            Log.w(TAG, "requestRebind failed", e)
        }
    }

    fun toggleComponentAndRebind(context: Context, ignoreCooldown: Boolean = false) {
        if (!isPermissionGranted(context)) return
        val now = System.currentTimeMillis()
        if (!ignoreCooldown && now - lastToggleTimestamp < TOGGLE_COOLDOWN_MS) {
            Log.d(TAG, "Skipping component toggle due to cooldown")
            return
        }
        lastToggleTimestamp = now

        try {
            val pm = context.packageManager
            val componentName = ComponentName(context, MediaListenerService::class.java)
            Log.i(TAG, "Toggling MediaListenerService component to clear stale Android binding")

            pm.setComponentEnabledSetting(
                componentName,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
            pm.setComponentEnabledSetting(
                componentName,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            NotificationListenerService.requestRebind(componentName)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to toggle MediaListenerService component", e)
        }
    }

    /**
     * Attempts gentle requestRebind first; if the listener still does not connect within
     * [fallbackDelayMs], falls back to toggling the service component enabled state.
     */
    fun ensureConnected(
        context: Context,
        scope: CoroutineScope,
        forceToggle: Boolean = false,
        fallbackDelayMs: Long = 1500L
    ) {
        val appContext = context.applicationContext
        if (!isPermissionGranted(appContext)) return
        if (MediaListenerService.isConnected) {
            DebugState.updateListenerStatus(true)
            return
        }

        if (forceToggle) {
            toggleComponentAndRebind(appContext, ignoreCooldown = true)
            return
        }

        requestRebindOnly(appContext)
        scope.launch {
            delay(fallbackDelayMs)
            if (!MediaListenerService.isConnected && isPermissionGranted(appContext)) {
                toggleComponentAndRebind(appContext, ignoreCooldown = false)
            }
        }
    }
}
