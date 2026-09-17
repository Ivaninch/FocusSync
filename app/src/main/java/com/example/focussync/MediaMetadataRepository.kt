package com.example.focussync

import kotlinx.coroutines.flow.MutableStateFlow

data class MediaData(val title: String, val artist: String, val isPlaying: Boolean = false)

object MediaMetadataRepository {
    val mediaFlow = MutableStateFlow<MediaData?>(null)
}
