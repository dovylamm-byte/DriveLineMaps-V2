package com.dovy.carlauncher.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The user's unit choices, mirrored from Prefs. Backed by Compose state so every screen
 * updates instantly; also safe to read from background code (voice, overlay).
 */
object Units {
    var metric by mutableStateOf(false)      // km/h, km, m
    var celsius by mutableStateOf(false)
    var pressure by mutableStateOf("psi")    // psi | bar | kpa
    var clock24 by mutableStateOf(false)

    fun load(p: Prefs) {
        metric = p.speedUnit == "kmh"; com.dovy.carlauncher.nav.DistanceUnits.metric = metric; celsius = p.tempUnit == "c"; pressure = p.pressureUnit; clock24 = p.clock24
    }

    // speed
    fun speed(mps: Float): Int = (mps * if (metric) 3.6f else 2.23694f).roundToInt()
    val speedLabel get() = if (metric) "km/h" else "mph"
    /** A posted limit (km/h in the map data) in the display unit: 89 km/h → 55 mph. */
    fun speedFromKmh(kmh: Int): Int = if (metric) kmh else (kmh / 1.609344).roundToInt()

    // elevation
    fun elevation(m: Double): String = if (metric) "%,d m".format(m.roundToInt()) else "%,d ft".format((m * 3.28084).roundToInt())

    // temperature (sources give °F for weather/engine, °C for tire sensors)
    fun tempFromF(f: Int): String = if (celsius) "${((f - 32) * 5 / 9.0).roundToInt()}°" else "$f°"
    fun tempFromC(c: Float): String = if (celsius) "${c.roundToInt()}°C" else "${(c * 9 / 5 + 32).roundToInt()}°F"
    fun tempNumFromF(f: Int): Int = if (celsius) ((f - 32) * 5 / 9.0).roundToInt() else f

    // wind (weather comes in mph)
    fun windFromMph(mph: Int): String = if (metric) "${(mph * 1.609344).roundToInt()} km/h" else "$mph mph"

    // tire pressure (stored internally in psi)
    fun pressure(psi: Float, decimals: Boolean = true): String = when (pressure) {
        "bar" -> "%.2f".format(Locale.US, psi / 14.5038f)
        "kpa" -> "${(psi * 6.894757f).roundToInt()}"
        else -> if (decimals) "%.1f".format(Locale.US, psi) else "${psi.roundToInt()}"
    }
    val pressureLabel get() = when (pressure) { "bar" -> "bar"; "kpa" -> "kPa"; else -> "psi" }
    /** Step used by the +/- threshold buttons, in psi. */
    val pressureStepPsi get() = when (pressure) { "bar" -> 1.45038f; "kpa" -> 1.45038f; else -> 1f }

    // clock
    val clockPattern get() = if (clock24) "H:mm" else "h:mm"
    val clockFull: DateTimeFormatter get() = DateTimeFormatter.ofPattern(if (clock24) "H:mm" else "h:mm a")
}
