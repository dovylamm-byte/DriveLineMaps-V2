package com.dovy.carlauncher.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.dovy.carlauncher.CarApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Starter maps: a map folder built on a PC (build-datapack.bat → "datapack") that you put in the unit's
 * Download folder, or on an SD card / USB stick, is installed automatically — no taps, no internet.
 * Ones on the unit's own storage are moved (not copied) so they don't take the space twice.
 */
class StarterMaps(private val app: CarApp) {
    data class State(val name: String, val fraction: Float, val message: String? = null, val stage: String = "")

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state
    @Volatile private var busy = false

    fun watchMounts() {
        val f = IntentFilter(Intent.ACTION_MEDIA_MOUNTED).apply { addDataScheme("file") }
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { app.scope.launch { delay(3000); scan() } }
        }, f)
    }

    fun scan() {
        if (busy || !Storage.canRead(app)) return
        busy = true
        app.scope.launch {
            try {
                val found = withContext(Dispatchers.IO) { Storage.findPacks(app, maxDepth = 2) }
                for (dir in found) {
                    val probe = listOf("map.pmtiles", "route.bin", "poi.sqlite").map { File(dir, it) }.firstOrNull { it.isFile } ?: continue
                    val key = "${dir.absolutePath}:${probe.length()}"
                    if (key in app.prefs.starterSeen) continue
                    val move = withContext(Dispatchers.IO) { !Storage.isRemovable(app, dir) && Storage.canWrite(app) }
                    _state.value = State(dir.name, 0f)
                    val msg = try {
                        app.pack.importFromDir(dir, { p -> _state.value = State(dir.name, p.fraction, stage = p.file) }, move = move)
                    } catch (e: OutOfMemoryError) { "That map is too big for the unit's memory. Use a smaller region." } catch (e: Exception) { "Couldn't install the map: ${e.message}" }
                    app.prefs.starterSeen = app.prefs.starterSeen + key
                    _state.value = State(dir.name, 1f, msg)
                    delay(6000)
                }
            } finally {
                _state.value = null
                busy = false
            }
        }
    }
}
