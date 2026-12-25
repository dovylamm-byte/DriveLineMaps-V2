package com.dovy.carlauncher.nav

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Routing across every installed map region at once (e.g. New Jersey + New York).
 * Each region's graph stays separate; where a road crosses from one region into the next, Geofabrik
 * extracts both contain the same OpenStreetMap node at identical coordinates. Those shared nodes become
 * zero-cost "portals" so a route can drive out of one region's graph and into the next.
 */
class RouteNet(val graphs: List<RouteGraph>) {
    private val offset = IntArray(graphs.size + 1).also { o -> for (i in graphs.indices) o[i + 1] = o[i] + graphs[i].nodeCount }
    private val vmax = graphs.maxOf { it.vmax }

    private fun gi(gid: Int): Int { var i = 0; while (gid >= offset[i + 1]) i++; return i }

    // ---------------------------------------------------------------- portals between regions
    private val bbox: List<IntArray> by lazy {
        graphs.map { g ->
            var a0 = Int.MAX_VALUE; var a1 = Int.MIN_VALUE; var o0 = Int.MAX_VALUE; var o1 = Int.MIN_VALUE
            for (n in 0 until g.nodeCount) {
                val la = g.nodeLat.get(n); val lo = g.nodeLon.get(n)
                if (la < a0) a0 = la; if (la > a1) a1 = la; if (lo < o0) o0 = lo; if (lo > o1) o1 = lo
            }
            intArrayOf(a0, a1, o0, o1)
        }
    }

    /** gid → gids in other regions at the same spot. */
    private val portals: Map<Int, IntArray> by lazy {
        val m = HashMap<Int, IntArray>()
        for (a in graphs.indices) for (b in graphs.indices) {
            if (a == b) continue
            val ga = graphs[a]; val gb = graphs[b]; val bb = bbox[b]
            for (n in 0 until ga.nodeCount) {
                // the end of a road that leaves region A is a dead end (or a simple join) in A's data
                if (ga.outDegree(n) > 2) continue
                val la = ga.nodeLat.get(n); val lo = ga.nodeLon.get(n)
                if (la < bb[0] || la > bb[1] || lo < bb[2] || lo > bb[3]) continue
                val k = gb.nodeAt(la, lo)
                if (k < 0) continue
                val ka = offset[a] + n; val kb = offset[b] + k
                m[ka] = (m[ka] ?: IntArray(0)) + kb
                m[kb] = (m[kb] ?: IntArray(0)) + ka
            }
        }
        m.mapValues { it.value.distinct().toIntArray() }
    }

    // ---------------------------------------------------------------- search state (12 bytes per node, like RouteGraph)
    private val total = offset[graphs.size]
    private var gArr = IntArray(0)
    private var stampArr = IntArray(0)
    /** >= 0: edge (in the node's own region) that reached it; -1..-15: start piece; <= -16: portal from node (-16 - p). */
    private var parentArr = IntArray(0)
    private var cur = 0
    private fun g(k: Int) = if (stampArr[k] == cur) gArr[k] else Int.MAX_VALUE
    private fun put(k: Int, gv: Int, p: Int) { stampArr[k] = cur; gArr[k] = gv; parentArr[k] = p }

    private var heapF = IntArray(1 shl 16)
    private var heapN = IntArray(1 shl 16)
    private var heapSize = 0
    private fun push(f: Int, node: Int) {
        if (heapSize == heapF.size) { heapF = heapF.copyOf(heapSize * 2); heapN = heapN.copyOf(heapSize * 2) }
        var i = heapSize++
        while (i > 0) { val p = (i - 1) shr 1; if (heapF[p] <= f) break; heapF[i] = heapF[p]; heapN[i] = heapN[p]; i = p }
        heapF[i] = f; heapN[i] = node
    }
    private fun pop(out: IntArray) {
        out[0] = heapF[0]; out[1] = heapN[0]
        val lf = heapF[--heapSize]; val ln = heapN[heapSize]
        var i = 0
        while (true) {
            var c = i * 2 + 1
            if (c >= heapSize) break
            if (c + 1 < heapSize && heapF[c + 1] < heapF[c]) c++
            if (heapF[c] >= lf) break
            heapF[i] = heapF[c]; heapN[i] = heapN[c]; i = c
        }
        heapF[i] = lf; heapN[i] = ln
    }

    class Result(val geometry: RouteGraph.Geometry)

    /** Posted limit (km/h) of the road the car is on, from whichever region matches best; null if unknown. */
    fun limitAt(lat: Double, lon: Double, headingDeg: Double?): Int? = roadAt(lat, lon, headingDeg)?.limitKmh?.takeIf { it > 0 }

    /** The road the car is on: its posted limit (0 = not tagged), name and road class. */
    class RoadInfo(val limitKmh: Int, val name: String, val roadClass: Int)

    fun roadAt(lat: Double, lon: Double, headingDeg: Double?): RoadInfo? {
        var best: Triple<Int, Double, Double>? = null; var bg: RouteGraph? = null
        for (g in graphs) { val m = g.matchRoad(lat, lon, headingDeg) ?: continue; if (best == null || m.second < best.second) { best = m; bg = g } }
        val g = bg ?: return null
        val seg = best!!.first
        return RoadInfo(g.segLimitKmh(seg), g.roadName(seg), g.segRoadClass(seg))
    }

    private fun bestSnap(lat: Double, lon: Double): Pair<Int, RouteGraph.Snap>? =
        graphs.indices.mapNotNull { i -> graphs[i].snap(lat, lon)?.let { i to it } }.minByOrNull { it.second.distM }

    /**
     * [headingDeg]: the car's direction of travel when moving. The route then starts on the road the car is
     * actually on, in the direction it's going (no "turn around" after leaving the planned route).
     */
    @Synchronized
    fun route(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, cancel: () -> Boolean = { false },
              headingDeg: Double? = null): RouteGraph.Geometry? {
        val (ib, b) = bestSnap(toLat, toLon) ?: return null
        if (headingDeg != null) {
            var bi = -1; var bm: Triple<Int, Double, Double>? = null
            for (i in graphs.indices) { val m = graphs[i].matchRoad(fromLat, fromLon, headingDeg) ?: continue; if (bm == null || m.second < bm.second) { bm = m; bi = i } }
            if (bm != null) {
                val g = graphs[bi]
                val snap = g.projectOnSeg(bm.first, fromLat, fromLon)
                val diff = Math.abs(((headingDeg - bm.third + 540) % 360) - 180)
                val dir = if (diff < 90) 1 else -1
                if ((dir == 1 && g.segFwd(bm.first)) || (dir == -1 && g.segBwd(bm.first)))
                    multi(bi, snap, ib, b, toLat, toLon, cancel, dir)?.let { return it }
            }
        }
        val (ia, a) = bestSnap(fromLat, fromLon) ?: return null
        // same region: the single-graph router (fast, unchanged)
        if (ia == ib) {
            graphs[ia].route(fromLat, fromLon, toLat, toLon, cancel)?.let { return buildGeometry(it.pieces.map { p -> RouteGraph.Piece(p.seg, p.f0, p.f1, p.timeDs, ia) }) }
            if (graphs.size == 1) return null
        }
        return multi(ia, a, ib, b, toLat, toLon, cancel)
    }

    /** [onlyDir]: 1 = must start forward along the start segment, -1 = backward, 0 = either. */
    private fun multi(ia: Int, a: RouteGraph.Snap, ib: Int, b: RouteGraph.Snap, toLat: Double, toLon: Double, cancel: () -> Boolean,
                      onlyDir: Int = 0): RouteGraph.Geometry? {
        if (gArr.size != total) { gArr = IntArray(total); stampArr = IntArray(total); parentArr = IntArray(total); cur = 0 }
        cur++
        heapSize = 0
        val portals = portals
        val destLat6 = toLat * 1e6; val destLon6 = toLon * 1e6
        val kx = 0.111195 * cos(Math.toRadians(toLat))
        fun h(gid: Int): Int {
            val gr = graphs[gi(gid)]; val n = gid - offset[gi(gid)]
            val dx = (gr.nodeLon.get(n) - destLon6) * kx
            val dy = (gr.nodeLat.get(n) - destLat6) * 0.111195
            return (sqrt(dx * dx + dy * dy) / vmax * 10).toInt()
        }

        val ga = graphs[ia]
        val startPieces = ArrayList<RouteGraph.Piece>()
        fun addSource(node: Int, cost: Int, piece: RouteGraph.Piece) {
            val idx = startPieces.size
            startPieces += piece
            val gid = offset[ia] + node
            if (g(gid) <= cost) return
            put(gid, cost, -1 - idx)
            push(cost + h(gid), gid)
        }
        val ta = ga.segTimeDs(a.seg)
        if (ga.segFwd(a.seg) && onlyDir >= 0) addSource(ga.segV.get(a.seg), ((1 - a.frac) * ta).toInt(), RouteGraph.Piece(a.seg, a.frac, 1.0, (1 - a.frac) * ta, ia))
        if (ga.segBwd(a.seg) && onlyDir <= 0) addSource(ga.segU.get(a.seg), (a.frac * ta).toInt(), RouteGraph.Piece(a.seg, a.frac, 0.0, a.frac * ta, ia))
        val la = ga.segLenM(a.seg)
        if (onlyDir == 0 && a.frac * la < 3) addSource(ga.segU.get(a.seg), 0, RouteGraph.Piece(a.seg, a.frac, 0.0, 0.0, ia))
        if (onlyDir == 0 && (1 - a.frac) * la < 3) addSource(ga.segV.get(a.seg), 0, RouteGraph.Piece(a.seg, a.frac, 1.0, 0.0, ia))
        if (startPieces.isEmpty()) return null

        val gb = graphs[ib]
        val tb = gb.segTimeDs(b.seg)
        val tU = offset[ib] + gb.segU.get(b.seg); val tV = offset[ib] + gb.segV.get(b.seg)
        val lb = gb.segLenM(b.seg)
        val extraU = if (gb.segFwd(b.seg)) (b.frac * tb).toInt() else if (b.frac * lb < 3) 0 else -1
        val extraV = if (gb.segBwd(b.seg)) ((1 - b.frac) * tb).toInt() else if ((1 - b.frac) * lb < 3) 0 else -1

        var best = Int.MAX_VALUE; var bestNode = -1
        val popped = IntArray(2)
        var settled = 0
        while (heapSize > 0) {
            pop(popped)
            val f = popped[0]; val x = popped[1]
            if (f >= best) break
            val gx = g(x)
            if (f > gx + h(x)) continue
            if (x == tU && extraU >= 0 && gx + extraU < best) { best = gx + extraU; bestNode = x }
            if (x == tV && extraV >= 0 && gx + extraV < best) { best = gx + extraV; bestNode = x }
            if (++settled and 0xffff == 0 && cancel()) return null
            if (settled > 6_000_000) break
            val i = gi(x); val gr = graphs[i]; val n = x - offset[i]
            for (e in gr.edgeStart.get(n) until gr.edgeStart.get(n + 1)) {
                val y = offset[i] + gr.edgeTarget.get(e)
                val ng = gx + gr.edgeTime.get(e)
                if (ng < g(y)) { put(y, ng, e); push(ng + h(y), y) }
            }
            portals[x]?.forEach { y ->
                if (gx < g(y)) { put(y, gx, -16 - x); push(gx + h(y), y) }
            }
        }
        if (bestNode < 0) return null

        // walk back
        val middle = ArrayList<RouteGraph.Piece>()
        var x = bestNode
        val startIdx: Int
        while (true) {
            val p = parentArr[x]
            if (p in -15..-1) { startIdx = -1 - p; break }
            if (p <= -16) { x = -16 - p; continue }
            val i = gi(x); val gr = graphs[i]
            val s = gr.edgeSeg.get(p); val seg = s and 0x7fffffff; val rev = s < 0
            middle += RouteGraph.Piece(seg, if (rev) 1.0 else 0.0, if (rev) 0.0 else 1.0, gr.edgeTime.get(p).toDouble(), i)
            x = offset[i] + if (rev) gr.segV.get(seg) else gr.segU.get(seg)
        }
        middle.reverse()
        val pieces = ArrayList<RouteGraph.Piece>()
        pieces += startPieces[startIdx]
        pieces += middle
        pieces += if (bestNode == tU && extraU >= 0 && g(tU) + extraU == best) RouteGraph.Piece(b.seg, 0.0, b.frac, extraU.toDouble(), ib)
            else RouteGraph.Piece(b.seg, 1.0, b.frac, extraV.toDouble(), ib)
        return buildGeometry(pieces.filter { abs(it.f1 - it.f0) > 1e-6 || it === pieces.last() })
    }

    /** Pieces (possibly from several regions) → drawable polyline with names, times and road classes. */
    fun buildGeometry(pieces: List<RouteGraph.Piece>): RouteGraph.Geometry {
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>()
        val time = ArrayList<Double>()
        val legs = ArrayList<RouteGraph.Leg>()
        var tAcc = 0.0
        for (p in pieces) {
            val g = graphs[p.gi]
            val pts = ArrayList<Double>()
            g.segPart(p.seg, p.f0, p.f1, pts)
            val n = pts.size / 2
            if (n == 0) continue
            var len = 0.0
            for (i in 1 until n) len += approxDist(pts[i * 2 - 2], pts[i * 2 - 1], pts[i * 2], pts[i * 2 + 1])
            val first = if (lat.isEmpty()) 0 else 1
            legs += RouteGraph.Leg(max(0, lat.size - 1), g.roadName(p.seg), g.segRoadClass(p.seg), g.segLimitKmh(p.seg), g.segLanes(p.seg, p.f1 >= p.f0))
            if (first == 0) { lat += pts[0]; lon += pts[1]; time += tAcc }
            var walked = 0.0
            for (i in 1 until n) {
                walked += approxDist(pts[i * 2 - 2], pts[i * 2 - 1], pts[i * 2], pts[i * 2 + 1])
                lat += pts[i * 2]; lon += pts[i * 2 + 1]
                time += tAcc + if (len > 0) p.timeDs / 10.0 * walked / len else 0.0
            }
            tAcc += p.timeDs / 10.0
        }
        return RouteGraph.Geometry(lat.toDoubleArray(), lon.toDoubleArray(), time.toDoubleArray(), legs)
    }

}
