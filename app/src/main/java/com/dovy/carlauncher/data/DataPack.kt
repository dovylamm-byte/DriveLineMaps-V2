package com.dovy.carlauncher.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.dovy.carlauncher.data.pmtiles.PmTiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PackStatus(
    val tiles: Boolean, val poi: Boolean, val route: Boolean, val fonts: Boolean,
    val sizeMb: Long, val version: Int,
    val activeId: String? = null, val activeName: String? = null,
    /** "protomaps" for packs downloaded in the app, "omt" for ones built on a PC with planetiler. */
    val schema: String = "protomaps",
) {
    val complete get() = tiles && poi && route
}

/** One offline map region on the device. */
class InstalledPack(
    val id: String, val name: String, val dir: File, val installed: Long, val schema: String,
    val sizeBytes: Long, val region: PmTiles.Region?, val tilesBuild: String?, val osmDate: String?, val parent: String?,
) {
    val tiles get() = File(dir, "map.pmtiles")
    val poiDb get() = File(dir, "poi.sqlite")
    val route get() = File(dir, "route.bin")
    fun contains(lat: Double, lon: Double) = region?.contains(lon, lat) == true
    /** Directions data built with speed limits, exit signs and lane arrows (route.bin extension flag). */
    val hasDriveExtras: Boolean get() = try {
        java.io.RandomAccessFile(route, "r").use { f -> f.seek(60); Integer.reverseBytes(f.readInt()) and 1 != 0 }
    } catch (e: Exception) { false }

    /** Has search + turn-by-turn data (not just the map picture). */
    val hasDirections get() = route.isFile && poiDb.isFile
    fun meta(): JSONObject = try { JSONObject(File(dir, "pack.json").readText()) } catch (e: Exception) { JSONObject() }
}

/**
 * Offline map regions live in  Android/data/com.dovy.carlauncher/files/maps/
 *   packs/<id>/{map.pmtiles, poi.sqlite, route.bin, pack.json, region.json}
 *   fonts/                      (shared by all regions)
 * Nothing is preloaded: regions are downloaded in Settings → Maps, or imported from USB / SD.
 * The active region follows the car (whichever installed region you're in), unless one is pinned.
 */
class DataPack(private val ctx: Context, private val prefs: Prefs) {
    val root: File = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "maps").apply { mkdirs() }
    val packsDir = File(root, "packs").apply { mkdirs() }
    val fonts = File(root, "fonts")

    private val _installed = MutableStateFlow<List<InstalledPack>>(emptyList())
    val installed: StateFlow<List<InstalledPack>> = _installed

    private var active: InstalledPack? = null
    val activePack get() = active

    // Paths of the active region (missing files when nothing is installed)
    private val none = File(root, "none")
    val tiles get() = active?.tiles ?: File(none, "map.pmtiles")
    val poiDb get() = active?.poiDb ?: File(none, "poi.sqlite")
    val route get() = active?.route ?: File(none, "route.bin")

    private var version = 0
    private val _status = MutableStateFlow(PackStatus(false, false, false, false, 0, 0))
    val status: StateFlow<PackStatus> = _status

    init { refresh() }

    fun hasFonts() = File(fonts, "NotoSansRegular/0-255.pbf").isFile

    private fun load(dir: File): InstalledPack? {
        if (!File(dir, "map.pmtiles").isFile && !File(dir, "route.bin").isFile) return null
        val meta = try { JSONObject(File(dir, "pack.json").readText()) } catch (e: Exception) { JSONObject() }
        val region = try {
            File(dir, "region.json").takeIf { it.isFile }?.let { Regions.parseGeometry(JSONObject(it.readText())) }
        } catch (e: Exception) { null } ?: meta.optJSONArray("bbox")?.let {
            PmTiles.Region.bbox(it.getDouble(0), it.getDouble(1), it.getDouble(2), it.getDouble(3))
        }
        val size = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return InstalledPack(
            id = dir.name, name = meta.optString("name", dir.name), dir = dir,
            installed = meta.optLong("installed", dir.lastModified()), schema = meta.optString("schema", "protomaps"),
            sizeBytes = size, region = region, tilesBuild = meta.optString("tilesBuild").ifEmpty { null },
            osmDate = meta.optString("osmDate").ifEmpty { null }, parent = meta.optString("parent").ifEmpty { null },
        )
    }

    /** Re-scan installed regions and re-pick the active one. */
    fun refresh() {
        val list = (packsDir.listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.endsWith(".tmp") }
            .mapNotNull { load(it) }
            .sortedBy { it.name.lowercase() }
        _installed.value = list
        pickActive(null, null, force = true)
    }

    /** Called with the car's position: switches region when you drive into another installed one. */
    fun onLocation(lat: Double, lon: Double) = pickActive(lat, lon, force = false)

    @Synchronized
    private fun pickActive(lat: Double?, lon: Double?, force: Boolean) {
        val list = _installed.value
        val pinned = prefs.activePack.takeIf { it.isNotEmpty() }?.let { id -> list.firstOrNull { it.id == id } }
        val cur = active?.let { a -> list.firstOrNull { it.id == a.id } }
        val next = when {
            pinned != null -> pinned
            lat != null && lon != null -> {
                if (cur != null && cur.contains(lat, lon)) cur
                else list.filter { it.contains(lat, lon) }.minByOrNull { it.sizeBytes } ?: cur ?: list.firstOrNull()
            }
            else -> cur ?: list.firstOrNull { it.id == prefs.lastPack } ?: list.firstOrNull()
        }
        if (!force && next?.id == active?.id) return
        active = next
        next?.let { prefs.lastPack = it.id }
        version++
        _status.value = PackStatus(
            tiles = next?.tiles?.isFile == true, poi = next?.poiDb?.isFile == true, route = next?.route?.isFile == true,
            fonts = hasFonts(), sizeMb = (next?.sizeBytes ?: 0) / 1_000_000, version = version,
            activeId = next?.id, activeName = next?.name, schema = next?.schema ?: "protomaps",
        )
    }

    /** "auto" (follow the car) when [id] is empty. */
    fun pin(id: String) { prefs.activePack = id; pickActive(null, null, force = true) }

    fun delete(id: String) {
        if (prefs.activePack == id) prefs.activePack = ""
        if (active?.id == id) active = null
        File(packsDir, id).deleteRecursively()
        refresh()
    }

    fun totalBytes() = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Saves pack.json for a freshly built/copied region. */
    fun writeMeta(dir: File, id: String, name: String, schema: String, extra: JSONObject.() -> Unit = {}) {
        val o = JSONObject()
        o.put("id", id); o.put("name", name); o.put("schema", schema); o.put("installed", System.currentTimeMillis())
        o.extra()
        File(dir, "pack.json").writeText(o.toString(2))
    }

    // ------------------------------------------------------------------ import from USB / SD (packs built on a PC)
    data class ImportProgress(val file: String, val fraction: Float)

    private val names = mapOf("map.pmtiles" to "map.pmtiles", "poi.sqlite" to "poi.sqlite", "route.bin" to "route.bin")

    private fun schemaOf(tiles: File): String {
        val m = PmTiles.metadataJson(tiles) ?: return "omt"
        return if (m.contains("\"transportation\"")) "omt" else "protomaps"
    }

    private fun finishImport(tmp: File, label: String?, regionPath: String? = null): String {
        // name from the POI database if it has one
        val region = label ?: try {
            android.database.sqlite.SQLiteDatabase.openDatabase(File(tmp, "poi.sqlite").path, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT v FROM meta WHERE k='region'", null).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }
        } catch (e: Exception) { null } ?: "Imported map"
        val id = "import-" + region.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "map" }
        val dest = File(packsDir, id)
        dest.deleteRecursively()
        val schema = if (File(tmp, "map.pmtiles").isFile) schemaOf(File(tmp, "map.pmtiles")) else "omt"
        val bbox = try {
            java.io.RandomAccessFile(File(tmp, "map.pmtiles"), "r").use { f ->
                val b = ByteArray(PmTiles.HEADER); f.readFully(b); PmTiles.Header.parse(b)
            }.let { h -> JSONArray(listOf(h.minLonE7 / 1e7, h.minLatE7 / 1e7, h.maxLonE7 / 1e7, h.maxLatE7 / 1e7)) }
        } catch (e: Exception) { null }
        writeMeta(tmp, id, region, schema) {
            bbox?.let { put("bbox", it) }; put("source", "import")
            regionPath?.let { put("regionPath", it) }
        }
        require(tmp.renameTo(dest)) { "Couldn't save the map" }
        prefs.activePack = ""
        prefs.lastPack = id
        refresh()
        return "Imported \"$region\"."
    }

    /** Copies a pack from a folder picked with Android's file picker. */
    suspend fun importFrom(tree: Uri, progress: (ImportProgress) -> Unit): String = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(ctx, tree) ?: return@withContext "Couldn't open that folder."
        val src = if (names.keys.any { rootDoc.findFile(it) != null }) rootDoc else rootDoc.findFile("datapack") ?: rootDoc
        val files = mutableListOf<Pair<DocumentFile, String>>()
        for (n in names.keys) src.findFile(n)?.let { files += it to n }
        if (files.isEmpty()) return@withContext "No map files found in that folder."
        // a PC "datapack" has the raw road file instead of search/routing: bring it along and build here
        val pbfDoc = src.listFiles().firstOrNull { it.isFile && (it.name ?: "").endsWith(".osm.pbf") }
        val needBuild = pbfDoc != null && files.none { it.second == "route.bin" }
        if (needBuild) files += pbfDoc!! to "region.osm.pbf"
        src.findFile("region.json")?.let { files += it to "region.json" }
        val srcMeta = try {
            src.findFile("pack.json")?.let { d -> ctx.contentResolver.openInputStream(d.uri)?.use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) } }
        } catch (e: Exception) { null } ?: JSONObject()
        val fontFiles = mutableListOf<Pair<DocumentFile, File>>()
        src.findFile("fonts")?.let { collect(it, fonts, fontFiles) }
        val tmp = File(packsDir, "import.tmp").apply { deleteRecursively(); mkdirs() }
        val all = files.map { it.first to File(tmp, it.second) } + fontFiles.filter { !it.second.exists() }
        val total = all.sumOf { it.first.length() }.coerceAtLeast(1)
        var done = 0L
        val buf = ByteArray(1 shl 20)
        for ((doc, dest) in all) {
            dest.parentFile?.mkdirs()
            ctx.contentResolver.openInputStream(doc.uri)?.use { input ->
                dest.outputStream().use { out ->
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        progress(ImportProgress("Copying ${doc.name ?: "map"}", done.toFloat() / total))
                    }
                }
            }
        }
        val label = srcMeta.optString("name").ifEmpty { null }
        var buildError: String? = null
        if (needBuild) {
            val pbf = File(tmp, "region.osm.pbf")
            buildError = buildDirections(pbf, tmp, label ?: "Imported map") { stage, f -> progress(ImportProgress(stage, f)) }
            pbf.delete()
        }
        val msg = finishImport(tmp, label, srcMeta.optString("region").ifEmpty { null })
        if (buildError != null) "$msg The map works, but search and directions couldn't be built: $buildError" else msg
    }

    /**
     * Installs a map folder found with the launcher's own file browser or as a starter map.
     * The folder holds map.pmtiles and either poi.sqlite + route.bin, or the region's raw *.osm.pbf —
     * in that case the search database and routing graph are built here on the unit (several minutes).
     */
    suspend fun importFromDir(folder: File, progress: (ImportProgress) -> Unit, move: Boolean = false): String = withContext(Dispatchers.IO) {
        val src = if (names.keys.any { File(folder, it).isFile }) folder
            else File(folder, "datapack").takeIf { it.isDirectory } ?: folder
        val pbf = src.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".osm.pbf") && it.length() > 0 }
        val needBuild = pbf != null && (!File(src, "route.bin").isFile || !File(src, "poi.sqlite").isFile)
        val files = names.keys.mapNotNull { n -> File(src, n).takeIf { it.isFile }?.let { it to n } }
            .filter { !needBuild || it.second == "map.pmtiles" }
        if (files.isEmpty() && pbf == null) return@withContext "No map files found in that folder."
        if (needBuild && pbf!!.length() > MapDownloader.MAX_OSM_BYTES) {
            return@withContext "${pbf.name} is too big to build on the unit. Use a smaller region (a state or province)."
        }
        // name written by build-datapack.bat
        val srcMeta = try { JSONObject(File(src, "pack.json").readText()) } catch (e: Exception) { JSONObject() }
        val label = srcMeta.optString("name").ifEmpty { null }
        val tmp = File(packsDir, "import.tmp").apply { deleteRecursively(); mkdirs() }
        val all = files.map { it.first to File(tmp, it.second) }.toMutableList()
        File(src, "region.json").takeIf { it.isFile }?.let { all += it to File(tmp, "region.json") }
        File(src, "fonts").takeIf { it.isDirectory }?.let { f ->
            f.walkTopDown().filter { it.isFile }.forEach { val d = File(fonts, it.relativeTo(f).path); if (!d.exists()) all += it to d }
        }
        val total = all.sumOf { it.first.length() }.coerceAtLeast(1)
        val free = root.usableSpace
        if (!move && free in 1 until total) return@withContext "Not enough space: need ${total / 1_000_000} MB, ${free / 1_000_000} MB free."
        // copying is the first part of the progress bar when the unit also has to build
        val copyShare = if (needBuild) 0.3f else 1f
        var done = 0L
        val buf = ByteArray(1 shl 20)
        for ((from, dest) in all) {
            dest.parentFile?.mkdirs()
            // a starter map on the unit's own storage is moved, not copied, so it doesn't take the space twice
            val len = from.length()
            if (move && from.name != "region.json" && from.renameTo(dest)) {
                done += len; progress(ImportProgress("Copying map", done.toFloat() / total * copyShare)); continue
            }
            from.inputStream().use { input ->
                dest.outputStream().use { out ->
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n
                        progress(ImportProgress("Copying map", done.toFloat() / total * copyShare))
                    }
                }
            }
        }
        var buildError: String? = null
        if (needBuild) {
            buildError = buildDirections(pbf!!, tmp, label ?: pbf.name.removeSuffix(".osm.pbf").removeSuffix("-latest")) { stage, f ->
                progress(ImportProgress(stage, copyShare + f * (1 - copyShare)))
            }
            if (buildError == null && move) pbf.delete()   // the raw road file isn't needed any more
        }
        val msg = finishImport(tmp, label, srcMeta.optString("region").ifEmpty { null })
        if (buildError != null) "$msg The map works, but search and directions couldn't be built: $buildError" else msg
    }

    /**
     * Builds poi.sqlite + route.bin from an .osm.pbf into [dir]. Returns null when it worked, or an error message.
     * Big temporary arrays go to memory-mapped scratch files in the app's storage, not the (capped) app heap.
     */
    fun buildDirections(pbf: File, dir: File, region: String, progress: (String, Float) -> Unit): String? {
        val poiTmp = File(dir, "poi.sqlite.part"); val routeTmp = File(dir, "route.bin.part")
        val sink = PoiSqlite(poiTmp)
        return try {
            val r = com.dovy.carlauncher.data.osm.PackBuilder(pbf, sink, File(root, "build-scratch")) { stage, f -> progress(stage, f) }
                .build(routeTmp)
            sink.finish(region, r.centerLat, r.centerLon)
            File(dir, "poi.sqlite").delete(); File(dir, "route.bin").delete()
            if (!poiTmp.renameTo(File(dir, "poi.sqlite")) || !routeTmp.renameTo(File(dir, "route.bin"))) "couldn't save the files" else null
        } catch (e: InterruptedException) {
            sink.abort(); routeTmp.delete(); throw e
        } catch (e: OutOfMemoryError) {
            sink.abort(); routeTmp.delete(); "not enough memory"
        } catch (e: Exception) {
            sink.abort(); routeTmp.delete(); e.message ?: e.javaClass.simpleName
        } finally {
            File(root, "build-scratch").deleteRecursively()
        }
    }

    private fun collect(doc: DocumentFile, dest: File, out: MutableList<Pair<DocumentFile, File>>) {
        for (child in doc.listFiles()) {
            val target = File(dest, child.name ?: continue)
            if (child.isDirectory) collect(child, target, out) else out += child to target
        }
    }
}
