package com.dovy.carlauncher.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.PowerManager
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.osm.PackBuilder
import com.dovy.carlauncher.data.osm.PoiSink
import com.dovy.carlauncher.data.pmtiles.HttpRangeSource
import com.dovy.carlauncher.data.pmtiles.PmTiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Downloads an offline map region:
 *   1. map tiles  – cut out of the latest Protomaps world map (build.protomaps.com), only the tiles for the region
 *   2. road data  – the region's OpenStreetMap extract from Geofabrik
 *   3. builds the search database and routing graph on the unit, then deletes the raw OSM file
 */
class MapDownloader(private val app: CarApp) {
    val regions = Regions(app)

    data class State(
        val regionId: String, val name: String, val stage: String, val fraction: Float,
        val detail: String = "", val error: String? = null, val finished: Boolean = false,
    ) { val running get() = error == null && !finished }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state
    private var job: Job? = null
    @Volatile private var cancelRequested = false

    /** Size of the region's OSM file (to warn about very large regions before starting). */
    suspend fun osmSize(r: Regions.Region): Long = withContext(Dispatchers.IO) {
        try { head(r.pbfUrl).first } catch (e: Exception) { -1L }
    }

    fun start(r: Regions.Region) {
        if (_state.value?.running == true) return
        cancelRequested = false
        _state.value = State(r.id, r.name, "Starting…", 0f)
        job = app.scope.launch(Dispatchers.IO) {
            val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Driveline:maps").apply { setReferenceCounted(false); acquire(4 * 3600_000L) }
            val id = r.id.replace(Regex("[^A-Za-z0-9_-]+"), "-")
            val tmp = File(app.pack.packsDir, "$id.tmp")
            val pbf = File(app.pack.root, "download/$id.osm.pbf")
            try {
                install(r, id, tmp, pbf)
            } catch (e: InterruptedException) {
                tmp.deleteRecursively(); pbf.delete()
                _state.value = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                tmp.deleteRecursively(); pbf.delete()
                _state.value = null
            } catch (e: Throwable) {
                tmp.deleteRecursively()
                val msg = when (e) {
                    is OutOfMemoryError -> "This region is too big for the unit's memory. Pick a smaller area (a state or province)."
                    is java.net.UnknownHostException -> "No internet connection."
                    else -> e.message ?: e.javaClass.simpleName
                }
                _state.value = _state.value?.copy(error = msg) ?: State(r.id, r.name, "", 0f, error = msg)
            } finally {
                wl.release()
            }
        }
    }

    /**
     * Adds search + turn-by-turn to a map that only has the map picture (e.g. an import where the build didn't finish).
     * Uses a matching .osm.pbf already on the unit / SD / USB if there is one, otherwise downloads it from Geofabrik.
     */
    fun addDirections(p: InstalledPack) {
        if (_state.value?.running == true) return
        cancelRequested = false
        _state.value = State("fix:" + p.id, p.name, "Starting…", 0f)
        job = app.scope.launch(Dispatchers.IO) {
            val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Driveline:maps").apply { setReferenceCounted(false); acquire(4 * 3600_000L) }
            var downloaded: File? = null
            try {
                val meta = p.meta()
                // 1. where is the road data for this map?
                set("Finding road data for ${p.name}…", 0f)
                val slug = (meta.optString("regionPath").ifEmpty { meta.optString("region") }).substringAfterLast('/')
                    .ifEmpty { p.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') }
                val local = if (Storage.canRead(app)) Storage.findPacks(app, maxDepth = 3).flatMap { d ->
                    d.listFiles()?.filter { it.isFile && it.name.endsWith(".osm.pbf") }.orEmpty()
                }.firstOrNull { it.name.startsWith(slug) } else null
                val pbf: File = local ?: run {
                    val url = meta.optString("regionPath").takeIf { it.isNotEmpty() }?.let { "https://download.geofabrik.de/$it-latest.osm.pbf" }
                        ?: run {
                            val list = regions.load()
                            (list.firstOrNull { it.id == meta.optString("region") }
                                ?: list.firstOrNull { it.name.equals(p.name, ignoreCase = true) && !regions.hasChildren(it.id) }
                                ?: list.firstOrNull { it.name.equals(p.name, ignoreCase = true) })?.pbfUrl
                        }
                        ?: throw IOException("Couldn't tell which region \"${p.name}\" is. Delete it and download the region instead.")
                    val (size, _) = head(url)
                    if (size > MAX_OSM_BYTES) throw IOException("That region is too big to build on the unit.")
                    val f = File(app.pack.root, "download/${p.id}.osm.pbf").also { it.parentFile?.mkdirs() }
                    downloaded = f
                    downloadResumable(url, f, size) { done ->
                        set("Downloading roads & places", done.toFloat() / size.coerceAtLeast(1) * 0.5f, "${done / 1_000_000} of ${size / 1_000_000} MB")
                    }
                    f
                }
                val base = if (local != null) 0f else 0.5f
                // 2. build next to the map
                val err = app.pack.buildDirections(pbf, p.dir, p.name) { stage, f ->
                    if (cancelRequested) throw InterruptedException()
                    set("$stage…", base + f * (1 - base), "This can take several minutes")
                }
                if (err != null) throw IOException("Building search and directions failed: $err")
                downloaded?.delete()
                withContext(Dispatchers.Main) { app.pack.refresh() }
                _state.value = _state.value?.copy(stage = "Ready", fraction = 1f, detail = "Search and directions are ready offline", finished = true)
            } catch (e: InterruptedException) {
                downloaded?.delete(); _state.value = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                downloaded?.delete(); _state.value = null
            } catch (e: Throwable) {
                val msg = if (e is java.net.UnknownHostException) "No internet connection." else e.message ?: e.javaClass.simpleName
                _state.value = _state.value?.copy(error = msg)
            } finally {
                wl.release()
            }
        }
    }

    fun cancel() { cancelRequested = true; job?.cancel() }
    fun dismiss() { if (_state.value?.running != true) _state.value = null }

    private fun check() { if (cancelRequested || job?.isActive == false) throw InterruptedException() }

    private fun set(stage: String, f: Float, detail: String = "") {
        _state.value = _state.value?.copy(stage = stage, fraction = f.coerceIn(0f, 1f), detail = detail)
    }

    private suspend fun install(r: Regions.Region, id: String, tmp: File, pbf: File) {
        val area = r.area ?: throw IOException("This region has no outline in the catalog.")
        tmp.deleteRecursively(); tmp.mkdirs()

        // ---- sizes, latest world map build
        set("Checking region size…", 0f)
        val (pbfSize, pbfDate) = head(r.pbfUrl)
        if (pbfSize > MAX_OSM_BYTES) throw IOException(
            "${r.name} is too big to build on the unit (${pbfSize / 1_000_000} MB of road data). Pick a smaller area inside it.")
        set("Finding the latest world map…", 0.01f)
        val build = latestProtomapsBuild()
        val src = HttpRangeSource("https://build.protomaps.com/$build")
        val plan = PmTiles.plan(src, area, 15) { check(); set("Reading the map index…", 0.02f, it) }
        check()

        val need = plan.totalBytes + pbfSize * 2 + 64_000_000
        val free = app.pack.root.usableSpace
        if (free in 1 until need) throw IOException("Not enough storage: needs about ${need / 1_000_000} MB, ${free / 1_000_000} MB free.")

        val total = (plan.totalBytes + pbfSize * 2).toFloat().coerceAtLeast(1f)

        // ---- fonts (shared, once)
        if (!app.pack.hasFonts()) { set("Downloading map fonts…", 0.03f); downloadFonts() }
        check()

        // ---- map tiles
        PmTiles.extract(src, plan, area, File(tmp, "map.pmtiles"), { done, all ->
            set("Downloading map", done / total, "${done / 1_000_000} of ${all / 1_000_000} MB")
        }, { cancelRequested })
        check()

        // ---- OSM extract (resumable)
        pbf.parentFile?.mkdirs()
        val base = plan.totalBytes
        downloadResumable(r.pbfUrl, pbf, pbfSize) { done ->
            set("Downloading roads & places", (base + done) / total, "${done / 1_000_000} of ${pbfSize / 1_000_000} MB")
        }
        check()

        // ---- build search + routing on the unit
        val err = app.pack.buildDirections(pbf, tmp, r.name) { stage, f ->
            if (cancelRequested) throw InterruptedException()
            set("$stage…", (base + pbfSize + f * pbfSize) / total, "This can take several minutes")
        }
        if (err != null) throw IOException("Building search and directions failed: $err")
        pbf.delete()

        // ---- install
        r.geometry?.let { File(tmp, "region.json").writeText(it.toString()) }
        app.pack.writeMeta(tmp, id, r.name, "protomaps") {
            put("parent", r.parent ?: "")
            put("tilesBuild", build.removeSuffix(".pmtiles"))
            put("osmDate", pbfDate)
            put("region", r.id)
        }
        val dest = File(app.pack.packsDir, id)
        dest.deleteRecursively()
        if (!tmp.renameTo(dest)) throw IOException("Couldn't save the map")
        withContext(Dispatchers.Main) { app.pack.refresh() }
        _state.value = _state.value?.copy(stage = "Ready", fraction = 1f, detail = "Map, search and directions are ready offline", finished = true)
    }

    // ------------------------------------------------------------------ helpers
    private fun connect(url: String, method: String = "GET", range: Long? = null): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20_000; c.readTimeout = 60_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "Driveline/1.0 (Android head unit)")
        if (range != null) c.setRequestProperty("Range", "bytes=$range-")
        return c
    }

    /** (size, yyyy-MM-dd last modified) */
    private fun head(url: String): Pair<Long, String> {
        val c = connect(url, "HEAD")
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode} for $url")
            val size = c.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
            val lm = c.lastModified.takeIf { it > 0 } ?: System.currentTimeMillis()
            return size to SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(lm))
        } finally { c.disconnect() }
    }

    private fun downloadResumable(url: String, to: File, expected: Long, progress: (Long) -> Unit) {
        var attempt = 0
        while (true) {
            check()
            val have = if (to.isFile) to.length() else 0L
            if (expected > 0 && have == expected) return
            if (expected > 0 && have > expected) to.delete()
            try {
                val c = connect(url, range = if (have > 0) have else null)
                try {
                    val code = c.responseCode
                    val append = code == 206
                    if (code !in 200..299) throw IOException("HTTP $code")
                    var done = if (append) have else 0L
                    c.inputStream.use { ins ->
                        java.io.FileOutputStream(to, append).use { out ->
                            val buf = ByteArray(1 shl 16)
                            var last = 0L
                            while (true) {
                                if (cancelRequested) throw InterruptedException()
                                val n = ins.read(buf); if (n < 0) break
                                out.write(buf, 0, n); done += n
                                if (done - last > 1_000_000) { progress(done); last = done }
                            }
                        }
                    }
                    progress(done)
                    if (expected <= 0 || done == expected) return
                } finally { c.disconnect() }
            } catch (e: InterruptedException) { throw e } catch (e: IOException) {
                if (++attempt >= 8) throw e
                Thread.sleep(2000L * attempt)
            }
        }
    }

    /** Newest daily world map, e.g. "20261116.pmtiles". */
    private fun latestProtomapsBuild(): String {
        try {
            val c = connect("https://build-metadata.protomaps.dev/builds.json")
            try {
                if (c.responseCode in 200..299) {
                    val txt = c.inputStream.bufferedReader().readText()
                    Regex("(\\d{8})\\.pmtiles").findAll(txt).map { it.groupValues[1] }.maxOrNull()?.let { return "$it.pmtiles" }
                }
            } finally { c.disconnect() }
        } catch (e: Exception) { }
        // fall back: probe recent dates
        val f = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        for (d in 0..60) {
            val name = f.format(Date(System.currentTimeMillis() - d * 86_400_000L)) + ".pmtiles"
            try {
                val c = connect("https://build.protomaps.com/$name", "HEAD")
                try { if (c.responseCode in 200..299) return name } finally { c.disconnect() }
            } catch (e: Exception) { }
        }
        throw IOException("Couldn't reach the map server (build.protomaps.com).")
    }

    private suspend fun downloadFonts() = withContext(Dispatchers.IO) {
        val stacks = mapOf("Noto Sans Regular" to "NotoSansRegular", "Noto Sans Medium" to "NotoSansBold")
        val sem = Semaphore(8)
        stacks.flatMap { (remote, local) ->
            (0 until 256).map { i ->
                async {
                    sem.withPermit {
                        val range = "${i * 256}-${i * 256 + 255}"
                        val dest = File(app.pack.fonts, "$local/$range.pbf")
                        if (dest.isFile) return@withPermit
                        dest.parentFile?.mkdirs()
                        val url = "https://protomaps.github.io/basemaps-assets/fonts/${remote.replace(" ", "%20")}/$range.pbf"
                        try {
                            val tmp = File(dest.path + ".part")
                            Regions.download(url, tmp); tmp.renameTo(dest)
                        } catch (e: Exception) { /* that script isn't in the font: skip */ }
                    }
                }
            }
        }.awaitAll()
        if (!app.pack.hasFonts()) throw IOException("Couldn't download the map fonts.")
    }

    companion object {
        /** Bigger OSM files than this don't fit in a head unit's app memory while building. */
        const val MAX_OSM_BYTES = 1_100_000_000L
    }
}
