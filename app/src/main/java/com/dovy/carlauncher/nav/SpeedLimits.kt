package com.dovy.carlauncher.nav

/**
 * Typical limits by road type, used only when a road has no posted limit in the map and the user
 * turned on estimates. Shown greyed out and never used for the over-limit warning.
 * Classes follow PackBuilder: 1 motorway, 3 trunk, 5 primary, 7 secondary, 9 tertiary,
 * 11 unclassified, 12 residential, 13 living street; even numbers are ramps/links (no estimate).
 */
object SpeedLimits {
    private const val MPH = 1.609344

    fun estimateKmh(roadClass: Int, metric: Boolean): Int? {
        if (metric) return when (roadClass) {
            1 -> 110; 3 -> 90; 5 -> 70; 7 -> 60; 9 -> 50; 11 -> 50; 12 -> 50; 13 -> 20
            else -> null
        }
        val mph = when (roadClass) {
            1 -> 65; 3 -> 55; 5 -> 45; 7 -> 40; 9 -> 35; 11 -> 30; 12 -> 25; 13 -> 15
            else -> return null
        }
        return Math.round(mph * MPH).toInt()
    }
}
