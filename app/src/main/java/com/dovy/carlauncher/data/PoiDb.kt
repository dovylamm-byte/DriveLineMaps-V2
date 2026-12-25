package com.dovy.carlauncher.data

import android.database.sqlite.SQLiteDatabase
import kotlin.math.cos
import kotlin.math.sqrt

data class Place(
    val name: String, val cat: String, val lat: Double, val lon: Double,
    val addr: String, val distM: Double = 0.0,
)

enum class Category(val label: String, val codes: List<String>) {
    GAS("Gas", listOf("gas")),
    GROCERY("Grocery", listOf("grocery")),
    COFFEE("Coffee", listOf("coffee")),
    FOOD("Food", listOf("food", "fastfood")),
    PARKING("Parking", listOf("parking")),
    EV("EV", listOf("ev")),
    PHARMACY("Pharmacy", listOf("pharmacy")),
    CONVENIENCE("Convenience", listOf("convenience")),
    REPAIR("Auto repair", listOf("carrepair", "carwash")),
    HOTEL("Hotels", listOf("hotel")),
    HOSPITAL("Hospital", listOf("hospital")),
    BANK("ATM / Bank", listOf("atm", "bank")),
}

fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val k = 111_195.0
    val dy = (lat2 - lat1) * k
    val dx = (lon2 - lon1) * k * cos(Math.toRadians((lat1 + lat2) / 2))
    return sqrt(dx * dx + dy * dy)
}

/**
 * Offline search over every installed region's poi.sqlite at once (businesses, towns, streets, house addresses),
 * so a store just across the state line shows up even while you're in the other region's map.
 */
class PoiDb(private val pack: DataPack) {
    private var dbs: List<SQLiteDatabase> = emptyList()
    private var activeDb: SQLiteDatabase? = null
    private var openedKey = ""

    @Synchronized
    private fun all(): List<SQLiteDatabase> {
        val installed = pack.installed.value.filter { it.poiDb.isFile }
        val key = installed.joinToString("|") { it.id + ":" + it.poiDb.lastModified() } + "#" + pack.activePack?.id
        if (key == openedKey) return dbs
        dbs.forEach { try { it.close() } catch (e: Exception) { } }
        val opened = installed.mapNotNull { p ->
            try { p.id to SQLiteDatabase.openDatabase(p.poiDb.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS) }
            catch (e: Exception) { null }
        }
        dbs = opened.map { it.second }
        activeDb = opened.firstOrNull { it.first == pack.activePack?.id }?.second ?: dbs.firstOrNull()
        openedKey = key
        return dbs
    }

    private fun db(): SQLiteDatabase? { all(); return activeDb }

    val available get() = pack.installed.value.any { it.poiDb.isFile }

    /** Run a query on every region; regions missing a table (older packs) are skipped. */
    private fun <T> each(block: (SQLiteDatabase) -> List<T>): List<T> = all().flatMap { d -> try { block(d) } catch (e: Exception) { emptyList() } }

    /** Same place found in two overlapping regions → keep one. */
    private fun List<Place>.dedupe() = distinctBy { "${it.name}|${(it.lat * 5000).toInt()}|${(it.lon * 5000).toInt()}" }

    fun byCategory(cat: Category, lat: Double, lon: Double, limit: Int = 40): List<Place> {
        val qs = cat.codes.joinToString(",") { "?" }
        var radiusKm = 8.0
        var out: List<Place> = emptyList()
        while (radiusKm <= 120) {
            val dLat = radiusKm / 111.0
            val dLon = radiusKm / (111.0 * cos(Math.toRadians(lat)))
            val args = cat.codes + listOf(lat - dLat, lat + dLat, lon - dLon, lon + dLon).map { it.toString() }
            out = each { d ->
                d.rawQuery(
                    "SELECT name,cat,lat,lon,addr FROM poi WHERE cat IN ($qs) AND lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?",
                    args.toTypedArray(),
                ).use { c -> buildList { while (c.moveToNext()) add(row(c.getString(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getString(4), lat, lon)) } }
            }.dedupe()
            if (out.size >= limit / 2) break
            radiusKm *= 2.5
        }
        return out.sortedBy { it.distM }.take(limit)
    }

    /** A place found along the route: how far ahead (along the road) and how far off the route it is. */
    data class Ahead(val place: Place, val aheadM: Double, val offM: Double)

    /**
     * Businesses of a category near the road ahead (gas on the way, coffee on the way…), nearest-ahead first.
     * Looks [aheadM] along the route from point [fromIdx] and up to [maxOffM] either side of it.
     */
    fun alongRoute(cat: Category, route: com.dovy.carlauncher.nav.Route, fromIdx: Int,
                   aheadM: Double = 80_000.0, maxOffM: Double = 1_500.0, limit: Int = 25): List<Ahead> {
        val n = route.lat.size
        if (n < 2) return emptyList()
        val start = fromIdx.coerceIn(0, n - 1)
        val base = route.cumDistM[start]
        // sample the road ahead every ~150 m
        val sLat = ArrayList<Double>(); val sLon = ArrayList<Double>(); val sCum = ArrayList<Double>()
        var last = -1e9
        for (i in start until n) {
            val c = route.cumDistM[i] - base
            if (c > aheadM) break
            if (c - last >= 150 || i == n - 1) { sLat += route.lat[i]; sLon += route.lon[i]; sCum += c; last = c }
        }
        if (sLat.isEmpty()) return emptyList()
        val qs = cat.codes.joinToString(",") { "?" }
        val found = HashMap<String, Ahead>()
        // query in ~5 km chunks so a long route doesn't pull a whole state's worth of rows
        var k = 0
        while (k < sLat.size) {
            val e = minOf(sLat.size, k + 34)
            var a0 = 90.0; var a1 = -90.0; var o0 = 180.0; var o1 = -180.0
            for (i in k until e) { a0 = minOf(a0, sLat[i]); a1 = maxOf(a1, sLat[i]); o0 = minOf(o0, sLon[i]); o1 = maxOf(o1, sLon[i]) }
            val dLat = maxOffM / 111_000.0; val dLon = maxOffM / (111_000.0 * cos(Math.toRadians((a0 + a1) / 2)))
            val args = cat.codes + listOf(a0 - dLat, a1 + dLat, o0 - dLon, o1 + dLon).map { it.toString() }
            val rows = each { d ->
                d.rawQuery("SELECT name,cat,lat,lon,addr FROM poi WHERE cat IN ($qs) AND lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? LIMIT 3000",
                    args.toTypedArray()).use { c ->
                    buildList { while (c.moveToNext()) add(Place(c.getString(0) ?: "", c.getString(1) ?: "", c.getDouble(2), c.getDouble(3), c.getString(4) ?: "")) }
                }
            }
            for (p in rows) {
                var bi = -1; var bd = Double.MAX_VALUE
                for (i in sLat.indices) { val d = distanceM(p.lat, p.lon, sLat[i], sLon[i]); if (d < bd) { bd = d; bi = i } }
                if (bd > maxOffM || bi < 0) continue
                val key = "${p.name}|${(p.lat * 5000).toInt()}|${(p.lon * 5000).toInt()}"
                val ahead = sCum[bi]
                if (ahead < 150 && bi == 0) continue   // already alongside / behind
                val prev = found[key]
                if (prev == null || bd < prev.offM) found[key] = Ahead(p.copy(distM = ahead), ahead, bd)
            }
            k = e
        }
        return found.values.sortedBy { it.aheadM + it.offM * 2 }.take(limit)
    }

    private val houseNumber = Regex("""^\s*(\d+[A-Za-z]?(?:-\d+[A-Za-z]?)?)\s+(.+)$""")

    fun search(text: String, lat: Double, lon: Double, limit: Int = 40): List<Place> {
        val q = text.trim()
        if (q.isEmpty()) return emptyList()
        // "12 Main St, Monsey" → house number + street (+ town)
        val m = houseNumber.find(q)
        val addresses = if (m != null) searchAddresses(m.groupValues[1], m.groupValues[2], lat, lon) else emptyList()

        val tokens = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        val pois = if (tokens.isEmpty()) emptyList() else {
            val match = tokens.joinToString(" ") { "$it*" }
            each { d ->
                d.rawQuery(
                    "SELECT p.name,p.cat,p.lat,p.lon,p.addr FROM poi p JOIN poi_fts f ON f.docid=p.id WHERE poi_fts MATCH ? LIMIT 4000",
                    arrayOf(match),
                ).use { c -> buildList { while (c.moveToNext()) add(row(c.getString(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getString(4), lat, lon)) } }
            }.dedupe().sortedBy { it.distM }
        }
        val places = searchPlaces(q, lat, lon, 5)
        val streets = if (m == null) searchStreets(q, lat, lon, 8) else emptyList()
        val list = if (addresses.isNotEmpty()) addresses + places + pois else places + mergeStreets(pois, streets)
        return list.take(limit)
    }

    /** Streets go among the businesses by distance, but never push all businesses off the list. */
    private fun mergeStreets(pois: List<Place>, streets: List<Place>): List<Place> =
        (pois.take(30) + streets).sortedBy { it.distM } + pois.drop(30)

    /** House addresses: number + street, optionally ", Town". Nearest first, matching town first. */
    fun searchAddresses(num: String, rest: String, lat: Double, lon: Double, limit: Int = 15): List<Place> {
        val parts = rest.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val street = parts.firstOrNull() ?: return emptyList()
        val town = parts.drop(1).joinToString(" ").lowercase()
        val match = com.dovy.carlauncher.data.osm.StreetKey.match(street) ?: return emptyList()
        val found = each { d ->
            d.rawQuery(
                "SELECT a.num,a.street,a.city,a.lat,a.lon FROM addr a JOIN addr_fts f ON f.docid=a.id WHERE addr_fts MATCH ? AND a.num = ? COLLATE NOCASE LIMIT 300",
                arrayOf(match, num),
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(Place("${c.getString(0)} ${c.getString(1)}", "address", c.getDouble(3), c.getDouble(4),
                        c.getString(2) ?: "", distanceM(lat, lon, c.getDouble(3), c.getDouble(4))))
                }
            }
        }.dedupe()
        val exact = found.map { p -> if (p.addr.isBlank()) p.copy(addr = nearestPlaceName(p.lat, p.lon) ?: "") else p }
        if (exact.isNotEmpty()) return exact.sortedWith(compareBy({ town.isNotEmpty() && !it.addr.lowercase().contains(town) }, { it.distM })).take(limit)
        return estimateAddress(num, street, town, match, lat, lon, limit)
    }

    /**
     * The exact house isn't in the map data (common: many towns have streets but few house numbers in OpenStreetMap).
     * Estimate it between the nearest known numbers on the same street; failing that, offer the street itself.
     */
    private fun estimateAddress(num: String, street: String, town: String, match: String, lat: Double, lon: Double, limit: Int): List<Place> {
        val target = Regex("\\d+").find(num)?.value?.toIntOrNull() ?: return emptyList()
        data class A(val n: Int, val street: String, val city: String, val lat: Double, val lon: Double)
        val known = each { d ->
            d.rawQuery(
                "SELECT a.num,a.street,a.city,a.lat,a.lon FROM addr a JOIN addr_fts f ON f.docid=a.id WHERE addr_fts MATCH ? LIMIT 3000",
                arrayOf(match),
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val n = Regex("\\d+").find(c.getString(0) ?: "")?.value?.toIntOrNull() ?: continue
                        add(A(n, c.getString(1) ?: "", c.getString(2) ?: "", c.getDouble(3), c.getDouble(4)))
                    }
                }
            }
        }
        val out = ArrayList<Place>()
        // one estimate per distinct street (Main St in two towns are different streets)
        for ((_, group) in known.groupBy { it.street.lowercase() + "|" + (it.lat * 20).toInt() + "|" + (it.lon * 20).toInt() }) {
            val sameSide = group.filter { it.n % 2 == target % 2 }.ifEmpty { group }
            val below = sameSide.filter { it.n <= target }.maxByOrNull { it.n }
            val above = sameSide.filter { it.n >= target }.minByOrNull { it.n }
            val (la, lo) = when {
                below != null && above != null && above.n != below.n -> {
                    val t = (target - below.n).toDouble() / (above.n - below.n)
                    (below.lat + (above.lat - below.lat) * t) to (below.lon + (above.lon - below.lon) * t)
                }
                below != null && (above == null || above.n == below.n) -> below.lat to below.lon
                above != null -> above.lat to above.lon
                else -> continue
            }
            // nearest known number shouldn't be absurdly far off (e.g. 9 vs 4000)
            val gap = minOf(below?.let { target - it.n } ?: Int.MAX_VALUE, above?.let { it.n - target } ?: Int.MAX_VALUE)
            if (gap > 400) continue
            val g = group.first()
            val city = g.city.ifBlank { nearestPlaceName(la, lo) ?: "" }
            out += Place("$num ${g.street}", "address", la, lo, listOf(city, "approximate").filter { it.isNotBlank() }.joinToString(" · "),
                distanceM(lat, lon, la, lo))
        }
        if (out.isNotEmpty()) return out.sortedWith(compareBy({ town.isNotEmpty() && !it.addr.lowercase().contains(town) }, { it.distM })).take(limit)
        // no numbers on that street at all: take them to the street
        return searchStreets(street, lat, lon, limit).map { p ->
            p.copy(name = "$num ${p.name}", cat = "address", addr = listOf(p.addr, "house number not in map, goes to the street").filter { it.isNotBlank() }.joinToString(" · "))
        }.sortedWith(compareBy({ town.isNotEmpty() && !it.addr.lowercase().contains(town) }, { it.distM }))
    }

    /**
     * Online fallback for house numbers (TomTom has them almost everywhere). Needs internet and the free TomTom key
     * from Settings → Traffic. Blocking: call from a background thread.
     */
    fun onlineAddress(query: String, lat: Double, lon: Double, key: String): List<Place> = try {
        val q = java.net.URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
        // classic Search API first, then the newer Orbis one (some keys only work with one of them)
        val body = listOf(
            "https://api.tomtom.com/search/2/geocode/$q.json?key=$key&lat=$lat&lon=$lon&limit=5",
            "https://api.tomtom.com/maps/orbis/places/geocode/$q.json?apiVersion=1&key=$key&lat=$lat&lon=$lon&limit=5",
        ).firstNotNullOfOrNull { u ->
            try {
                val c = java.net.URL(u).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 6000
                try { if (c.responseCode in 200..299) c.inputStream.bufferedReader().readText() else null } finally { c.disconnect() }
            } catch (e: Exception) { null }
        } ?: ""
        val res = org.json.JSONObject(body).optJSONArray("results") ?: org.json.JSONArray()
        (0 until res.length()).mapNotNull { i ->
            val r = res.getJSONObject(i)
            val pos = r.optJSONObject("position") ?: return@mapNotNull null
            val a = r.optJSONObject("address") ?: org.json.JSONObject()
            val la = pos.optDouble("lat"); val lo = pos.optDouble("lon")
            val line = listOf(a.optString("streetNumber"), a.optString("streetName")).filter { it.isNotBlank() }.joinToString(" ")
                .ifBlank { a.optString("freeformAddress") }
            Place(line, "address", la, lo, listOf(a.optString("municipality"), a.optString("countrySubdivision"), "online").filter { it.isNotBlank() }.joinToString(" · "),
                distanceM(lat, lon, la, lo))
        }
    } catch (e: Exception) { emptyList() }

    /** Does the text look like a house address ("123 Tice", "12 Main St, Monsey")? */
    fun looksLikeAddress(text: String) = houseNumber.containsMatchIn(text)

    /** "Main Street" without a number: points along matching streets, nearest first, one per town. */
    fun searchStreets(text: String, lat: Double, lon: Double, limit: Int = 8): List<Place> {
        val match = com.dovy.carlauncher.data.osm.StreetKey.match(text.split(",").first()) ?: return emptyList()
        val found = each { d ->
            d.rawQuery(
                "SELECT s.name,s.lat,s.lon FROM street s JOIN street_fts f ON f.docid=s.id WHERE street_fts MATCH ? LIMIT 2000",
                arrayOf(match),
            ).use { c -> buildList { while (c.moveToNext()) add(Place(c.getString(0), "street", c.getDouble(1), c.getDouble(2), "", distanceM(lat, lon, c.getDouble(1), c.getDouble(2)))) } }
        }.sortedBy { it.distM }
        // keep the nearest point of each street per town
        val seen = HashSet<String>()
        val out = ArrayList<Place>()
        for (p in found) {
            if (out.size >= limit) break
            val town = nearestPlaceName(p.lat, p.lon) ?: ""
            if (seen.add(p.name.lowercase() + "|" + town)) out += p.copy(addr = town)
        }
        return out
    }

    /** Does this region's database have house addresses (packs built before address search don't)? */
    fun hasAddresses(file: java.io.File): Boolean = try {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { d ->
            d.rawQuery("SELECT 1 FROM sqlite_master WHERE name='addr'", null).use { it.moveToFirst() }
        }
    } catch (e: Exception) { false }

    /** Towns, villages, neighbourhoods - used for weather lookups and as search results. */
    fun searchPlaces(text: String, lat: Double, lon: Double, limit: Int = 15): List<Place> {
        val q = text.trim()
        if (q.isEmpty()) return emptyList()
        return each { d ->
            d.rawQuery(
                "SELECT name,kind,lat,lon,pop FROM place WHERE name LIKE ? ORDER BY (name LIKE ?) DESC, pop DESC LIMIT 60",
                arrayOf("$q%", q),
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(row(c.getString(0), "place:" + c.getString(1), c.getDouble(2), c.getDouble(3), c.getString(1).replaceFirstChar { it.uppercase() }, lat, lon) to c.getLong(4))
                }
            }
        }.distinctBy { "${it.first.name}|${(it.first.lat * 100).toInt()}|${(it.first.lon * 100).toInt()}" }
            .sortedWith(compareBy({ !it.first.name.equals(q, true) }, { -it.second }))
            .map { it.first }.take(limit)
    }

    /** Middle of the installed region (used before the first GPS fix). */
    fun center(): Pair<Double, Double>? = meta("center")?.split(",")?.let {
        val la = it.getOrNull(0)?.toDoubleOrNull(); val lo = it.getOrNull(1)?.toDoubleOrNull()
        if (la != null && lo != null) la to lo else null
    }

    fun regionName(): String? = meta("region")

    private fun meta(key: String): String? = try {
        db()?.rawQuery("SELECT v FROM meta WHERE k = ?", arrayOf(key))?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) { null }

    fun nearestPlaceName(lat: Double, lon: Double): String? {
        val r = 0.15
        var best: String? = null
        var bestD = Double.MAX_VALUE
        for (d in all()) try {
            d.rawQuery(
                "SELECT name,lat,lon,kind FROM place WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? AND kind IN ('city','town','village','hamlet','suburb','borough')",
                arrayOf((lat - r).toString(), (lat + r).toString(), (lon - r).toString(), (lon + r).toString()),
            ).use { c ->
                while (c.moveToNext()) {
                    val dm = distanceM(lat, lon, c.getDouble(1), c.getDouble(2))
                    if (dm < bestD) { bestD = dm; best = c.getString(0) }
                }
            }
        } catch (e: Exception) { }
        return best
    }

    private fun row(name: String?, cat: String?, la: Double, lo: Double, addr: String?, lat: Double, lon: Double) =
        Place(name ?: "", cat ?: "", la, lo, addr ?: "", distanceM(lat, lon, la, lo))
}
