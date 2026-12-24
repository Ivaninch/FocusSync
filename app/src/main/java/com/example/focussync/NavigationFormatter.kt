package com.example.focussync

object NavigationFormatter {
    const val MAX_LINE_LENGTH = 20

    private val DISTANCE_REGEX =
        Regex("""\d+(?:[.,]\d+)?\s*(?:км|м|km|m)(?=\s|$|[.,;:])""", RegexOption.IGNORE_CASE)

    fun parseNotification(rawTitle: String, rawText: String): NavData? {
        if (rawTitle.isBlank() && rawText.isBlank()) return null

        val title = cleanSystemPhrases(rawTitle)
        val text = cleanSystemPhrases(rawText)

        val fullText = "$title $text".lowercase()
        val arrow = when {
            isUTurn(fullText) -> "<U> "
            isLeftTurn(fullText) || isSlightLeft(fullText) -> "<- "
            isRightTurn(fullText) || isSlightRight(fullText) -> "-> "
            else -> "^ "
        }

        var line1: String
        var line2: String

        if (title.isNotEmpty() && text.isNotEmpty()) {
            line1 = title
            line2 = text
        } else if (text.isEmpty() && title.isNotEmpty()) {
            val delimiters = listOf(":", ",", "ш.", "ул.")
            var splitIndex = -1
            for (delim in delimiters) {
                val idx = title.indexOf(delim)
                if (idx != -1) {
                    splitIndex = if (delim == "ш." || delim == "ул.") idx else idx + delim.length
                    break
                }
            }

            if (splitIndex != -1 && splitIndex < title.length) {
                line1 = title.substring(0, splitIndex).trim(' ', ':', ',')
                val remainder = title.substring(splitIndex)
                line2 = remainder.trimStart(' ', ':', ',').trim()
            } else if (title.length > MAX_LINE_LENGTH) {
                val lastSpace = title.substring(0, MAX_LINE_LENGTH).lastIndexOf(' ')
                if (lastSpace != -1) {
                    line1 = title.substring(0, lastSpace).trim()
                    line2 = title.substring(lastSpace + 1).trim()
                } else {
                    line1 = title.take(18).trim()
                    line2 = title.drop(18).trim()
                }
            } else {
                line1 = title
                line2 = ""
            }
        } else {
            line1 = text
            line2 = title
        }

        line1 = limitClean(line1, MAX_LINE_LENGTH)
        line2 = limitClean(line2, MAX_LINE_LENGTH)

        return NavData(arrow, title, text, line1, line2)
    }

    fun extractCompactDistance(nav: NavData): String {
        val fromDistance = DISTANCE_REGEX.find(nav.distance)?.value?.trim()
        if (!fromDistance.isNullOrEmpty()) return fromDistance
        val fromStreet = DISTANCE_REGEX.find(nav.street)?.value?.trim()
        if (!fromStreet.isNullOrEmpty()) return fromStreet
        return ""
    }

    fun formatManeuver(nav: NavData): String {
        val dist = extractCompactDistance(nav)
        val fullText = "${nav.distance} ${nav.street}".lowercase()
        val distSuffix = if (dist.isNotEmpty()) " [$dist]" else ""

        return when {
            isSlightLeft(fullText) -> "<< ЛЕВЕЕ$distSuffix"
            isSlightRight(fullText) -> "ПРАВЕЕ >>$distSuffix"
            isUTurn(fullText) -> "<U> РАЗВОРОТ$distSuffix"
            isLeftTurn(fullText) -> "<<< НАЛЕВО$distSuffix"
            isRightTurn(fullText) -> if (dist.isNotEmpty()) "[$dist] НАПРАВО >>>" else "НАПРАВО >>>"
            dist.isNotEmpty() -> "^^^ ПРЯМО [$dist]"
            else -> nav.line1.ifEmpty { nav.distance }
        }.take(MAX_LINE_LENGTH)
    }

    fun formatStreet(nav: NavData): String {
        return limitClean(nav.line2.ifEmpty { nav.street }, MAX_LINE_LENGTH)
    }

    private fun cleanSystemPhrases(raw: String): String {
        return raw
            .replace("Выезжайте с парковки в этом направлении:", "Выезд с парковки")
            .replace("Маршрут построен", "")
            .replace("Двигайтесь в сторону", "")
            .trim()
    }

    private fun limitClean(s: String, maxLen: Int): String {
        if (s.length <= maxLen) return s
        val sub = s.substring(0, maxLen)
        val lastSpace = sub.lastIndexOf(' ')
        return if (lastSpace > 10) sub.substring(0, lastSpace).trimEnd() else sub.trimEnd()
    }

    private fun isUTurn(text: String): Boolean =
        text.contains("разворот") || text.contains("разверн") || text.contains("u-turn")

    private fun isSlightLeft(text: String): Boolean =
        text.contains("левее") || text.contains("slight left")

    private fun isSlightRight(text: String): Boolean =
        text.contains("правее") || text.contains("slight right")

    private fun isLeftTurn(text: String): Boolean =
        text.contains("налево") ||
            text.contains("левый поворот") ||
            text.contains("поверните лев") ||
            text.contains("left")

    private fun isRightTurn(text: String): Boolean =
        text.contains("направо") ||
            text.contains("правый поворот") ||
            text.contains("поверните прав") ||
            text.contains("right")
}
