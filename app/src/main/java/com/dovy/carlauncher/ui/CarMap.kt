package com.dovy.carlauncher.ui

import android.annotation.SuppressLint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Place
import com.dovy.carlauncher.nav.Route
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import com.dovy.carlauncher.nav.approxDist
import com.dovy.carlauncher.nav.bearing
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/**
 * Offline MapLibre map. Follows the car unless the user pans it (resumes after 15 s or on recenter).
 */
@SuppressLint("MissingPermission")
@Composable
fun CarMap(
    app: CarApp,
    modifier: Modifier = Modifier,
    threeD: Boolean,
    navigating: Boolean = false,
    route: Route? = null,
    previewRoute: Boolean = false,
    markers: List<Place> = emptyList(),
    selected: Place? = null,
    showTraffic: Boolean = false,
    recenterSignal: Int = 0,
    onMarkerClick: (Place) -> Unit = {},
    onFollowChanged: (Boolean) -> Unit = {},
    /** Added to the automatic follow zoom (the +/- buttons on the home map). */
    zoomOffset: Double = 0.0,
    /** Draw through a TextureView so Compose effects (the borderless edge fade) can apply to the map. */
    textureMode: Boolean = false,
) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember(textureMode) {
        MapLibre.getInstance(ctx)
        val opts = org.maplibre.android.maps.MapLibreMapOptions.createFromAttributes(ctx).textureMode(textureMode)
        MapView(ctx, opts).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var followPausedUntil by remember { mutableLongStateOf(0L) }
    val markersNow by rememberUpdatedState(markers)
    val onMarker by rememberUpdatedState(onMarkerClick)
    val onFollow by rememberUpdatedState(onFollowChanged)

    DisposableEffect(lifecycle, mapView) {
        var started = false
        var resumed = false
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> if (!started) { mapView.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> if (!resumed) { mapView.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> if (resumed) { mapView.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> if (started) { mapView.onStop(); started = false }
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }

    val pack by app.pack.status.collectAsState()
    val day = Ac.day
    val accent = Ac.Blue
    var listenersAdded by remember { mutableStateOf(false) }
    val classicMap = remember(app.prefs.version.collectAsState().value) { app.prefs.mapColors == "classic" }
    LaunchedEffect(pack.version, day, accent, classicMap) {
        mapView.getMapAsync { m ->
            m.uiSettings.isCompassEnabled = false
            m.uiSettings.isLogoEnabled = false
            m.uiSettings.isRotateGesturesEnabled = true
            m.uiSettings.isTiltGesturesEnabled = true
            val (lat, lon) = app.location.bestLatLon()
            if (m.cameraPosition.target == null || m.cameraPosition.zoom < 3) {
                m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(lat, lon)).zoom(14.0).build()))
            }
            m.setStyle(Style.Builder().fromJson(MapStyle.json(app.pack, day, Ac.hex(accent), Ac.hex(Ac.BlueDeep), classicMap))) { s ->
                try {
                    val opts = LocationComponentOptions.builder(ctx)
                        .foregroundTintColor(accent.toArgb())
                        .bearingTintColor(accent.toArgb())
                        .accuracyAlpha(0f)
                        .build()
                    val lc = m.locationComponent
                    lc.activateLocationComponent(
                        LocationComponentActivationOptions.builder(ctx, s)
                            .useDefaultLocationEngine(false)
                            .locationComponentOptions(opts)
                            .build(),
                    )
                    lc.isLocationComponentEnabled = true
                    lc.cameraMode = CameraMode.NONE
                    lc.renderMode = RenderMode.GPS
                    app.location.fix.value?.let { lc.forceLocationUpdate(it.raw) }
                } catch (e: Exception) { }
                if (!listenersAdded) {
                listenersAdded = true
                m.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                        followPausedUntil = System.currentTimeMillis() + 15_000
                        onFollow(false)
                    }
                }
                m.addOnMapClickListener { ll ->
                    val hits = m.queryRenderedFeatures(m.projection.toScreenLocation(ll), "poi-circles")
                    val idx = hits.firstOrNull()?.getNumberProperty("idx")?.toInt()
                    if (idx != null) markersNow.getOrNull(idx)?.let { onMarker(it) }
                    idx != null
                }
                }
                map = m
                style = s
            }
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)

    // 2D / 3D
    LaunchedEffect(style, threeD) {
        val s = style ?: return@LaunchedEffect
        // one of each per installed region ("building-3d", "building-3d@1", …)
        for (l in s.layers) {
            if (l.id.startsWith("building-3d")) l.setProperties(PropertyFactory.visibility(if (threeD) Property.VISIBLE else Property.NONE))
            if (l.id.startsWith("building-flat")) l.setProperties(PropertyFactory.visibility(if (threeD) Property.NONE else Property.VISIBLE))
        }
        val m = map ?: return@LaunchedEffect
        m.easeCamera(CameraUpdateFactory.tiltTo(if (threeD) 55.0 else 0.0), 600)
    }

    // Route line
    LaunchedEffect(style, route) {
        val s = style ?: return@LaunchedEffect
        val src = s.getSourceAs<GeoJsonSource>("route") ?: return@LaunchedEffect
        if (route == null || route.lat.size < 2) {
            src.setGeoJson(FeatureCollection.fromFeatures(arrayOf<Feature>()))
            return@LaunchedEffect
        }
        val pts = route.lat.indices.map { Point.fromLngLat(route.lon[it], route.lat[it]) }
        src.setGeoJson(FeatureCollection.fromFeature(Feature.fromGeometry(LineString.fromLngLats(pts))))
        if (previewRoute) {
            val b = LatLngBounds.Builder()
            val step = maxOf(1, route.lat.size / 200)
            for (i in route.lat.indices step step) b.include(LatLng(route.lat[i], route.lon[i]))
            b.include(LatLng(route.lat.last(), route.lon.last()))
            try { map?.easeCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 90), 800) } catch (e: Exception) { }
        }
    }

    // Search result markers
    LaunchedEffect(style, markers, selected) {
        val s = style ?: return@LaunchedEffect
        val src = s.getSourceAs<GeoJsonSource>("pois") ?: return@LaunchedEffect
        val feats = markers.mapIndexed { i, p ->
            Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).apply {
                addStringProperty("name", p.name)
                addNumberProperty("idx", i)
                addNumberProperty("sel", if (p == selected) 1 else 0)
            }
        }
        src.setGeoJson(FeatureCollection.fromFeatures(feats))
        val m = map ?: return@LaunchedEffect
        if (selected != null) {
            m.easeCamera(CameraUpdateFactory.newLatLng(LatLng(selected.lat, selected.lon)), 600)
        } else if (markers.isNotEmpty() && route == null) {
            val b = LatLngBounds.Builder()
            val (lat, lon) = app.location.bestLatLon()
            b.include(LatLng(lat, lon))
            markers.take(12).forEach { b.include(LatLng(it.lat, it.lon)) }
            try { m.easeCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 80), 700) } catch (e: Exception) { }
        }
        // while browsing results the camera stays put; during a trip it always follows the car
        if (navigating) followPausedUntil = 0
        else if (markers.isNotEmpty()) followPausedUntil = Long.MAX_VALUE else if (route == null) followPausedUntil = 0
    }

    // Live traffic overlay (TomTom raster flow tiles) when online with a key
    val online by app.connectivity.online.collectAsState()
    LaunchedEffect(style, showTraffic, online) {
        val s = style ?: return@LaunchedEffect
        val key = app.prefs.tomtomKey
        val want = showTraffic && online && key.isNotBlank()
        if (want && s.getSource("traffic") == null) {
            val ts = TileSet("2.1.0", "https://api.tomtom.com/traffic/map/4/tile/flow/relative0-dark/{z}/{x}/{y}.png?key=$key&tileSize=256")
            s.addSource(RasterSource("traffic", ts, 256))
            s.addLayerBelow(RasterLayer("traffic", "traffic").withProperties(PropertyFactory.rasterOpacity(0.85f)), "route-casing")
        } else if (!want && s.getSource("traffic") != null) {
            s.removeLayer("traffic")
            s.removeSource("traffic")
        }
    }

    // Recenter button
    LaunchedEffect(recenterSignal) {
        if (recenterSignal > 0) { followPausedUntil = 0; onFollow(true) }
    }

    // Starting a trip: drop any pause so the driving view takes over straight away
    LaunchedEffect(navigating) {
        if (navigating) { followPausedUntil = 0; onFollow(true) }
        else map?.let { m ->
            // back to the normal map: no driving offset
            m.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(m.cameraPosition)
                .padding(0.0, 0.0, 0.0, 0.0).tilt(if (threeD) 45.0 else 0.0).build()), 600)
        }
    }

    // ---------------- the car marker: a car in your colour (Settings → Navigation), or the classic dot
    val carIcon = remember(app.prefs.version.collectAsState().value) { app.prefs.carIcon }
    val carColor = remember(app.prefs.version.collectAsState().value) { app.prefs.carColor }
    LaunchedEffect(style, carIcon, carColor) {
        val s = style ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        val van = carIcon == "van"
        try { m.locationComponent.isLocationComponentEnabled = !van } catch (e: Exception) { }
        if (!van) {
            s.getLayer("car")?.let { s.removeLayer(it) }
            return@LaunchedEffect
        }
        val col = try { android.graphics.Color.parseColor(carColor) } catch (e: Exception) { android.graphics.Color.LTGRAY }
        s.addImage("car-van", CarIcon.van(col))
        if (s.getSource("car") == null) s.addSource(GeoJsonSource("car"))
        if (s.getLayer("car") == null) {
            s.addLayer(org.maplibre.android.style.layers.SymbolLayer("car", "car").withProperties(
                PropertyFactory.iconImage("car-van"),
                PropertyFactory.iconRotate(org.maplibre.android.style.expressions.Expression.get("b")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                // stands up toward the camera, so it isn't squashed flat when the map is tilted
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconSize(org.maplibre.android.style.expressions.Expression.interpolate(
                    org.maplibre.android.style.expressions.Expression.linear(), org.maplibre.android.style.expressions.Expression.zoom(),
                    org.maplibre.android.style.expressions.Expression.stop(10, 0.18f),
                    org.maplibre.android.style.expressions.Expression.stop(15, 0.3f),
                    org.maplibre.android.style.expressions.Expression.stop(18, 0.5f))),
            ))
        }
    }
    // glide the van between GPS fixes (they arrive once a second) instead of jumping
    val carFix by app.location.fix.collectAsState()
    var carLat by remember { mutableStateOf(Double.NaN) }
    var carLon by remember { mutableStateOf(Double.NaN) }
    var carBearing by remember { mutableStateOf(0.0) }
    LaunchedEffect(style, carFix, carIcon) {
        val s = style ?: return@LaunchedEffect
        val f = carFix ?: return@LaunchedEffect
        if (carIcon != "van") return@LaunchedEffect
        val src = s.getSourceAs<GeoJsonSource>("car") ?: return@LaunchedEffect
        val fromLat = if (carLat.isNaN()) f.lat else carLat; val fromLon = if (carLon.isNaN()) f.lon else carLon
        val fromB = carBearing
        val toB = f.heading?.toDouble()?.takeIf { f.speedMps > 1.5f } ?: fromB
        val dB = ((toB - fromB + 540) % 360) - 180
        val far = approxDist(fromLat, fromLon, f.lat, f.lon) > 200     // big jump (first fix, tunnel exit): no glide
        val start = androidx.compose.runtime.withFrameNanos { it }
        while (true) {
            val now = androidx.compose.runtime.withFrameNanos { it }
            val t = if (far) 1.0 else ((now - start) / 900_000_000.0).coerceIn(0.0, 1.0)
            carLat = fromLat + (f.lat - fromLat) * t; carLon = fromLon + (f.lon - fromLon) * t
            carBearing = (fromB + dB * t + 360) % 360
            src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(carLon, carLat)).apply { addNumberProperty("b", carBearing) })
            if (t >= 1.0) break
        }
    }

    // Follow the car. During a trip this is a driver's-eye view: heading-up, tilted toward the road ahead,
    // with the car low on the screen so most of the view shows where you're going (like phone sat-navs).
    val fix by app.location.fix.collectAsState()
    var lastBearing by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(map, fix, threeD, navigating, previewRoute, zoomOffset) {
        val m = map ?: return@LaunchedEffect
        val f = fix ?: return@LaunchedEffect
        try { m.locationComponent.forceLocationUpdate(f.raw) } catch (e: Exception) { }
        if (previewRoute || System.currentTimeMillis() < followPausedUntil) return@LaunchedEffect
        if (navigating) {
            // which way the road goes: the route itself ~40 m ahead (steady even when stopped), else GPS heading
            val r = route
            val routeBearing = if (r != null && r.lat.size > 1) {
                var best = 0; var bestD = Double.MAX_VALUE
                for (i in r.lat.indices) {
                    val d = approxDist(f.lat, f.lon, r.lat[i], r.lon[i])
                    if (d < bestD) { bestD = d; best = i }
                }
                var j = best
                while (j < r.lat.size - 1 && approxDist(r.lat[best], r.lon[best], r.lat[j], r.lon[j]) < 40) j++
                if (j > best && bestD < 60) bearing(r.lat[best], r.lon[best], r.lat[j], r.lon[j]) else null
            } else null
            val gps = f.heading?.toDouble()?.takeIf { f.speedMps > 3 }
            val target = routeBearing ?: gps ?: lastBearing ?: m.cameraPosition.bearing
            lastBearing = target
            val zoom = when {
                f.speedMps > 25 -> 15.6   // highway: see further ahead
                f.speedMps > 14 -> 16.3
                else -> 17.0               // town: see the turns
            }
            val h = mapView.height.toDouble().coerceAtLeast(1.0)
            val cp = CameraPosition.Builder()
                .target(LatLng(f.lat, f.lon))
                .zoom((zoom + zoomOffset).coerceIn(3.0, 19.5))
                .tilt(60.0)
                .bearing(target)
                .padding(0.0, h * 0.45, 0.0, 0.0)   // car sits in the lower part of the screen
                .build()
            m.easeCamera(CameraUpdateFactory.newCameraPosition(cp), 1000, false)
            return@LaunchedEffect
        }
        val heading = f.heading?.toDouble()
        val cp = CameraPosition.Builder()
            .target(LatLng(f.lat, f.lon))
            .zoom((15.2 + zoomOffset).coerceIn(3.0, 19.5))
            .tilt(if (threeD) 45.0 else 0.0)
            .bearing(if (threeD) heading ?: m.cameraPosition.bearing else 0.0)
            .padding(0.0, 0.0, 0.0, 0.0)
            .build()
        m.easeCamera(CameraUpdateFactory.newCameraPosition(cp), 900)
    }
}
