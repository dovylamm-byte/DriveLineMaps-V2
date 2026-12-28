package com.dovy.carlauncher.nav

import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Place
import com.dovy.carlauncher.location.Fix
import com.dovy.carlauncher.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class NavState(
    val destination: Place? = null,
    val route: Route? = null,
    /** true = turn-by-turn running; false with a route = preview */
    val active: Boolean = false,
    val computing: Boolean = false,
    val error: String? = null,
    val progress: Progress? = null,
    /** Extra seconds from live traffic (null = unknown / offline) */
    val trafficDelayS: Int? = null,
    val arrived: Boolean = false,
    /** When driving to a stop added on the way (gas, coffee…): where to continue afterwards. */
    val finalDest: Place? = null,
)

class Navigator(private val app: CarApp) {
    private val _state = MutableStateFlow(NavState())
    val state: StateFlow<NavState> = _state

    private var net: RouteNet? = null
    private var netKey = ""
    private var computeJob: Job? = null
    private var trafficJob: Job? = null
    private var offCount = 0
    private var lastReroute = 0L
    private var lastRerouteSpoken = 0L
    private val announced = HashMap<Int, MutableSet<Int>>()

    private val _limitKmh = MutableStateFlow<Int?>(null)
    /** Posted speed limit where the car is (km/h), null when unknown. */
    val limitKmh: StateFlow<Int?> = _limitKmh
    private val _over = MutableStateFlow(false)
    /** Faster than the limit plus the tolerance set in Settings. */
    val overLimit: StateFlow<Boolean> = _over
    private var limitSeenAt = 0L
    private var limitRoad = ""
    private val _roadInfo = MutableStateFlow("")
    /** What the limit lookup sees right now (shown in Settings → Navigation to check coverage). */
    val roadInfo: StateFlow<String> = _roadInfo
    private val _estimated = MutableStateFlow(false)
    /** True when the current sign is a typical limit for the road type, not a posted one. */
    val limitEstimated: StateFlow<Boolean> = _estimated
    private var lastLimitCheck = 0L

    init {
        app.scope.launch { app.location.fix.collect { it?.let(::onFix) } }
        app.scope.launch(Dispatchers.Default) { app.location.fix.collect { it?.let(::trackLimit) } }
    }

    /** One routing network over every installed region, so trips can cross from one map into the next. */
    @Synchronized
    internal fun net(): RouteNet? {
        val key = app.pack.installed.value.filter { it.route.isFile }.joinToString("|") { it.id + ":" + it.route.lastModified() }
        if (net == null || netKey != key) {
            val graphs = app.pack.installed.value.filter { it.route.isFile }.mapNotNull { p ->
                try { RouteGraph(p.route) } catch (e: Exception) { null }
            }
            net = if (graphs.isEmpty()) null else RouteNet(graphs)
            netKey = key
        }
        return net
    }

    /** Computes a route and shows it as a preview. */
    private fun angleDiff(a: Double, b: Double) = Math.abs(((a - b + 540) % 360) - 180)

    fun preview(dest: Place) {
        computeJob?.cancel()
        _state.value = NavState(destination = dest, computing = true)
        val (lat, lon) = app.location.bestLatLon()
        computeJob = app.scope.launch {
            val r = compute(lat, lon, dest)
            _state.value = if (r == null) NavState(destination = dest, error = "No route found. Is an offline map downloaded for this area?")
            else NavState(destination = dest, route = r)
            if (r != null) refreshTraffic()
        }
    }

    fun start() {
        val s = _state.value
        if (s.route == null) return
        announced.clear(); offCount = 0
        _state.value = s.copy(active = true, arrived = false)
        s.route.maneuvers.firstOrNull()?.let { app.voice.say(it.text) }
        app.location.fix.value?.let(::onFix)
        startTrafficLoop()
    }

    fun stop() {
        computeJob?.cancel(); trafficJob?.cancel()
        _state.value = NavState()
    }

    private suspend fun compute(lat: Double, lon: Double, dest: Place, headingDeg: Double? = null): Route? = withContext(Dispatchers.Default) {
        val n = net() ?: return@withContext null
        val geo = n.route(lat, lon, dest.lat, dest.lon, headingDeg = headingDeg) ?: return@withContext null
        Route.build(geo, dest.name)
    }

    /**
     * Updates the limit sign and the over-limit flag. Posted limits come from the route while navigating,
     * otherwise from the road the car is matched to. Gaps are bridged: the last posted limit stays while
     * the car is still on the same road (OSM often tags only some pieces of a road), and briefly through
     * junctions. With estimates turned on, roads with no posted limit show a greyed typical limit.
     */
    private fun trackLimit(fix: Fix) {
        val now = System.currentTimeMillis()
        if (now - lastLimitCheck < 900) return
        lastLimitCheck = now
        if (!app.prefs.speedLimits) { _limitKmh.value = null; _estimated.value = false; _over.value = false; return }
        val s = _state.value
        var posted: Int? = null; var roadName = ""; var roadClass = 0
        if (s.active && s.route != null && s.progress != null) {
            posted = s.route.limitAt(s.progress.idx)
            roadClass = s.route.classAt(s.progress.idx) ?: 0
        } else {
            val road = try { net()?.roadAt(fix.lat, fix.lon, fix.heading?.toDouble()?.takeIf { fix.speedMps > 2 }) } catch (e: Exception) { null }
            if (road != null) { posted = road.limitKmh.takeIf { it > 0 }; roadName = road.name; roadClass = road.roadClass }
        }
        _roadInfo.value = when {
            !s.active && posted == null && roadName.isEmpty() && roadClass == 0 -> "No road matched here (no directions map, or off-road)"
            else -> (roadName.ifEmpty { "Unnamed road" }) + " · " + classLabel(roadClass) + " · " +
                (posted?.let { "posted ${com.dovy.carlauncher.data.Units.speedFromKmh(it)} ${com.dovy.carlauncher.data.Units.speedLabel}" } ?: "no posted limit in the map") +
                (if (s.active) " (from route)" else "")
        }
        when {
            posted != null -> {
                _limitKmh.value = posted; _estimated.value = false
                limitSeenAt = now; limitRoad = roadName
            }
            // same road as the last posted sign: keep it
            !_estimated.value && _limitKmh.value != null && roadName.isNotEmpty() && roadName == limitRoad -> limitSeenAt = now
            // short gaps (junctions, GPS jumps) keep the last sign for a few seconds
            !_estimated.value && _limitKmh.value != null && now - limitSeenAt < 8_000 -> {}
            else -> {
                val est = if (app.prefs.speedEstimates) SpeedLimits.estimateKmh(roadClass, com.dovy.carlauncher.data.Units.metric) else null
                _limitKmh.value = est; _estimated.value = est != null
                limitRoad = ""
            }
        }
        val l = _limitKmh.value
        // the warning only uses real posted limits, never estimates
        val over = l != null && !_estimated.value && com.dovy.carlauncher.data.Units.speed(fix.speedMps) >
            com.dovy.carlauncher.data.Units.speedFromKmh(l) + app.prefs.speedTolerance
        if (over && !_over.value && app.prefs.speedChime) chime()
        _over.value = over
    }

    private fun classLabel(c: Int) = when (c) {
        1 -> "highway"; 2 -> "highway ramp"; 3 -> "expressway"; 4 -> "expressway ramp"; 5 -> "main road"; 6 -> "main road ramp"
        7 -> "secondary road"; 8 -> "ramp"; 9 -> "local road"; 10 -> "ramp"; 11 -> "minor road"; 12 -> "residential street"
        13 -> "living street"; 14 -> "service road"; else -> "road"
    }

    private fun chime() = try {
        android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 70)
            .startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 250)
    } catch (e: Exception) { false }

    /**
     * Adds a stop on the way (e.g. gas found along the route): drive there first, then the original trip
     * continues by itself.
     */
    fun addStop(stop: Place) {
        val s = _state.value
        val final = s.finalDest ?: s.destination ?: return preview(stop)
        computeJob?.cancel()
        val (lat, lon) = app.location.bestLatLon()
        computeJob = app.scope.launch {
            val r = compute(lat, lon, stop)
            if (r == null) { app.voice.say("Couldn't find a route to ${stop.name}"); return@launch }
            announced.clear(); offCount = 0
            _state.value = NavState(destination = stop, route = r, active = true, finalDest = final, progress = r.locate(lat, lon, 0))
            app.voice.say("Adding a stop at ${stop.name}. " + (r.maneuvers.getOrNull(1)?.let { "In ${spokenDistance(it.distFromStartM)}, ${it.text}" } ?: ""))
            startTrafficLoop()
        }
    }

    /** Skip a stop that was added and carry on to the original destination. */
    fun skipStop() { _state.value.finalDest?.let { continueTo(it) } }

    private fun continueTo(dest: Place) {
        computeJob?.cancel()
        val (lat, lon) = app.location.bestLatLon()
        computeJob = app.scope.launch {
            val r = compute(lat, lon, dest) ?: run { _state.value = NavState(destination = dest, error = "No route found"); return@launch }
            announced.clear(); offCount = 0
            _state.value = NavState(destination = dest, route = r, active = true, progress = r.locate(lat, lon, 0))
            startTrafficLoop()
        }
    }

    private fun onFix(fix: Fix) {
        val s = _state.value
        val route = s.route ?: return
        // parked at an added stop and now driving off: continue to the original destination
        if (s.arrived && s.finalDest != null) {
            val p0 = route.locate(fix.lat, fix.lon, s.progress?.idx ?: 0)
            if (fix.speedMps > 4 || p0.remainingM > 80) continueTo(s.finalDest)
            return
        }
        val p = route.locate(fix.lat, fix.lon, s.progress?.idx ?: 0)
        if (!s.active) { _state.value = s.copy(progress = p); return }

        if (p.remainingM < 30 || (p.remainingM < 60 && fix.speedMps < 2)) {
            val fin = s.finalDest
            if (fin != null) {
                // reached the added stop: once parked, carry on to the original destination
                if (!s.arrived) app.voice.say("You have arrived at ${route.destName}. When you're ready, the route continues to ${fin.name}")
                _state.value = s.copy(progress = p, arrived = true)
                return
            }
            if (!s.arrived) app.voice.say("You have arrived at ${route.destName}")
            _state.value = s.copy(progress = p, arrived = true, active = false)
            trafficJob?.cancel()
            return
        }

        // Off route? Two quick signals: clearly away from the line, or driving a different direction than the route.
        // Going the wrong way is caught within a second or two; plain distance needs two readings so GPS jitter doesn't trigger it.
        val moving = fix.speedMps > 4 && fix.heading != null
        val routeDir = route.directionAt(p.idx)
        val wrongWay = moving && routeDir != null && angleDiff(fix.heading!!.toDouble(), routeDir) > 55
        val far = p.offRouteM > maxOf(35.0, fix.accuracyM * 1.3)
        val near = p.offRouteM > maxOf(18.0, fix.accuracyM.toDouble())
        offCount = when {
            near && wrongWay -> offCount + 2      // left the route and heading elsewhere: reroute right away
            far -> offCount + 1
            else -> 0
        }
        val now = System.currentTimeMillis()
        if (offCount >= 2 && now - lastReroute > 3_000 && computeJob?.isActive != true) {
            lastReroute = now
            val dest = s.destination ?: return
            computeJob = app.scope.launch { reroute(dest) }
        }
        _state.value = s.copy(progress = p)
        if (offCount == 0) announce(p, fix.speedMps)
    }

    /**
     * New route from where the car is NOW. Working out a route takes a moment, and the car keeps moving, so
     * the result is checked against the newest GPS fix: if the car has already left it (or it would mean
     * turning around), it is worked out again straight away from the newer position, silently, up to 4 times.
     * Only a route that fits where the car actually is gets shown and announced. This is what stops the
     * "recalculating… recalculating…" loop after a missed turn.
     */
    private suspend fun reroute(dest: Place) {
        var tries = 0
        while (tries++ < 4) {
            val f = app.location.fix.value ?: return
            val heading = f.heading?.toDouble()?.takeIf { f.speedMps > 3 }
            val r = compute(f.lat, f.lon, dest, heading) ?: compute(f.lat, f.lon, dest) ?: return
            val now = app.location.fix.value ?: f
            val p = r.locate(now.lat, now.lon, 0)
            val dir = r.directionAt(p.idx)
            val nowHeading = now.heading?.toDouble()?.takeIf { now.speedMps > 4 }
            val stillOn = p.offRouteM <= maxOf(35.0, now.accuracyM * 1.3)
            val sameWay = nowHeading == null || dir == null || angleDiff(nowHeading, dir) <= 75
            if (stillOn && sameWay || tries == 4) {
                announced.clear(); offCount = 0
                _state.value = _state.value.copy(route = r, progress = p)
                val t = System.currentTimeMillis()
                // one "Rerouting" per 20 s, so a busy junction doesn't make it chatter
                val next = p.next?.let { "In ${spokenDistance(p.toNextM)}, ${it.text}" } ?: ""
                if (t - lastRerouteSpoken > 20_000) { lastRerouteSpoken = t; app.voice.say("Rerouting. $next") }
                else app.voice.say(next)
                return
            }
        }
    }

    private fun announce(p: Progress, speed: Float) {
        val next = p.next ?: return
        val key = next.pointIdx
        val done = announced.getOrPut(key) { mutableSetOf() }
        // Announcement distances scale with speed: early warning on highways
        val thresholds = if (speed > 20) listOf(3200, 800, 250) else listOf(800, 250, 60)
        for ((i, t) in thresholds.withIndex()) {
            if (p.toNextM <= t && i !in done && p.toNextM > (thresholds.getOrNull(i + 1) ?: 0)) {
                done.addAll(0..i)
                val text = if (i == thresholds.size - 1) next.text else "In ${spokenDistance(p.toNextM)}, ${next.text}"
                app.voice.say(text)
                break
            }
        }
    }

    // ------------------------------------------------------------------ live traffic

    private fun startTrafficLoop() {
        trafficJob?.cancel()
        trafficJob = app.scope.launch {
            while (isActive) {
                refreshTraffic()
                delay(120_000)
            }
        }
    }

    /**
     * Asks TomTom how much delay traffic adds between here and the destination.
     * Needs internet and a free TomTom key (Settings). Offline ETA is used otherwise.
     */
    private suspend fun refreshTraffic() {
        val key = app.prefs.tomtomKey
        val dest = _state.value.destination ?: return
        if (key.isBlank() || !app.connectivity.online.value) {
            _state.value = _state.value.copy(trafficDelayS = null); return
        }
        val (lat, lon) = app.location.bestLatLon()
        _state.value = _state.value.copy(trafficDelayS = trafficDelay(lat, lon, dest.lat, dest.lon, key))
    }

    /**
     * Traffic delay in seconds from TomTom, or null. Tries the classic Routing API first, then the newer
     * Orbis Routing API (keys from newer TomTom accounts may only work with one of them).
     */
    suspend fun trafficDelay(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, key: String): Int? {
        val pts = "%.6f,%.6f:%.6f,%.6f".format(java.util.Locale.US, fromLat, fromLon, toLat, toLon)
        val urls = listOf(
            "https://api.tomtom.com/routing/1/calculateRoute/$pts/json?key=$key&traffic=true&travelMode=car&routeType=fastest",
            "https://api.tomtom.com/maps/orbis/routing/calculateRoute/$pts/json?apiVersion=2&key=$key&traffic=live&travelMode=car&routeType=fastest",
            "https://api.tomtom.com/maps/orbis/routing/calculateRoute/$pts/json?apiVersion=2&key=$key",
        )
        for (u in urls) {
            try {
                val j = JSONObject(Http.get(u))
                val sum = j.getJSONArray("routes").getJSONObject(0).getJSONObject("summary")
                return sum.optInt("trafficDelayInSeconds", 0)
            } catch (e: Exception) { }
        }
        return null
    }
}
