package com.example.focussync

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.roundToInt

object WeatherRepository {
    private const val TAG = "WeatherRepository"
    private const val PREFS_NAME = "FocusSyncWeatherPrefs"
    private const val KEY_WEATHER_TEXT = "weather_text"
    private const val KEY_WEATHER_TS = "weather_timestamp"
    private const val KEY_LAST_LAT = "last_lat"
    private const val KEY_LAST_LON = "last_lon"

    private const val CACHE_FRESH_MS = 30 * 60 * 1000L       // 30 minutes
    private const val CACHE_MAX_STALE_MS = 3 * 60 * 60 * 1000L // 3 hours
    private const val CONNECT_TIMEOUT_MS = 4000
    private const val READ_TIMEOUT_MS = 4000

    fun getCachedWeather(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val text = prefs.getString(KEY_WEATHER_TEXT, null) ?: return null
        val ts = prefs.getLong(KEY_WEATHER_TS, 0L)
        val age = System.currentTimeMillis() - ts
        return if (age in 0..CACHE_MAX_STALE_MS) text else null
    }

    suspend fun getFreshWeather(context: Context): String? = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cachedText = prefs.getString(KEY_WEATHER_TEXT, null)
        val cachedTs = prefs.getLong(KEY_WEATHER_TS, 0L)
        val age = System.currentTimeMillis() - cachedTs

        if (!cachedText.isNullOrEmpty() && age in 0..CACHE_FRESH_MS) {
            return@withContext cachedText
        }

        val coords = resolveCoordinates(context) ?: return@withContext getCachedWeather(context)
        val (lat, lon) = coords

        val fetched = fetchFromOpenMeteo(lat, lon)
        if (fetched != null) {
            prefs.edit()
                .putString(KEY_WEATHER_TEXT, fetched)
                .putLong(KEY_WEATHER_TS, System.currentTimeMillis())
                .apply()
            return@withContext fetched
        }

        return@withContext getCachedWeather(context)
    }

    @SuppressLint("MissingPermission")
    private fun resolveCoordinates(context: Context): Pair<Double, Double>? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (hasCoarse || hasFine) {
            try {
                val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                if (lm != null) {
                    val providers = listOf(
                        LocationManager.NETWORK_PROVIDER,
                        LocationManager.GPS_PROVIDER,
                        LocationManager.PASSIVE_PROVIDER
                    )
                    var best: Location? = null
                    for (provider in providers) {
                        val loc = try {
                            lm.getLastKnownLocation(provider)
                        } catch (_: Exception) {
                            null
                        }
                        if (loc != null && (best == null || loc.time > best.time)) {
                            best = loc
                        }
                    }
                    if (best != null) {
                        prefs.edit()
                            .putString(KEY_LAST_LAT, best.latitude.toString())
                            .putString(KEY_LAST_LON, best.longitude.toString())
                            .apply()
                        return best.latitude to best.longitude
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read last known location", e)
            }
        }

        val savedLat = prefs.getString(KEY_LAST_LAT, null)?.toDoubleOrNull()
        val savedLon = prefs.getString(KEY_LAST_LON, null)?.toDoubleOrNull()
        return if (savedLat != null && savedLon != null) savedLat to savedLon else null
    }

    private fun fetchFromOpenMeteo(lat: Double, lon: Double): String? {
        var connection: HttpURLConnection? = null
        return try {
            val urlStr = String.format(
                Locale.US,
                "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code&timezone=auto",
                lat,
                lon
            )
            connection = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
            }

            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Open-Meteo HTTP ${connection.responseCode}")
                return null
            }

            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val current = JSONObject(body).getJSONObject("current")
            val temp = current.getDouble("temperature_2m")
            val code = current.getInt("weather_code")

            formatWeather(temp, code)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch weather from Open-Meteo", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    internal fun formatWeather(temperatureCelsius: Double, weatherCode: Int): String {
        val rounded = temperatureCelsius.roundToInt()
        val tempStr = if (rounded > 0) "+${rounded}°C" else "${rounded}°C"
        val condition = mapWmoCodeToShortRussian(weatherCode)
        return if (condition.isNotEmpty()) "$tempStr $condition" else tempStr
    }

    internal fun mapWmoCodeToShortRussian(code: Int): String = when (code) {
        0 -> "Ясно"
        1, 2 -> "Облачно"
        3 -> "Пасмурно"
        45, 48 -> "Туман"
        51, 53, 55, 56, 57 -> "Морось"
        61, 63, 65, 66, 67, 80, 81, 82 -> "Дождь"
        71, 73, 75, 77, 85, 86 -> "Снег"
        95, 96, 99 -> "Гроза"
        else -> ""
    }
}
