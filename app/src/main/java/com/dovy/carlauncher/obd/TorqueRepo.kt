package com.dovy.carlauncher.obd

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.dovy.carlauncher.CarApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.prowl.torque.remote.ITorqueService

data class EngineData(
    val coolantF: Int? = null,
    val volts: Float? = null,
    val mpg: Float? = null,
    val rpm: Int? = null,
    val loadPct: Int? = null,
)

enum class TorqueState { OFF, NOT_INSTALLED, CONNECTING, NO_CAR, LIVE }

/**
 * Live engine data from Torque Pro through its plugin service. Torque does the OBD2 talking;
 * we just read its latest values once a second. Turn on in Settings → Engine data.
 */
class TorqueRepo(private val app: CarApp) {
    private val _data = MutableStateFlow(EngineData())
    val data: StateFlow<EngineData> = _data
    private val _state = MutableStateFlow(TorqueState.OFF)
    val state: StateFlow<TorqueState> = _state

    private var service: ITorqueService? = null
    private var bound = false
    private var poll: Job? = null
    private var warnedHot = false
    private var warnedVolts = false

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = ITorqueService.Stub.asInterface(binder)
            _state.value = TorqueState.CONNECTING
            startPolling()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            _state.value = TorqueState.CONNECTING
        }
    }

    /** Follows the Settings toggle. */
    fun sync() {
        if (app.prefs.torqueEnabled) start() else stop()
    }

    private fun torquePackage(): String? = listOf(PKG_PRO).firstOrNull {
        try { app.packageManager.getPackageInfo(it, 0); true } catch (e: Exception) { false }
    }

    private fun start() {
        if (bound) return
        val pkg = torquePackage()
        if (pkg == null) { _state.value = TorqueState.NOT_INSTALLED; return }
        val i = Intent().setClassName(pkg, "org.prowl.torque.remote.TorqueService")
        bound = try { app.bindService(i, conn, Context.BIND_AUTO_CREATE) } catch (e: Exception) { false }
        _state.value = if (bound) TorqueState.CONNECTING else TorqueState.NOT_INSTALLED
    }

    private fun stop() {
        poll?.cancel(); poll = null
        if (bound) try { app.unbindService(conn) } catch (e: Exception) { }
        bound = false
        service = null
        _state.value = TorqueState.OFF
        _data.value = EngineData()
    }

    private fun startPolling() {
        poll?.cancel()
        poll = app.scope.launch {
            val units = HashMap<Long, String>()
            while (isActive) {
                val s = service ?: break
                val result = withContext(Dispatchers.IO) { readOnce(s, units) }
                if (result == null) {
                    _state.value = TorqueState.NO_CAR
                } else {
                    _state.value = TorqueState.LIVE
                    _data.value = result
                    checkWarnings(result)
                }
                delay(1000)
            }
        }
    }

    /** One read of all values; null when Torque isn't talking to the car. Runs on a background thread. */
    private fun readOnce(s: ITorqueService, units: HashMap<Long, String>): EngineData? {
        try {
            if (!s.isConnectedToECU()) return null
            val coolantC = value(s, PID_COOLANT)
            val coolantUnit = unitOf(s, units, PID_COOLANT)
            val coolantF = if (coolantC == null) null
                else if (coolantUnit.contains("f") && !coolantUnit.contains("c")) coolantC
                else coolantC * 9f / 5f + 32f
            val economy = value(s, PID_KPL)
            val mpg = if (economy == null) null else toMpg(economy, unitOf(s, units, PID_KPL))
            return EngineData(
                coolantF = coolantF?.toInt(),
                volts = value(s, PID_VOLTS),
                mpg = mpg,
                rpm = value(s, PID_RPM)?.toInt(),
                loadPct = value(s, PID_LOAD)?.toInt(),
            )
        } catch (e: Exception) {
            return null
        }
    }

    private fun value(s: ITorqueService, pid: Long): Float? {
        val x = s.getValueForPid(pid, true)
        return if (x.isNaN() || x.isInfinite()) null else x
    }

    private fun unitOf(s: ITorqueService, units: HashMap<Long, String>, pid: Long): String {
        val cached = units[pid]
        if (cached != null) return cached
        val u = (s.getUnitForPid(pid) ?: "").lowercase()
        units[pid] = u
        return u
    }

    private fun toMpg(value: Float, unit: String): Float? {
        if (value <= 0f) return null
        val mpg = when {
            unit.contains("mpg") || unit.contains("mi") -> value
            unit.contains("100") -> 235.215f / value    // L/100km
            else -> value * 2.35215f                     // km/L (Torque's SI default)
        }
        return if (mpg < 200f) mpg else null
    }

    private fun checkWarnings(d: EngineData) {
        val hot = (d.coolantF ?: 0) >= HOT_F
        if (hot && !warnedHot) app.voice.say("Warning. Engine temperature ${com.dovy.carlauncher.data.Units.tempNumFromF(d.coolantF ?: 0)} degrees", force = true)
        warnedHot = hot
        val running = (d.rpm ?: 0) > 400
        val lowV = running && (d.volts ?: 14f) < 12.6f
        if (lowV && !warnedVolts) app.voice.say("Warning. Battery not charging", force = true)
        warnedVolts = lowV
    }

    companion object {
        const val PKG_PRO = "org.prowl.torque"
        const val PID_LOAD = 0x04L
        const val PID_COOLANT = 0x05L
        const val PID_RPM = 0x0cL
        const val PID_KPL = 0xff1203L     // Torque: fuel economy (instant), km/L
        const val PID_VOLTS = 0xff1238L   // Torque: voltage at the OBD adapter
        const val HOT_F = 230
    }
}
