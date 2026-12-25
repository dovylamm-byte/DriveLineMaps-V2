package com.dovy.carlauncher.data.osm

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.DoubleBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Large arrays kept in memory-mapped scratch files instead of the Java heap.
 * Android caps each app's heap (often 256–512 MB) no matter how much RAM the unit has;
 * mapped files don't count against that cap, so a whole state's road network fits.
 */
class OffHeap(private val dir: File) : Closeable {
    private val open = ArrayList<Pair<RandomAccessFile, File>>()
    private var n = 0

    init { dir.mkdirs() }

    internal fun newFile(): FileChannel {
        val f = File(dir, "scratch-${n++}.bin")
        val raf = RandomAccessFile(f, "rw")
        raf.setLength(0)
        open += raf to f
        return raf.channel
    }

    fun longs() = BigLongs(this)
    fun ints() = BigInts(this)
    fun doubles() = BigDoubles(this)
    fun ints(size: Int) = BigInts(this).also { it.resize(size) }
    fun longs(size: Int) = BigLongs(this).also { it.resize(size) }
    fun doubles(size: Int) = BigDoubles(this).also { it.resize(size) }

    override fun close() {
        for ((raf, f) in open) { try { raf.close() } catch (e: Exception) { }; f.delete() }
        open.clear()
        dir.delete()
    }

    companion object {
        const val SEG_BYTES = 1 shl 26   // 64 MB per mapped segment
    }
}

/** Segmented, growable array base: [size] grows with add(); segments are mapped as needed. */
abstract class BigBase(off: OffHeap, private val elemShift: Int) {
    private val ch = off.newFile()
    protected val perSeg = OffHeap.SEG_BYTES ushr elemShift
    protected val segShift = Integer.numberOfTrailingZeros(perSeg)
    protected val mask = perSeg - 1
    var size = 0; protected set
    protected val maps = ArrayList<MappedByteBuffer>()

    protected fun ensure(capacity: Int) {
        while (maps.size.toLong() * perSeg < capacity) {
            val m = ch.map(FileChannel.MapMode.READ_WRITE, maps.size.toLong() * OffHeap.SEG_BYTES, OffHeap.SEG_BYTES.toLong())
            m.order(ByteOrder.nativeOrder())
            maps += m
            onNewSegment(m)
        }
    }

    protected abstract fun onNewSegment(m: MappedByteBuffer)

    fun resize(n: Int) { ensure(n); size = n }
}

class BigLongs(off: OffHeap) : BigBase(off, 3) {
    private val segs = ArrayList<LongBuffer>()
    override fun onNewSegment(m: MappedByteBuffer) { segs += m.asLongBuffer() }
    operator fun get(i: Int): Long = segs[i ushr segShift].get(i and mask)
    operator fun set(i: Int, v: Long) { segs[i ushr segShift].put(i and mask, v) }
    fun add(v: Long) { ensure(size + 1); set(size, v); size++ }

    /** Index of [key] in a sorted array, or -1. */
    fun binarySearch(key: Long): Int {
        var lo = 0; var hi = size - 1
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            val v = get(m)
            if (v < key) lo = m + 1 else if (v > key) hi = m - 1 else return m
        }
        return -1
    }
}

class BigInts(off: OffHeap) : BigBase(off, 2) {
    private val segs = ArrayList<IntBuffer>()
    override fun onNewSegment(m: MappedByteBuffer) { segs += m.asIntBuffer() }
    operator fun get(i: Int): Int = segs[i ushr segShift].get(i and mask)
    operator fun set(i: Int, v: Int) { segs[i ushr segShift].put(i and mask, v) }
    fun add(v: Int) { ensure(size + 1); set(size, v); size++ }
}

class BigDoubles(off: OffHeap) : BigBase(off, 3) {
    private val segs = ArrayList<DoubleBuffer>()
    override fun onNewSegment(m: MappedByteBuffer) { segs += m.asDoubleBuffer() }
    operator fun get(i: Int): Double = segs[i ushr segShift].get(i and mask)
    operator fun set(i: Int, v: Double) { segs[i ushr segShift].put(i and mask, v) }
    fun add(v: Double) { ensure(size + 1); set(size, v); size++ }
}

/** Sorts [src] (any size) into a new array using heap-sized chunks and a k-way merge; optionally drops duplicates. */
fun sortedCopy(off: OffHeap, src: BigLongs, dedupe: Boolean, chunk: Int = 1 shl 21): BigLongs {
    val runs = off.longs(src.size)
    val bounds = ArrayList<Int>()
    val buf = LongArray(minOf(chunk, maxOf(1, src.size)))
    var s = 0
    while (s < src.size) {
        val e = minOf(src.size, s + chunk)
        val n = e - s
        for (i in 0 until n) buf[i] = src[s + i]
        java.util.Arrays.sort(buf, 0, n)
        for (i in 0 until n) runs[s + i] = buf[i]
        bounds += s
        s = e
    }
    bounds += src.size
    val k = bounds.size - 1
    val pos = IntArray(k) { bounds[it] }
    val out = off.longs()
    // small k: linear scan of run heads is fast enough
    var last = Long.MIN_VALUE; var any = false
    while (true) {
        var best = -1; var bv = Long.MAX_VALUE
        for (r in 0 until k) if (pos[r] < bounds[r + 1]) { val v = runs[pos[r]]; if (best < 0 || v < bv) { best = r; bv = v } }
        if (best < 0) break
        pos[best]++
        if (!dedupe || !any || bv != last) { out.add(bv); last = bv; any = true }
    }
    return out
}
