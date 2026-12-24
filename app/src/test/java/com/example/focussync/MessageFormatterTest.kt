package com.example.focussync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageFormatterTest {

    @Test
    fun `telegram notification is parsed and formatted cleanly`() {
        val msg = MessageFormatter.parseNotification(
            packageName = "org.telegram.messenger",
            rawTitle = "Иван",
            rawText = "Буду через 10 мин",
            isGroupSummary = false,
            timestamp = 1000L
        )
        assertNotNull(msg)
        msg!!

        assertEquals("TG", msg.appTag)
        assertEquals("Телеграм", msg.appSpokenName)
        assertEquals("[TG] Иван", MessageFormatter.formatDisplayLine1(msg))
        assertEquals("Буду через 10 мин", MessageFormatter.formatDisplayLine2(msg))
        assertEquals("Сообщение из Телеграм от Иван: Буду через 10 мин", MessageFormatter.buildSpokenText(msg))
    }

    @Test
    fun `whatsapp and vk packages are supported`() {
        val wa = MessageFormatter.parseNotification("com.whatsapp", "Анна", "Купи молока")!!
        val vk = MessageFormatter.parseNotification("com.vkontakte.android", "Сергей", "Выхожу")!!

        assertEquals("[WA] Анна", MessageFormatter.formatDisplayLine1(wa))
        assertEquals("[VK] Сергей", MessageFormatter.formatDisplayLine1(vk))
        assertTrue(MessageFormatter.buildSpokenText(wa).contains("Ватсап"))
        assertTrue(MessageFormatter.buildSpokenText(vk).contains("ВКонтакте"))
    }

    @Test
    fun `group summary notifications are ignored`() {
        val msg = MessageFormatter.parseNotification(
            packageName = "org.telegram.messenger",
            rawTitle = "Telegram",
            rawText = "3 новых сообщения из 2 чатов",
            isGroupSummary = true
        )
        assertNull(msg)
    }

    @Test
    fun `system service notifications are ignored`() {
        assertNull(MessageFormatter.parseNotification("com.whatsapp", "WhatsApp", "Checking for new messages"))
        assertNull(MessageFormatter.parseNotification("org.telegram.messenger", "Telegram", "Подключение..."))
        assertNull(MessageFormatter.parseNotification("com.whatsapp", "WhatsApp", "5 новых сообщений"))
    }

    @Test
    fun `unsupported package is ignored`() {
        assertFalse(MessageFormatter.isSupportedMessenger("com.android.systemui"))
        assertNull(MessageFormatter.parseNotification("com.android.systemui", "System", "Battery full"))
    }

    @Test
    fun `multiline message is normalized and truncated cleanly to 20 chars`() {
        val msg = MessageFormatter.parseNotification(
            packageName = "org.telegram.messenger",
            rawTitle = "Алексей Петрович Сидоров",
            rawText = "Привет!\nЗаедешь сегодня\nв автосервис после шести?"
        )!!

        val line1 = MessageFormatter.formatDisplayLine1(msg)
        val line2 = MessageFormatter.formatDisplayLine2(msg)

        assertTrue("Line 1 too long: '$line1'", line1.length <= MessageFormatter.MAX_LINE_LENGTH)
        assertTrue("Line 2 too long: '$line2'", line2.length <= MessageFormatter.MAX_LINE_LENGTH)
        assertTrue("Expected ellipsis on long message: '$line2'", line2.endsWith(".."))
        assertFalse("Spoken text must not contain raw newlines", MessageFormatter.buildSpokenText(msg).contains("\n"))
    }

    @Test
    fun `very long message is capped for TTS readout`() {
        val longText = "А".repeat(500)
        val msg = MessageFormatter.parseNotification("org.telegram.messenger", "Бот", longText)!!
        val spoken = MessageFormatter.buildSpokenText(msg)

        assertTrue(spoken.length <= MessageFormatter.MAX_SPOKEN_LENGTH + 40)
    }
}
