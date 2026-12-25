package com.dovy.carlauncher.data

import android.content.Context
import com.dovy.carlauncher.data.pmtiles.PmTiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The list of downloadable regions: every continent, country, state and province that
 * Geofabrik publishes an OpenStreetMap extract for (download.geofabrik.de).
 */
class Regions(private val ctx: Context) {
    class Region(val id: String, val name: String, val parent: String?, val pbfUrl: String, val geometry: JSONObject?) {
        val area: PmTiles.Region? by lazy { geometry?.let { parseGeometry(it) } }
        fun contains(lat: Double, lon: Double) = area?.contains(lon, lat) == true
    }

    private val cache = File(ctx.filesDir, "geofabrik-index.json")
    @Volatile private var all: List<Region>? = null

    val loaded get() = all != null

    /** Loads the catalog (from cache when it's under 30 days old, otherwise from the internet). */
    suspend fun load(forceRefresh: Boolean = false): List<Region> = withContext(Dispatchers.IO) {
        all?.takeIf { !forceRefresh }?.let { return@withContext it }
        val fresh = cache.isFile && System.currentTimeMillis() - cache.lastModified() < 30L * 24 * 3600 * 1000
        if (!fresh || forceRefresh) {
            try {
                val tmp = File(cache.path + ".part")
                download(INDEX_URL, tmp)
                tmp.renameTo(cache)
            } catch (e: Exception) {
                if (!cache.isFile) throw e   // no copy at all: report the error
            }
        }
        val root = JSONObject(cache.readText())
        val feats = root.getJSONArray("features")
        val out = ArrayList<Region>(feats.length())
        for (i in 0 until feats.length()) {
            val f = feats.getJSONObject(i)
            val p = f.getJSONObject("properties")
            val pbf = p.optJSONObject("urls")?.optString("pbf").orEmpty()
            if (pbf.isEmpty()) continue
            out += Region(p.getString("id"), p.getString("name"), p.optString("parent").ifEmpty { null }, pbf, f.optJSONObject("geometry"))
        }
        all = out
        out
    }

    fun byId(id: String) = all?.firstOrNull { it.id == id }
    fun children(parent: String?) = all.orEmpty().filter { it.parent == parent }.sortedBy { it.name.lowercase() }
    fun hasChildren(id: String) = all.orEmpty().any { it.parent == id }

    /** Regions you're standing in, most specific first (e.g. New York → United States → North America). */
    fun containing(lat: Double, lon: Double): List<Region> {
        val list = all.orEmpty().filter { it.contains(lat, lon) }
        fun depth(r: Region): Int { var d = 0; var p = r.parent; while (p != null) { d++; p = byId(p)?.parent }; return d }
        return list.sortedByDescending { depth(it) }
    }

    fun search(q: String): List<Region> {
        val s = q.trim().lowercase()
        if (s.isEmpty()) return emptyList()
        return all.orEmpty().filter { it.name.lowercase().contains(s) }
            .sortedWith(compareBy({ !it.name.lowercase().startsWith(s) }, { it.name.length }))
            .take(40)
    }

    /** "North America › United States" */
    fun path(r: Region): String {
        val parts = ArrayList<String>()
        var p = r.parent
        while (p != null) { val x = byId(p) ?: break; parts.add(0, x.name); p = x.parent }
        return parts.joinToString(" › ")
    }

    companion object {
        const val INDEX_URL = "https://download.geofabrik.de/index-v1.json"

        /** GeoJSON Polygon / MultiPolygon → region */
        fun parseGeometry(g: JSONObject): PmTiles.Region? {
            val type = g.optString("type")
            val coords = g.optJSONArray("coordinates") ?: return null
            val polys = ArrayList<List<DoubleArray>>()
            fun ring(a: JSONArray): DoubleArray {
                val d = DoubleArray(a.length() * 2)
                for (i in 0 until a.length()) { val pt = a.getJSONArray(i); d[i * 2] = pt.getDouble(0); d[i * 2 + 1] = pt.getDouble(1) }
                return d
            }
            fun poly(a: JSONArray) = (0 until a.length()).map { ring(a.getJSONArray(it)) }
            when (type) {
                "Polygon" -> polys += poly(coords)
                "MultiPolygon" -> for (i in 0 until coords.length()) polys += poly(coords.getJSONArray(i))
                else -> return null
            }
            return if (polys.isEmpty()) null else PmTiles.Region.of(polys)
        }

        fun download(url: String, to: File) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 20_000; c.readTimeout = 60_000
            c.setRequestProperty("User-Agent", "Driveline/1.0 (Android head unit)")
            try {
                if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
                c.inputStream.use { i -> to.outputStream().use { o -> i.copyTo(o, 1 shl 16) } }
            } finally { c.disconnect() }
        }
    }
}
