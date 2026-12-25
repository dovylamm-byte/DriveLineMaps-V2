package com.dovy.carlauncher.service

import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.dovy.carlauncher.CarApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Two ways the car can tell us it's dark:
 *  1. Headlights: the radio's ILL / illumination wire is tied to the dash-light circuit. ATOTO's
 *     firmware reacts to it by switching Android into night mode, which we can watch.
 *  2. A light sensor in the head unit itself, if it has one (many don't).
 * Settings → Display shows both live so you can see which one your unit actually reports.
 */
class LightSignals(private val app: CarApp) {
    private val _systemNight = MutableStateFlow(isSystemNight(app.resources.configuration))
    /** Android's night mode, which ATOTO units typically follow from the headlight (ILL) wire. */
    val systemNight: StateFlow<Boolean> = _systemNight

    private val _lux = MutableStateFlow<Float?>(null)
    /** Head-unit light sensor reading, or null if there's no sensor. */
    val lux: StateFlow<Float?> = _lux
    private val _sensorDark = MutableStateFlow(false)
    /** Light-sensor verdict with hysteresis, so passing under a bridge doesn't flip the theme. */
    val sensorDark: StateFlow<Boolean> = _sensorDark

    private val _headlights = MutableStateFlow(false)
    /** Best answer to "are the headlights on?": the learned signal if taught, else Android night mode. */
    val headlights: StateFlow<Boolean> = _headlights
    private var observer: ContentObserver? = null

    val hasLightSensor: Boolean
    private var darkSince = 0L
    private var brightSince = 0L

    init {
        app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(c: Configuration) {
                val n = isSystemNight(c)
                if (n != _systemNight.value) { _systemNight.value = n; refreshHeadlights() }
            }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {}
        })
        val sm = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val light = sm.getDefaultSensor(Sensor.TYPE_LIGHT)
        hasLightSensor = light != null
        if (light != null) {
            sm.registerListener(object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) = onLux(e.values[0])
                override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            }, light, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    /** (Re)start watching the learned headlight signal. Called on startup and after teaching. */
    fun watchHeadlights() {
        observer?.let { app.contentResolver.unregisterContentObserver(it) }
        observer = null
        val uri = uriFor(app.prefs.headlightKey)
        if (uri != null) {
            val o = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = refreshHeadlights()
            }
            try { app.contentResolver.registerContentObserver(uri, false, o); observer = o } catch (e: Exception) { }
        }
        refreshHeadlights()
    }

    /** Also polled every few seconds, because some head units change the value without notifying. */
    fun startPolling() {
        app.scope.launch { while (true) { delay(4000); refreshHeadlights() } }
    }

    fun refreshHeadlights() {
        val key = app.prefs.headlightKey
        val on = if (key.isEmpty()) _systemNight.value else {
            val v = read(key)
            val onV = app.prefs.headlightOnValue; val offV = app.prefs.headlightOffValue
            when {
                v == null -> _headlights.value
                v == onV -> true
                v == offV -> false
                else -> {
                    // numeric value in between (e.g. brightness): pick whichever it's closer to
                    val x = v.toDoubleOrNull(); val a = onV.toDoubleOrNull(); val b = offV.toDoubleOrNull()
                    if (x != null && a != null && b != null) Math.abs(x - a) < Math.abs(x - b) else _headlights.value
                }
            }
        }
        if (on != _headlights.value) { _headlights.value = on; app.updateDayNight() }
    }

    /** Every readable system/global setting plus Android's night flag: used to discover the headlight signal. */
    fun snapshot(): Map<String, String> {
        val out = HashMap<String, String>()
        table(Settings.System.CONTENT_URI, "system", out)
        table(Settings.Global.CONTENT_URI, "global", out)
        out["android|night_mode"] = if (isSystemNight(app.resources.configuration)) "1" else "0"
        return out
    }

    fun read(key: String): String? {
        val (tag, name) = key.split('|', limit = 2).let { if (it.size == 2) it[0] to it[1] else return null }
        return try {
            when (tag) {
                "system" -> Settings.System.getString(app.contentResolver, name)
                "global" -> Settings.Global.getString(app.contentResolver, name)
                "android" -> if (isSystemNight(app.resources.configuration)) "1" else "0"
                else -> null
            }
        } catch (e: Exception) { null }
    }

    private fun uriFor(key: String): Uri? {
        val p = key.split('|', limit = 2)
        if (p.size != 2) return null
        return when (p[0]) {
            "system" -> Settings.System.getUriFor(p[1])
            "global" -> Settings.Global.getUriFor(p[1])
            else -> null
        }
    }

    private fun table(uri: Uri, tag: String, out: MutableMap<String, String>) {
        try {
            app.contentResolver.query(uri, arrayOf("name", "value"), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(0) ?: continue
                    out["$tag|$n"] = c.getString(1) ?: ""
                }
            }
        } catch (e: Exception) { }
    }

    private fun onLux(v: Float) {
        _lux.value = v
        val now = System.currentTimeMillis()
        // dark below 15 lux, bright above 60 lux, each held for 8 seconds before switching
        if (v < 15f) { brightSince = 0; if (darkSince == 0L) darkSince = now } else darkSince = 0
        if (v > 60f) { if (brightSince == 0L) brightSince = now } else brightSince = 0
        val dark = when {
            !_sensorDark.value && darkSince != 0L && now - darkSince > 8_000 -> true
            _sensorDark.value && brightSince != 0L && now - brightSince > 8_000 -> false
            else -> _sensorDark.value
        }
        if (dark != _sensorDark.value) { _sensorDark.value = dark; app.updateDayNight() }
    }

    private fun isSystemNight(c: Configuration) =
        (c.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}
