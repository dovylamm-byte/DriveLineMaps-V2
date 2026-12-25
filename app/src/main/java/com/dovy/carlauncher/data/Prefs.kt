package com.dovy.carlauncher.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class TirePos(val label: String, val short: String) {
    FL("Front left", "FL"), FR("Front right", "FR"), RL("Rear left", "RL"), RR("Rear right", "RR")
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("carlauncher", Context.MODE_PRIVATE)

    /** Bumped on every change so Compose screens can recompose. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version
    private fun changed() { _version.value++ }

    var lowPsi: Float
        get() = sp.getFloat("lowPsi", 30f)
        set(v) { sp.edit().putFloat("lowPsi", v).apply(); changed() }
    var highPsi: Float
        get() = sp.getFloat("highPsi", 44f)
        set(v) { sp.edit().putFloat("highPsi", v).apply(); changed() }
    /** Some sensors report absolute pressure; subtract one atmosphere when true. */
    var tpmsAbsolute: Boolean
        get() = sp.getBoolean("tpmsAbs", false)
        set(v) { sp.edit().putBoolean("tpmsAbs", v).apply(); changed() }

    fun sensorFor(pos: TirePos): String? = sp.getString("tire_${pos.name}", null)
    fun setSensor(pos: TirePos, id: String?) {
        val e = sp.edit()
        // a sensor can only be on one wheel
        if (id != null) TirePos.values().forEach { if (sensorFor(it) == id) e.remove("tire_${it.name}") }
        if (id == null) e.remove("tire_${pos.name}") else e.putString("tire_${pos.name}", id)
        e.apply(); changed()
    }

    var tomtomKey: String
        get() = sp.getString("tomtom", "") ?: ""
        set(v) { sp.edit().putString("tomtom", v.trim()).apply(); changed() }
    var trafficOverlay: Boolean
        get() = sp.getBoolean("trafficOverlay", true)
        set(v) { sp.edit().putBoolean("trafficOverlay", v).apply(); changed() }
    var map3d: Boolean
        get() = sp.getBoolean("map3d", true)
        set(v) { sp.edit().putBoolean("map3d", v).apply(); changed() }
    var voice: Boolean
        get() = sp.getBoolean("voice", true)
        set(v) { sp.edit().putBoolean("voice", v).apply(); changed() }

    var androidAutoPkg: String?
        get() = sp.getString("pkg_aa", null)
        set(v) { sp.edit().putString("pkg_aa", v).apply(); changed() }
    var musicPkg: String?
        get() = sp.getString("pkg_music", null)
        set(v) { sp.edit().putString("pkg_music", v).apply(); changed() }
    var phonePkg: String?
        get() = sp.getString("pkg_phone", null)
        set(v) { sp.edit().putString("pkg_phone", v).apply(); changed() }

    /** Weather location pinned by the user: "name|lat|lon", or null to follow GPS. */
    var weatherPlace: String?
        get() = sp.getString("weatherPlace", null)
        set(v) { sp.edit().putString("weatherPlace", v).apply(); changed() }

    /** "auto" (sunrise/sunset), "headlights" (car's ILL wire via Android night mode), "sensor" (head-unit light sensor), "day" or "night" */
    var themeMode: String
        get() = sp.getString("themeMode", "auto") ?: "auto"
        set(v) { sp.edit().putString("themeMode", v).apply(); changed() }
    /** Multiplier on all text sizes. */
    var textScale: Float
        get() = sp.getFloat("textScale", 1.15f)
        set(v) { sp.edit().putFloat("textScale", v).apply(); changed() }

    /** Show live engine data from Torque Pro (OBD2) on the home screen. */
    var torqueEnabled: Boolean
        get() = sp.getBoolean("torque", false)
        set(v) { sp.edit().putBoolean("torque", v).apply(); changed() }

    /** Floating time/speed/weather bar over the CarPlay app. */
    var carplayBar: Boolean
        get() = sp.getBoolean("cpBar", false)
        set(v) { sp.edit().putBoolean("cpBar", v).apply(); changed() }

    /** Hide the speed bubble while the Dashboard pane is showing in split view. */
    var bubbleHideInSplit: Boolean
        get() = sp.getBoolean("bubbleHideSplit", true)
        set(v) { sp.edit().putBoolean("bubbleHideSplit", v).apply(); changed() }
    /** CarPlay speed bubble size: "s", "m", "l" */
    var bubbleSize: String
        get() = sp.getString("bubbleSize", "m") ?: "m"
        set(v) { sp.edit().putString("bubbleSize", v).apply(); changed() }
    var barX: Int
        get() = sp.getInt("barX", -1)
        set(v) { sp.edit().putInt("barX", v).apply() }
    var barY: Int
        get() = sp.getInt("barY", -1)
        set(v) { sp.edit().putInt("barY", v).apply() }

    // ---- wordmark (the big brand text on the home and tire screens)
    var wordmarkText: String
        get() = sp.getString("wmText", "") ?: ""
        set(v) { sp.edit().putString("wmText", v.take(16)).apply(); changed() }
    /** "s", "m", "l" */
    var wordmarkSize: String
        get() = sp.getString("wmSize", "m") ?: "m"
        set(v) { sp.edit().putString("wmSize", v).apply(); changed() }
    /** "light", "regular", "bold" */
    var wordmarkWeight: String
        get() = sp.getString("wmWeight", "bold") ?: "bold"
        set(v) { sp.edit().putString("wmWeight", v).apply(); changed() }
    /** "silver" (brushed metal), "blue", "solid" (plain white / graphite in day mode) */
    var wordmarkFinish: String
        get() = sp.getString("wmFinish", "silver") ?: "silver"
        set(v) { sp.edit().putString("wmFinish", v).apply(); changed() }
    var wordmarkLine: Boolean
        get() = sp.getBoolean("wmLine", true)
        set(v) { sp.edit().putBoolean("wmLine", v).apply(); changed() }
    var wordmarkShown: Boolean
        get() = sp.getBoolean("wmShown", true)
        set(v) { sp.edit().putBoolean("wmShown", v).apply(); changed() }

    /**
     * The six swappable dock slots (Apps is always in the middle).
     * "b:NAME" = built-in launcher feature, "a:package.name" = an installed app.
     */
    var dock: List<String>
        get() = sp.getString("dock", null)?.split(",")?.filter { it.isNotBlank() }?.takeIf { it.size == 6 } ?: DEFAULT_DOCK
        set(v) { sp.edit().putString("dock", v.joinToString(",")).apply(); changed() }

    // ---- generic helpers for the many simple settings below
    private fun b(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun setB(key: String, v: Boolean) { sp.edit().putBoolean(key, v).apply(); changed() }
    private fun i(key: String, def: Int) = sp.getInt(key, def)
    private fun setI(key: String, v: Int) { sp.edit().putInt(key, v).apply(); changed() }
    private fun str(key: String, def: String) = sp.getString(key, def) ?: def
    private fun setS(key: String, v: String) { sp.edit().putString(key, v).apply(); changed() }

    // ---- units
    /** "mph" (miles/feet) or "kmh" (km/metres) */
    var speedUnit: String get() = str("uSpeed", if (imperialCountry) "mph" else "kmh"); set(v) = setS("uSpeed", v)
    /** "f" or "c" */
    var tempUnit: String get() = str("uTemp", if (java.util.Locale.getDefault().country in setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW")) "f" else "c"); set(v) = setS("uTemp", v)
    /** "psi", "bar" or "kpa" */
    var pressureUnit: String get() = str("uPress", if (imperialCountry) "psi" else "bar"); set(v) = setS("uPress", v)
    private val imperialCountry get() = java.util.Locale.getDefault().country in setOf("US", "GB", "LR", "MM")
    var clock24: Boolean get() = b("clock24", false); set(v) = setB("clock24", v)

    // ---- startup
    var autoCarPlay: Boolean get() = b("autoCp", false); set(v) = setB("autoCp", v)
    var autoCarPlayDelay: Int get() = i("autoCpDelay", 5); set(v) = setI("autoCpDelay", v)
    var autoCarPlayOnBt: Boolean get() = b("autoCpBt", true); set(v) = setB("autoCpBt", v)
    var greeting: Boolean get() = b("greet", true); set(v) = setB("greet", v)
    var greetingName: String get() = str("greetName", ""); set(v) = setS("greetName", v.take(24))
    var autoResumeMusic: Boolean get() = b("autoPlay", false); set(v) = setB("autoPlay", v)

    // ---- display
    var brightFollow: Boolean get() = b("brightFollow", false); set(v) = setB("brightFollow", v)
    var brightDay: Int get() = i("brightDay", 90); set(v) = setI("brightDay", v)
    var brightNight: Int get() = i("brightNight", 30); set(v) = setI("brightNight", v)
    var screensaver: Boolean get() = b("saver", true); set(v) = setB("saver", v)
    var screensaverMin: Int get() = i("saverMin", 3); set(v) = setI("saverMin", v)
    /** "blue", "red", "white", "teal", "amber", "purple" or "hue:<0-360>" */
    var accent: String get() = str("accent", "blue"); set(v) = setS("accent", v)
    var wallpaperOn: Boolean get() = b("wpOn", false); set(v) = setB("wpOn", v)
    /** 0..90 % darkening over the wallpaper */
    var wallpaperDim: Int get() = i("wpDim", 55); set(v) = setI("wpDim", v)
    var wallpaperVersion: Int get() = i("wpVer", 0); set(v) = setI("wpVer", v)

    // ---- home screen
    /** Four tile slots on the home screen, in order. */
    var homeTiles: List<String>
        get() = str("tiles", "").split(",").filter { it.isNotBlank() }.takeIf { it.size == 4 } ?: DEFAULT_TILES
        set(v) = setS("tiles", v.joinToString(","))
    var gestures: Boolean get() = b("gestures", true); set(v) = setB("gestures", v)

    // ---- music & voice
    var duckForVoice: Boolean get() = b("duck", true); set(v) = setB("duck", v)
    /** Up to four music apps shown as quick-switch buttons on the Now Playing tile. */
    var musicSources: List<String>
        get() = str("musicSrc", "").split(",").filter { it.isNotBlank() }
        set(v) = setS("musicSrc", v.take(4).joinToString(","))

    // ---- app drawer
    var hiddenApps: Set<String>
        get() = str("hidden", "").split(",").filter { it.isNotBlank() }.toSet()
        set(v) = setS("hidden", v.joinToString(","))
    /** "az" or "used" */
    var drawerSort: String get() = str("drawerSort", "az"); set(v) = setS("drawerSort", v)
    fun launchCount(pkg: String) = sp.getInt("lc_$pkg", 0)
    fun countLaunch(pkg: String) { sp.edit().putInt("lc_$pkg", launchCount(pkg) + 1).apply() }

    // ---- steering wheel buttons: "keyCode=ACTION;keyCode=ACTION"
    var wheelMap: Map<Int, String>
        get() = str("wheel", "").split(";").mapNotNull {
            val p = it.split("="); if (p.size == 2) p[0].toIntOrNull()?.let { k -> k to p[1] } else null
        }.toMap()
        set(v) = setS("wheel", v.entries.joinToString(";") { "${it.key}=${it.value}" })

    val hasLastLocation get() = sp.contains("lastLat")

    /** Learned headlight signal: "system|name" or "global|name" (empty = use Android night mode). */
    var headlightKey: String get() = str("hlKey", ""); set(v) = setS("hlKey", v)
    var headlightOnValue: String get() = str("hlOn", ""); set(v) = setS("hlOn", v)
    var headlightOffValue: String get() = str("hlOff", ""); set(v) = setS("hlOff", v)

    // ---- split view: each side is "dash" (launcher dashboard), "carplay", or "a:<package>"
    var splitLeft: String get() = str("splitL", "carplay"); set(v) = setS("splitL", v)
    var splitRight: String get() = str("splitR", "dash"); set(v) = setS("splitR", v)

    /** False until the first-run welcome screen has been completed. */
    var setupDone: Boolean get() = b("setupDone", false); set(v) = setB("setupDone", v)

    /** Home / Work / favourite places as JSON (see SavedPlaces). */
    var savedPlacesJson: String get() = sp.getString("savedPlaces", "[]") ?: "[]"; set(v) { sp.edit().putString("savedPlaces", v).apply(); changed() }

    /** Home screen: map on the right and tiles on the left (default is map left). */
    var mapRight: Boolean get() = b("mapRight", false); set(v) = setB("mapRight", v)
    /** Home style: "cluster" = car info carousel + map + music strip (default), "tiles" = clock and four tiles. */
    var homeStyle: String get() = sp.getString("homeStyle", "cluster") ?: "cluster"; set(v) = setS("homeStyle", v)
    /** Cluster home without cards: the map's edges fade into the background. */
    var borderless: Boolean get() = b("borderless", false); set(v) = setB("borderless", v)
    /** Last page shown in the car info carousel (saved quietly, no repaint). */
    var carouselPage: String get() = sp.getString("carouselPage", "speed") ?: "speed"; set(v) { sp.edit().putString("carouselPage", v).apply() }
    /** The head unit maker's own settings app (e.g. ATOTO's), picked once in Settings → System. */
    var vendorSettingsPkg: String get() = sp.getString("vendorSettings", "") ?: ""; set(v) { sp.edit().putString("vendorSettings", v).apply(); changed() }

    /** Daytime map colours: "classic" (cream & orange road-map look) or "theme" (light grey). Night is always dark. */
    var mapColors: String get() = sp.getString("mapColors", "classic") ?: "classic"; set(v) { sp.edit().putString("mapColors", v).apply(); changed() }

    // ---- speed limits
    var speedLimits: Boolean get() = b("speedLimits", true); set(v) = setB("speedLimits", v)
    /** How far over the limit (display units) before the speed turns red. */
    var speedTolerance: Int get() = sp.getInt("speedTol", 5); set(v) { sp.edit().putInt("speedTol", v).apply(); changed() }
    var speedChime: Boolean get() = b("speedChime", false); set(v) = setB("speedChime", v)
    /** Show a greyed typical limit on roads that have no posted limit in the map. */
    var speedEstimates: Boolean get() = b("speedEstimates", true); set(v) = setB("speedEstimates", v)
    /** Lane arrows and exit signs during navigation. */
    var laneHints: Boolean get() = b("laneHints", true); set(v) = setB("laneHints", v)
    /** Map marker for the car: "dot" or "van"; colour as #RRGGBB. */
    var carIcon: String get() = sp.getString("carIcon", "van") ?: "van"; set(v) { sp.edit().putString("carIcon", v).apply(); changed() }
    var carColor: String get() = sp.getString("carColor", "#C9CED6") ?: "#C9CED6"; set(v) { sp.edit().putString("carColor", v).apply(); changed() }

    // ---- offline maps
    /** Pinned map region id, or "" to follow the car. */
    var activePack: String get() = sp.getString("activePack", "") ?: ""; set(v) { sp.edit().putString("activePack", v).apply(); changed() }
    /** Starter map folders already installed (path:size), so they aren't imported twice. */
    var starterSeen: Set<String> get() = sp.getStringSet("starterSeen", emptySet()) ?: emptySet(); set(v) { sp.edit().putStringSet("starterSeen", v).apply() }
    /** Region last used (opened first on startup). */
    var lastPack: String get() = sp.getString("lastPack", "") ?: ""; set(v) { sp.edit().putString("lastPack", v).apply() }

    var lastLat: Double
        get() = sp.getFloat("lastLat", 0f).toDouble()
        set(v) { sp.edit().putFloat("lastLat", v.toFloat()).apply() }
    var lastLon: Double
        get() = sp.getFloat("lastLon", 0f).toDouble()
        set(v) { sp.edit().putFloat("lastLon", v.toFloat()).apply() }

    companion object {
        val DEFAULT_DOCK = listOf("b:CARPLAY", "b:NAVIGATE", "b:MUSIC", "b:PHONE", "b:TIRES", "b:SETTINGS")
        val DEFAULT_TILES = listOf("SPEED", "HEADING", "MUSIC", "TIRES")
    }
}
