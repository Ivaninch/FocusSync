package com.example.focussync

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    // Note: If any dynamic broadcast receivers are added to this activity in the future,
    // they must explicitly use ContextCompat.RECEIVER_NOT_EXPORTED (or RECEIVER_EXPORTED)
    // when calling registerReceiver on Android 14+ (TIRAMISU+) to avoid SecurityException.

    companion object {
        private const val PERMISSION_REQUEST_CODE = 101
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        checkPermissionsAndStartService()
        checkNotificationListenerAccess()
    }

    override fun onResume() {
        super.onResume()
        checkNotificationListenerAccess()
    }

    private fun checkNotificationListenerAccess() {
        val btnGrantNotification = findViewById<Button>(R.id.btnGrantNotification)
        val isGranted = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

        if (!isGranted) {
            btnGrantNotification.visibility = View.VISIBLE
            btnGrantNotification.setOnClickListener {
                val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                startActivity(intent)
            }
        } else {
            btnGrantNotification.visibility = View.GONE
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
