package com.dovy.carlauncher

import android.app.Application
import com.dovy.carlauncher.data.DataPack
import com.dovy.carlauncher.data.PoiDb
import com.dovy.carlauncher.data.Prefs
import com.dovy.carlauncher.location.LocationRepo
import com.dovy.carlauncher.media.MediaRepo
import com.dovy.carlauncher.obd.TorqueRepo
import com.dovy.carlauncher.nav.Navigator
import com.dovy.carlauncher.net.Connectivity
import com.dovy.carlauncher.net.WeatherRepo
import com.dovy.carlauncher.service.OverlayBar
import com.dovy.carlauncher.service.Voice
import com.dovy.carlauncher.tpms.TpmsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.dovy.carlauncher.ui.Ac
import com.dovy.carlauncher.ui.Sun
import com.dovy.carlauncher.ui.WordmarkStyle
import java.time.LocalDate

/** Holds every long-lived component so screens and the background service share one copy. */
class CarApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var prefs: Prefs; private set
    lateinit var pack: DataPack; private set
    lateinit var maps: com.dovy.carlauncher.data.MapDownloader; private set
    lateinit var starter: com.dovy.carlauncher.data.StarterMaps; private set
    lateinit var poi: PoiDb; private set
    lateinit var location: LocationRepo; private set
    lateinit var connectivity: Connectivity; private set
    lateinit var voice: Voice; private set
    lateinit var navigator: Navigator; private set
    lateinit var weather: WeatherRepo; private set
    lateinit var tpms: TpmsManager; private set
    lateinit var media: MediaRepo; private set
    lateinit var torque: TorqueRepo; private set
    lateinit var overlay: OverlayBar; private set
    lateinit var startup: com.dovy.carlauncher.service.Startup; private set
    /** Headlight (ILL wire) / light-sensor signals. Created on first use, so nothing can touch it too early. */
    val light: com.dovy.carlauncher.service.LightSignals by lazy { com.dovy.carlauncher.service.LightSignals(this) }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        pack = DataPack(this, prefs)
        maps = com.dovy.carlauncher.data.MapDownloader(this)
        poi = PoiDb(pack)
        location = LocationRepo(this)
        connectivity = Connectivity(this)
        voice = Voice(this, prefs)
        navigator = Navigator(this)
        // headlight (ILL wire) / light sensor signals for automatic day-night, like the launcher
        light.watchHeadlights()
        light.startPolling()
        // Driveline Maps is only the map and navigation: no TPMS, music, engine, overlay or startup helpers
        updateDayNight()
        scope.launch { while (true) { delay(30_000); updateDayNight() } }
        // switch map region when the car drives into another downloaded one
        scope.launch { location.fix.collect { f -> if (f != null) pack.onLocation(f.lat, f.lon) } }
        scope.launch { prefs.version.collect { loadLook(); updateDayNight(); com.dovy.carlauncher.data.Units.load(prefs) } }
    }

    private fun loadLook() {
        Ac.accentColor = Ac.accentFor(prefs.accent)
        Ac.wallpaper = false
    }

    /** Light grey theme between sunrise and sunset (computed offline), unless forced in Settings. */
    fun updateDayNight() {
        Ac.day = when (prefs.themeMode) {
            "day" -> true
            "night" -> false
            "headlights" -> !light.headlights.value
            "sensor" -> !light.sensorDark.value
            else -> {
                val (lat, lon) = location.bestLatLon()
                Sun.isDay(System.currentTimeMillis(), LocalDate.now(), lat, lon)
            }
        }
    }

    /** Called once permissions are granted. Safe to call repeatedly. */
    fun startSensors() {
        location.start()
    }
}
