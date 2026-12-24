package com.example.focussync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherFormatterTest {

    @Test
    fun `positive temperatures include plus sign and round properly`() {
        assertEquals("+14°C Ясно", WeatherRepository.formatWeather(14.4, 0))
        assertEquals("+15°C Ясно", WeatherRepository.formatWeather(14.6, 0))
    }

    @Test
    fun `zero temperature has no sign`() {
        assertEquals("0°C Облачно", WeatherRepository.formatWeather(0.2, 2))
        assertEquals("0°C Пасмурно", WeatherRepository.formatWeather(-0.3, 3))
    }

    @Test
    fun `negative temperatures keep minus sign`() {
        assertEquals("-12°C Снег", WeatherRepository.formatWeather(-11.6, 71))
        assertEquals("-25°C Ясно", WeatherRepository.formatWeather(-25.1, 0))
    }

    @Test
    fun `unknown wmo code falls back to temperature only`() {
        assertEquals("+7°C", WeatherRepository.formatWeather(7.0, 999))
    }

    @Test
    fun `all mapped wmo weather codes produce compact russian labels`() {
        val cases = mapOf(
            0 to "Ясно",
            1 to "Облачно",
            2 to "Облачно",
            3 to "Пасмурно",
            45 to "Туман",
            48 to "Туман",
            51 to "Морось",
            61 to "Дождь",
            80 to "Дождь",
            71 to "Снег",
            85 to "Снег",
            95 to "Гроза"
        )

        for ((code, expected) in cases) {
            assertEquals("Code $code mismatch", expected, WeatherRepository.mapWmoCodeToShortRussian(code))
            val formatted = WeatherRepository.formatWeather(-18.0, code)
            assertTrue(
                "Formatted weather '$formatted' should easily fit 4.2\" display line",
                formatted.length <= 15
            )
        }
    }
}
