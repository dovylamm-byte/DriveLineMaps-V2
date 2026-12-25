package com.dovy.carlauncher.data.osm

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.Inflater

/**
 * Minimal OpenStreetMap .osm.pbf reader (no protobuf library needed).
 * Reads only what the pack builder uses: dense/plain nodes and ways with tags.
 */
class PbfFile(val file: File) : AutoCloseable {
    class BlobRef(val offset: Long, val size: Int)

    private val raf = RandomAccessFile(file, "r")
    val blobs: List<BlobRef>

    init {
        val list = ArrayList<BlobRef>()
        var pos = 0L
        val len = raf.length()
        while (pos + 4 <= len) {
            raf.seek(pos)
            val hl = raf.readInt()
            val hb = ByteArray(hl).also { raf.readFully(it) }
            val r = Proto(hb, 0, hl)
            var type = ""
            var dataSize = 0
            while (r.more()) when (r.tag()) {
                1 -> type = r.string()
                3 -> dataSize = r.varint().toInt()
                else -> r.skip()
            }
            val dataPos = pos + 4 + hl
            if (type == "OSMData") list += BlobRef(dataPos, dataSize)
            pos = dataPos + dataSize
        }
        blobs = list
    }

    private val inflater = Inflater()

    /** Decompressed PrimitiveBlock bytes of one blob. */
    fun read(b: BlobRef): ByteArray {
        val raw = ByteArray(b.size)
        synchronized(raf) { raf.seek(b.offset); raf.readFully(raw) }
        val r = Proto(raw, 0, raw.size)
        var rawSize = 0
        var zOff = -1; var zLen = 0
        var plainOff = -1; var plainLen = 0
        while (r.more()) when (r.tag()) {
            1 -> { plainLen = r.varint().toInt(); plainOff = r.pos; r.pos += plainLen }
            2 -> rawSize = r.varint().toInt()
            3 -> { zLen = r.varint().toInt(); zOff = r.pos; r.pos += zLen }
            else -> r.skip()
        }
        if (plainOff >= 0) return raw.copyOfRange(plainOff, plainOff + plainLen)
        require(zOff >= 0) { "Unsupported PBF compression" }
        val out = ByteArray(rawSize)
        inflater.reset()
        inflater.setInput(raw, zOff, zLen)
        var n = 0
        while (n < rawSize) {
            val k = inflater.inflate(out, n, rawSize - n)
            if (k == 0 && (inflater.finished() || inflater.needsInput())) break
            n += k
        }
        return out
    }

    /** Highest kind of data in a block (1/2 nodes, 3 ways, 4 relations). Geofabrik files are sorted by kind. */
    fun maxKind(b: BlobRef): Int {
        val d = read(b)
        val r = Proto(d, 0, d.size)
        var k = 0
        while (r.more()) {
            if (r.tag() == 2) {
                val len = r.varint().toInt()
                val g = Proto(d, r.pos, r.pos + len)
                while (g.more()) { val t = g.tag(); if (t in 1..4 && t > k) k = t; g.skip() }
                r.pos += len
            } else r.skip()
        }
        return k
    }

    override fun close() { raf.close(); inflater.end() }

    companion object {
        const val NODES = 1; const val DENSE = 2; const val WAYS = 3; const val RELATIONS = 4
    }
}

/** A decoded PrimitiveBlock. Callbacks get coordinates in 1e-7 degrees (like osmium). */
class Block(private val d: ByteArray) {
    var strings: Array<String> = emptyArray(); private set
    private var gran = 100L
    private var latOff = 0L
    private var lonOff = 0L
    private val groups = ArrayList<IntArray>() // [start, end]

    init {
        val r = Proto(d, 0, d.size)
        val st = ArrayList<String>()
        while (r.more()) when (r.tag()) {
            1 -> {
                val len = r.varint().toInt(); val s = Proto(d, r.pos, r.pos + len)
                while (s.more()) { if (s.tag() == 1) st += s.string() else s.skip() }
                r.pos += len
            }
            2 -> { val len = r.varint().toInt(); groups += intArrayOf(r.pos, r.pos + len); r.pos += len }
            17 -> gran = r.varint()
            19 -> latOff = r.varint()
            20 -> lonOff = r.varint()
            else -> r.skip()
        }
        strings = st.toTypedArray()
    }

    /** nano-degrees → 1e-7 degrees */
    private fun e7(off: Long, v: Long) = (off + gran * v) / 100

    interface NodeSink {
        /** keys/vals are indices into [strings]; nTags may be 0. Return value ignored. */
        fun node(id: Long, latE7: Int, lonE7: Int, keys: IntArray, vals: IntArray, nTags: Int)
    }

    interface WaySink {
        fun way(id: Long, refs: LongArray, nRefs: Int, keys: IntArray, vals: IntArray, nTags: Int)
    }

    private var kBuf = IntArray(64)
    private var vBuf = IntArray(64)
    private var refBuf = LongArray(1024)

    fun nodes(sink: NodeSink) {
        for ((gs, ge) in groups.map { it[0] to it[1] }) {
            val g = Proto(d, gs, ge)
            while (g.more()) when (g.tag()) {
                1 -> { val len = g.varint().toInt(); plainNode(g.pos, g.pos + len, sink); g.pos += len }
                2 -> { val len = g.varint().toInt(); dense(g.pos, g.pos + len, sink); g.pos += len }
                else -> g.skip()
            }
        }
    }

    private fun plainNode(s: Int, e: Int, sink: NodeSink) {
        val r = Proto(d, s, e)
        var id = 0L; var lat = 0L; var lon = 0L; var nk = 0; var nv = 0
        while (r.more()) when (r.tag()) {
            1 -> id = Proto.zz(r.varint())
            2 -> { val len = r.varint().toInt(); val end = r.pos + len; while (r.pos < end) { grow(nk + 1); kBuf[nk++] = r.varint().toInt() } }
            3 -> { val len = r.varint().toInt(); val end = r.pos + len; while (r.pos < end) { grow(nv + 1); vBuf[nv++] = r.varint().toInt() } }
            8 -> lat = Proto.zz(r.varint())
            9 -> lon = Proto.zz(r.varint())
            else -> r.skip()
        }
        sink.node(id, e7(latOff, lat).toInt(), e7(lonOff, lon).toInt(), kBuf, vBuf, minOf(nk, nv))
    }

    private fun dense(s: Int, e: Int, sink: NodeSink) {
        val r = Proto(d, s, e)
        var ids = -1; var idsE = 0; var lats = -1; var latsE = 0; var lons = -1; var lonsE = 0; var kv = -1; var kvE = 0
        while (r.more()) when (r.tag()) {
            1 -> { val len = r.varint().toInt(); ids = r.pos; idsE = r.pos + len; r.pos += len }
            8 -> { val len = r.varint().toInt(); lats = r.pos; latsE = r.pos + len; r.pos += len }
            9 -> { val len = r.varint().toInt(); lons = r.pos; lonsE = r.pos + len; r.pos += len }
            10 -> { val len = r.varint().toInt(); kv = r.pos; kvE = r.pos + len; r.pos += len }
            else -> r.skip()
        }
        if (ids < 0) return
        val pi = Proto(d, ids, idsE); val pla = Proto(d, lats, latsE); val plo = Proto(d, lons, lonsE)
        val pkv = if (kv >= 0) Proto(d, kv, kvE) else null
        var id = 0L; var lat = 0L; var lon = 0L
        while (pi.more()) {
            id += Proto.zz(pi.varint()); lat += Proto.zz(pla.varint()); lon += Proto.zz(plo.varint())
            var n = 0
            if (pkv != null && pkv.more()) {
                while (pkv.more()) {
                    val k = pkv.varint().toInt()
                    if (k == 0) break
                    val v = pkv.varint().toInt()
                    grow(n + 1); kBuf[n] = k; vBuf[n] = v; n++
                }
            }
            sink.node(id, e7(latOff, lat).toInt(), e7(lonOff, lon).toInt(), kBuf, vBuf, n)
        }
    }

    fun ways(sink: WaySink) {
        for ((gs, ge) in groups.map { it[0] to it[1] }) {
            val g = Proto(d, gs, ge)
            while (g.more()) when (g.tag()) {
                3 -> { val len = g.varint().toInt(); way(g.pos, g.pos + len, sink); g.pos += len }
                else -> g.skip()
            }
        }
    }

    private fun way(s: Int, e: Int, sink: WaySink) {
        val r = Proto(d, s, e)
        var id = 0L; var nk = 0; var nv = 0; var nr = 0
        while (r.more()) when (r.tag()) {
            1 -> id = r.varint()
            2 -> { val len = r.varint().toInt(); val end = r.pos + len; while (r.pos < end) { grow(nk + 1); kBuf[nk++] = r.varint().toInt() } }
            3 -> { val len = r.varint().toInt(); val end = r.pos + len; while (r.pos < end) { grow(nv + 1); vBuf[nv++] = r.varint().toInt() } }
            8 -> {
                val len = r.varint().toInt(); val end = r.pos + len; var ref = 0L
                while (r.pos < end) {
                    ref += Proto.zz(r.varint())
                    if (nr == refBuf.size) refBuf = refBuf.copyOf(nr * 2)
                    refBuf[nr++] = ref
                }
            }
            else -> r.skip()
        }
        sink.way(id, refBuf, nr, kBuf, vBuf, minOf(nk, nv))
    }

    private fun grow(n: Int) {
        if (n > kBuf.size) { kBuf = kBuf.copyOf(n * 2); vBuf = vBuf.copyOf(n * 2) }
    }
}

/** Tiny protobuf wire-format cursor. */
class Proto(private val b: ByteArray, var pos: Int, private val end: Int) {
    private var wire = 0
    fun more() = pos < end
    fun tag(): Int { val t = varint().toInt(); wire = t and 7; return t ushr 3 }
    fun varint(): Long {
        var r = 0L; var s = 0
        while (true) {
            val x = b[pos++].toInt()
            r = r or ((x and 0x7f).toLong() shl s)
            if (x >= 0) return r
            s += 7
        }
    }
    fun string(): String { val n = varint().toInt(); val s = String(b, pos, n, Charsets.UTF_8); pos += n; return s }
    fun skip() {
        when (wire) {
            0 -> varint()
            1 -> pos += 8
            2 -> { val n = varint().toInt(); pos += n }
            5 -> pos += 4
            else -> error("bad wire type $wire")
        }
    }
    companion object { fun zz(v: Long) = (v ushr 1) xor -(v and 1) }
}
