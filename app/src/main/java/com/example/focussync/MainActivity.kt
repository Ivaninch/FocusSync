package com.example.focussync

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

class MainActivity : ComponentActivity() {

    private val uiScope = MainScope()
    private var isNotificationAccessGranted by mutableStateOf(false)
    private var isBatteryOptimizationIgnored by mutableStateOf(true)

    companion object {
        private const val PERMISSION_REQUEST_CODE = 101
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        refreshSystemStatuses()
        checkPermissionsAndStartService()

        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    DebugScreen(
                        onRequestNotificationAccess = {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        onReconnectListener = {
                            NotificationListenerRebinder.ensureConnected(
                                context = this@MainActivity,
                                scope = uiScope,
                                forceToggle = true
                            )
                        },
                        onDisableBatteryOptimization = {
                            requestIgnoreBatteryOptimization()
                        }
                    )
                }
            }
        }
    }

    @Composable
    fun DebugScreen(
        onRequestNotificationAccess: () -> Unit,
        onReconnectListener: () -> Unit,
        onDisableBatteryOptimization: () -> Unit
    ) {
        val state by DebugState.state.collectAsState()
        val isNotificationGranted = isNotificationAccessGranted
        val isBatteryUnrestricted = isBatteryOptimizationIgnored
        val scrollState = rememberScrollState()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(16.dp)
        ) {
            Text("FocusSync Live Debug", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(16.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Notification Listener Status", style = MaterialTheme.typography.titleMedium)
                    when {
                        state.listenerStatus -> {
                            Text("ACTIVE", color = Color(0xFF2E7D32))
                        }
                        isNotificationGranted -> {
                            Text("RECONNECTING / DISCONNECTED", color = Color(0xFFD32F2F))
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = onReconnectListener) {
                                Text("Reconnect Listener")
                            }
                        }
                        else -> {
                            Text("PERMISSION NOT GRANTED", color = Color(0xFFD32F2F))
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = onRequestNotificationAccess) {
                                Text("Grant Notification Access")
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Background / Battery Mode", style = MaterialTheme.typography.titleMedium)
                    if (isBatteryUnrestricted) {
                        Text("UNRESTRICTED (Background OK)", color = Color(0xFF2E7D32))
                    } else {
                        Text("RESTRICTED (SYNC may freeze when app is minimized)", color = Color(0xFFD32F2F))
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(onClick = onDisableBatteryOptimization) {
                            Text("Disable Battery Optimization")
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("SYNC Status", style = MaterialTheme.typography.titleMedium)
                    Text(state.hmiLevel)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Last Captured Notification", style = MaterialTheme.typography.titleMedium)
                    Text("Title: ${state.lastNotificationTitle}")
                    Text("Text: ${state.lastNotificationText}")
                    Text("Package: ${state.lastCapturedPackage}")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Active Player", style = MaterialTheme.typography.titleMedium)
                    Text("${state.activePlayerTitle} - ${state.activePlayerArtist}")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Last Pressed Button", style = MaterialTheme.typography.titleMedium)
                    Text(state.lastPressedButton)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Last RPC Sent", style = MaterialTheme.typography.titleMedium)
                    Text(state.lastRpcSent)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSystemStatuses()
        DebugState.updateListenerStatus(MediaListenerService.isConnected)
        NotificationListenerRebinder.ensureConnected(this, uiScope)
    }

    override fun onDestroy() {
        super.onDestroy()
        uiScope.cancel()
    }

    private fun refreshSystemStatuses() {
        isNotificationAccessGranted = NotificationListenerRebinder.isPermissionGranted(this)
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isBatteryOptimizationIgnored = pm?.isIgnoringBatteryOptimizations(packageName) ?: true
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimization() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    private fun checkPermissionsAndStartService() {
        val permissions = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissions.add(Manifest.permission.READ_CALENDAR)
        permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION)

        if (permissions.isNotEmpty()) {
            val missingPermissions = permissions.filter {
                ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
            }

            if (missingPermissions.isNotEmpty()) {
                ActivityCompat.requestPermissions(
                    this,
                    missingPermissions.toTypedArray(),
                    PERMISSION_REQUEST_CODE
                )
                return
            }
        }

        startSdlService()
    }

    private fun startSdlService() {
        val intent = Intent(this, SdlService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            val hasBluetooth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
            if (hasBluetooth) {
                startSdlService()
            }
        }
    }
}
