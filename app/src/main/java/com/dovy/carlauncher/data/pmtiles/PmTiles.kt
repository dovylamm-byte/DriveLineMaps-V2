package com.dovy.carlauncher.data.pmtiles

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sinh
import kotlin.math.tan

/** PMTiles v3 reading/writing and region extraction (port of the essentials of go-pmtiles `extract`). */
object PmTiles {
    const val HEADER = 127
    const val COMPRESSION_NONE = 1
    const val COMPRESSION_GZIP = 2

    class Header(
        var rootOffset: Long, var rootLength: Long, var metaOffset: Long, var metaLength: Long,
        var leafOffset: Long, var leafLength: Long, var dataOffset: Long, var dataLength: Long,
        var addressed: Long, var entries: Long, var contents: Long, var clustered: Boolean,
        var internalCompression: Int, var tileCompression: Int, var tileType: Int, var minZoom: Int, var maxZoom: Int,
        var minLonE7: Int, var minLatE7: Int, var maxLonE7: Int, var maxLatE7: Int,
        var centerZoom: Int, var centerLonE7: Int, var centerLatE7: Int,
    ) {
        fun bytes(): ByteArray {
            val b = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
            b.put("PMTiles".toByteArray()); b.put(3)
            for (v in longArrayOf(rootOffset, rootLength, metaOffset, metaLength, leafOffset, leafLength, dataOffset, dataLength, addressed, entries, contents)) b.putLong(v)
            b.put(if (clustered) 1 else 0); b.put(internalCompression.toByte()); b.put(tileCompression.toByte()); b.put(tileType.toByte())
            b.put(minZoom.toByte()); b.put(maxZoom.toByte())
            b.putInt(minLonE7); b.putInt(minLatE7); b.putInt(maxLonE7); b.putInt(maxLatE7)
            b.put(centerZoom.toByte()); b.putInt(centerLonE7); b.putInt(centerLatE7)
            return b.array()
        }

        companion object {
            fun parse(d: ByteArray): Header {
                require(d.size >= HEADER && String(d, 0, 7) == "PMTiles") { "Not a PMTiles file" }
                require(d[7].toInt() == 3) { "Unsupported PMTiles version ${d[7]}" }
                val b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN); b.position(8)
                val l = LongArray(11) { b.long }
                val clustered = b.get().toInt() == 1
                val ic = b.get().toInt(); val tc = b.get().toInt(); val tt = b.get().toInt()
                val mnz = b.get().toInt() and 0xff; val mxz = b.get().toInt() and 0xff
                val a = IntArray(4) { b.int }
                val cz = b.get().toInt() and 0xff; val clon = b.int; val clat = b.int
                return Header(l[0], l[1], l[2], l[3], l[4], l[5], l[6], l[7], l[8], l[9], l[10], clustered, ic, tc, tt, mnz, mxz,
                    a[0], a[1], a[2], a[3], cz, clon, clat)
            }
        }
    }

    /** run == 0 means "leaf directory". */
    class Entry(val tileId: Long, var offset: Long, var length: Int, var run: Int)

    // ------------------------------------------------------------------ hilbert tile ids
    fun zxyToId(z: Int, x: Int, y: Int): Long {
        var acc = 0L
        for (t in 0 until z) acc += 1L shl (2 * t)
        val n = 1L shl z
        var rx: Long; var ry: Long; var d = 0L
        var tx = x.toLong(); var ty = y.toLong()
        var s = n / 2
        while (s > 0) {
            rx = if ((tx and s) > 0) 1 else 0
            ry = if ((ty and s) > 0) 1 else 0
            d += s * s * ((3 * rx) xor ry)
            // rotate
            if (ry == 0L) {
                if (rx == 1L) { tx = s - 1 - tx; ty = s - 1 - ty }
                val t = tx; tx = ty; ty = t
            }
            s /= 2
        }
        return acc + d
    }

    // ------------------------------------------------------------------ directories
    private fun readVarint(i: InputStream): Long {
        var r = 0L; var s = 0
        while (true) {
            val b = i.read(); require(b >= 0) { "truncated directory" }
            r = r or ((b and 0x7f).toLong() shl s)
            if (b < 0x80) return r
            s += 7
        }
    }

    private fun writeVarint(o: ByteArrayOutputStream, v0: Long) {
        var v = v0
        while (v >= 0x80) { o.write(((v and 0x7f) or 0x80).toInt()); v = v ushr 7 }
        o.write(v.toInt())
    }

    fun decompress(d: ByteArray, compression: Int): ByteArray = when (compression) {
        COMPRESSION_GZIP -> GZIPInputStream(ByteArrayInputStream(d)).use { it.readBytes() }
        COMPRESSION_NONE, 0 -> d
        else -> error("Unsupported PMTiles compression $compression")
    }

    fun gzip(d: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(d) } }.toByteArray()

    fun parseDirectory(raw: ByteArray, compression: Int): List<Entry> {
        val i = ByteArrayInputStream(decompress(raw, compression))
        val n = readVarint(i).toInt()
        val ids = LongArray(n); var last = 0L
        for (k in 0 until n) { last += readVarint(i); ids[k] = last }
        val runs = IntArray(n) { readVarint(i).toInt() }
        val lens = IntArray(n) { readVarint(i).toInt() }
        val out = ArrayList<Entry>(n)
        for (k in 0 until n) {
            val v = readVarint(i)
            val off = if (v == 0L && k > 0) out[k - 1].offset + out[k - 1].length else v - 1
            out += Entry(ids[k], off, lens[k], runs[k])
        }
        return out
    }

    fun serializeDirectory(entries: List<Entry>, from: Int = 0, to: Int = entries.size): ByteArray {
        val o = ByteArrayOutputStream()
        writeVarint(o, (to - from).toLong())
        var last = 0L
        for (k in from until to) { writeVarint(o, entries[k].tileId - last); last = entries[k].tileId }
        for (k in from until to) writeVarint(o, entries[k].run.toLong())
        for (k in from until to) writeVarint(o, entries[k].length.toLong())
        for (k in from until to) {
            val e = entries[k]
            if (k > from && e.offset == entries[k - 1].offset + entries[k - 1].length) writeVarint(o, 0) else writeVarint(o, e.offset + 1)
        }
        return gzip(o.toByteArray())
    }

    /** Root (≤16 KB) plus leaf directories, like go-pmtiles optimizeDirectories. */
    fun buildDirectories(entries: List<Entry>): Pair<ByteArray, ByteArray> {
        val root = serializeDirectory(entries)
        if (root.size <= 16384 - HEADER) return root to ByteArray(0)
        var leafSize = 4096
        while (true) {
            val leaves = ByteArrayOutputStream()
            val rootEntries = ArrayList<Entry>()
            var i = 0
            while (i < entries.size) {
                val j = min(entries.size, i + leafSize)
                val leaf = serializeDirectory(entries, i, j)
                rootEntries += Entry(entries[i].tileId, leaves.size().toLong(), leaf.size, 0)
                leaves.write(leaf)
                i = j
            }
            val r = serializeDirectory(rootEntries)
            if (r.size <= 16384 - HEADER) return r to leaves.toByteArray()
            leafSize = (leafSize * 1.2).toInt()
        }
    }

    // ------------------------------------------------------------------ regions
    /** Lon/lat rings (GeoJSON-style multipolygon: polygons → rings → [lon, lat] pairs). */
    class Region(val polygons: List<List<DoubleArray>>, val minLon: Double, val minLat: Double, val maxLon: Double, val maxLat: Double) {
        companion object {
            fun bbox(minLon: Double, minLat: Double, maxLon: Double, maxLat: Double) = Region(
                listOf(listOf(doubleArrayOf(minLon, minLat, maxLon, minLat, maxLon, maxLat, minLon, maxLat, minLon, minLat))),
                minLon, minLat, maxLon, maxLat,
            )
            fun of(polygons: List<List<DoubleArray>>): Region {
                var a = 180.0; var b = 90.0; var c = -180.0; var d = -90.0
                for (p in polygons) for (ring in p) { var i = 0; while (i < ring.size) { a = min(a, ring[i]); c = max(c, ring[i]); b = min(b, ring[i + 1]); d = max(d, ring[i + 1]); i += 2 } }
                return Region(polygons, a, b, c, d)
            }
        }

        /** Even-odd test over all rings (holes included). */
        fun contains(lon: Double, lat: Double): Boolean {
            if (lon < minLon || lon > maxLon || lat < minLat || lat > maxLat) return false
            var inside = false
            for (p in polygons) for (ring in p) {
                var j = ring.size - 2; var i = 0
                while (i < ring.size) {
                    val xi = ring[i]; val yi = ring[i + 1]; val xj = ring[j]; val yj = ring[j + 1]
                    if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
                    j = i; i += 2
                }
            }
            return inside
        }
    }

    private fun lonToX(lon: Double, z: Int) = floor((lon + 180) / 360 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    private fun latToY(lat: Double, z: Int): Int {
        val l = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return floor((1 - ln(tan(l) + 1 / kotlin.math.cos(l)) / PI) / 2 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    }
    private fun yToLat(y: Double, z: Int) = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / (1 shl z)))))
    private fun xToLon(x: Double, z: Int) = x / (1 shl z) * 360 - 180

    /**
     * Sorted tile ids covering the region from minZoom..maxZoom. The polygon is rasterised at [maskZoom]
     * (with a one-tile margin) so detailed borders don't cost much; lower zooms use the bounding box.
     */
    fun tileIds(region: Region, minZoom: Int, maxZoom: Int, maskZoom: Int = 12): LongArray {
        val mz = min(maskZoom, maxZoom)
        val x0 = lonToX(region.minLon, mz); val x1 = lonToX(region.maxLon, mz)
        val y0 = latToY(region.maxLat, mz); val y1 = latToY(region.minLat, mz)
        val w = x1 - x0 + 1; val h = y1 - y0 + 1
        val mask = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            // sample the tile's corners and centre
            val tx = (x0 + x).toDouble(); val ty = (y0 + y).toDouble()
            var hit = false
            loop@ for (fy in doubleArrayOf(0.0, 0.5, 1.0)) for (fx in doubleArrayOf(0.0, 0.5, 1.0)) {
                if (region.contains(xToLon(tx + fx, mz), yToLat(ty + fy, mz))) { hit = true; break@loop }
            }
            if (hit) mask[y * w + x] = true
        }
        // polygon vertices inside a tile (thin bits like islands / peninsulas)
        for (p in region.polygons) for (ring in p) {
            var i = 0
            while (i < ring.size) {
                val x = lonToX(ring[i], mz) - x0; val y = latToY(ring[i + 1], mz) - y0
                if (x in 0 until w && y in 0 until h) mask[y * w + x] = true
                i += 2
            }
        }
        // one-tile margin
        val dil = mask.copyOf()
        for (y in 0 until h) for (x in 0 until w) if (mask[y * w + x]) {
            for (dy in -1..1) for (dx in -1..1) { val yy = y + dy; val xx = x + dx; if (yy in 0 until h && xx in 0 until w) dil[yy * w + xx] = true }
        }

        var out = LongArray(1 shl 16); var n = 0
        fun add(id: Long) { if (n == out.size) out = out.copyOf(n * 2); out[n++] = id }
        for (z in minZoom..maxZoom) {
            val ax0 = lonToX(region.minLon, z); val ax1 = lonToX(region.maxLon, z)
            val ay0 = latToY(region.maxLat, z); val ay1 = latToY(region.minLat, z)
            for (y in ay0..ay1) for (x in ax0..ax1) {
                val ok = when {
                    z <= 6 -> true
                    z >= mz -> {
                        val sh = z - mz
                        val mx = (x shr sh) - x0; val my = (y shr sh) - y0
                        mx in 0 until w && my in 0 until h && dil[my * w + mx]
                    }
                    else -> {
                        // any mask cell under this tile
                        val sh = mz - z
                        var any = false
                        val cx0 = (x shl sh) - x0; val cy0 = (y shl sh) - y0
                        val span = 1 shl sh
                        loop@ for (yy in max(0, cy0) until min(h, cy0 + span)) for (xx in max(0, cx0) until min(w, cx0 + span)) {
                            if (dil[yy * w + xx]) { any = true; break@loop }
                        }
                        any
                    }
                }
                if (ok) add(zxyToId(z, x, y))
            }
        }
        val r = out.copyOf(n); r.sort(); return r
    }

    // ------------------------------------------------------------------ extract
    interface Source {
        fun read(offset: Long, length: Int): ByteArray
        fun open(offset: Long, length: Long): InputStream
    }

    class Plan(
        val header: Header, val metadata: ByteArray, val entries: List<Entry>,
        val srcOffsets: LongArray, val srcLengths: IntArray, val totalBytes: Long,
    )

    /** Works out which tiles to fetch (reads only directories). */
    fun plan(src: Source, region: Region, maxZoom: Int = 15, status: (String) -> Unit = {}): Plan {
        val first = src.read(0, 16384)
        val h = Header.parse(first)
        val mz = min(maxZoom, h.maxZoom)
        val want = tileIds(region, h.minZoom, mz)
        val meta = src.read(h.metaOffset, h.metaLength.toInt())
        val found = ArrayList<Entry>()
        val rootRaw = if (h.rootOffset + h.rootLength <= first.size) first.copyOfRange(h.rootOffset.toInt(), (h.rootOffset + h.rootLength).toInt())
            else src.read(h.rootOffset, h.rootLength.toInt())
        var leaves = 0

        fun firstWantAtLeast(id: Long): Int {
            var lo = 0; var hi = want.size
            while (lo < hi) { val m = (lo + hi) ushr 1; if (want[m] < id) lo = m + 1 else hi = m }
            return lo
        }

        fun walk(dir: List<Entry>, limit: Long) {
            for ((k, e) in dir.withIndex()) {
                val end = if (k + 1 < dir.size) dir[k + 1].tileId else limit
                if (e.run == 0) {
                    val i = firstWantAtLeast(e.tileId)
                    if (i < want.size && want[i] < end) {
                        leaves++
                        if (leaves % 10 == 0) status("Reading map index ($leaves)")
                        walk(parseDirectory(src.read(h.leafOffset + e.offset, e.length), h.internalCompression), end)
                    }
                } else {
                    // tiles e.tileId until e.tileId+run share this content
                    var i = firstWantAtLeast(e.tileId)
                    val runEnd = e.tileId + e.run
                    while (i < want.size && want[i] < runEnd) {
                        // group consecutive wanted ids into one run
                        val startId = want[i]; var cnt = 1
                        while (i + cnt < want.size && want[i + cnt] == startId + cnt && want[i + cnt] < runEnd) cnt++
                        found += Entry(startId, e.offset, e.length, cnt)
                        i += cnt
                    }
                }
            }
        }
        walk(parseDirectory(rootRaw, h.internalCompression), Long.MAX_VALUE)
        found.sortBy { it.tileId }

        // unique contents in source order → new offsets (packed offset<<24 | length keeps this light on memory)
        val packed = LongArray(found.size) { (found[it].offset shl 24) or found[it].length.toLong() }
        packed.sort()
        var u = 0
        for (i in packed.indices) if (i == 0 || (packed[i] ushr 24) != (packed[u - 1] ushr 24)) packed[u++] = packed[i]
        val so = LongArray(u) { packed[it] ushr 24 }
        val sl = IntArray(u) { (packed[it] and 0xFFFFFF).toInt() }
        val newOffs = LongArray(u)
        var acc = 0L
        for (i in 0 until u) { newOffs[i] = acc; acc += sl[i] }
        val outEntries = found.map { Entry(it.tileId, newOffs[java.util.Arrays.binarySearch(so, it.offset)], it.length, it.run) }
        return Plan(h, meta, outEntries, so, sl, acc)
    }

    /** Downloads the planned tiles into [out]. [progress] gets bytes done / total. */
    fun extract(src: Source, plan: Plan, region: Region, out: File, progress: (Long, Long) -> Unit, cancelled: () -> Boolean = { false }) {
        val h = plan.header
        val (root, leaves) = buildDirectories(plan.entries)
        val addressed = plan.entries.sumOf { it.run.toLong() }
        val minZ = h.minZoom
        val maxZ = plan.entries.lastOrNull()?.let { idToZoom(it.tileId) } ?: h.maxZoom
        val nh = Header(
            HEADER.toLong(), root.size.toLong(), HEADER.toLong() + root.size, plan.metadata.size.toLong(),
            HEADER.toLong() + root.size + plan.metadata.size, leaves.size.toLong(),
            HEADER.toLong() + root.size + plan.metadata.size + leaves.size, plan.totalBytes,
            addressed, plan.entries.size.toLong(), plan.srcOffsets.size.toLong(), true,
            h.internalCompression, h.tileCompression, h.tileType, minZ, maxZ,
            (region.minLon * 1e7).toInt(), (region.minLat * 1e7).toInt(), (region.maxLon * 1e7).toInt(), (region.maxLat * 1e7).toInt(),
            min(maxZ, 10), ((region.minLon + region.maxLon) / 2 * 1e7).toInt(), ((region.minLat + region.maxLat) / 2 * 1e7).toInt(),
        )
        // directories need internal compression = gzip (we always write gzip)
        nh.internalCompression = COMPRESSION_GZIP
        val meta = if (h.internalCompression == COMPRESSION_GZIP) plan.metadata else gzip(decompress(plan.metadata, h.internalCompression))
        nh.metaLength = meta.size.toLong()
        nh.leafOffset = HEADER.toLong() + root.size + meta.size
        nh.dataOffset = nh.leafOffset + leaves.size

        val part = File(out.path + ".part")
        RandomAccessFile(part, "rw").use { f ->
            f.setLength(0)
            f.write(nh.bytes()); f.write(root); f.write(meta); f.write(leaves)
            val buf = ByteArray(1 shl 16)
            var done = 0L
            // merge nearby contents into big range requests
            var i = 0
            val n = plan.srcOffsets.size
            while (i < n) {
                var j = i + 1
                var end = plan.srcOffsets[i] + plan.srcLengths[i]
                while (j < n && plan.srcOffsets[j] - end < 256 * 1024 && end - plan.srcOffsets[i] < 32L * 1024 * 1024) {
                    end = max(end, plan.srcOffsets[j] + plan.srcLengths[j]); j++
                }
                val start = plan.srcOffsets[i]
                var attempt = 0
                while (true) {
                    if (cancelled()) throw InterruptedException("cancelled")
                    val mark = f.filePointer
                    val doneMark = done
                    try {
                        src.open(h.dataOffset + start, end - start).use { ins ->
                            var pos = start
                            for (k in i until j) {
                                skipFully(ins, plan.srcOffsets[k] - pos, buf)
                                var left = plan.srcLengths[k]
                                while (left > 0) {
                                    val r = ins.read(buf, 0, min(left, buf.size))
                                    require(r > 0) { "connection closed" }
                                    f.write(buf, 0, r); left -= r
                                }
                                pos = plan.srcOffsets[k] + plan.srcLengths[k]
                                done += plan.srcLengths[k]
                            }
                        }
                        break
                    } catch (e: InterruptedException) { throw e } catch (e: Exception) {
                        if (++attempt >= 6) throw e
                        f.seek(mark); done = doneMark
                        Thread.sleep(1500L * attempt)
                    }
                }
                progress(done, plan.totalBytes)
                i = j
            }
        }
        out.delete()
        require(part.renameTo(out)) { "Couldn't save the map file" }
    }

    private fun skipFully(ins: InputStream, n0: Long, buf: ByteArray) {
        var n = n0
        while (n > 0) { val r = ins.read(buf, 0, min(n, buf.size.toLong()).toInt()); require(r > 0) { "connection closed" }; n -= r }
    }

    fun idToZoom(id: Long): Int {
        var acc = 0L; var z = 0
        while (true) { val c = 1L shl (2 * z); if (id < acc + c) return z; acc += c; z++ }
    }

    /** Reads a local file's metadata JSON (used to tell OpenMapTiles packs from Protomaps ones). */
    fun metadataJson(file: File): String? = try {
        RandomAccessFile(file, "r").use { f ->
            val hb = ByteArray(HEADER); f.readFully(hb)
            val h = Header.parse(hb)
            val m = ByteArray(h.metaLength.toInt()); f.seek(h.metaOffset); f.readFully(m)
            String(decompress(m, h.internalCompression), Charsets.UTF_8)
        }
    } catch (e: Exception) { null }
}
