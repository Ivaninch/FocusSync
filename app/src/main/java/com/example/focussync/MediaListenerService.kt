package com.example.focussync

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlin.math.roundToInt

class MediaListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "MediaListenerService"
        private val NAV_PACKAGES = setOf(
            "ru.yandex.yandexmaps",
            "ru.yandex.yandexnavi",
            "ru.dublgis.dgismobile",
            "ru.yandex.taxi"
        )
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.d(TAG, "Notification listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        Log.d(TAG, "Notification listener disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        sbn?.let {
            if (NAV_PACKAGES.contains(it.packageName)) {
                parseNavigationNotification(it.notification)
            }
        }
        // Media session changes are handled via MediaSessionManager in SdlService.
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        sbn?.let {
            if (NAV_PACKAGES.contains(it.packageName)) {
                NavigationStateManager.updateNavState(null)
            }
        }
    }

    private fun parseNavigationNotification(notification: Notification) {
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""

        Log.d(TAG, "Nav Notification: Title='$title', Text='$text', SubText='$subText', BigText='$bigText'")

        val fullText = "$title $text $subText $bigText".lowercase()

        // 1. Extract Distance
        val distanceInfo = extractDistance(fullText)

        // 2. Maneuver Type
        val maneuverType = extractManeuver(fullText)

        // 3. Street / Alert
        val alert = extractAlert(fullText)
        val street = if (alert.isEmpty()) extractStreet(title, text) else alert

        if (distanceInfo != null || maneuverType.isNotEmpty() || fullText.contains("камера")) {
            val distanceText = distanceInfo?.first ?: ""
            val distanceMeters = distanceInfo?.second ?: 0

            // Generate a sensible maneuver text for display
            val maneuverText = maneuverType.ifEmpty { "Вперед" }

            val navState = NavState(
                distanceText = distanceText,
                maneuverType = maneuverText,
                streetOrAlert = street,
                distanceMeters = distanceMeters
            )
            Log.d(TAG, "Parsed NavState: $navState")
            NavigationStateManager.updateNavState(navState)
        }
    }

    private fun extractDistance(text: String): Pair<String, Int>? {
        // Look for patterns like "300 м", "1.2 км", "1,2 км"
        val regex = Regex("""(\d+([.,]\d+)?)\s*(км|м)""")
        val match = regex.find(text)
        if (match != null) {
            val amountStr = match.groupValues[1].replace(',', '.')
            val unit = match.groupValues[3]
            try {
                val amount = amountStr.toFloat()
                val meters = if (unit == "км") (amount * 1000).roundToInt() else amount.roundToInt()
                return Pair("${match.groupValues[1]} $unit", meters)
            } catch (e: NumberFormatException) {
                // Ignore
            }
        }
        return null
    }

    private fun extractManeuver(text: String): String {
        val textLower = text.lowercase()
        return when {
            textLower.contains("направо") || textLower.contains("поворот направо") -> "Направо"
            textLower.contains("налево") || textLower.contains("поворот налево") -> "Налево"
            textLower.contains("правее") || textLower.contains("держитесь правее") -> "Правее"
            textLower.contains("левее") || textLower.contains("держитесь левее") -> "Левее"
            textLower.contains("разворот") -> "Разворот"
            textLower.contains("съезд") -> "Съезд"
            textLower.contains("круговое") || textLower.contains("кольцо") -> "Круговое"
            textLower.contains("прямо") -> "Вперед"
            else -> ""
        }
    }

    private fun extractAlert(text: String): String {
        val textLower = text.lowercase()
        if (textLower.contains("камера")) {
            val speedRegex = Regex("""(\d+)\s*(км/ч|кмч)""")
            val match = speedRegex.find(textLower)
            if (match != null) {
                return "Камера ${match.value}"
            }
            return "Камера"
        }
        return ""
    }

    private fun extractStreet(title: String, text: String): String {
        // Simple heuristic: if title is distance + maneuver, text is usually street.
        // Or vice versa. Just return the longest one that doesn't just contain distance/maneuver.
        if (text.length > title.length) {
            // Very naive cleanup
            return text.replace(Regex("""\d+([.,]\d+)?\s*(км|м)"""), "").trim()
        }
        return title.replace(Regex("""\d+([.,]\d+)?\s*(км|м)"""), "").trim()
    }
}
