package com.dovy.carlauncher.tpms

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.dovy.carlauncher.CarApp
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.thread

/**
 * Reads a USB TPMS receiver (ATOTO AC-UTP1 and the many look-alikes) directly.
 * Note: only one app can hold the receiver. If the head unit's own tire app has it open,
 * opening fails and we report that instead.
 */
class UsbTpmsReader(private val app: CarApp, private val onTire: (UsbTpmsProtocol.TireFrame) -> Unit) {
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val _status = MutableStateFlow("No USB tire receiver found")
    val status: StateFlow<String> = _status
    /** USB devices seen, for troubleshooting ("VID:PID name"). */
    private val _devices = MutableStateFlow<List<String>>(emptyList())
    val devices: StateFlow<List<String>> = _devices

    @Volatile private var port: UsbSerialPort? = null
    @Volatile private var running = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                UsbManager.ACTION_USB_DEVICE_DETACHED -> { close(); _status.value = "USB tire receiver unplugged" }
                else -> connect()
            }
        }
    }

    fun start() {
        val f = IntentFilter().apply {
            addAction(ACTION_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(app, receiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        connect()
    }

    @Synchronized
    fun connect() {
        if (running) return
        _devices.value = usb.deviceList.values.map {
            "%04X:%04X %s".format(it.vendorId, it.productId, it.productName ?: it.deviceName)
        }
        val driver = UsbSerialProber.getDefaultProber().findAllDrivers(usb).firstOrNull()
        if (driver == null) { _status.value = "No USB tire receiver found"; return }
        val dev = driver.device
        if (!usb.hasPermission(dev)) {
            _status.value = "Waiting for USB permission…"
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            usb.requestPermission(dev, PendingIntent.getBroadcast(app, 0, Intent(ACTION_PERMISSION).setPackage(app.packageName), flags))
            return
        }
        val conn = usb.openDevice(dev)
        if (conn == null) { _status.value = "Receiver is in use by another app (the unit's tire app?)"; return }
        val p = driver.ports.firstOrNull() ?: run { conn.close(); return }
        try {
            p.open(conn)
            p.setParameters(19200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            p.write(UsbTpmsProtocol.QUERY_ID, 500)
        } catch (e: Exception) {
            _status.value = "Couldn't open receiver: ${e.message}"
            try { p.close() } catch (_: Exception) {}
            return
        }
        port = p
        running = true
        _status.value = "USB receiver connected · waiting for sensors"
        thread(name = "usb-tpms", isDaemon = true) { readLoop(p) }
    }

    private fun readLoop(p: UsbSerialPort) {
        val parser = UsbTpmsProtocol.Parser()
        val buf = ByteArray(256)
        var got = false
        while (running) {
            val n = try { p.read(buf, 1000) } catch (e: Exception) { _status.value = "Receiver disconnected"; break }
            if (n <= 0) continue
            for (f in parser.feed(buf, n)) {
                val t = UsbTpmsProtocol.decode(f) ?: continue
                if (!got) { got = true; _status.value = "USB receiver connected" }
                onTire(t)
            }
        }
        close()
    }

    @Synchronized
    fun close() {
        running = false
        try { port?.close() } catch (_: Exception) {}
        port = null
    }

    companion object {
        private const val ACTION_PERMISSION = "com.dovy.carlauncher.USB_PERMISSION"
    }
}
