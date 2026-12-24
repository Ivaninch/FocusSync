package com.example.focussync

import kotlinx.coroutines.flow.MutableStateFlow

data class IncomingMessage(
    val appTag: String,
    val appSpokenName: String,
    val sender: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

object MessageRepository {
    val latestMessageFlow = MutableStateFlow<IncomingMessage?>(null)
}
