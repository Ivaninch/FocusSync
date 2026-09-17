package com.example.focussync

import kotlinx.coroutines.flow.MutableStateFlow

data class NavData(val arrow: String, val distance: String, val street: String)

object NavigationRepository {
    val navFlow = MutableStateFlow<NavData?>(null)
}
