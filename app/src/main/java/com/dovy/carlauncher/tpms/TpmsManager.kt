package com.dovy.carlauncher.tpms

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.TirePos
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class TireReading(
    val id: String,
    val psi: Float,
    val tempC: Float?,
    val batteryPct: Int?,
    val rssi: Int,
    val time: Long,
    val type: String,
)

enum class TireStatus { OK, LOW, HIGH, STALE, UNASSIGNED }

/**
 * Listens for Bluetooth LE TPMS sensor broadcasts. No pairing/connection is needed:
 * these sensors just advertise pressure every few seconds while the wheel is rolling.
 */
class TpmsManager(private val app: CarApp) {
    private val _readings = MutableStateFlow<Map<String, TireReading>>(emptyMap())
    /** Every sensor heard, keyed by Bluetooth address. */
    val readings: StateFlow<Map<String, TireReading>> = _readings
    private val _scanState = MutableStateFlow("Not started")
    val scanState: StateFlow<String> = _scanState
    private val _lowTires = MutableStateFlow<List<TirePos>>(emptyList())
    val lowTires: StateFlow<List<TirePos>> = _lowTires
    private var scanning = false
    private var usbStarted = false
    private val warned = mutableSetOf<TirePos>()

    /** ATOTO AC-UTP1 (and similar) USB receiver: sensors arrive already tied to a wheel. */
    val usb = UsbTpmsReader(app) { t -> handleUsb(t) }

    private fun handleUsb(t: UsbTpmsProtocol.TireFrame) {
        val pos = t.pos ?: return
        if (t.noSignal) return
        val id = "usb:${pos.name}"
        var psi = t.kpa / 6.894757f
        if (app.prefs.tpmsAbsolute) psi -= 14.7f
        val reading = TireReading(id, psi.coerceAtLeast(0f), t.tempC, if (t.lowBattery) 5 else null, 0,
            System.currentTimeMillis(), "USB")
        _readings.value = _readings.value + (id to reading)
        if (app.prefs.sensorFor(pos) == null) app.prefs.setSensor(pos, id)
        evaluate()
    }

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = handle(result)
        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach { handle(it) }
        override fun onScanFailed(errorCode: Int) {
            scanning = false
            _scanState.value = "Bluetooth scan failed (code $errorCode)"
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (!usbStarted) { usbStarted = true; usb.start() }
        if (scanning) return
        val bm = app.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = bm?.adapter
        if (adapter == null) { _scanState.value = "This unit has no Bluetooth LE"; return }
        if (!adapter.isEnabled) {
            _scanState.value = "Bluetooth is off"
            app.scope.launch { delay(15_000); start() }
            return
        }
        try {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            adapter.bluetoothLeScanner?.startScan(null, settings, callback)
            scanning = true
            _scanState.value = "Listening for sensors"
        } catch (e: SecurityException) {
            _scanState.value = "Bluetooth permission needed"
        }
        // Periodically re-evaluate staleness / alerts even with no new packets
        app.scope.launch {
            while (true) { evaluate(); delay(30_000) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun handle(r: ScanResult) {
        val rec = r.scanRecord ?: return
        val parsed = TpmsParser.parse(rec) ?: return
        var psi = parsed.psi
        if (app.prefs.tpmsAbsolute) psi -= 14.7f
        val reading = TireReading(r.device.address, psi.coerceAtLeast(0f), parsed.tempC, parsed.battery, r.rssi,
            System.currentTimeMillis(), parsed.type)
        _readings.value = _readings.value + (reading.id to reading)
        evaluate()
    }

    fun readingFor(pos: TirePos): TireReading? = app.prefs.sensorFor(pos)?.let { _readings.value[it] }

    fun status(pos: TirePos): TireStatus {
        if (app.prefs.sensorFor(pos) == null) return TireStatus.UNASSIGNED
        val r = readingFor(pos) ?: return TireStatus.STALE
        return when {
            r.psi < app.prefs.lowPsi -> TireStatus.LOW
            r.psi > app.prefs.highPsi -> TireStatus.HIGH
            System.currentTimeMillis() - r.time > 15 * 60_000 -> TireStatus.STALE
            else -> TireStatus.OK
        }
    }

    @Synchronized
    private fun evaluate() {
        val low = TirePos.values().filter { status(it) == TireStatus.LOW }
        _lowTires.value = low
        for (pos in low) {
            if (pos !in warned) {
                warned += pos
                val psi = readingFor(pos)?.psi ?: 0f
                val unit = when (com.dovy.carlauncher.data.Units.pressure) { "bar" -> "bar"; "kpa" -> "kilopascals"; else -> "P S I" }
                app.voice.say("Warning. Low tire pressure, ${pos.label.lowercase()}, ${com.dovy.carlauncher.data.Units.pressure(psi, decimals = false)} $unit", force = true)
            }
        }
        // re-arm once the tire is back above threshold + 1 psi
        warned.retainAll { p -> (readingFor(p)?.psi ?: 0f) < app.prefs.lowPsi + 1 }
    }
}

data class ParsedTpms(val psi: Float, val tempC: Float?, val battery: Int?, val type: String)

/** Decoders for the common BLE TPMS sensor families (formats as documented by the tpms_ble project). */
object TpmsParser {
    private const val PA_PER_PSI = 6894.757f
    private const val KPA_PER_PSI = 6.894757f

    fun parse(rec: android.bluetooth.le.ScanRecord): ParsedTpms? {
        // Type A ("TPMSII" app, very common valve caps): company 0x0100, 16 bytes
        rec.getManufacturerSpecificData(0x0100)?.let { d ->
            if (d.size >= 16) {
                val pa = le32(d, 6)
                val temp = le32(d, 10) / 100f
                val batt = d[14].toInt()
                if (pa in 0..1_000_000) return ParsedTpms(pa / PA_PER_PSI, temp, batt.coerceIn(0, 100), "A")
            }
        }
        // Type D (company 0x00AC)
        rec.getManufacturerSpecificData(0x00AC)?.let { d ->
            if (d.size >= 7) {
                val b6 = d[6].toInt() and 0xff
                val volts = (d[0].toInt() and 0xff) * 0.01f + 1.22f
                val pct = ((volts - 1.8f) / 1.2f * 100).toInt().coerceIn(0, 100)
                val temp = (d[2].toInt() and 0xff) - 55f
                val bar: Float? = when {
                    b6 == 0 || b6 == 1 -> ((d[1].toInt() and 0xff) + (if (b6 == 1) 256 else 0)) * 0.03144f
                    d.size >= 8 -> (((d[7].toInt() and 0xff) - 2) / 103f).coerceAtLeast(0f)
                    else -> null
                }
                if (bar != null) return ParsedTpms(bar * 14.5038f, temp, pct, "D")
            }
        }
        // Type E (Salutica FOBO, company 0x0127): last 4 bytes
        rec.getManufacturerSpecificData(0x0127)?.let { d ->
            if (d.size >= 4) {
                val p = d.copyOfRange(d.size - 4, d.size)
                val temp = (p[1].toInt() and 0xff) - 50f
                val v = ((p[2].toInt() and 0xff) shl 8) or (p[3].toInt() and 0xff)
                val kpa = (v and 0x3ff).toFloat()
                val mv = (v shr 10) * 100
                val pct = when {
                    mv >= 3300 -> 100; mv <= 2600 -> 0
                    else -> ((mv - 2600) * 100 / 700)
                }
                return ParsedTpms(kpa / KPA_PER_PSI, temp, pct, "E")
            }
        }
        return null
    }

    private fun le32(d: ByteArray, o: Int): Int =
        (d[o].toInt() and 0xff) or ((d[o + 1].toInt() and 0xff) shl 8) or
            ((d[o + 2].toInt() and 0xff) shl 16) or ((d[o + 3].toInt() and 0xff) shl 24)
}
