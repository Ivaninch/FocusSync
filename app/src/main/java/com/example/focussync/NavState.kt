package com.example.focussync

data class NavState(
    val distanceText: String,
    val maneuverType: String,
    val streetOrAlert: String,
    val distanceMeters: Int
)

object NavigationStateManager {
    var navigationUpdateListener: ((NavState?) -> Unit)? = null

    fun updateNavState(state: NavState?) {
        navigationUpdateListener?.invoke(state)
    }
}
