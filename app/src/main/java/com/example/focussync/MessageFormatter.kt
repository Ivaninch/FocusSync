package com.example.focussync

object MessageFormatter {
    const val MAX_LINE_LENGTH = 20
    const val MAX_SPOKEN_LENGTH = 300

    private data class MessengerInfo(val tag: String, val spokenName: String)

    private val SUPPORTED_MESSENGERS = mapOf(
        "org.telegram.messenger" to MessengerInfo("TG", "Телеграм"),
        "org.telegram.messenger.web" to MessengerInfo("TG", "Телеграм"),
        "org.thunderdog.challegram" to MessengerInfo("TG", "Телеграм"),
        "nekox.messenger" to MessengerInfo("TG", "Телеграм"),
        "tw.nekomimi.nekogram" to MessengerInfo("TG", "Телеграм"),
        "com.whatsapp" to MessengerInfo("WA", "Ватсап"),
        "com.whatsapp.w4b" to MessengerInfo("WA", "Ватсап"),
        "com.vkontakte.android" to MessengerInfo("VK", "ВКонтакте")
    )

    private val IGNORED_PHRASES = listOf(
        "проверка новых сообщений",
        "checking for new messages",
        "новых сообщений",
        "new messages",
        "подключение",
        "connecting",
        "синхронизация",
        "резервное копирование",
        "backing up",
        "идёт загрузка",
        "downloading"
    )

    fun isSupportedMessenger(packageName: String): Boolean =
        SUPPORTED_MESSENGERS.containsKey(packageName)

    fun parseNotification(
        packageName: String,
        rawTitle: String,
        rawText: String,
        isGroupSummary: Boolean = false,
        timestamp: Long = System.currentTimeMillis()
    ): IncomingMessage? {
        if (isGroupSummary) return null
        val info = SUPPORTED_MESSENGERS[packageName] ?: return null

        val sender = normalizeWhitespace(rawTitle)
        val text = normalizeWhitespace(rawText)
        if (sender.isEmpty() || text.isEmpty()) return null

        val lowerText = text.lowercase()
        val lowerSender = sender.lowercase()
        if (IGNORED_PHRASES.any { lowerText.contains(it) || lowerSender.contains(it) }) {
            return null
        }

        return IncomingMessage(
            appTag = info.tag,
            appSpokenName = info.spokenName,
            sender = sender,
            text = text,
            timestamp = timestamp
        )
    }

    fun formatDisplayLine1(msg: IncomingMessage): String {
        return "[${msg.appTag}] ${msg.sender}".take(MAX_LINE_LENGTH).trimEnd()
    }

    fun formatDisplayLine2(msg: IncomingMessage): String {
        val text = msg.text
        if (text.length <= MAX_LINE_LENGTH) return text

        val cutoff = MAX_LINE_LENGTH - 2 // reserve room for ".."
        val sub = text.substring(0, cutoff)
        val lastSpace = sub.lastIndexOf(' ')
        val base = if (lastSpace > 8) sub.substring(0, lastSpace).trimEnd() else sub.trimEnd()
        return "$base.."
    }

    fun buildSpokenText(msg: IncomingMessage): String {
        val trimmedText = if (msg.text.length > MAX_SPOKEN_LENGTH) {
            msg.text.substring(0, MAX_SPOKEN_LENGTH).trimEnd()
        } else {
            msg.text
        }
        return "Сообщение из ${msg.appSpokenName} от ${msg.sender}: $trimmedText"
    }

    private fun normalizeWhitespace(input: String): String =
        input.replace(Regex("\\s+"), " ").trim()
}
