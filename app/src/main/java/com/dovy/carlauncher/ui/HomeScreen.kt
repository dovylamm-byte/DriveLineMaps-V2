package com.dovy.carlauncher.ui

import android.content.Intent
import android.provider.Settings as SysSettings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalGroceryStore
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Category
import com.dovy.carlauncher.data.TirePos
import com.dovy.carlauncher.data.Units
import com.dovy.carlauncher.location.compassPoint
import com.dovy.carlauncher.nav.TurnKind
import com.dovy.carlauncher.nav.formatDistance
import com.dovy.carlauncher.nav.formatDuration
import com.dovy.carlauncher.net.weatherText
import com.dovy.carlauncher.tpms.TireStatus
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
fun HomeScreen(
    app: CarApp,
    go: (Screen) -> Unit,
    openNav: (Category?) -> Unit,
    launchCarPlay: () -> Unit,
    launchMusic: () -> Unit,
    launchPhone: () -> Unit,
    launchApp: (String) -> Unit,
    onQuickSettings: () -> Unit = {},
    onSplit: () -> Unit = {},
) {
    val prefsV by app.prefs.version.collectAsState()
    val gestures = remember(prefsV) { app.prefs.gestures }
    // ---------------- dock: Apps in the middle, the other six are swappable
    val dock: @Composable () -> Unit = {
        Dock(
            app,
            onBuiltIn = {
                when (it) {
                    BuiltIn.CARPLAY -> launchCarPlay()
                    BuiltIn.NAVIGATE -> openNav(null)
                    BuiltIn.MUSIC -> launchMusic()
                    BuiltIn.PHONE -> launchPhone()
                    BuiltIn.WEATHER -> go(Screen.WEATHER)
                    BuiltIn.TIRES -> go(Screen.TPMS)
                    BuiltIn.SETTINGS -> go(Screen.SETTINGS)
                    BuiltIn.SPLIT -> onSplit()
                }
            },
            onApp = launchApp,
            onApps = { go(Screen.APPS) },
        )
    }
    if (remember(prefsV) { app.prefs.homeStyle } == "cluster") {
        ClusterHome(app, go, openNav, launchCarPlay, launchMusic, launchApp, onQuickSettings, dock)
        return
    }
    Column(Modifier.fillMaxSize().background(Ac.ScreenBg).padding(12.dp)) {
        val mapRight = remember(prefsV) { app.prefs.mapRight }
        var expanded by remember { mutableStateOf(false) }
        var zoom by remember { mutableStateOf(0.0) }
        // map and tiles are two halves; Settings → Home screen can put the map on either side
        val mapHalf: @Composable RowScope.() -> Unit = {
                // ---------------- live map
                Panel(Modifier.weight(0.55f).fillMaxHeight(), padding = 0.dp) {
                    val nav by app.navigator.state.collectAsState()
                    val threeD = remember(prefsV) { app.prefs.map3d }
                    CarMap(app, Modifier.fillMaxSize(), threeD = threeD, navigating = nav.active, route = nav.route, zoomOffset = zoom)
                    MapCardOverlay(app, openNav)
                    MapControls(app, expanded, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp),
                        onSearch = { openNav(null) }, onExpand = { expanded = !expanded }, onZoom = { zoom = (zoom + it).coerceIn(-5.0, 3.0) })
                }
        }
        val tilesHalf: @Composable RowScope.() -> Unit = {
                // ---------------- header, gauges, music, tires
                // Swipe up here for All apps, swipe down for Quick settings
                var dragTotal by remember { mutableFloatStateOf(0f) }
                val swipe = if (!gestures) Modifier else Modifier.pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { dragTotal = 0f },
                        onDragEnd = {
                            if (dragTotal < -90.dp.toPx()) go(Screen.APPS)
                            else if (dragTotal > 90.dp.toPx()) onQuickSettings()
                            dragTotal = 0f
                        },
                    ) { change, d -> change.consume(); dragTotal += d }
                }
                Column(Modifier.weight(0.45f).fillMaxHeight().then(swipe), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HeaderPanel(app, Modifier.fillMaxWidth().weight(1.05f), onDoubleTapClock = if (gestures) launchCarPlay else null) { go(Screen.WEATHER) }
                    val tiles = remember(prefsV) { app.prefs.homeTiles }
                    for (row in 0..1) {
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (k in 0..1) {
                                val t = HomeTile.of(tiles[row * 2 + k])
                                val m = Modifier.weight(t.weight).fillMaxHeight()
                                when (t) {
                                    HomeTile.SPEED -> SpeedPanel(app, m)
                                    HomeTile.HEADING -> HeadingPanel(app, m)
                                    HomeTile.SPEED_HEADING -> SpeedHeadingPanel(app, m)
                                    HomeTile.MUSIC -> NowPlayingPanel(app, m, launchMusic, launchApp)
                                    HomeTile.TIRES -> TpmsMini(app, m) { go(Screen.TPMS) }
                                    HomeTile.ENGINE -> EnginePanel(app, m) { go(Screen.SETTINGS) }
                                    HomeTile.WEATHER -> WeatherTile(app, m) { go(Screen.WEATHER) }
                                }
                            }
                        }
                    }
                }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (expanded) mapHalf() else if (mapRight) { tilesHalf(); mapHalf() } else { mapHalf(); tilesHalf() }
        }
        Spacer(Modifier.height(8.dp))
        dock()
    }
}

@Composable
internal fun MapCardOverlay(app: CarApp, openNav: (Category?) -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val nav by app.navigator.state.collectAsState()
    val pack by app.pack.status.collectAsState()
    Box(Modifier.fillMaxSize().padding(12.dp)) {
        val p = nav.progress
        if (nav.active && p != null) {
            Row(
                Modifier.align(Alignment.TopStart).clip(RoundedCornerShape(14.dp)).background(Ac.Black.copy(alpha = 0.9f))
                    .border(1.dp, Ac.Blue, RoundedCornerShape(14.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TurnArrow(p.next?.turnDeg ?: 0, p.next?.kind, Modifier.size(38.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(formatDistance(p.toNextM), fontSize = 22.sp, color = Ac.Text, fontWeight = FontWeight.Medium)
                    Text(p.next?.street?.ifEmpty { p.next?.text } ?: "", fontSize = 13.sp, color = Ac.SilverDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(
                "${formatDuration(p.remainingS + (nav.trafficDelayS ?: 0))} · ${formatDistance(p.remainingM)}",
                Modifier.align(Alignment.BottomStart).clip(RoundedCornerShape(50)).background(Ac.Black.copy(alpha = 0.9f)).padding(horizontal = 14.dp, vertical = 8.dp),
                color = Ac.Silver, fontSize = 15.sp,
            )
            PillButton("Open", Modifier.align(Alignment.BottomEnd), onClick = { openNav(null) })
        } else {
            if (!pack.complete) {
                Text(if (pack.tiles) "This map has no search or directions yet. Settings → Offline maps → Add directions."
                    else "No offline map yet. Open Settings → Offline maps to download your area.",
                    Modifier.align(Alignment.Center).padding(24.dp), color = Ac.SilverDim, fontSize = 14.sp)
            }
            // search lives in the map buttons (magnifier under 3D); the rest of the card is all map
        }
    }
}

/** Big wordmark with clock, date and current weather underneath. */
@Composable
private fun HeaderPanel(app: CarApp, modifier: Modifier, onDoubleTapClock: (() -> Unit)? = null, onWeather: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000) } }
    val w by app.weather.report.collectAsState()
    val online by app.connectivity.online.collectAsState()
    Panel(modifier, padding = 12.dp) {
        Wordmark(Modifier.align(Alignment.TopCenter), size = 34, bold = true)
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.Bottom) {
            val tapClock = if (onDoubleTapClock == null) Modifier
                else Modifier.pointerInput(Unit) { detectTapGestures(onDoubleTap = { onDoubleTapClock() }) }
            Column(Modifier.weight(1f).then(tapClock)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(now.format(DateTimeFormatter.ofPattern(Units.clockPattern)), fontSize = 44.sp, lineHeight = 46.sp, fontWeight = FontWeight.Light, color = Ac.Text)
                    Spacer(Modifier.width(6.dp))
                    if (!Units.clock24) Text(now.format(DateTimeFormatter.ofPattern("a")), fontSize = 15.sp, color = Ac.SilverDim, modifier = Modifier.padding(bottom = 7.dp))
                }
                Text(now.format(DateTimeFormatter.ofPattern("EEE, MMM d")), fontSize = 15.sp, color = Ac.SilverDim)
            }
            Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onWeather).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                val r = w
                if (r != null) {
                    WeatherIcon(r.now.code, r.now.isDay, Modifier.size(34.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Units.tempFromF(r.now.tempF), fontSize = 30.sp, color = Ac.Text, fontWeight = FontWeight.Light)
                        Text("${weatherText(r.now.code)} · ${r.place}", fontSize = 13.sp, color = Ac.SilverDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Text(if (online) "Weather loading…" else "Weather offline", fontSize = 13.sp, color = Ac.SilverDim)
                }
            }
        }
    }
}

@Composable
internal fun SpeedPanel(app: CarApp, modifier: Modifier) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val fix by app.location.fix.collectAsState()
    val mph = fix?.let { Units.speed(it.speedMps) }
    val limit by app.navigator.limitKmh.collectAsState()
    val over by app.navigator.overLimit.collectAsState()
    Panel(modifier, border = if (over) Ac.Red else Ac.Line) {
        Label("Speed", Modifier.align(Alignment.TopStart))
        val est by app.navigator.limitEstimated.collectAsState()
        limit?.let { LimitSign(it, 46.dp, Modifier.align(Alignment.TopEnd), estimated = est) }
        // big, bold, centred number sized to whatever space the tile has
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = 12.dp), contentAlignment = Alignment.Center) {
            val d = LocalDensity.current
            val byHeight = (maxHeight - 16.dp) * 0.98f
            val byWidth = maxWidth / 1.75f            // room for three digits
            val size = with(d) { minOf(byHeight, byWidth).coerceAtLeast(24.dp).toSp() }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    mph?.toString() ?: "—", fontSize = size, lineHeight = size, fontWeight = FontWeight.Bold, color = if (over) Ac.Red else Ac.Text,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"), maxLines = 1,
                )
                Text(Units.speedLabel.uppercase(), fontSize = 12.sp, letterSpacing = 2.sp, color = Ac.SilverDim, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun HeadingPanel(app: CarApp, modifier: Modifier) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val fix by app.location.fix.collectAsState()
    val h = fix?.heading
    val ft = fix?.elevationM?.let { Units.elevation(it) }
    Panel(modifier) {
        Label("Heading", Modifier.align(Alignment.TopStart))
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(if (h != null) compassPoint(h) else "—", fontSize = 44.sp, lineHeight = 44.sp, color = Ac.Text, fontWeight = FontWeight.Bold)
                    if (h != null) Text(" ${h.toInt()}°", fontSize = 18.sp, color = Ac.Silver, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 5.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Terrain, null, tint = Ac.SilverDim, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(ft ?: "No GPS", fontSize = 14.sp, color = Ac.SilverDim)
                }
            }
            CompassDial(h, Modifier.size(76.dp))
        }
    }
}

/** Speed with heading + elevation underneath (used when the engine tile takes the other slot). */
@Composable
internal fun SpeedHeadingPanel(app: CarApp, modifier: Modifier) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val fix by app.location.fix.collectAsState()
    val mph = fix?.let { Units.speed(it.speedMps) }
    val h = fix?.heading
    val ft = fix?.elevationM?.let { Units.elevation(it) }
    val limit by app.navigator.limitKmh.collectAsState()
    val over by app.navigator.overLimit.collectAsState()
    Panel(modifier, border = if (over) Ac.Red else Ac.Line) {
        Label("Speed", Modifier.align(Alignment.TopStart))
        val l = limit
        if (l != null) LimitSign(l, 46.dp, Modifier.align(Alignment.TopEnd), estimated = app.navigator.limitEstimated.collectAsState().value) else CompassDial(h, Modifier.align(Alignment.TopEnd).size(44.dp))
        Column(Modifier.align(Alignment.BottomStart)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(mph?.toString() ?: "—", fontSize = 48.sp, lineHeight = 48.sp, fontWeight = FontWeight.Bold, color = if (over) Ac.Red else Ac.Text)
                Spacer(Modifier.width(4.dp))
                Text(Units.speedLabel, fontSize = 14.sp, color = Ac.SilverDim, modifier = Modifier.padding(bottom = 6.dp))
            }
            Text(listOfNotNull(h?.let { "${compassPoint(it)} ${it.toInt()}°" }, ft).joinToString(" · ").ifEmpty { "No GPS" },
                fontSize = 13.sp, color = Ac.SilverDim, maxLines = 1)
        }
    }
}

/** Live engine data from Torque Pro. Tap to open Torque. */
@Composable
internal fun EnginePanel(app: CarApp, modifier: Modifier, openSettings: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val d by app.torque.data.collectAsState()
    val st by app.torque.state.collectAsState()
    val ctx = LocalContext.current
    val hot = (d.coolantF ?: 0) >= com.dovy.carlauncher.obd.TorqueRepo.HOT_F
    val running = (d.rpm ?: 0) > 400
    val lowV = d.volts != null && running && d.volts!! < 12.6f
    Panel(modifier, border = if (hot || lowV) Ac.Red else Ac.Line, onClick = {
        if (st == com.dovy.carlauncher.obd.TorqueState.OFF) openSettings()
        else ctx.packageManager.getLaunchIntentForPackage(com.dovy.carlauncher.obd.TorqueRepo.PKG_PRO)
            ?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }) {
        Label(
            when (st) {
                com.dovy.carlauncher.obd.TorqueState.LIVE -> "Engine"
                com.dovy.carlauncher.obd.TorqueState.NOT_INSTALLED -> "Engine · Torque Pro not installed"
                com.dovy.carlauncher.obd.TorqueState.NO_CAR -> "Engine · OBD not connected"
                com.dovy.carlauncher.obd.TorqueState.OFF -> "Engine · tap to set up"
                else -> "Engine · connecting…"
            },
            Modifier.align(Alignment.TopStart),
            color = if (hot || lowV) Ac.Red else Ac.SilverDim,
        )
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                EngineValue("Coolant", d.coolantF?.let { Units.tempFromF(it) }, Modifier.weight(1f), if (hot) Ac.Red else Ac.Text)
                EngineValue("Battery", d.volts?.let { "%.1f V".format(it) }, Modifier.weight(1f), if (lowV) Ac.Red else Ac.Text)
            }
            Row(Modifier.fillMaxWidth()) {
                EngineValue(if (Units.metric) "L/100km" else "MPG", d.mpg?.let { if (running) "%.1f".format(if (Units.metric) 235.215f / it else it) else null } ?: if (d.rpm != null) "—" else null, Modifier.weight(1f), Ac.Text)
                EngineValue("RPM", d.rpm?.let { "%,d".format(it) + (d.loadPct?.let { l -> "  $l%" } ?: "") }, Modifier.weight(1f), Ac.Text)
            }
        }
    }
}

@Composable
private fun EngineValue(label: String, value: String?, modifier: Modifier, color: Color) {
    Column(modifier) {
        Text(label.uppercase(), fontSize = 10.sp, letterSpacing = 1.5.sp, color = Ac.Muted)
        Text(value ?: "--", fontSize = 21.sp, lineHeight = 23.sp, fontWeight = FontWeight.Light, color = color, maxLines = 1)
    }
}

/** Compact weather: now + next three hours. */
@Composable
internal fun WeatherTile(app: CarApp, modifier: Modifier, onClick: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val w by app.weather.report.collectAsState()
    Panel(modifier, onClick = onClick) {
        Label("Weather", Modifier.align(Alignment.TopStart))
        val r = w
        if (r == null) {
            Text("Offline", Modifier.align(Alignment.BottomStart), color = Ac.SilverDim, fontSize = 14.sp)
        } else {
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WeatherIcon(r.now.code, r.now.isDay, Modifier.size(30.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(Units.tempFromF(r.now.tempF), fontSize = 30.sp, color = Ac.Text, fontWeight = FontWeight.Light)
                    }
                    Text(weatherText(r.now.code), fontSize = 12.sp, color = Ac.SilverDim, maxLines = 1)
                }
                for (h in r.hours.drop(1).take(3)) {
                    Column(Modifier.padding(start = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(h.label, fontSize = 10.sp, color = Ac.Muted)
                        WeatherIcon(h.code, h.isDay, Modifier.size(18.dp))
                        Text(Units.tempFromF(h.tempF), fontSize = 13.sp, color = Ac.Text)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaBtn(icon: ImageVector, onClick: () -> Unit) =
    Icon(icon, null, tint = Ac.Silver, modifier = Modifier.size(34.dp).clip(CircleShape).clickable(onClick = onClick).padding(4.dp))

@Composable
internal fun TpmsMini(app: CarApp, modifier: Modifier, onClick: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val readings by app.tpms.readings.collectAsState()
    val low by app.tpms.lowTires.collectAsState()
    app.prefs.version.collectAsState().value
    Panel(modifier, onClick = onClick, border = if (low.isNotEmpty()) Ac.Red else Ac.Line) {
        Label(if (low.isNotEmpty()) "Low pressure" else "Tires", Modifier.align(Alignment.TopStart), color = if (low.isNotEmpty()) Ac.Red else Ac.SilverDim)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(66.dp)) {
            val outline = Ac.Muted
            Canvas(Modifier.align(Alignment.Center).size(width = 26.dp, height = 58.dp)) {
                drawRoundRect(outline, size = Size(size.width, size.height), cornerRadius = CornerRadius(14f, 14f), style = Stroke(3f))
            }
            readings.size // recompose on new data
            for (pos in TirePos.values()) {
                val st = app.tpms.status(pos)
                val r = app.tpms.readingFor(pos)
                val align = when (pos) {
                    TirePos.FL -> Alignment.TopStart; TirePos.FR -> Alignment.TopEnd
                    TirePos.RL -> Alignment.BottomStart; TirePos.RR -> Alignment.BottomEnd
                }
                Text(
                    r?.psi?.let { Units.pressure(it, decimals = false) } ?: "--",
                    Modifier.align(align).padding(horizontal = 4.dp),
                    fontSize = 24.sp, fontWeight = FontWeight.Light, lineHeight = 26.sp,
                    color = when (st) {
                        TireStatus.LOW -> Ac.Red; TireStatus.HIGH -> Ac.Amber
                        TireStatus.OK -> Ac.Text; else -> Ac.Muted
                    },
                )
            }
        }
    }
}

/** Arrow rotated by the turn angle, used for maneuver banners. */
@Composable
fun TurnArrow(turnDeg: Int, kind: TurnKind?, modifier: Modifier = Modifier) {
    val icon = if (kind == TurnKind.ARRIVE) Icons.Filled.Place else Icons.Filled.ArrowUpward
    Icon(icon, null, tint = Ac.Blue, modifier = modifier.rotate(if (kind == TurnKind.ARRIVE) 0f else turnDeg.toFloat()))
}
