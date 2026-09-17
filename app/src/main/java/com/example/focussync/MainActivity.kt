package com.example.focussync

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    companion object {
        private const val PERMISSION_REQUEST_CODE = 101
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
                        }
                    )
                }
            }
        }
    }

    @Composable
    fun DebugScreen(onRequestNotificationAccess: () -> Unit) {
        val state by DebugState.state.collectAsState()

        var isNotificationGranted by remember {
            mutableStateOf(NotificationManagerCompat.getEnabledListenerPackages(this@MainActivity).contains(packageName))
        }

        LaunchedEffect(Unit) {
            isNotificationGranted = NotificationManagerCompat.getEnabledListenerPackages(this@MainActivity).contains(packageName)
        }

        Column(modifier = Modifier.padding(16.dp)) {
            Text("FocusSync Live Debug", style = MaterialTheme.typography.headlineMedium)
            Spacer(modifier = Modifier.height(16.dp))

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

            if (!isNotificationGranted) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = onRequestNotificationAccess) {
                    Text("Grant Notification Access")
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Force recomposition or rely on user reopening app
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
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                startSdlService()
            }
        }
    }
}
