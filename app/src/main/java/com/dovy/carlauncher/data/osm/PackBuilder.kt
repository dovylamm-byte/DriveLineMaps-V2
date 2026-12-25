package com.dovy.carlauncher.data.osm

import java.io.BufferedOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Receives searchable places while the pack is built (written to poi.sqlite on the device). */
interface PoiSink {
    fun poi(name: String, cat: String, lat: Double, lon: Double, addr: String, extra: String)
    fun place(name: String, kind: String, lat: Double, lon: Double, pop: Long)
    /** A house / building address (addr:housenumber + addr:street). */
    fun address(num: String, street: String, city: String, lat: Double, lon: Double) {}
    /** A point on a named street (about one per km of each street), for "Main Street" searches. */
    fun street(name: String, lat: Double, lon: Double) {}
}

/**
 * Builds the routing graph (route.bin) and search data straight from a Geofabrik .osm.pbf, on the device.
 * Same output as tools/build_datapack.py, so packs from the PC and from the app behave identically.
 */
class PackBuilder(
    private val pbfFile: File, private val sink: PoiSink,
    /** Scratch folder for the big temporary arrays (memory-mapped, so they don't hit Android's per-app heap cap). */
    private val scratchDir: File = File(pbfFile.absoluteFile.parentFile, "build-scratch-${System.nanoTime()}"),
    private val progress: (String, Float) -> Unit = { _, _ -> },
) {

    // ------------------------------------------------------------------ road / POI model (mirrors the Python)
    private val roadClasses = mapOf(
        "motorway" to (1 to 105), "motorway_link" to (2 to 60), "trunk" to (3 to 90), "trunk_link" to (4 to 50),
        "primary" to (5 to 70), "primary_link" to (6 to 45), "secondary" to (7 to 60), "secondary_link" to (8 to 40),
        "tertiary" to (9 to 50), "tertiary_link" to (10 to 35), "unclassified" to (11 to 40), "residential" to (12 to 35),
        "living_street" to (13 to 15), "service" to (14 to 15), "road" to (15 to 30),
    )
    private val classFactor = doubleArrayOf(0.0, 0.95, 0.9, 0.9, 0.85, 0.8, 0.8, 0.78, 0.78, 0.75, 0.75, 0.75, 0.7, 0.7, 0.7, 0.7)
    private val noAccess = setOf("no", "private")
    private val amenityCat = mapOf(
        "fuel" to "gas", "charging_station" to "ev", "cafe" to "coffee", "restaurant" to "food",
        "fast_food" to "fastfood", "parking" to "parking", "pharmacy" to "pharmacy",
        "hospital" to "hospital", "bank" to "bank", "atm" to "atm", "car_wash" to "carwash",
        "post_office" to "post", "police" to "police", "toilets" to "restroom",
    )
    private val shopCat = mapOf(
        "supermarket" to "grocery", "grocery" to "grocery", "greengrocer" to "grocery",
        "convenience" to "convenience", "car_repair" to "carrepair", "tyres" to "carrepair",
        "coffee" to "coffee", "bakery" to "food", "car_parts" to "carrepair",
    )
    private val tourismCat = mapOf("hotel" to "hotel", "motel" to "hotel")
    private val catLabel = mapOf(
        "gas" to "Gas station", "ev" to "EV charger", "coffee" to "Coffee", "food" to "Restaurant",
        "fastfood" to "Fast food", "parking" to "Parking", "pharmacy" to "Pharmacy",
        "hospital" to "Hospital", "bank" to "Bank", "atm" to "ATM", "carwash" to "Car wash",
        "post" to "Post office", "police" to "Police", "restroom" to "Restroom", "grocery" to "Grocery",
        "convenience" to "Convenience store", "carrepair" to "Auto repair", "hotel" to "Hotel",
    )
    private val placeKinds = setOf("city", "town", "village", "hamlet", "suburb", "neighbourhood", "borough")
    private val wantedKeys = setOf(
        "amenity", "shop", "tourism", "name", "brand", "cuisine", "addr:housenumber", "addr:street", "addr:city", "addr:place",
        "access", "place", "population", "highway", "area", "service", "motor_vehicle", "motorcar", "vehicle",
        "oneway", "junction", "maxspeed", "maxspeed:forward", "maxspeed:backward", "ref", "destination", "destination:ref", "destination:street",
        "turn:lanes", "turn:lanes:forward", "turn:lanes:backward",
    )

    private fun poiCategory(t: Map<String, String>): String? {
        val a = t["amenity"]
        if (a != null && a in amenityCat) {
            if (a == "parking" && t["access"] in noAccess) return null
            return amenityCat[a]
        }
        val s = t["shop"]
        if (!s.isNullOrEmpty()) return shopCat[s] ?: if (!t["name"].isNullOrEmpty()) "shop" else null
        val tr = t["tourism"]
        if (tr != null && tr in tourismCat) return tourismCat[tr]
        if (!a.isNullOrEmpty() && !t["name"].isNullOrEmpty()) return "other"
        return null
    }

    /** name, addr, extra — or null when it has no usable name */
    private fun poiRecord(t: Map<String, String>, cat: String): Triple<String, String, String>? {
        val name = t["name"].orEmptyNull() ?: t["brand"].orEmptyNull() ?: catLabel[cat] ?: return null
        var addr = listOfNotNull(t["addr:housenumber"].orEmptyNull(), t["addr:street"].orEmptyNull()).joinToString(" ")
        val city = t["addr:city"].orEmptyNull()
        if (city != null) addr = if (addr.isNotEmpty()) "$addr, $city" else city
        val extra = listOfNotNull(
            t["brand"].orEmptyNull(), (t["cuisine"] ?: "").replace(";", " ").orEmptyNull(),
            t["shop"].orEmptyNull(), t["amenity"].orEmptyNull(), catLabel[cat],
        ).joinToString(" ")
        return Triple(name, addr, extra)
    }

    private fun String?.orEmptyNull() = if (isNullOrEmpty()) null else this

    private fun parseSpeed(v0: String?): Double? {
        if (v0.isNullOrBlank()) return null
        val v = v0.trim().lowercase()
        return try {
            when {
                v.endsWith("mph") -> v.dropLast(3).trim().toDouble() * 1.609344
                v.endsWith("km/h") -> v.dropLast(4).trim().toDouble()
                else -> v.split(";")[0].trim().toDouble()
            }
        } catch (e: NumberFormatException) { null }
    }

    private fun tags(strings: Array<String>, keys: IntArray, vals: IntArray, n: Int): Map<String, String> {
        if (n == 0) return emptyMap()
        val m = HashMap<String, String>(8)
        for (i in 0 until n) {
            val k = strings[keys[i]]
            if (k in wantedKeys) m[k] = strings[vals[i]]
        }
        return m
    }

    // ------------------------------------------------------------------ pass 1 storage
    private lateinit var off: OffHeap
    private lateinit var refs: BigLongs
    private var wayStart = IntArray(1 shl 16); private var nWays = 0
    private var wayEnd = IntArray(1 shl 16)
    private var wayOneway = ByteArray(1 shl 16)
    private var waySpeed = FloatArray(1 shl 16)
    private var wayClass = ByteArray(1 shl 16)
    private var wayLabel = arrayOfNulls<String>(1 shl 16)
    /** posted limit km/h (0 = not tagged) */
    private var wayLimit = ShortArray(1 shl 16)
    private var wayLanesF = arrayOfNulls<String>(1 shl 16)
    private var wayLanesB = arrayOfNulls<String>(1 shl 16)
    private val labelIntern = HashMap<String, String>()
    /** motorway_junction node id → exit number */
    private val exitRefs = HashMap<Long, String>()

    // Way-based records (building POIs, building addresses, street samples) wait in a scratch file until
    // their node coordinates are known (pass 2); keeping them off the heap matters for big cities.
    private lateinit var recFile: File
    private lateinit var rec: java.io.DataOutputStream
    private fun recPoi(name: String, cat: String, addr: String, extra: String, a: Int, b: Int) {
        rec.writeByte(1); rec.writeUTF(name); rec.writeUTF(cat); rec.writeUTF(addr); rec.writeUTF(extra); rec.writeInt(a); rec.writeInt(b)
    }
    private fun recAddr(num: String, street: String, city: String, a: Int, b: Int) {
        rec.writeByte(2); rec.writeUTF(num); rec.writeUTF(street); rec.writeUTF(city); rec.writeInt(a); rec.writeInt(b)
    }
    private fun recStreet(name: String, refIdx: Int) { rec.writeByte(3); rec.writeUTF(name); rec.writeInt(refIdx) }
    private fun String.utf() = if (length > 8000) substring(0, 8000) else this

    private var pendingLimit = 0
    private var pendingLanesF: String? = null
    private var pendingLanesB: String? = null

    private fun pushWay(oneway: Int, speed: Float, cls: Int, label: String) {
        if (nWays == wayStart.size) {
            val n = nWays * 2
            wayStart = wayStart.copyOf(n); wayEnd = wayEnd.copyOf(n); wayOneway = wayOneway.copyOf(n); waySpeed = waySpeed.copyOf(n)
            wayClass = wayClass.copyOf(n); wayLabel = wayLabel.copyOf(n)
            wayLimit = wayLimit.copyOf(n); wayLanesF = wayLanesF.copyOf(n); wayLanesB = wayLanesB.copyOf(n)
        }
        wayOneway[nWays] = oneway.toByte(); waySpeed[nWays] = speed; wayClass[nWays] = cls.toByte()
        wayLabel[nWays] = labelIntern.getOrPut(label) { label }
        wayLimit[nWays] = pendingLimit.toShort()
        wayLanesF[nWays] = pendingLanesF?.let { l -> labelIntern.getOrPut(l) { l } }
        wayLanesB[nWays] = pendingLanesB?.let { l -> labelIntern.getOrPut(l) { l } }
        nWays++
    }

    private fun onWay(strings: Array<String>, wrefs: LongArray, nr: Int, keys: IntArray, vals: IntArray, nt: Int) {
        val t = tags(strings, keys, vals, nt)
        val hw = t["highway"]
        val rc = if (hw != null) roadClasses[hw] else null
        if (rc != null) {
            if (t["area"] == "yes") return
            if (hw == "service" && (t["service"] == "driveway" || t["service"] == "emergency_access")) return
            val access = t["motor_vehicle"].orEmptyNull() ?: t["motorcar"].orEmptyNull() ?: t["vehicle"].orEmptyNull() ?: t["access"].orEmptyNull()
            if (access in noAccess) return
            val (cls, defSpeed) = rc
            val ow = t["oneway"] ?: ""
            val oneway = when {
                ow == "yes" || ow == "1" || ow == "true" -> 1
                ow == "-1" -> -1
                ow == "no" -> 0
                hw == "motorway" || hw == "motorway_link" || t["junction"] == "roundabout" || t["junction"] == "circular" -> 1
                else -> 0
            }
            val posted = parseSpeed(t["maxspeed"] ?: t["maxspeed:forward"] ?: t["maxspeed:backward"])?.takeIf { it != 0.0 }
            var speed = posted ?: defSpeed.toDouble()
            speed = max(8.0, speed * classFactor[cls])
            val name = t["name"] ?: ""
            val ref = t["ref"] ?: ""
            var label = if (cls <= 4 && ref.isNotEmpty()) ref.replace(";", " / ") + (if (name.isNotEmpty()) " · $name" else "")
                else name.ifEmpty { ref.replace(";", " / ") }
            // ramps: the green-sign text ("I 287 South · Mahwah"); the exit number is added once junction nodes are read
            if (cls % 2 == 0) {
                val dRef = (t["destination:ref"] ?: "").replace(";", " / ")
                val dest = (t["destination"] ?: t["destination:street"] ?: "").replace(";", " / ")
                if (dRef.isNotEmpty() || dest.isNotEmpty()) label = SIGN + "" + SIGN + dRef + SIGN + dest
            }
            pendingLimit = posted?.let { Math.round(it).toInt().coerceIn(1, 255) } ?: 0
            val lanes = t["turn:lanes"]
            pendingLanesF = t["turn:lanes:forward"] ?: if (oneway == 1) lanes else null
            pendingLanesB = t["turn:lanes:backward"] ?: if (oneway == -1) lanes else null
            if (nr < 2) return
            val start = refs.size
            for (i in 0 until nr) refs.add(wrefs[i])
            pushWay(oneway, speed.toFloat(), cls, label)
            wayStart[nWays - 1] = start; wayEnd[nWays - 1] = refs.size
            if (name.isNotEmpty()) recStreet(name.utf(), start + nr / 2)
        } else if (nr > 2 && wrefs[0] == wrefs[nr - 1]) {
            val cat = poiCategory(t)
            val r = cat?.let { poiRecord(t, it) }
            val num = t["addr:housenumber"].orEmptyNull()
            val street = t["addr:street"].orEmptyNull() ?: t["addr:place"].orEmptyNull()
            if (r == null && (num == null || street == null)) return
            val start = refs.size
            for (i in 0 until nr) refs.add(wrefs[i])
            if (r != null) recPoi(r.first.utf(), cat!!, r.second.utf(), r.third.utf(), start, refs.size)
            if (num != null && street != null) recAddr(num.utf(), street.utf(), (t["addr:city"] ?: "").utf(), start, refs.size)
        }
    }

    // ------------------------------------------------------------------ main
    class Result(val pois: Int, val places: Int, val nodes: Int, val segments: Int, val centerLat: Double, val centerLon: Double)

    fun build(routeOut: File): Result {
        off = OffHeap(scratchDir)
        recFile = File(scratchDir, "records.bin")
        rec = java.io.DataOutputStream(java.io.BufferedOutputStream(recFile.outputStream(), 1 shl 16))
        try {
            refs = off.longs()
            return buildInner(routeOut)
        } finally {
            try { rec.close() } catch (e: Exception) { }
            recFile.delete()
            off.close()
        }
    }

    private fun buildInner(routeOut: File): Result {
        PbfFile(pbfFile).use { pbf ->
            val blobs = pbf.blobs
            // Geofabrik files are sorted nodes → ways → relations: binary-search the first block holding ways.
            var lo = 0; var hi = blobs.size
            while (lo < hi) { val mid = (lo + hi) / 2; if (pbf.maxKind(blobs[mid]) >= PbfFile.WAYS) hi = mid else lo = mid + 1 }
            val wFirst = lo                                   // blocks before this hold only nodes
            val nodeEnd = minOf(blobs.size, wFirst + 1)        // the boundary block may mix nodes and ways
            val rFirst = blobs.size

            // ---- pass 1: ways
            for (i in wFirst until rFirst) {
                val blk = Block(pbf.read(blobs[i]))
                val st = blk.strings
                blk.ways(object : Block.WaySink {
                    override fun way(id: Long, refs: LongArray, nRefs: Int, keys: IntArray, vals: IntArray, nTags: Int) =
                        onWay(st, refs, nRefs, keys, vals, nTags)
                })
                progress("Reading roads", (i - wFirst + 1f) / max(1, rFirst - wFirst) * 0.35f)
            }

            // needed node ids (sorted, unique) and their coordinates
            progress("Sorting road data", 0.35f)
            val ids = sortedCopy(off, refs, dedupe = true)
            val nu = ids.size
            val latE7 = off.ints(nu); val lonE7 = off.ints(nu)
            val have = java.util.BitSet(nu)

            // ---- pass 2: nodes (coordinates + tagged POIs / places)
            var nPois = 0; var nPlaces = 0
            for (i in 0 until nodeEnd) {
                val blk = Block(pbf.read(blobs[i]))
                val st = blk.strings
                blk.nodes(object : Block.NodeSink {
                    override fun node(id: Long, latE7v: Int, lonE7v: Int, keys: IntArray, vals: IntArray, nTags: Int) {
                        val k = ids.binarySearch(id)
                        if (k >= 0) { latE7[k] = latE7v; lonE7[k] = lonE7v; have.set(k) }
                        if (nTags == 0) return
                        val t = tags(st, keys, vals, nTags)
                        if (t.isEmpty()) return
                        val lat = latE7v / 1e7; val lon = lonE7v / 1e7
                        val place = t["place"]
                        val nm = t["name"]
                        if (place != null && place in placeKinds && !nm.isNullOrEmpty()) {
                            val pop = (t["population"] ?: "0").replace(",", "").trim().toLongOrNull() ?: 0L
                            sink.place(nm, place, lat, lon, pop); nPlaces++
                        }
                        if (t["highway"] == "motorway_junction") t["ref"].orEmptyNull()?.let { exitRefs[id] = it }
                        val num = t["addr:housenumber"].orEmptyNull()
                        val street = t["addr:street"].orEmptyNull() ?: t["addr:place"].orEmptyNull()
                        if (num != null && street != null) sink.address(num, street, t["addr:city"] ?: "", lat, lon)
                        val cat = poiCategory(t) ?: return
                        val r = poiRecord(t, cat) ?: return
                        sink.poi(r.first, cat, lat, lon, r.second, r.third); nPois++
                    }
                })
                progress("Reading places", 0.37f + (i + 1f) / max(1, nodeEnd) * 0.43f)
            }

            // ---- way records: building POIs, building addresses, street samples
            rec.close()
            progress("Reading addresses", 0.8f)
            val seenStreet = HashSet<Long>()
            java.io.DataInputStream(java.io.BufferedInputStream(recFile.inputStream(), 1 shl 16)).use { inp ->
                fun centroid(a: Int, b: Int): DoubleArray? {
                    var la = 0.0; var lo2 = 0.0; var k = 0
                    for (p in a until b) {
                        val j = ids.binarySearch(refs[p])
                        if (j >= 0 && have[j]) { la += latE7[j] / 1e7; lo2 += lonE7[j] / 1e7; k++ }
                    }
                    return if (k > 0) doubleArrayOf(la / k, lo2 / k) else null
                }
                while (true) {
                    val type = try { inp.readByte().toInt() } catch (e: java.io.EOFException) { break }
                    when (type) {
                        1 -> {
                            val name = inp.readUTF(); val cat = inp.readUTF(); val addr = inp.readUTF(); val extra = inp.readUTF()
                            val c = centroid(inp.readInt(), inp.readInt())
                            if (c != null) { sink.poi(name, cat, c[0], c[1], addr, extra); nPois++ }
                        }
                        2 -> {
                            val num = inp.readUTF(); val street = inp.readUTF(); val city = inp.readUTF()
                            centroid(inp.readInt(), inp.readInt())?.let { sink.address(num, street, city, it[0], it[1]) }
                        }
                        3 -> {
                            val name = inp.readUTF(); val idx = inp.readInt()
                            val j = ids.binarySearch(refs[idx])
                            if (j >= 0 && have[j]) {
                                val la = latE7[j] / 1e7; val lo2 = lonE7[j] / 1e7
                                // one sample per street name per ~1 km cell
                                val cell = ((Math.floor(la * 100).toLong() and 0xffff) shl 16) or (Math.floor(lo2 * 100).toLong() and 0xffff)
                                if (seenStreet.add((name.hashCode().toLong() shl 32) or cell)) sink.street(name, la, lo2)
                            }
                        }
                    }
                }
            }

            progress("Building road graph", 0.82f)
            val g = buildGraph(ids, latE7, lonE7, have, routeOut)
            progress("Building road graph", 1f)
            return Result(nPois, nPlaces, g.first, g.second, centerLat, centerLon)
        }
    }

    private var centerLat = 0.0
    private var centerLon = 0.0

    private fun e6(e7: Int) = Math.rint(e7 / 1e7 * 1e6).toInt()

    private fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371008.8
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val s1 = sin(dp / 2); val s2 = sin(dl / 2)
        val a = s1 * s1 + cos(p1) * cos(p2) * s2 * s2
        return 2 * r * asin(sqrt(a))
    }

    /** Port of build_graph() in tools/build_datapack.py. Returns (nodes, segments). */
    private fun buildGraph(ids: BigLongs, latE7: BigInts, lonE7: BigInts, have: java.util.BitSet, out: File): Pair<Int, Int> {
        // keep only ways whose nodes are all present, build the position stream
        val keepWay = BooleanArray(nWays)
        var total = 0
        for (w in 0 until nWays) {
            var ok = true
            for (p in wayStart[w] until wayEnd[w]) { val j = ids.binarySearch(refs[p]); if (j < 0 || !have[j]) { ok = false; break } }
            keepWay[w] = ok
            if (ok) total += wayEnd[w] - wayStart[w]
        }
        val pNode = off.ints(total); val pLat = off.ints(total); val pLon = off.ints(total)
        val kWays = keepWay.count { it }
        val kStart = IntArray(kWays); val kOneway = ByteArray(kWays); val kSpeed = FloatArray(kWays); val kClass = ByteArray(kWays); val kName = IntArray(kWays)
        val kLimit = ShortArray(kWays); val kLaneF = IntArray(kWays); val kLaneB = IntArray(kWays)
        val names = HashMap<String, Int>().apply { put("", 0) }
        val nameList = arrayListOf("")
        var q = 0; var kw = 0
        for (w in 0 until nWays) {
            if (!keepWay[w]) continue
            kStart[kw] = q; kOneway[kw] = wayOneway[w]; kSpeed[kw] = waySpeed[w]; kClass[kw] = wayClass[w]
            var lbl = wayLabel[w] ?: ""
            if (lbl.startsWith(SIGN)) {
                // ramp sign: put the exit number from the junction where the ramp leaves
                val exit = exitRefs[refs[wayStart[w]]] ?: ""
                lbl = SIGN + exit + lbl.substring(SIGN.length)
            }
            kName[kw] = names.getOrPut(lbl) { nameList += lbl; nameList.size - 1 }
            kLimit[kw] = wayLimit[w]
            kLaneF[kw] = wayLanesF[w]?.let { l -> names.getOrPut(l) { nameList += l; nameList.size - 1 } } ?: 0
            kLaneB[kw] = wayLanesB[w]?.let { l -> names.getOrPut(l) { nameList += l; nameList.size - 1 } } ?: 0
            for (p in wayStart[w] until wayEnd[w]) {
                val j = ids.binarySearch(refs[p])
                pNode[q] = j; pLat[q] = e6(latE7[j]); pLon[q] = e6(lonE7[j]); q++
            }
            kw++
        }
        wayLabel = arrayOfNulls(0); wayLanesF = arrayOfNulls(0); wayLanesB = arrayOfNulls(0); labelIntern.clear()
        fun kEnd(w: Int) = if (w + 1 < kWays) kStart[w + 1] else total

        // intersections: nodes used 2+ times, plus every way end
        val nIds = ids.size
        val cnt = off.ints(nIds)              // mapped files start zeroed
        for (p in 0 until total) { val j = pNode[p]; if (cnt[j] < 2) cnt[j] = cnt[j] + 1 }
        val isEnd = java.util.BitSet(nIds)
        for (w in 0 until kWays) { isEnd.set(pNode[kStart[w]]); isEnd.set(pNode[kEnd(w) - 1]) }
        val gid = cnt                          // reuse: becomes graph node id (or -1)
        var n = 0
        for (j in 0 until nIds) gid[j] = if ((cnt[j] >= 2 || isEnd[j]) && cnt[j] > 0) n++ else -1
        val nodeLat = IntArray(n); val nodeLon = IntArray(n)
        for (p in 0 until total) { val g = gid[pNode[p]]; if (g >= 0) { nodeLat[g] = pLat[p]; nodeLon[g] = pLon[p] } }

        // cumulative distance along the stream
        val cum = off.doubles(total)
        for (p in 1 until total) {
            cum[p] = cum[p - 1] + haversine(pLat[p - 1] / 1e6, pLon[p - 1] / 1e6, pLat[p] / 1e6, pLon[p] / 1e6)
        }

        // segments between consecutive intersections of the same way
        val sp0 = off.ints(); val sp1 = off.ints(); val sw = off.ints(); val su = off.ints(); val sv = off.ints()
        val sLen = off.doubles()
        for (w in 0 until kWays) {
            var last = -1
            for (p in kStart[w] until kEnd(w)) {
                if (gid[pNode[p]] < 0) continue
                if (last >= 0) {
                    val u = gid[pNode[last]]; val v = gid[pNode[p]]
                    val len = cum[p] - cum[last]
                    if (!(u == v && len < 1.0)) { sp0.add(last); sp1.add(p); sw.add(w); su.add(u); sv.add(v); sLen.add(len) }
                }
                last = p
            }
        }
        val S = sp0.size

        // edges
        val timeDs = off.ints(S)
        var M = 0
        fun fwd(s: Int) = kOneway[sw[s]] >= 0
        fun bwd(s: Int) = kOneway[sw[s]] <= 0
        for (s in 0 until S) {
            val speed = kSpeed[sw[s]].toDouble()
            timeDs[s] = max(1.0, Math.rint(sLen[s] / (speed / 3.6) * 10)).toInt()
            if (fwd(s)) M++
            if (bwd(s)) M++
        }
        val edgeStart = IntArray(n + 1)
        for (s in 0 until S) { if (fwd(s)) edgeStart[su[s] + 1]++ }
        for (s in 0 until S) { if (bwd(s)) edgeStart[sv[s] + 1]++ }
        for (i in 0 until n) edgeStart[i + 1] += edgeStart[i]
        val fill = edgeStart.copyOf(n)
        val eDst = off.ints(M); val eTime = off.ints(M); val eSeg = off.ints(M)
        for (s in 0 until S) if (fwd(s)) { val k = fill[su[s]]++; eDst[k] = sv[s]; eTime[k] = timeDs[s]; eSeg[k] = s }
        for (s in 0 until S) if (bwd(s)) { val k = fill[sv[s]]++; eDst[k] = su[s]; eTime[k] = timeDs[s]; eSeg[k] = s or (1 shl 31) }

        // shapes
        val shapeStart = off.ints(S + 1)
        for (s in 0 until S) shapeStart[s + 1] = shapeStart[s] + (sp1[s] - sp0[s] + 1)
        val shapeTotal = shapeStart[S]
        val shLat = off.ints(shapeTotal); val shLon = off.ints(shapeTotal)
        for (s in 0 until S) {
            var o = shapeStart[s]
            for (p in sp0[s]..sp1[s]) { shLat[o] = pLat[p]; shLon[o] = pLon[p]; o++ }
        }

        // spatial grid
        val CELL = 5000; val GRID_W = 4096
        var mnLat = Int.MAX_VALUE; var mnLon = Int.MAX_VALUE
        for (i in 0 until n) { mnLat = min(mnLat, nodeLat[i]); mnLon = min(mnLon, nodeLon[i]) }
        run {
            var a0 = Int.MAX_VALUE; var a1 = Int.MIN_VALUE; var o0 = Int.MAX_VALUE; var o1 = Int.MIN_VALUE
            for (p in 0 until total) { val la = pLat[p]; val lo = pLon[p]; a0 = min(a0, la); a1 = max(a1, la); o0 = min(o0, lo); o1 = max(o1, lo) }
            if (total > 0) { centerLat = (a0.toLong() + a1) / 2e6; centerLon = (o0.toLong() + o1) / 2e6 }
        }
        val minLat = mnLat - CELL; val minLon = mnLon - CELL
        val pairs0 = off.longs()
        for (s in 0 until S) {
            var a0 = Int.MAX_VALUE; var a1 = Int.MIN_VALUE; var o0 = Int.MAX_VALUE; var o1 = Int.MIN_VALUE
            for (i in shapeStart[s] until shapeStart[s + 1]) {
                val la = shLat[i]; val lo = shLon[i]
                a0 = min(a0, la); a1 = max(a1, la); o0 = min(o0, lo); o1 = max(o1, lo)
            }
            val cy0 = Math.floorDiv(a0 - minLat, CELL); val cy1 = Math.floorDiv(a1 - minLat, CELL)
            val cx0 = Math.floorDiv(o0 - minLon, CELL); val cx1 = Math.floorDiv(o1 - minLon, CELL)
            require(cx1 < GRID_W) { "Region too wide for the routing grid" }
            for (cy in cy0..cy1) for (cx in cx0..cx1) pairs0.add(((cy.toLong() * GRID_W + cx) shl 32) or s.toLong())
        }
        val pairs = sortedCopy(off, pairs0, dedupe = false)
        val np = pairs.size
        val cellKeys = off.ints(); val cellStart = off.ints()
        val repSeg = off.ints(np)
        for (i in 0 until np) {
            val key = (pairs[i] ushr 32).toInt()
            repSeg[i] = (pairs[i] and 0xffffffffL).toInt()
            if (i == 0 || key != (pairs[i - 1] ushr 32).toInt()) { cellKeys.add(key); cellStart.add(i) }
        }
        cellStart.add(np)

        // names
        val nameBytes = java.io.ByteArrayOutputStream()
        val nameOff = IntArray(nameList.size + 1)
        for ((i, s) in nameList.withIndex()) { nameBytes.write(s.toByteArray(Charsets.UTF_8)); nameOff[i + 1] = nameBytes.size() }
        while (nameBytes.size() % 4 != 0) nameBytes.write(0)

        var maxSpeed = 0f
        for (w in 0 until kWays) maxSpeed = max(maxSpeed, kSpeed[w])
        val vmax = (maxSpeed.toDouble() / 3.6 * 100).toInt() + 50

        BufferedOutputStream(out.outputStream(), 1 shl 20).use { os ->
            val bb = ByteBuffer.allocate(64 * 1024).order(ByteOrder.LITTLE_ENDIAN)
            fun ints(len: Int, get: (Int) -> Int) {
                var i = 0
                while (i < len) {
                    bb.clear()
                    while (i < len && bb.remaining() >= 4) bb.putInt(get(i++))
                    os.write(bb.array(), 0, bb.position())
                }
            }
            fun ints(a: IntArray) = ints(a.size) { a[it] }
            fun ints(a: BigInts) = ints(a.size) { a[it] }
            ints(intArrayOf(0x47524341, 1, n, M, S, shapeTotal, nameList.size, nameBytes.size(), cellKeys.size, np,
                minLat, minLon, CELL, GRID_W, vmax, EXT_LANES))
            ints(nodeLat); ints(nodeLon)
            ints(edgeStart); ints(eDst); ints(eTime); ints(eSeg)
            ints(su); ints(sv); ints(shapeStart); ints(S) { kName[sw[it]] }
            ints(S) { Math.rint(sLen[it] * 10).toInt() }
            ints(S) { (if (fwd(it)) 1 else 0) or (if (bwd(it)) 2 else 0) or (kClass[sw[it]].toInt() shl 8) or ((kLimit[sw[it]].toInt() and 0xff) shl 16) }
            ints(shLat); ints(shLon)
            ints(nameOff); os.write(nameBytes.toByteArray())
            ints(cellKeys); ints(cellStart); ints(repSeg)
            // extension (header[15] bit 0): turn-lane strings per segment, forward and backward (name ids, 0 = none)
            ints(S) { kLaneF[sw[it]] }; ints(S) { kLaneB[sw[it]] }
        }
        return n to S
    }

    companion object {
        /** Separates the parts of a ramp sign label: SIGN exit SIGN refs SIGN destination */
        const val SIGN = "\u001F"
        const val EXT_LANES = 1
    }
}
