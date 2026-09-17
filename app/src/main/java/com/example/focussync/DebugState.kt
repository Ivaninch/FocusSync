package com.example.focussync

import kotlinx.coroutines.flow.MutableStateFlow

data class DebugInfo(
    val hmiLevel: String = "Disconnected",
    val listenerStatus: Boolean = false,
    val lastCapturedPackage: String = "",
    val lastNotificationTitle: String = "",
    val lastNotificationText: String = "",
    val activePlayerTitle: String = "Ford Focus 3",
    val activePlayerArtist: String = "Sync 1.1 Online",
    val lastPressedButton: String = "None",
    val lastRpcSent: String = "None"
)

object DebugState {
    val state = MutableStateFlow(DebugInfo())

    fun updateHmiLevel(level: String) {
        state.value = state.value.copy(hmiLevel = level)
    }

    fun updateListenerStatus(status: Boolean) {
        state.value = state.value.copy(listenerStatus = status)
    }

    fun updateNotification(title: String, text: String, packageName: String) {
        state.value = state.value.copy(lastNotificationTitle = title, lastNotificationText = text, lastCapturedPackage = packageName)
    }

    fun updatePlayer(title: String, artist: String) {
        state.value = state.value.copy(activePlayerTitle = title, activePlayerArtist = artist)
    }

    fun updateButton(button: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        state.value = state.value.copy(lastPressedButton = "$button received at $time")
    }

    fun updateLastRpc(rpc: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
        state.value = state.value.copy(lastRpcSent = "$rpc at $time")
    }
}
