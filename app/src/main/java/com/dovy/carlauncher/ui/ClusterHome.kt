package com.dovy.carlauncher.ui

import android.content.Intent
import android.provider.Settings as SysSettings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.key
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Category
import com.dovy.carlauncher.data.TirePos
import com.dovy.carlauncher.data.Units
import com.dovy.carlauncher.location.compassPoint
import com.dovy.carlauncher.net.weatherText
import com.dovy.carlauncher.obd.TorqueState
import com.dovy.carlauncher.tpms.TireStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * "Cluster" home: a status line on top, a car-info carousel on one side (speed, heading,
 * altitude, tires, engine, weather – swipe or use the arrows) with the car name and a glow
 * underneath, and the map over a wide music strip on the other side.
 */
@Composable
internal fun ClusterHome(
    app: CarApp,
    go: (Screen) -> Unit,
    openNav: (Category?) -> Unit,
    launchCarPlay: () -> Unit,
    launchMusic: () -> Unit,
    launchApp: (String) -> Unit,
    onQuickSettings: () -> Unit,
    dock: @Composable () -> Unit,
) {
    val prefsV by app.prefs.version.collectAsState()
    val mapRight = remember(prefsV) { app.prefs.mapRight }
    val gestures = remember(prefsV) { app.prefs.gestures }
    val bg = if (Ac.wallpaper) Modifier else Modifier.background(Ac.screenBrush)
    Column(Modifier.fillMaxSize().then(bg).padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp)) {
        StatusLine(app) { go(Screen.WEATHER) }
        Spacer(Modifier.height(6.dp))
        val borderless = remember(prefsV) { app.prefs.borderless && !Ac.wallpaper }
        var expanded by remember { mutableStateOf(false) }
        var zoom by remember { mutableStateOf(0.0) }
        val carousel: @Composable RowScope.() -> Unit = {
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
            CarCarousel(app, Modifier.weight(0.42f).fillMaxHeight().then(swipe), go, borderless)
        }
        val right: @Composable RowScope.() -> Unit = {
            Column(Modifier.weight(0.58f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val nav by app.navigator.state.collectAsState()
                val threeD = remember(prefsV) { app.prefs.map3d }
                val map: @Composable () -> Unit = {
                    key(borderless) {
                        CarMap(app, Modifier.fillMaxSize(), threeD = threeD, navigating = nav.active, route = nav.route,
                            zoomOffset = zoom, textureMode = borderless)
                    }
                }
                if (borderless) {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        // fade the edges into the background; the side facing the carousel fades the most
                        Box(Modifier.fillMaxSize().edgeFade(left = if (mapRight && !expanded) 0.16f else 0.06f,
                            right = if (!mapRight && !expanded) 0.16f else 0.06f, top = 0.14f, bottom = 0.10f)) { map() }
                        MapCardOverlay(app, openNav)
                        MapControls(app, expanded, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp),
                            onSearch = { openNav(null) }, onExpand = { expanded = !expanded }, onZoom = { zoom = (zoom + it).coerceIn(-5.0, 3.0) })
                    }
                } else {
                    Panel(Modifier.fillMaxWidth().weight(1f), padding = 0.dp) {
                        map()
                        MapCardOverlay(app, openNav)
                        MapControls(app, expanded, Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp),
                            onSearch = { openNav(null) }, onExpand = { expanded = !expanded }, onZoom = { zoom = (zoom + it).coerceIn(-5.0, 3.0) })
                    }
                }
                MusicStrip(app, Modifier.fillMaxWidth().height(96.dp), launchMusic, launchApp, borderless)
            }
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // the carousel sits opposite the map (Settings → Home screen → Layout); the [ ] button hides it
            when {
                expanded -> right()
                mapRight -> { carousel(); right() }
                else -> { right(); carousel() }
            }
        }
        Spacer(Modifier.height(10.dp))
        dock()
    }
}

// ------------------------------------------------------------------ top header
/** Big clock with the date and weather stacked beside it; a tire warning on the right when needed. */
@Composable
private fun StatusLine(app: CarApp, onWeather: () -> Unit) {
    app.prefs.version.collectAsState().value
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDateTime.now(); delay(1000) } }
    val w by app.weather.report.collectAsState()
    val low by app.tpms.lowTires.collectAsState()
    Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(now.format(DateTimeFormatter.ofPattern(Units.clockPattern)), fontSize = 46.sp, lineHeight = 48.sp,
                fontWeight = FontWeight.Medium, color = Ac.Text, style = TextStyle(fontFeatureSettings = "tnum"))
            if (!Units.clock24) Text(now.format(DateTimeFormatter.ofPattern("a")), fontSize = 18.sp, color = Ac.SilverDim,
                fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 6.dp, bottom = 7.dp))
        }
        Box(Modifier.padding(horizontal = 16.dp).width(1.dp).height(36.dp).background(Ac.Line))
        Column {
            Text(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), fontSize = 16.sp, color = Ac.Text, fontWeight = FontWeight.Medium)
            val r = w
            if (r != null) {
                Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onWeather), verticalAlignment = Alignment.CenterVertically) {
                    WeatherIcon(r.now.code, r.now.isDay, Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    val d = r.days.firstOrNull()
                    Text(listOfNotNull(Units.tempFromF(r.now.tempF), weatherText(r.now.code),
                        d?.let { "H ${Units.tempFromF(it.hiF)}  L ${Units.tempFromF(it.loF)}" }).joinToString("  ·  "),
                        fontSize = 14.sp, color = Ac.SilverDim, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (low.isNotEmpty()) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(Ac.Amber.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Warning, null, tint = Ac.Amber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (low.size == 1) "1 tire low – check pressure" else "${low.size} tires low – check pressure",
                    fontSize = 14.sp, color = if (Ac.day) Color(0xFF9A5B00) else Ac.Amber, fontWeight = FontWeight.Medium)
            }
        }
    }
}

// ------------------------------------------------------------------ carousel
private enum class CarPage { SPEED, COMPASS, TIRES, ENGINE, WEATHER }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CarCarousel(app: CarApp, modifier: Modifier, go: (Screen) -> Unit, borderless: Boolean) {
    val pages = remember { CarPage.values().toList() }
    val start = remember { pages.indexOfFirst { it.name.lowercase() == app.prefs.carouselPage }.coerceAtLeast(0) }
    // a large virtual page count makes the carousel wrap around both ways
    val loops = 1000
    val pager = rememberPagerState(initialPage = pages.size * (loops / 2) + start) { pages.size * loops }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val torqueState by app.torque.state.collectAsState()
    val openEngine = {
        val launch = ctx.packageManager.getLaunchIntentForPackage(com.dovy.carlauncher.obd.TorqueRepo.PKG_PRO)
        if (torqueState == TorqueState.OFF || launch == null) go(Screen.SETTINGS)
        else ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    val cur = pager.currentPage % pages.size
    LaunchedEffect(cur, pages) { app.prefs.carouselPage = pages[cur].name.lowercase() }

    SoftCard(modifier, borderless) {
        Column(Modifier.fillMaxSize()) {
            HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f)) { i ->
                val page = pages[i % pages.size]
                // tap anywhere to go to the next page; long-press opens the details (tires, engine, weather)
                Box(Modifier.fillMaxSize().combinedClickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                    onLongClick = {
                        when (page) {
                            CarPage.TIRES -> go(Screen.TPMS)
                            CarPage.WEATHER -> go(Screen.WEATHER)
                            CarPage.ENGINE -> openEngine()
                            else -> {}
                        }
                    },
                ).padding(start = 18.dp, end = 18.dp, top = 16.dp)) {
                    when (page) {
                        CarPage.SPEED -> SpeedPage(app)
                        CarPage.COMPASS -> CompassPage(app)
                        CarPage.TIRES -> TiresPage(app)
                        CarPage.ENGINE -> EnginePage(app)
                        CarPage.WEATHER -> WeatherPage(app)
                    }
                }
            }
            // page dots
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.Center) {
                pages.indices.forEach { k ->
                    Box(Modifier.padding(horizontal = 3.dp).size(if (k == cur) 7.dp else 6.dp).clip(CircleShape)
                        .background(if (k == cur) Ac.Text else Ac.Muted.copy(alpha = 0.45f)))
                }
            }
            // car name, glow and arrows
            Box(Modifier.fillMaxWidth().height(104.dp).clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
            ) { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) {
                Glow(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(70.dp))
                Wordmark(Modifier.align(Alignment.TopCenter).padding(top = 4.dp), size = 26)
            }
        }
    }
}

/** Soft accent-colored glow with a thin bright line on top, like light under the car. */
@Composable
private fun Glow(modifier: Modifier) {
    val c = Ac.Blue
    val day = Ac.day
    Canvas(modifier) {
        val cx = size.width / 2
        val lineY = size.height * 0.22f
        // the haze: a radial gradient squashed into a wide oval
        scale(scaleX = 3.2f, scaleY = 1f, pivot = Offset(cx, size.height * 0.55f)) {
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = if (day) 0.28f else 0.55f), c.copy(alpha = 0f)),
                    center = Offset(cx, size.height * 0.55f), radius = size.height * 0.55f),
                radius = size.height * 0.55f, center = Offset(cx, size.height * 0.55f),
            )
        }
        drawRect(
            Brush.horizontalGradient(listOf(Color.Transparent, c.copy(alpha = 0.9f), Color.Transparent), startX = size.width * 0.12f, endX = size.width * 0.88f),
            topLeft = Offset(size.width * 0.12f, lineY), size = Size(size.width * 0.76f, 2.dp.toPx()),
        )
    }
}

/** A big centered value with a small spaced label underneath, auto-sized to the page. */
@Composable
private fun BigValue(value: String, label: String, color: Color = Ac.Text, digits: Int = 3, sub: String? = null) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val d = LocalDensity.current
        val byH = (maxHeight - 34.dp) * 0.92f
        val byW = maxWidth / (0.62f * digits.coerceAtLeast(2))
        val size = with(d) { minOf(byH, byW).coerceAtLeast(24.dp).toSp() }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontSize = size, lineHeight = size, fontWeight = FontWeight.Light, color = color, maxLines = 1,
                style = TextStyle(fontFeatureSettings = "tnum"))
            if (sub != null) Text(sub, fontSize = 20.sp, color = Ac.Silver, fontWeight = FontWeight.Medium)
            Text(label.uppercase(), fontSize = 13.sp, letterSpacing = 3.sp, color = Ac.SilverDim, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun SpeedPage(app: CarApp) {
    app.prefs.version.collectAsState().value
    val fix by app.location.fix.collectAsState()
    val limit by app.navigator.limitKmh.collectAsState()
    val over by app.navigator.overLimit.collectAsState()
    Box(Modifier.fillMaxSize()) {
        BigValue(fix?.let { Units.speed(it.speedMps).toString() } ?: "—", Units.speedLabel, if (over) Ac.Red else Ac.Text)
        val est by app.navigator.limitEstimated.collectAsState()
        limit?.let { LimitSign(it, 52.dp, Modifier.align(Alignment.TopEnd), estimated = est) }
    }
}

/** Compass dial with the direction beside it at the same height, elevation underneath. */
@Composable
private fun CompassPage(app: CarApp) {
    app.prefs.version.collectAsState().value
    val fix by app.location.fix.collectAsState()
    val h = fix?.heading
    val m = fix?.elevationM
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CompassDial(h, Modifier.size(96.dp))
            Spacer(Modifier.width(18.dp))
            Column {
                Text(h?.let { compassPoint(it) } ?: "—", fontSize = 64.sp, lineHeight = 64.sp, fontWeight = FontWeight.Light, color = Ac.Text)
                Text(h?.let { "${it.toInt()}°" } ?: "No GPS", fontSize = 20.sp, color = Ac.SilverDim, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(26.dp))
        Box(Modifier.width(180.dp).height(1.dp).background(Ac.Line))
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(m?.let { if (Units.metric) "%,d".format(it.roundToInt()) else "%,d".format((it * 3.28084).roundToInt()) } ?: "—",
                fontSize = 46.sp, lineHeight = 48.sp, fontWeight = FontWeight.Light, color = Ac.Text, style = TextStyle(fontFeatureSettings = "tnum"))
            Text(if (Units.metric) " m" else " ft", fontSize = 18.sp, color = Ac.SilverDim, modifier = Modifier.padding(bottom = 6.dp))
        }
        Text("ELEVATION", fontSize = 12.sp, letterSpacing = 3.sp, color = Ac.SilverDim, fontWeight = FontWeight.Medium)
    }
}

/** Live engine data from Torque Pro, big enough to read at a glance. */
@Composable
private fun EnginePage(app: CarApp) {
    app.prefs.version.collectAsState().value
    val d by app.torque.data.collectAsState()
    val st by app.torque.state.collectAsState()
    val hot = (d.coolantF ?: 0) >= com.dovy.carlauncher.obd.TorqueRepo.HOT_F
    val running = (d.rpm ?: 0) > 400
    val lowV = d.volts != null && running && d.volts!! < 12.6f
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label("Engine", Modifier.weight(1f))
            val note = when (st) {
                TorqueState.LIVE -> null
                TorqueState.NOT_INSTALLED -> "Torque Pro not installed"
                TorqueState.NO_CAR -> "OBD not connected"
                TorqueState.OFF -> "Hold to set up"
                else -> "Connecting…"
            }
            note?.let { Text(it, fontSize = 13.sp, color = Ac.SilverDim) }
        }
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.SpaceEvenly) {
            Row(Modifier.fillMaxWidth()) {
                EngineBig("Coolant", d.coolantF?.let { Units.tempFromF(it) }, Modifier.weight(1f), if (hot) Ac.Red else Ac.Text)
                EngineBig("Battery", d.volts?.let { "%.1f V".format(it) }, Modifier.weight(1f), if (lowV) Ac.Red else Ac.Text)
            }
            Row(Modifier.fillMaxWidth()) {
                EngineBig(if (Units.metric) "L/100km" else "MPG",
                    d.mpg?.let { if (running) "%.1f".format(if (Units.metric) 235.215f / it else it) else null } ?: if (d.rpm != null) "—" else null,
                    Modifier.weight(1f), Ac.Text)
                EngineBig("RPM", d.rpm?.let { "%,d".format(it) }, Modifier.weight(1f), Ac.Text)
            }
        }
    }
}

@Composable
private fun EngineBig(label: String, value: String?, modifier: Modifier, color: Color) {
    Column(modifier) {
        Text(value ?: "--", fontSize = 40.sp, lineHeight = 42.sp, fontWeight = FontWeight.Light, color = color, maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum"))
        Text(label.uppercase(), fontSize = 11.sp, letterSpacing = 2.sp, color = Ac.SilverDim, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TiresPage(app: CarApp) {
    app.prefs.version.collectAsState().value
    val readings by app.tpms.readings.collectAsState()
    val low by app.tpms.lowTires.collectAsState()
    readings.size
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Label("Tires", Modifier.weight(1f))
            if (low.isNotEmpty()) Text("● ${low.size} low", fontSize = 13.sp, color = Ac.Amber, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            CarOutline(Modifier.align(Alignment.Center).size(width = 58.dp, height = 118.dp))
            for (pos in TirePos.values()) {
                val st = app.tpms.status(pos)
                val r = app.tpms.readingFor(pos)
                val align = when (pos) {
                    TirePos.FL -> Alignment.TopStart; TirePos.FR -> Alignment.TopEnd
                    TirePos.RL -> Alignment.BottomStart; TirePos.RR -> Alignment.BottomEnd
                }
                val color = when (st) {
                    TireStatus.LOW -> Ac.Amber; TireStatus.HIGH -> Ac.Amber
                    TireStatus.OK -> Ac.Text; else -> Ac.Muted
                }
                Column(Modifier.align(align).padding(vertical = 8.dp),
                    horizontalAlignment = if (pos == TirePos.FL || pos == TirePos.RL) Alignment.Start else Alignment.End) {
                    Text(r?.psi?.let { Units.pressure(it, decimals = false) } ?: "--", fontSize = 34.sp, lineHeight = 36.sp,
                        fontWeight = FontWeight.Light, color = color)
                    val extra = listOfNotNull(r?.tempC?.let { Units.tempFromC(it) }, r?.time?.let { ago(it) }).joinToString(" · ")
                    if (extra.isNotEmpty()) Text(extra, fontSize = 12.sp, color = Ac.SilverDim)
                }
            }
        }
    }
}

private fun ago(t: Long): String {
    val m = ((System.currentTimeMillis() - t) / 60000).coerceAtLeast(0)
    return when { m < 1 -> "now"; m < 60 -> "$m min ago"; m < 1440 -> "${m / 60} hr ago"; else -> "${m / 1440} d ago" }
}

/** Top-down car outline with four tires, drawn in the theme's line color. */
@Composable
private fun CarOutline(modifier: Modifier) {
    val body = Ac.Silver
    val glass = Ac.Muted
    val tire = Ac.Text
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val tw = w * 0.16f; val th = h * 0.17f
        for ((x, y) in listOf(0f to h * 0.14f, w - tw to h * 0.14f, 0f to h * 0.69f, w - tw to h * 0.69f))
            drawRoundRect(tire, Offset(x, y), Size(tw, th), CornerRadius(tw / 2, tw / 2))
        val bx = w * 0.1f; val bw = w * 0.8f
        drawRoundRect(body, Offset(bx, 0f), Size(bw, h), CornerRadius(bw * 0.42f, bw * 0.42f), style = Stroke(2.5.dp.toPx()))
        // windshield and rear window
        drawRoundRect(glass, Offset(bx + bw * 0.14f, h * 0.24f), Size(bw * 0.72f, h * 0.14f), CornerRadius(8f, 8f), style = Stroke(2.dp.toPx()))
        drawRoundRect(glass, Offset(bx + bw * 0.16f, h * 0.74f), Size(bw * 0.68f, h * 0.1f), CornerRadius(8f, 8f), style = Stroke(2.dp.toPx()))
    }
}

@Composable
private fun WeatherPage(app: CarApp) {
    app.prefs.version.collectAsState().value
    val w by app.weather.report.collectAsState()
    val r = w
    Box(Modifier.fillMaxSize()) {
        if (r == null) { BigValue("—", "Weather offline"); return@Box }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WeatherIcon(r.now.code, r.now.isDay, Modifier.size(56.dp))
                Spacer(Modifier.width(12.dp))
                Text(Units.tempFromF(r.now.tempF), fontSize = 76.sp, lineHeight = 78.sp, fontWeight = FontWeight.Light, color = Ac.Text)
            }
            Text(weatherText(r.now.code) + (r.days.firstOrNull()?.let { "  ·  H ${Units.tempFromF(it.hiF)}  L ${Units.tempFromF(it.loF)}" } ?: ""),
                fontSize = 15.sp, color = Ac.Silver, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                for (h in r.hours.drop(1).take(4)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(h.label, fontSize = 12.sp, color = Ac.SilverDim)
                        WeatherIcon(h.code, h.isDay, Modifier.size(22.dp))
                        Text(Units.tempFromF(h.tempF), fontSize = 15.sp, color = Ac.Text)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ music strip
@Composable
private fun MusicStrip(app: CarApp, modifier: Modifier, openMusic: () -> Unit, launchApp: (String) -> Unit, borderless: Boolean) {
    val np by app.media.now.collectAsState()
    val ctx = LocalContext.current
    val access = remember(np) { app.media.hasAccess }
    val openPlayer = LocalOpenPlayer.current
    val open = { if (openPlayer != null) openPlayer() else openMusic() }
    SoftCard(modifier, borderless) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            ArtImage(np, 72.dp, 14.dp) { open() }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).clickable { open() }) {
                val cur = np
                when {
                    cur != null && cur.title.isNotBlank() -> {
                        Text(cur.title, fontSize = 18.sp, color = Ac.Text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(cur.artist, cur.album).filter { it.isNotBlank() }.joinToString(" · "),
                            fontSize = 14.sp, color = Ac.SilverDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    !access -> {
                        Text("Now playing", fontSize = 18.sp, color = Ac.Text, fontWeight = FontWeight.SemiBold)
                        Text("Tap here to show song info", fontSize = 14.sp, color = Ac.Blue, modifier = Modifier.clickable {
                            ctx.startActivity(Intent(SysSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        })
                    }
                    else -> {
                        Text("Nothing playing", fontSize = 18.sp, color = Ac.Text, fontWeight = FontWeight.SemiBold)
                        Text("Tap to open the player", fontSize = 14.sp, color = Ac.SilverDim)
                    }
                }
            }
            CtlBtn(Icons.Filled.SkipPrevious, 44.dp) { app.media.previous() }
            Spacer(Modifier.width(10.dp))
            PlayBtn(app, np, 54.dp)
            Spacer(Modifier.width(10.dp))
            CtlBtn(Icons.Filled.SkipNext, 44.dp) { app.media.next() }
        }
    }
}

// ------------------------------------------------------------------ borderless helpers and map buttons
/** A normal panel, or just a plain box when the home screen is borderless. */
@Composable
private fun SoftCard(modifier: Modifier, borderless: Boolean, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    if (borderless) Box(modifier, content = content) else Panel(modifier, padding = 0.dp, content = content)
}

/** Fades each edge to transparent over the given fraction of the width/height. */
internal fun Modifier.edgeFade(left: Float, right: Float, top: Float, bottom: Float): Modifier =
    this.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Brush.horizontalGradient(0f to Color.Transparent, left to Color.Black, 1f - right to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            drawRect(Brush.verticalGradient(0f to Color.Transparent, top to Color.Black, 1f - bottom to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        }

/** Full screen, zoom in, zoom out, 3D and search in a white pill on the map's edge. */
@Composable
internal fun MapControls(app: CarApp, expanded: Boolean, modifier: Modifier, onSearch: () -> Unit, onExpand: () -> Unit, onZoom: (Double) -> Unit) {
    app.prefs.version.collectAsState().value
    val threeD = app.prefs.map3d
    val shape = RoundedCornerShape(25.dp)
    Column(
        modifier.width(50.dp).shadow(8.dp, shape, ambientColor = Color(0x33202833), spotColor = Color(0x22202833))
            .clip(shape).background(Ac.Panel.copy(alpha = 0.96f)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CtrlBtn(onExpand) { Icon(if (expanded) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, "Full map", tint = Ac.Silver, modifier = Modifier.size(26.dp)) }
        CtrlLine()
        CtrlBtn({ onZoom(1.0) }) { Icon(Icons.Filled.Add, "Zoom in", tint = Ac.Silver, modifier = Modifier.size(26.dp)) }
        CtrlLine()
        CtrlBtn({ onZoom(-1.0) }) { Icon(Icons.Filled.Remove, "Zoom out", tint = Ac.Silver, modifier = Modifier.size(26.dp)) }
        CtrlLine()
        CtrlBtn({ app.prefs.map3d = !threeD }) {
            Text(if (threeD) "3D" else "2D", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (threeD) Ac.Blue else Ac.SilverDim)
        }
        CtrlLine()
        CtrlBtn(onSearch) { Icon(Icons.Filled.Search, "Search", tint = Ac.Blue, modifier = Modifier.size(26.dp)) }
    }
}

@Composable
private fun CtrlBtn(onClick: () -> Unit, content: @Composable () -> Unit) =
    Box(Modifier.size(width = 50.dp, height = 46.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) { content() }

@Composable
private fun CtrlLine() = Box(Modifier.width(30.dp).height(1.dp).background(Ac.Line.copy(alpha = 0.6f)))
