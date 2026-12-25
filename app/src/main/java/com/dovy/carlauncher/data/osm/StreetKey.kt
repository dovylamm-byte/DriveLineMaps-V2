package com.dovy.carlauncher.data.osm

/**
 * Normalises street names so "123 Main Street", "123 main st" and "123 MAIN ST." all match:
 * lower-case words, common suffixes / directions shortened to one form.
 */
object StreetKey {
    private val short = mapOf(
        "street" to "st", "avenue" to "ave", "av" to "ave", "road" to "rd", "drive" to "dr", "boulevard" to "blvd",
        "lane" to "ln", "court" to "ct", "place" to "pl", "terrace" to "ter", "parkway" to "pkwy", "highway" to "hwy",
        "circle" to "cir", "route" to "rte", "rt" to "rte", "turnpike" to "tpke", "expressway" to "expy", "square" to "sq",
        "north" to "n", "south" to "s", "east" to "e", "west" to "w", "mount" to "mt", "saint" to "st", "fort" to "ft",
        "trail" to "trl", "way" to "way", "heights" to "hts", "point" to "pt", "center" to "ctr", "centre" to "ctr",
        "first" to "1st", "second" to "2nd", "third" to "3rd", "fourth" to "4th", "fifth" to "5th",
    )

    fun words(s: String): List<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.map { short[it] ?: it }

    fun key(s: String) = words(s).joinToString(" ")

    /** FTS query: every word must match, the last one as a prefix (typing in progress). */
    fun match(s: String): String? {
        val w = words(s)
        if (w.isEmpty()) return null
        return w.mapIndexed { i, t -> if (i == w.size - 1) "$t*" else t }.joinToString(" ")
    }
}
