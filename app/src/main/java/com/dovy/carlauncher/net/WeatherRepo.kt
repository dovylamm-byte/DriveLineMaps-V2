package com.dovy.carlauncher.net

import com.dovy.carlauncher.CarApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class WeatherNow(val tempF: Int, val feelsF: Int, val code: Int, val windMph: Int, val humidity: Int, val isDay: Boolean)
data class WeatherHour(val label: String, val tempF: Int, val code: Int, val pop: Int, val isDay: Boolean)
data class WeatherDay(val label: String, val hiF: Int, val loF: Int, val code: Int, val pop: Int)
data class WeatherReport(
    val place: String, val lat: Double, val lon: Double,
    val now: WeatherNow, val hours: List<WeatherHour>, val days: List<WeatherDay>, val fetchedAt: Long,
)

/** Weather from Open-Meteo (free, no API key). Only works while the unit has internet. */
class WeatherRepo(private val app: CarApp) {
    private val _report = MutableStateFlow<WeatherReport?>(null)
    val report: StateFlow<WeatherReport?> = _report
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading
    private var job: Job? = null

    fun startAutoRefresh() {
        if (job != null) return
        job = app.scope.launch {
            // refresh every 20 min, or as soon as we come online after being offline
            var lastOk = 0L
            while (isActive) {
                val online = app.connectivity.online.value
                if (online && System.currentTimeMillis() - lastOk > 20 * 60_000) {
                    if (refresh()) lastOk = System.currentTimeMillis()
                }
                delay(30_000)
            }
        }
    }

    /** Refreshes for the pinned place, or the current location when nothing is pinned. */
    suspend fun refresh(): Boolean {
        val pinned = app.prefs.weatherPlace?.split("|")
        return if (pinned != null && pinned.size == 3) {
            fetch(pinned[1].toDouble(), pinned[2].toDouble(), pinned[0])
        } else {
            val (lat, lon) = app.location.bestLatLon()
            val name = app.poi.nearestPlaceName(lat, lon) ?: "Current location"
            fetch(lat, lon, name)
        }
    }

    suspend fun fetch(lat: Double, lon: Double, name: String): Boolean {
        if (!app.connectivity.online.value) {
            _error.value = "Weather needs an internet connection."
            return false
        }
        _loading.value = true
        return try {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f".format(java.util.Locale.US, lat, lon) +
                "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,relative_humidity_2m,is_day" +
                "&hourly=temperature_2m,weather_code,precipitation_probability,is_day" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                "&temperature_unit=fahrenheit&wind_speed_unit=mph&timezone=auto&forecast_days=7"
            val j = JSONObject(Http.get(url))
            val cur = j.getJSONObject("current")
            val now = WeatherNow(
                cur.getDouble("temperature_2m").toInt(), cur.getDouble("apparent_temperature").toInt(),
                cur.getInt("weather_code"), cur.getDouble("wind_speed_10m").toInt(),
                cur.getInt("relative_humidity_2m"), cur.optInt("is_day", 1) == 1,
            )
            val h = j.getJSONObject("hourly")
            val ht = h.getJSONArray("time")
            val nowTime = LocalDateTime.parse(cur.getString("time")).withMinute(0)
            val hourFmt = DateTimeFormatter.ofPattern("h a")
            val hours = mutableListOf<WeatherHour>()
            for (i in 0 until ht.length()) {
                val t = LocalDateTime.parse(ht.getString(i))
                if (t.isBefore(nowTime)) continue
                if (hours.size >= 24) break
                hours += WeatherHour(
                    if (hours.isEmpty()) "Now" else t.format(hourFmt),
                    h.getJSONArray("temperature_2m").getDouble(i).toInt(),
                    h.getJSONArray("weather_code").getInt(i),
                    h.getJSONArray("precipitation_probability").optInt(i, 0),
                    h.getJSONArray("is_day").optInt(i, 1) == 1,
                )
            }
            val d = j.getJSONObject("daily")
            val dt = d.getJSONArray("time")
            val dayFmt = DateTimeFormatter.ofPattern("EEE")
            val days = (0 until dt.length()).map { i ->
                val date = LocalDate.parse(dt.getString(i))
                WeatherDay(
                    if (i == 0) "Today" else date.format(dayFmt),
                    d.getJSONArray("temperature_2m_max").getDouble(i).toInt(),
                    d.getJSONArray("temperature_2m_min").getDouble(i).toInt(),
                    d.getJSONArray("weather_code").getInt(i),
                    d.getJSONArray("precipitation_probability_max").optInt(i, 0),
                )
            }
            _report.value = WeatherReport(name, lat, lon, now, hours, days, System.currentTimeMillis())
            _error.value = null
            true
        } catch (e: Exception) {
            _error.value = "Couldn't load weather (${e.message})"
            false
        } finally {
            _loading.value = false
        }
    }
}

/** WMO weather code -> short description. */
fun weatherText(code: Int): String = when (code) {
    0 -> "Clear"
    1 -> "Mostly clear"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45, 48 -> "Fog"
    51, 53, 55 -> "Drizzle"
    56, 57 -> "Freezing drizzle"
    61 -> "Light rain"
    63 -> "Rain"
    65 -> "Heavy rain"
    66, 67 -> "Freezing rain"
    71 -> "Light snow"
    73 -> "Snow"
    75 -> "Heavy snow"
    77 -> "Snow grains"
    80, 81 -> "Showers"
    82 -> "Heavy showers"
    85, 86 -> "Snow showers"
    95 -> "Thunderstorms"
    96, 99 -> "Thunderstorms, hail"
    else -> "—"
}
