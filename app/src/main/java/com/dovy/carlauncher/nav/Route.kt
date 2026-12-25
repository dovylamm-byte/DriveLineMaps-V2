package com.dovy.carlauncher.nav

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class TurnKind { DEPART, STRAIGHT, SLIGHT, TURN, SHARP, UTURN, RAMP, MERGE, ARRIVE }

/** Green highway sign for a ramp: exit number, route shields text, and where it goes. */
data class ExitSign(val exit: String, val refs: String, val toward: String) {
    val spoken get() = listOfNotNull(
        exit.takeIf { it.isNotEmpty() }?.let { "exit $it" },
        listOf(refs, toward).filter { it.isNotEmpty() }.joinToString(", ").takeIf { it.isNotEmpty() }?.let { "toward $it" },
    ).joinToString(" ")
}

/** One lane at a junction: its arrows (left, through, right, slight_right…) and whether it's a lane to be in. */
data class Lane(val turns: List<String>, val recommended: Boolean)

data class Maneuver(
    val pointIdx: Int,
    val distFromStartM: Double,
    /** -180..180, negative = left. Used to rotate the arrow icon. */
    val turnDeg: Int,
    val kind: TurnKind,
    val text: String,
    val street: String,
    val sign: ExitSign? = null,
    val lanes: List<Lane>? = null,
)

/** Ramp sign labels from the map data are "\u001F exit \u001F refs \u001F destination". */
fun parseSign(name: String): ExitSign? {
    if (!name.startsWith("\u001F")) return null
    val p = name.substring(1).split("\u001F")
    return ExitSign(p.getOrElse(0) { "" }, p.getOrElse(1) { "" }, p.getOrElse(2) { "" })
}

/** Road name for showing / speaking (ramp signs become "Exit 14 · I 287 South · Mahwah"). */
fun displayName(name: String): String = parseSign(name)?.let { s ->
    listOf(s.exit.takeIf { it.isNotEmpty() }?.let { "Exit $it" } ?: "", s.refs, s.toward).filter { it.isNotEmpty() }.joinToString(" · ")
} ?: name

/** Which lanes suit a turn: left turn → lanes with a left arrow, keep right → slight_right/right/through… */
private fun lanesFor(raw: String?, kind: TurnKind, turnDeg: Int): List<Lane>? {
    if (raw.isNullOrBlank()) return null
    val lanes = raw.split("|").map { l -> l.split(";").map { it.trim().ifEmpty { "none" } } }
    if (lanes.size < 2) return null
    val left = turnDeg < 0
    val want: Set<String> = when (kind) {
        TurnKind.TURN, TurnKind.SHARP, TurnKind.UTURN ->
            if (left) setOf("left", "sharp_left", "reverse") else setOf("right", "sharp_right")
        TurnKind.SLIGHT, TurnKind.RAMP ->
            if (left) setOf("slight_left", "left", "merge_to_left") else setOf("slight_right", "right", "merge_to_right")
        else -> setOf("through", "none")
    }
    val out = lanes.map { t -> Lane(t, t.any { it in want }) }
    // keep-left/right with no slight arrows painted: the outermost lanes on that side
    return if (out.none { it.recommended }) null else out
}

/** A computed route: polyline with cumulative distance/time, plus spoken/visual maneuvers. */
class Route(
    val lat: DoubleArray,
    val lon: DoubleArray,
    val cumDistM: DoubleArray,
    val cumTimeS: DoubleArray,
    val maneuvers: List<Maneuver>,
    val destName: String,
    /** point index where each stretch starts, and that stretch's posted limit (km/h, 0 = unknown) */
    val legStart: IntArray = IntArray(0),
    val legLimitKmh: IntArray = IntArray(0),
    val legClass: IntArray = IntArray(0),
) {
    /** Which way the route goes at point [idx] (degrees), looking ~25 m ahead. */
    fun directionAt(idx: Int): Double? {
        val n = lat.size
        if (n < 2) return null
        val i = idx.coerceIn(0, n - 2)
        var j = i + 1
        while (j < n - 1 && cumDistM[j] - cumDistM[i] < 25) j++
        return bearing(lat[i], lon[i], lat[j], lon[j])
    }

    /** Posted limit at a point of the route, or null when the road isn't tagged. */
    fun limitAt(idx: Int): Int? {
        if (legStart.isEmpty()) return null
        var lo = 0; var hi = legStart.size - 1
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (legStart[m] <= idx) lo = m else hi = m - 1 }
        return legLimitKmh[lo].takeIf { it > 0 }
    }

    /** Road class at a point of the route (for estimated limits on roads with no posted limit). */
    fun classAt(idx: Int): Int? {
        if (legStart.isEmpty() || legClass.isEmpty()) return null
        var lo = 0; var hi = legStart.size - 1
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (legStart[m] <= idx) lo = m else hi = m - 1 }
        return legClass[lo]
    }

    val totalDistM get() = cumDistM.last()
    val totalTimeS get() = cumTimeS.last()

    companion object {
        private val LINK_CLASSES = setOf(2, 4, 6, 8, 10)
        private val HIGHWAY_CLASSES = setOf(1, 3)

        fun build(geo: RouteGraph.Geometry, destName: String): Route {
            val n = geo.lat.size
            val cum = DoubleArray(n)
            for (i in 1 until n) cum[i] = cum[i - 1] + approxDist(geo.lat[i - 1], geo.lon[i - 1], geo.lat[i], geo.lon[i])
            val mans = ArrayList<Maneuver>()
            val legs = geo.legs
            val firstName = legs.firstOrNull()?.name?.let { displayName(it) } ?: ""
            mans += Maneuver(0, 0.0, 0, TurnKind.DEPART,
                if (firstName.isNotEmpty()) "Head ${heading8(bearingAt(geo, 0, true))} on $firstName" else "Head ${heading8(bearingAt(geo, 0, true))}",
                firstName)

            var prevName = firstName
            var prevClass = legs.firstOrNull()?.roadClass ?: 0
            for (li in 1 until legs.size) {
                val leg = legs[li]
                val idx = leg.startIdx
                if (idx <= 0 || idx >= n - 1) { prevClass = leg.roadClass; continue }
                val rawName = leg.name
                val sign = parseSign(rawName)
                val name = displayName(rawName)
                val legEnd = if (li + 1 < legs.size) legs[li + 1].startIdx else n - 1
                val bin = bearingAt(geo, idx, false, cum, legs[li - 1].startIdx)
                val bout = bearingAt(geo, idx, true, cum, legEnd)
                val turn = norm180(bout - bin)
                val at = abs(turn)
                val toLink = leg.roadClass in LINK_CLASSES && prevClass !in LINK_CLASSES
                val merge = prevClass in LINK_CLASSES && leg.roadClass in HIGHWAY_CLASSES
                val nameChanged = name != prevName

                val emit = when {
                    toLink -> true
                    merge -> name.isNotEmpty()
                    !nameChanged -> at >= 60
                    name.isEmpty() -> at >= 40          // unnamed connector: only real turns
                    else -> true
                }
                if (emit) {
                    val side = if (turn < 0) "left" else "right"
                    val onto = if (name.isNotEmpty()) " onto $name" else ""
                    val (kind, text) = when {
                        toLink && sign != null && sign.exit.isNotEmpty() -> TurnKind.RAMP to "Take ${sign.spoken}"
                        toLink && sign != null -> TurnKind.RAMP to ((if (at >= 15) "Take the ramp on the $side " else "Take the ramp ") + sign.spoken)
                        toLink -> TurnKind.RAMP to (if (at >= 15) "Take the ramp on the $side" else "Take the ramp") +
                            (if (name.isNotEmpty()) " toward $name" else "")
                        merge -> TurnKind.MERGE to "Merge onto $name"
                        at >= 165 -> TurnKind.UTURN to "Make a U-turn$onto"
                        at >= 120 -> TurnKind.SHARP to "Sharp $side$onto"
                        at >= 50 -> TurnKind.TURN to "Turn $side$onto"
                        at >= 20 -> TurnKind.SLIGHT to (if (leg.roadClass in HIGHWAY_CLASSES || prevClass in HIGHWAY_CLASSES) "Keep $side$onto" else "Slight $side$onto")
                        else -> TurnKind.STRAIGHT to "Continue$onto"
                    }
                    if (!(kind == TurnKind.STRAIGHT && (!nameChanged || name == mans.last().street))) {
                        val m = Maneuver(idx, cum[idx], turn.roundToInt(), kind, text, name,
                            sign = if (toLink) sign else null,
                            lanes = lanesFor(legs[li - 1].lanes, kind, turn.roundToInt()))
                        val last = mans.last()
                        // Two junctions a few metres apart (divided roads, offset corners) read as one turn
                        if (last.kind != TurnKind.DEPART && cum[idx] - last.distFromStartM < 30 &&
                            (last.turnDeg < 0) == (turn < 0)) mans[mans.size - 1] = m
                        else mans += m
                    }
                }
                prevName = name
                prevClass = leg.roadClass
            }
            mans += Maneuver(n - 1, cum[n - 1], 0, TurnKind.ARRIVE, "Arrive at $destName", destName)
            return Route(geo.lat, geo.lon, cum, geo.cumTimeS, mans, destName,
                IntArray(legs.size) { legs[it].startIdx }, fillLimits(legs), IntArray(legs.size) { legs[it].roadClass })
        }

        /**
         * OSM often tags the limit on only some pieces of a road. An untagged piece takes the limit of the
         * neighbouring piece of the same road (same name and class), first from behind, then from ahead.
         */
        internal fun fillLimits(legs: List<RouteGraph.Leg>): IntArray {
            val out = IntArray(legs.size) { legs[it].limitKmh }
            fun same(a: Int, b: Int) = legs[a].name.isNotEmpty() && legs[a].name == legs[b].name && legs[a].roadClass == legs[b].roadClass
            for (i in 1 until legs.size) if (out[i] == 0 && out[i - 1] > 0 && same(i, i - 1)) out[i] = out[i - 1]
            for (i in legs.size - 2 downTo 0) if (out[i] == 0 && out[i + 1] > 0 && same(i, i + 1)) out[i] = out[i + 1]
            return out
        }

        /** Bearing leaving (out=true) or entering point idx, measured over ~20 m for stability. */
        private fun bearingAt(geo: RouteGraph.Geometry, idx: Int, out: Boolean, cum: DoubleArray? = null, bound: Int = -1): Double {
            val n = geo.lat.size
            var j = idx
            if (out) {
                val lim = if (bound > idx) bound else n - 1
                do { j++ } while (j < lim && cum != null && cum[j] - cum[idx] < 20)
                j = min(j, n - 1)
                return bearing(geo.lat[idx], geo.lon[idx], geo.lat[j], geo.lon[j])
            } else {
                val lim = if (bound in 0 until idx) bound else 0
                do { j-- } while (j > lim && cum != null && cum[idx] - cum[j] < 20)
                j = max(j, 0)
                return bearing(geo.lat[j], geo.lon[j], geo.lat[idx], geo.lon[idx])
            }
        }
    }
}

fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
    val dl = Math.toRadians(lon2 - lon1)
    val y = sin(dl) * cos(p2)
    val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
    return (Math.toDegrees(atan2(y, x)) + 360) % 360
}

fun norm180(d: Double): Double { var x = d % 360; if (x > 180) x -= 360; if (x < -180) x += 360; return x }

fun heading8(deg: Double): String =
    arrayOf("north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest")[(((deg + 22.5) % 360) / 45).toInt()]

/** Where the car is along the route. */
data class Progress(
    val idx: Int,
    val alongM: Double,
    val offRouteM: Double,
    val remainingM: Double,
    val remainingS: Double,
    val next: Maneuver?,
    val toNextM: Double,
)

fun Route.locate(lat: Double, lon: Double, hint: Int): Progress {
    val kx = 111_195.0 * cos(Math.toRadians(lat)); val ky = 111_195.0
    var best = Double.MAX_VALUE; var bestI = hint; var bestT = 0.0
    val from = max(0, hint - 10); val to = min(this.lat.size - 2, hint + 400)
    fun scan(a: Int, b: Int) {
        for (i in a..b) {
            val ax = (this.lon[i] - lon) * kx; val ay = (this.lat[i] - lat) * ky
            val bx = (this.lon[i + 1] - lon) * kx; val by = (this.lat[i + 1] - lat) * ky
            val dx = bx - ax; val dy = by - ay
            val l2 = dx * dx + dy * dy
            val t = if (l2 <= 0) 0.0 else ((-ax * dx - ay * dy) / l2).coerceIn(0.0, 1.0)
            val qx = ax + t * dx; val qy = ay + t * dy
            val d = sqrt(qx * qx + qy * qy)
            if (d < best) { best = d; bestI = i; bestT = t }
        }
    }
    if (this.lat.size >= 2) {
        scan(from, to)
        if (best > 100) scan(0, this.lat.size - 2) // lost the thread: full scan
    }
    val i = min(bestI, this.lat.size - 1)
    val along = cumDistM[i] + if (i + 1 < cumDistM.size) bestT * (cumDistM[i + 1] - cumDistM[i]) else 0.0
    val tAlong = cumTimeS[i] + if (i + 1 < cumTimeS.size) bestT * (cumTimeS[i + 1] - cumTimeS[i]) else 0.0
    val next = maneuvers.firstOrNull { it.distFromStartM > along + 5 }
    return Progress(i, along, if (best == Double.MAX_VALUE) 0.0 else best, totalDistM - along, max(0.0, totalTimeS - tAlong), next,
        (next?.distFromStartM ?: totalDistM) - along)
}

/** Set from the user's unit choice (Units.load). */
object DistanceUnits { @Volatile var metric = false }

/** Feet/miles, or metres/km when metric is chosen. */
fun formatDistance(m: Double): String {
    if (DistanceUnits.metric) return when {
        m < 950 -> "${(m / 10).roundToInt() * 10} m"
        m < 10_000 -> "%.1f km".format(m / 1000)
        else -> "${(m / 1000).roundToInt()} km"
    }
    val mi = m / 1609.344
    return when {
        mi < 0.1 -> "${(m * 3.28084 / 50).roundToInt() * 50} ft"
        mi < 10 -> "%.1f mi".format(mi)
        else -> "${mi.roundToInt()} mi"
    }
}

fun spokenDistance(m: Double): String {
    if (DistanceUnits.metric) return when {
        m < 950 -> "${((m / 50).roundToInt() * 50).coerceAtLeast(50)} meters"
        m < 1500 -> "1 kilometer"
        else -> "${(m / 1000).roundToInt()} kilometers"
    }
    val mi = m / 1609.344
    return when {
        mi < 0.1 -> "${(m * 3.28084 / 100).roundToInt().coerceAtLeast(1) * 100} feet"
        mi < 0.35 -> "a quarter mile"
        mi < 0.65 -> "half a mile"
        mi < 1.2 -> "1 mile"
        else -> "${mi.roundToInt()} miles"
    }
}

fun formatDuration(s: Double): String {
    val min = (s / 60).roundToInt()
    return if (min < 60) "$min min" else "${min / 60} hr ${min % 60} min"
}
