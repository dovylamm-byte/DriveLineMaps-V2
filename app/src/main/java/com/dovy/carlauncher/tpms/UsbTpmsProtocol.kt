package com.dovy.carlauncher.tpms

import com.dovy.carlauncher.data.TirePos

/**
 * Serial protocol used by the common USB TPMS receivers sold for Android head units
 * (ATOTO AC-UTP1 and similar), 19200 baud 8N1:
 *
 *   55 AA <len> <type> ... <xor>      len = total frame length, xor of all bytes before it
 *   type 0x08 tire report: [3]=tire (00 FL, 01 FR, 10 RL, 11 RR, 05 spare)
 *                          [4]=pressure (x 3.44 kPa)  [5]=temp (+50 C)  [6]=status bits
 *
 * Format as documented by github.com/cedricp/USB-TPMS.
 */
object UsbTpmsProtocol {
    data class TireFrame(
        val pos: TirePos?, val kpa: Float, val tempC: Float,
        val noSignal: Boolean, val lowBattery: Boolean, val leaking: Boolean,
    )

    val QUERY_ID = frame(0x07, 0x00)

    fun tirePos(code: Int): TirePos? = when (code) {
        0x00 -> TirePos.FL; 0x01 -> TirePos.FR; 0x10 -> TirePos.RL; 0x11 -> TirePos.RR
        else -> null // spare (0x05) not shown
    }

    /** Builds a 6-byte command frame with checksum. */
    fun frame(type: Int, arg: Int): ByteArray {
        val b = byteArrayOf(0x55, 0xAA.toByte(), 0x06, type.toByte(), arg.toByte(), 0)
        b[5] = xor(b, 5)
        return b
    }

    private fun xor(b: ByteArray, n: Int): Byte {
        var x = 0
        for (i in 0 until n) x = x xor (b[i].toInt() and 0xff)
        return x.toByte()
    }

    /** Streaming parser: feed raw serial bytes, get complete, checksum-valid frames back. */
    class Parser {
        private val buf = ArrayList<Byte>()

        fun feed(data: ByteArray, n: Int = data.size): List<ByteArray> {
            for (i in 0 until n) buf += data[i]
            val out = ArrayList<ByteArray>()
            while (true) {
                // resync on header
                while (buf.size >= 2 && !(buf[0] == 0x55.toByte() && buf[1] == 0xAA.toByte())) buf.removeAt(0)
                if (buf.size < 3) break
                val len = buf[2].toInt() and 0xff
                if (len < 4 || len > 32) { buf.removeAt(0); continue }
                if (buf.size < len) break
                val f = ByteArray(len) { buf[it] }
                if (xor(f, len - 1) == f[len - 1]) {
                    out += f
                    repeat(len) { buf.removeAt(0) }
                } else {
                    buf.removeAt(0) // bad checksum: drop a byte and resync
                }
            }
            if (buf.size > 512) buf.clear()
            return out
        }
    }

    fun decode(f: ByteArray): TireFrame? {
        if (f.size != 8 || (f[2].toInt() and 0xff) != 0x08) return null
        val st = f[6].toInt() and 0xff
        return TireFrame(
            tirePos(f[3].toInt() and 0xff),
            (f[4].toInt() and 0xff) * 3.44f,
            (f[5].toInt() and 0xff) - 50f,
            noSignal = st and 0x80 != 0, lowBattery = st and 0x10 != 0, leaking = st and 0x08 != 0,
        )
    }
}
