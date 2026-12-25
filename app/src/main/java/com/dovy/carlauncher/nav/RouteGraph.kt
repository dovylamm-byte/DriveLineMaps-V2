package com.dovy.carlauncher.nav

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Memory-mapped road graph produced by tools/build_datapack.py (route.bin).
 * Nodes are intersections; each segment is a stretch of road between two intersections
 * with its full shape. Edges are directed uses of a segment.
 */
class RouteGraph(file: File) {
    private val buf: ByteBuffer
    val nodeCount: Int
    private val edgeCount: Int
    private val segCount: Int
    internal val minLat: Int
    internal val minLon: Int
    private val cellE6: Int
    private val gridW: Int
    /** Fastest edge speed in the region (m/s); keeps the A* estimate admissible anywhere. */
    internal val vmax: Double

    internal val nodeLat: IntBuffer
    internal val nodeLon: IntBuffer
    internal val edgeStart: IntBuffer
    internal val edgeTarget: IntBuffer
    internal val edgeTime: IntBuffer
    internal val edgeSeg: IntBuffer
    internal val segU: IntBuffer
    internal val segV: IntBuffer
    private val segShapeStart: IntBuffer
    private val segName: IntBuffer
    private val segLenDm: IntBuffer
    private val segFlags: IntBuffer
    private val shapeLat: IntBuffer
    private val shapeLon: IntBuffer
    private val nameOff: IntBuffer
    private val nameBytesAt: Int
    private val cellKey: IntBuffer
    private val cellStart: IntBuffer
    private val cellSegs: IntBuffer
    private val cellCount: Int
    /** turn:lanes per segment (name ids), present in packs built since lane hints were added */
    private val laneF: IntBuffer?
    private val laneB: IntBuffer?

    init {
        buf = RandomAccessFile(file, "r").use { raf ->
            raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length()).order(ByteOrder.LITTLE_ENDIAN)
        }
        val h = IntArray(16) { buf.getInt(it * 4) }
        require(h[0] == 0x47524341) { "Not a route file" }
        nodeCount = h[2]; edgeCount = h[3]; segCount = h[4]
        val shapeCount = h[5]; val nameCount = h[6]; val nameBytes = h[7]
        cellCount = h[8]; val cellSegCount = h[9]
        minLat = h[10]; minLon = h[11]; cellE6 = h[12]; gridW = h[13]
        vmax = if (h[14] > 0) h[14] / 100.0 else 36.0

        var off = 64
        fun ints(n: Int): IntBuffer {
            val d = buf.duplicate()
            d.position(off)
            off += n * 4
            return d.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        }
        nodeLat = ints(nodeCount); nodeLon = ints(nodeCount)
        edgeStart = ints(nodeCount + 1); edgeTarget = ints(edgeCount); edgeTime = ints(edgeCount); edgeSeg = ints(edgeCount)
        segU = ints(segCount); segV = ints(segCount); segShapeStart = ints(segCount + 1); segName = ints(segCount)
        segLenDm = ints(segCount); segFlags = ints(segCount)
        shapeLat = ints(shapeCount); shapeLon = ints(shapeCount)
        nameOff = ints(nameCount + 1)
        nameBytesAt = off; off += nameBytes
        cellKey = ints(cellCount); cellStart = ints(cellCount + 1); cellSegs = ints(cellSegCount)
        if ((h[15] and 1) != 0) { laneF = ints(segCount); laneB = ints(segCount) } else { laneF = null; laneB = null }
    }

    /** Posted speed limit in km/h, 0 when the road isn't tagged. */
    fun segLimitKmh(seg: Int) = (segFlags.get(seg) shr 16) and 0xff

    /** turn:lanes text for driving the segment forward / backward ("left|through|through;right"), or null. */
    fun segLanes(seg: Int, forward: Boolean): String? {
        val b = (if (forward) laneF else laneB) ?: return null
        val id = b.get(seg)
        return if (id > 0) name(id).ifEmpty { null } else null
    }

    /**
     * The road the car is on, for speed limits when not navigating: nearest drivable segment within ~30 m
     * whose direction matches the heading (so a cross street at a corner doesn't win). Returns (segment, metres).
     */
    fun matchRoad(lat: Double, lon: Double, headingDeg: Double?): Triple<Int, Double, Double>? {
        val cy = ((lat * 1e6).toInt() - minLat) / cellE6
        val cx = ((lon * 1e6).toInt() - minLon) / cellE6
        val kx = 111_195.0 * cos(Math.toRadians(lat)); val ky = 111_195.0
        var best = -1; var bestScore = Double.MAX_VALUE; var bestD = 0.0; var bestB = 0.0
        for (y in cy - 1..cy + 1) for (x in cx - 1..cx + 1) {
            if (x < 0 || y < 0 || x >= gridW) continue
            val c = findCell(y * gridW + x)
            if (c < 0) continue
            for (i in cellStart.get(c) until cellStart.get(c + 1)) {
                val seg = cellSegs.get(i)
                val a = segShapeStart.get(seg); val b = segShapeStart.get(seg + 1)
                var segBest = Double.MAX_VALUE; var segBearing = 0.0
                for (k in a until b - 1) {
                    val ax = (shapeLon.get(k) / 1e6 - lon) * kx; val ay = (shapeLat.get(k) / 1e6 - lat) * ky
                    val bx = (shapeLon.get(k + 1) / 1e6 - lon) * kx; val by = (shapeLat.get(k + 1) / 1e6 - lat) * ky
                    val dx = bx - ax; val dy = by - ay
                    val l2 = dx * dx + dy * dy
                    val t = if (l2 <= 0) 0.0 else ((-ax * dx - ay * dy) / l2).coerceIn(0.0, 1.0)
                    val qx = ax + t * dx; val qy = ay + t * dy
                    val d = sqrt(qx * qx + qy * qy)
                    if (d < segBest) { segBest = d; segBearing = (Math.toDegrees(kotlin.math.atan2(dx, dy)) + 360) % 360 }
                }
                if (segBest > 35) continue
                var score = segBest
                if (headingDeg != null) {
                    val fwdDiff = abs(((headingDeg - segBearing + 540) % 360) - 180)
                    val diff = when {
                        segFwd(seg) && segBwd(seg) -> min(fwdDiff, 180 - fwdDiff)
                        segFwd(seg) -> fwdDiff
                        else -> 180 - fwdDiff
                    }
                    if (diff > 40) score += 60.0
                }
                if (score < bestScore) { bestScore = score; best = seg; bestD = segBest; bestB = segBearing }
            }
        }
        return if (best >= 0 && bestScore < 60) Triple(best, bestD, bestB) else null
    }

    fun name(id: Int): String {
        val a = nameOff.get(id); val b = nameOff.get(id + 1)
        if (b <= a) return ""
        val bytes = ByteArray(b - a)
        val d = buf.duplicate()
        d.position(nameBytesAt + a)
        d.get(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    internal fun roadName(seg: Int) = name(segName.get(seg))
    fun segRoadClass(seg: Int) = (segFlags.get(seg) shr 8) and 0xff
    internal fun segFwd(seg: Int) = segFlags.get(seg) and 1 != 0
    internal fun segBwd(seg: Int) = segFlags.get(seg) and 2 != 0
    internal fun segLenM(seg: Int) = segLenDm.get(seg) / 10.0

    /** Travel time over the whole segment in deciseconds. */
    internal fun segTimeDs(seg: Int): Int {
        val u = segU.get(seg)
        for (e in edgeStart.get(u) until edgeStart.get(u + 1)) {
            val s = edgeSeg.get(e)
            if (s >= 0 && s == seg) return edgeTime.get(e)
        }
        val v = segV.get(seg)
        for (e in edgeStart.get(v) until edgeStart.get(v + 1)) {
            val s = edgeSeg.get(e)
            if (s < 0 && (s and 0x7fffffff) == seg) return edgeTime.get(e)
        }
        return max(1, (segLenM(seg) / 10.0 * 10).toInt())
    }

    // ---------------------------------------------------------------- snapping

    data class Snap(val seg: Int, val frac: Double, val lat: Double, val lon: Double, val distM: Double)

    private fun findCell(key: Int): Int {
        var lo = 0; var hi = cellCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val k = cellKey.get(mid)
            if (k < key) lo = mid + 1 else if (k > key) hi = mid - 1 else return mid
        }
        return -1
    }

    /** Nearest drivable road to a point (null if nothing within ~2 km). */
    fun snap(lat: Double, lon: Double): Snap? {
        val cy = ((lat * 1e6).toInt() - minLat) / cellE6
        val cx = ((lon * 1e6).toInt() - minLon) / cellE6
        for (r in intArrayOf(1, 4)) {
            var bestSeg = -1; var bestD = Double.MAX_VALUE
            for (y in cy - r..cy + r) for (x in cx - r..cx + r) {
                if (x < 0 || y < 0 || x >= gridW) continue
                val c = findCell(y * gridW + x)
                if (c < 0) continue
                for (i in cellStart.get(c) until cellStart.get(c + 1)) {
                    val seg = cellSegs.get(i)
                    val d = distToSeg(seg, lat, lon)
                    if (d < bestD) { bestD = d; bestSeg = seg }
                }
            }
            if (bestSeg >= 0) return projectOnSeg(bestSeg, lat, lon)
        }
        return null
    }

    private fun distToSeg(seg: Int, lat: Double, lon: Double): Double {
        val kx = 0.111195 * cos(Math.toRadians(lat)); val ky = 0.111195
        val pLat = lat * 1e6; val pLon = lon * 1e6
        var best = Double.MAX_VALUE
        val a = segShapeStart.get(seg); val b = segShapeStart.get(seg + 1)
        var ax = (shapeLon.get(a) - pLon) * kx; var ay = (shapeLat.get(a) - pLat) * ky
        for (i in a + 1 until b) {
            val bx = (shapeLon.get(i) - pLon) * kx; val by = (shapeLat.get(i) - pLat) * ky
            val dx = bx - ax; val dy = by - ay
            val l2 = dx * dx + dy * dy
            val t = if (l2 <= 0) 0.0 else ((-ax * dx - ay * dy) / l2).coerceIn(0.0, 1.0)
            val qx = ax + t * dx; val qy = ay + t * dy
            val d = qx * qx + qy * qy
            if (d < best) best = d
            ax = bx; ay = by
        }
        return sqrt(best)
    }

    internal fun projectOnSeg(seg: Int, lat: Double, lon: Double): Snap {
        val pts = segPointsFull(seg)
        val kx = 111_195.0 * cos(Math.toRadians(lat)); val ky = 111_195.0
        var best = Double.MAX_VALUE; var bestAlong = 0.0; var bLat = pts[0]; var bLon = pts[1]
        var along = 0.0
        for (i in 0 until pts.size / 2 - 1) {
            val ax = (pts[i * 2 + 1] - lon) * kx; val ay = (pts[i * 2] - lat) * ky
            val bx = (pts[i * 2 + 3] - lon) * kx; val by = (pts[i * 2 + 2] - lat) * ky
            val dx = bx - ax; val dy = by - ay
            val len = sqrt(dx * dx + dy * dy)
            val t = if (len <= 0) 0.0 else ((-ax * dx - ay * dy) / (len * len)).coerceIn(0.0, 1.0)
            val qx = ax + t * dx; val qy = ay + t * dy
            val d = sqrt(qx * qx + qy * qy)
            if (d < best) {
                best = d; bestAlong = along + t * len
                bLat = pts[i * 2] + t * (pts[i * 2 + 2] - pts[i * 2])
                bLon = pts[i * 2 + 1] + t * (pts[i * 2 + 3] - pts[i * 2 + 1])
            }
            along += len
        }
        val frac = if (along <= 0) 0.0 else bestAlong / along
        return Snap(seg, frac, bLat, bLon, best)
    }

    /** Flat [lat0, lon0, lat1, lon1, ...] of a segment in forward direction. */
    private fun segPointsFull(seg: Int): DoubleArray {
        val a = segShapeStart.get(seg); val b = segShapeStart.get(seg + 1)
        val out = DoubleArray((b - a) * 2)
        for (i in a until b) {
            out[(i - a) * 2] = shapeLat.get(i) / 1e6
            out[(i - a) * 2 + 1] = shapeLon.get(i) / 1e6
        }
        return out
    }

    /** Points of a segment between two length fractions; f0 > f1 walks it backwards. */
    internal fun segPart(seg: Int, f0: Double, f1: Double, out: MutableList<Double>) {
        val p = segPointsFull(seg)
        val n = p.size / 2
        val cum = DoubleArray(n)
        for (i in 1 until n) cum[i] = cum[i - 1] + approxDist(p[i * 2 - 2], p[i * 2 - 1], p[i * 2], p[i * 2 + 1])
        val total = cum[n - 1]
        fun at(f: Double): Pair<Double, Double> {
            val target = f * total
            for (i in 1 until n) {
                if (cum[i] >= target) {
                    val seglen = cum[i] - cum[i - 1]
                    val t = if (seglen <= 0) 0.0 else (target - cum[i - 1]) / seglen
                    return (p[i * 2 - 2] + t * (p[i * 2] - p[i * 2 - 2])) to (p[i * 2 - 1] + t * (p[i * 2 + 1] - p[i * 2 - 1]))
                }
            }
            return p[n * 2 - 2] to p[n * 2 - 1]
        }
        val lo = min(f0, f1); val hi = max(f0, f1)
        val pts = mutableListOf<Pair<Double, Double>>()
        pts += at(lo)
        for (i in 1 until n - 1) if (total > 0 && cum[i] / total > lo && cum[i] / total < hi) pts += p[i * 2] to p[i * 2 + 1]
        pts += at(hi)
        if (f0 > f1) pts.reverse()
        for ((la, lo2) in pts) { out += la; out += lo2 }
    }

    // ---------------------------------------------------------------- A*

    private var g = IntArray(0)
    private var stamp = IntArray(0)
    private var parent = IntArray(0)
    private var cur = 0
    private var heapF = IntArray(1 shl 16)
    private var heapN = IntArray(1 shl 16)
    private var heapSize = 0

    private fun push(f: Int, node: Int) {
        if (heapSize == heapF.size) { heapF = heapF.copyOf(heapSize * 2); heapN = heapN.copyOf(heapSize * 2) }
        var i = heapSize++
        while (i > 0) {
            val p = (i - 1) shr 1
            if (heapF[p] <= f) break
            heapF[i] = heapF[p]; heapN[i] = heapN[p]; i = p
        }
        heapF[i] = f; heapN[i] = node
    }

    private fun popInto(out: IntArray) {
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

    /** One stretch of the route: part or all of a segment, in driving direction. */
    class Piece(val seg: Int, val f0: Double, val f1: Double, val timeDs: Double, val gi: Int = 0)

    @Synchronized
    fun route(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, cancel: () -> Boolean = { false }): RawRoute? {
        val a = snap(fromLat, fromLon) ?: return null
        val b = snap(toLat, toLon) ?: return null

        // Start and end on the same road stretch, in an allowed direction
        if (a.seg == b.seg) {
            val t = segTimeDs(a.seg)
            if ((segFwd(a.seg) && b.frac >= a.frac) || (segBwd(a.seg) && b.frac <= a.frac)) {
                return RawRoute(listOf(Piece(a.seg, a.frac, b.frac, abs(b.frac - a.frac) * t)), a, b)
            }
        }

        if (g.size != nodeCount) {
            g = IntArray(nodeCount); stamp = IntArray(nodeCount); parent = IntArray(nodeCount); cur = 0
        }
        cur++
        heapSize = 0

        val destLat6 = toLat * 1e6; val destLon6 = toLon * 1e6
        val kx = 0.111195 * cos(Math.toRadians(toLat))
        // deciseconds at the region's top speed -> admissible
        fun h(n: Int): Int {
            val dx = (nodeLon.get(n) - destLon6) * kx
            val dy = (nodeLat.get(n) - destLat6) * 0.111195
            return (sqrt(dx * dx + dy * dy) / vmax * 10).toInt()
        }

        // Sources: drive from the start point to either end of its segment
        val startPieces = mutableListOf<Piece>()
        val ta = segTimeDs(a.seg)
        fun addSource(node: Int, cost: Int, piece: Piece) {
            val idx = startPieces.size
            startPieces += piece
            if (stamp[node] == cur && g[node] <= cost) return
            stamp[node] = cur; g[node] = cost; parent[node] = -1 - idx
            push(cost + h(node), node)
        }
        if (segFwd(a.seg)) addSource(segV.get(a.seg), ((1 - a.frac) * ta).toInt(), Piece(a.seg, a.frac, 1.0, (1 - a.frac) * ta))
        if (segBwd(a.seg)) addSource(segU.get(a.seg), (a.frac * ta).toInt(), Piece(a.seg, a.frac, 0.0, a.frac * ta))
        // Standing right at an intersection: any road leaving it is fine, whatever the snapped road's direction
        val la = segLenM(a.seg)
        if (a.frac * la < 3) addSource(segU.get(a.seg), 0, Piece(a.seg, a.frac, 0.0, 0.0))
        if ((1 - a.frac) * la < 3) addSource(segV.get(a.seg), 0, Piece(a.seg, a.frac, 1.0, 0.0))

        // Targets: arrive at an end of the destination segment, then drive onto it
        val tb = segTimeDs(b.seg)
        val tU = segU.get(b.seg); val tV = segV.get(b.seg)
        val lb = segLenM(b.seg)
        val extraU = if (segFwd(b.seg)) (b.frac * tb).toInt() else if (b.frac * lb < 3) 0 else -1
        val extraV = if (segBwd(b.seg)) ((1 - b.frac) * tb).toInt() else if ((1 - b.frac) * lb < 3) 0 else -1

        var best = Int.MAX_VALUE; var bestNode = -1
        val popped = IntArray(2)
        var settled = 0
        while (heapSize > 0) {
            popInto(popped)
            val f = popped[0]; val x = popped[1]
            if (f >= best) break
            val gx = g[x]
            if (f > gx + h(x)) continue // stale entry
            if (x == tU && extraU >= 0 && gx + extraU < best) { best = gx + extraU; bestNode = x }
            if (x == tV && extraV >= 0 && gx + extraV < best) { best = gx + extraV; bestNode = x }
            if (++settled and 0xffff == 0 && cancel()) return null
            if (settled > 6_000_000) break
            for (e in edgeStart.get(x) until edgeStart.get(x + 1)) {
                val y = edgeTarget.get(e)
                val ng = gx + edgeTime.get(e)
                if (stamp[y] != cur || ng < g[y]) {
                    stamp[y] = cur; g[y] = ng; parent[y] = e
                    push(ng + h(y), y)
                }
            }
        }
        if (bestNode < 0) return null

        // Walk back
        val middle = ArrayList<Piece>()
        var x = bestNode
        var startIdx: Int
        while (true) {
            val p = parent[x]
            if (p < 0) { startIdx = -1 - p; break }
            val s = edgeSeg.get(p)
            val seg = s and 0x7fffffff
            val reversed = s < 0
            middle += Piece(seg, if (reversed) 1.0 else 0.0, if (reversed) 0.0 else 1.0, edgeTime.get(p).toDouble())
            x = if (reversed) segV.get(seg) else segU.get(seg)
        }
        middle.reverse()
        val pieces = ArrayList<Piece>()
        pieces += startPieces[startIdx]
        pieces += middle
        pieces += if (bestNode == tU && extraU >= 0 && g[tU] + extraU == best)
            Piece(b.seg, 0.0, b.frac, extraU.toDouble())
        else Piece(b.seg, 1.0, b.frac, extraV.toDouble())
        return RawRoute(pieces.filter { abs(it.f1 - it.f0) > 1e-6 || it === pieces.last() }, a, b)
    }

    class RawRoute(val pieces: List<Piece>, val from: Snap, val to: Snap)

    /** Exact node at these micro-degree coordinates (used to join neighbouring regions), or -1. */
    internal fun nodeAt(lat6: Int, lon6: Int): Int {
        val cy = (lat6 - minLat) / cellE6; val cx = (lon6 - minLon) / cellE6
        if (cx < 0 || cy < 0 || cx >= gridW) return -1
        val c = findCell(cy * gridW + cx)
        if (c < 0) return -1
        for (i in cellStart.get(c) until cellStart.get(c + 1)) {
            val seg = cellSegs.get(i)
            for (n in intArrayOf(segU.get(seg), segV.get(seg))) if (nodeLat.get(n) == lat6 && nodeLon.get(n) == lon6) return n
        }
        return -1
    }

    /** Number of distinct neighbours (in or out) — 1 means a dead end, e.g. where a region's data stops. */
    internal fun outDegree(n: Int) = edgeStart.get(n + 1) - edgeStart.get(n)

    /** Turns raw pieces into a drawable polyline with names, times and classes per point. */
    fun buildGeometry(raw: RawRoute): Geometry {
        val lat = ArrayList<Double>(); val lon = ArrayList<Double>()
        val time = ArrayList<Double>()
        val legs = ArrayList<Leg>()
        var tAcc = 0.0
        for (p in raw.pieces) {
            val pts = ArrayList<Double>()
            segPart(p.seg, p.f0, p.f1, pts)
            val n = pts.size / 2
            if (n == 0) continue
            // piece time spread evenly along its length
            var len = 0.0
            for (i in 1 until n) len += approxDist(pts[i * 2 - 2], pts[i * 2 - 1], pts[i * 2], pts[i * 2 + 1])
            val first = if (lat.isEmpty()) 0 else 1
            legs += Leg(max(0, lat.size - 1), name(segName.get(p.seg)), segRoadClass(p.seg), segLimitKmh(p.seg), segLanes(p.seg, p.f1 >= p.f0))
            if (first == 0) { lat += pts[0]; lon += pts[1]; time += tAcc }
            var walked = 0.0
            for (i in 1 until n) {
                walked += approxDist(pts[i * 2 - 2], pts[i * 2 - 1], pts[i * 2], pts[i * 2 + 1])
                lat += pts[i * 2]; lon += pts[i * 2 + 1]
                time += tAcc + if (len > 0) p.timeDs / 10.0 * walked / len else 0.0
            }
            tAcc += p.timeDs / 10.0
        }
        return Geometry(lat.toDoubleArray(), lon.toDoubleArray(), time.toDoubleArray(), legs)
    }

    class Leg(val startIdx: Int, val name: String, val roadClass: Int, val limitKmh: Int = 0, val lanes: String? = null)
    class Geometry(val lat: DoubleArray, val lon: DoubleArray, val cumTimeS: DoubleArray, val legs: List<Leg>)
}

fun approxDist(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dy = (lat2 - lat1) * 111_195.0
    val dx = (lon2 - lon1) * 111_195.0 * cos(Math.toRadians((lat1 + lat2) / 2))
    return sqrt(dx * dx + dy * dy)
}
