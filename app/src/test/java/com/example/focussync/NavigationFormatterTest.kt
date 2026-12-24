package com.example.focussync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationFormatterTest {

    private fun assertFitsDisplayWithBalancedBrackets(line: String) {
        assertTrue("Line '$line' exceeds ${NavigationFormatter.MAX_LINE_LENGTH} chars", line.length <= NavigationFormatter.MAX_LINE_LENGTH)
        if (line.contains('[')) {
            assertTrue("Line '$line' has unclosed distance bracket", line.contains(']'))
        }
    }

    @Test
    fun `blank notification returns null`() {
        assertNull(NavigationFormatter.parseNotification("", ""))
        assertNull(NavigationFormatter.parseNotification("   ", "\t"))
    }

    @Test
    fun `yandex left turn formats chevron and street cleanly`() {
        val nav = NavigationFormatter.parseNotification("40 м", "Поверните налево, Загородное шоссе")
        assertNotNull(nav)
        nav!!

        val maneuver = NavigationFormatter.formatManeuver(nav)
        assertEquals("<- ", nav.arrow)
        assertEquals("<<< НАЛЕВО [40 м]", maneuver)
        assertFitsDisplayWithBalancedBrackets(maneuver)
        assertTrue(NavigationFormatter.formatStreet(nav).length <= NavigationFormatter.MAX_LINE_LENGTH)
    }

    @Test
    fun `yandex right turn formats distance before right chevron`() {
        val nav = NavigationFormatter.parseNotification("50 м", "Направо на ул. Чкалова")!!

        val maneuver = NavigationFormatter.formatManeuver(nav)
        assertEquals("-> ", nav.arrow)
        assertEquals("[50 м] НАПРАВО >>>", maneuver)
        assertFitsDisplayWithBalancedBrackets(maneuver)
    }

    @Test
    fun `u-turn takes priority over left or right words and fits 20 chars`() {
        val nav = NavigationFormatter.parseNotification("150 м", "Разворот налево")!!

        val maneuver = NavigationFormatter.formatManeuver(nav)
        assertEquals("<U> ", nav.arrow)
        assertEquals("<U> РАЗВОРОТ [150 м]", maneuver)
        assertFitsDisplayWithBalancedBrackets(maneuver)
    }

    @Test
    fun `slight left and slight right maneuvers are recognized`() {
        val left = NavigationFormatter.parseNotification("200 м", "Держитесь левее")!!
        val right = NavigationFormatter.parseNotification("300 м", "Держитесь правее")!!

        val leftLine = NavigationFormatter.formatManeuver(left)
        val rightLine = NavigationFormatter.formatManeuver(right)
        assertEquals("<< ЛЕВЕЕ [200 м]", leftLine)
        assertEquals("ПРАВЕЕ >> [300 м]", rightLine)
        assertFitsDisplayWithBalancedBrackets(leftLine)
        assertFitsDisplayWithBalancedBrackets(rightLine)
    }

    @Test
    fun `street named Pravdy does not falsely trigger right turn`() {
        val nav = NavigationFormatter.parseNotification("300 м", "ул. Правды")!!

        val maneuver = NavigationFormatter.formatManeuver(nav)
        assertEquals("^ ", nav.arrow)
        assertEquals("^^^ ПРЯМО [300 м]", maneuver)
        assertEquals("ул. Правды", NavigationFormatter.formatStreet(nav))
    }

    @Test
    fun `parking exit phrase with napravlenii does not falsely trigger right turn`() {
        val nav = NavigationFormatter.parseNotification(
            "Выезжайте с парковки в этом направлении: пр. Победы",
            ""
        )!!

        assertEquals("^ ", nav.arrow)
        assertEquals("Выезд с парковки", NavigationFormatter.formatManeuver(nav))
        assertEquals("пр. Победы", NavigationFormatter.formatStreet(nav))
    }

    @Test
    fun `compact distance regex prevents mid-number truncation on long prompt`() {
        val nav = NavigationFormatter.parseNotification("Через 500 м прямо по главной", "Почти на месте")!!

        val maneuver = NavigationFormatter.formatManeuver(nav)
        assertEquals("500 м", NavigationFormatter.extractCompactDistance(nav))
        assertEquals("^^^ ПРЯМО [500 м]", maneuver)
        assertEquals("Почти на месте", NavigationFormatter.formatStreet(nav))
        assertFitsDisplayWithBalancedBrackets(maneuver)
    }

    @Test
    fun `decimal kilometers are extracted properly and fit with chevrons`() {
        val straight = NavigationFormatter.parseNotification("2.4 км", "Загородное шоссе")!!
        val right = NavigationFormatter.parseNotification("2.4 км", "Поверните направо")!!

        assertEquals("2.4 км", NavigationFormatter.extractCompactDistance(straight))
        assertEquals("^^^ ПРЯМО [2.4 км]", NavigationFormatter.formatManeuver(straight))
        assertEquals("[2.4 км] НАПРАВО >>>", NavigationFormatter.formatManeuver(right))
        assertFitsDisplayWithBalancedBrackets(NavigationFormatter.formatManeuver(right))
    }

    @Test
    fun `english google maps notifications are parsed properly`() {
        val left = NavigationFormatter.parseNotification("200 m", "Turn left onto Main Street")!!
        val right = NavigationFormatter.parseNotification("1.2 km", "Turn right onto Broadway")!!
        val uturn = NavigationFormatter.parseNotification("80 m", "Make a U-turn")!!

        assertEquals("<<< НАЛЕВО [200 m]", NavigationFormatter.formatManeuver(left))
        assertEquals("[1.2 km] НАПРАВО >>>", NavigationFormatter.formatManeuver(right))
        assertEquals("<U> РАЗВОРОТ [80 m]", NavigationFormatter.formatManeuver(uturn))
        assertFitsDisplayWithBalancedBrackets(NavigationFormatter.formatManeuver(left))
        assertFitsDisplayWithBalancedBrackets(NavigationFormatter.formatManeuver(right))
        assertFitsDisplayWithBalancedBrackets(NavigationFormatter.formatManeuver(uturn))
    }

    @Test
    fun `single-line 2gis notification splits on delimiter`() {
        val nav = NavigationFormatter.parseNotification("120 м, ул. Советская", "")!!

        assertEquals("120 м", nav.line1)
        assertEquals("ул. Советская", nav.line2)
        assertEquals("^^^ ПРЯМО [120 м]", NavigationFormatter.formatManeuver(nav))
        assertEquals("ул. Советская", NavigationFormatter.formatStreet(nav))
    }

    @Test
    fun `long street names are truncated cleanly within 20 chars`() {
        val nav = NavigationFormatter.parseNotification(
            "100 м",
            "проспект Дзержинского дом 42"
        )!!

        val street = NavigationFormatter.formatStreet(nav)
        assertTrue("Expected length <= 20, got ${street.length}: '$street'", street.length <= 20)
        assertFalse(street.endsWith(" "))
    }
}
