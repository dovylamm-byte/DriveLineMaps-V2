package com.dovy.carlauncher.service

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Units
import com.dovy.carlauncher.net.weatherText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * Things that happen once each time the car starts: spoken greeting, resume music,
 * and (optionally) a short countdown before CarPlay opens. Also re-runs the CarPlay
 * countdown when a phone connects over Bluetooth while the launcher is showing.
 */
class Startup(private val app: CarApp) {
    private var ran = false
    private var countdownJob: Job? = null
    private val _countdown = MutableStateFlow<Int?>(null)
    /** Seconds left before CarPlay opens, or null when no countdown is running. */
    val countdown: StateFlow<Int?> = _countdown

    /** Set by MainActivity while it's in front; how CarPlay gets opened. */
    @Volatile var openCarPlay: (() -> Unit)? = null

    fun registerBluetooth() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (app.prefs.autoCarPlay && app.prefs.autoCarPlayOnBt && openCarPlay != null && _countdown.value == null) {
                    startCountdown()
                }
            }
        }
        try {
            ContextCompat.registerReceiver(app, r, IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED), ContextCompat.RECEIVER_EXPORTED)
        } catch (e: Exception) { }
    }

    /** Called when the launcher first appears after the head unit starts. */
    fun onLauncherShown() {
        if (ran || !app.prefs.setupDone) return
        ran = true
        if (app.prefs.greeting) app.scope.launch { greet() }
        if (app.prefs.autoResumeMusic) app.scope.launch { delay(4000); app.media.resume() }
        if (app.prefs.autoCarPlay) startCountdown()
    }

    fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = app.scope.launch {
            for (s in app.prefs.autoCarPlayDelay.coerceAtLeast(1) downTo 1) { _countdown.value = s; delay(1000) }
            _countdown.value = null
            openCarPlay?.invoke()
        }
    }

    fun cancelCountdown() { countdownJob?.cancel(); _countdown.value = null }

    private suspend fun greet() {
        // give GPS/weather a moment so the greeting can include the temperature
        var waited = 0
        while (app.weather.report.value == null && app.connectivity.online.value && waited < 12) { delay(1000); waited++ }
        val h = LocalTime.now().hour
        val part = when { h < 5 -> "Good evening"; h < 12 -> "Good morning"; h < 17 -> "Good afternoon"; else -> "Good evening" }
        val name = app.prefs.greetingName.trim().let { if (it.isEmpty()) "" else ", $it" }
        val w = app.weather.report.value
        val weather = if (w != null) " It's ${Units.tempNumFromF(w.now.tempF)} degrees and ${weatherText(w.now.code).lowercase()}." else ""
        val tires = app.tpms.lowTires.value.let { if (it.isEmpty()) "" else " Heads up, low tire pressure on the ${it.joinToString(" and ") { p -> p.label.lowercase() }}." }
        app.voice.say("$part$name.$weather$tires", force = true)
    }
}
