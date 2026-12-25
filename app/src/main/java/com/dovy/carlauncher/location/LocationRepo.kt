package com.dovy.carlauncher.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import com.dovy.carlauncher.CarApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class Fix(
    val lat: Double,
    val lon: Double,
    val speedMps: Float,
    /** Direction of travel in degrees (0 = north). Holds the last moving value when stopped. */
    val heading: Float?,
    /** Elevation above sea level in metres. */
    val elevationM: Double?,
    val accuracyM: Float,
    val time: Long,
    val raw: Location,
)

class LocationRepo(private val app: CarApp) {
    private val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val _fix = MutableStateFlow<Fix?>(null)
    val fix: StateFlow<Fix?> = _fix
    private var lastHeading: Float? = null
    private var started = false
    private var lastSave = 0L
    @Volatile private var geoidSep: Double? = null

    // $GPGGA/$GNGGA field 11 = geoid separation (metres) for the current position
    private val nmea = android.location.OnNmeaMessageListener { msg, _ ->
        if (msg.length > 6 && msg.regionMatches(3, "GGA", 0, 3)) {
            val f = msg.split(',')
            f.getOrNull(11)?.toDoubleOrNull()?.let { geoidSep = it }
        }
    }

    // All four callbacks are implemented explicitly: Android 10 has no default methods on
    // LocationListener, so leaving them out crashes on older head units.
    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onFix(location)
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (started) return
        try {
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (lm.allProviders.contains(p)) lm.getLastKnownLocation(p)?.let { if (_fix.value == null) onFix(it) }
            }
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 0f, listener, Looper.getMainLooper())
            try { lm.addNmeaListener(nmea, android.os.Handler(Looper.getMainLooper())) } catch (e: Exception) { }
            if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 0f, listener, Looper.getMainLooper())
            }
            started = true
        } catch (e: SecurityException) {
            // permission not granted yet; MainActivity calls start() again after granting
        } catch (e: IllegalArgumentException) {
            // no GPS provider on this unit
        }
    }

    private fun onFix(loc: Location) {
        val prev = _fix.value
        // Prefer GPS: ignore coarse network fixes while GPS is fresh
        if (loc.provider == LocationManager.NETWORK_PROVIDER && prev != null &&
            prev.raw.provider == LocationManager.GPS_PROVIDER && loc.time - prev.time < 15_000
        ) return

        val speed = if (loc.hasSpeed()) loc.speed else 0f
        if (loc.hasBearing() && speed > 1.5f) lastHeading = loc.bearing

        val elevation: Double? = when {
            Build.VERSION.SDK_INT >= 34 && loc.hasMslAltitude() -> loc.mslAltitudeMeters
            // GPS altitude is above the WGS84 ellipsoid; subtract the local geoid height that the
            // GPS chip reports in its NMEA GGA sentence to get height above sea level (works anywhere).
            loc.hasAltitude() && geoidSep != null -> loc.altitude - geoidSep!!
            loc.hasAltitude() -> loc.altitude
            else -> prev?.elevationM
        }
        _fix.value = Fix(loc.latitude, loc.longitude, speed, lastHeading, elevation, loc.accuracy, loc.time, loc)

        val now = System.currentTimeMillis()
        if (now - lastSave > 60_000) {
            lastSave = now
            app.prefs.lastLat = loc.latitude
            app.prefs.lastLon = loc.longitude
        }
    }

    /** Best known position, falling back to the last saved one. */
    fun bestLatLon(): Pair<Double, Double> {
        _fix.value?.let { return it.lat to it.lon }
        if (app.prefs.hasLastLocation) return app.prefs.lastLat to app.prefs.lastLon
        return app.poi.center() ?: (39.8 to -98.6) // region centre, else middle of the US
    }
}

fun compassPoint(deg: Float): String {
    val names = arrayOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")
    return names[(((deg % 360 + 360) % 360 + 11.25) / 22.5).toInt() % 16]
}
