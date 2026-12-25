package com.dovy.carlauncher.ui

import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/** Offline sunrise/sunset (NOAA-style sunrise equation, accurate to a couple of minutes). */
object Sun {
    private fun rad(d: Double) = d * PI / 180
    private fun deg(r: Double) = r * 180 / PI

    /** Returns (sunriseMillis, sunsetMillis) UTC epoch for the given local date, or null in polar day/night. */
    fun times(date: LocalDate, lat: Double, lon: Double): Pair<Long, Long>? {
        val jDate = date.toEpochDay() + 2440588.0 // Julian day at noon UTC
        val n = Math.round(jDate - 2451545.0 + 0.0008).toDouble()
        val jStar = n - lon / 360.0
        val m = (357.5291 + 0.98560028 * jStar) % 360
        val c = 1.9148 * sin(rad(m)) + 0.02 * sin(rad(2 * m)) + 0.0003 * sin(rad(3 * m))
        val lambda = (m + c + 180 + 102.9372) % 360
        val jTransit = 2451545.0 + jStar + 0.0053 * sin(rad(m)) - 0.0069 * sin(rad(2 * lambda))
        val decl = asin(sin(rad(lambda)) * sin(rad(23.4397)))
        val cosW = (sin(rad(-0.833)) - sin(rad(lat)) * sin(decl)) / (cos(rad(lat)) * cos(decl))
        if (cosW < -1 || cosW > 1) return null
        val w = deg(acos(cosW))
        fun toMillis(j: Double) = ((j - 2440587.5) * 86_400_000).roundToLong()
        return toMillis(jTransit - w / 360) to toMillis(jTransit + w / 360)
    }

    fun isDay(nowMillis: Long, date: LocalDate, lat: Double, lon: Double): Boolean {
        val t = times(date, lat, lon) ?: return date.monthValue in 4..9
        return nowMillis in t.first until t.second
    }
}
