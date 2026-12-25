package com.dovy.carlauncher.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneIphone
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import com.dovy.carlauncher.data.Units
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Wallpaper
import kotlinx.coroutines.launch

private enum class SettingsSection(val title: String, val icon: ImageVector) {
    DISPLAY("Display", Icons.Filled.Palette),
    WORDMARK("Wordmark", Icons.Filled.TextFields),
    HOME("Home screen", Icons.Filled.Dashboard),
    UNITS("Units", Icons.Filled.Straighten),
    STARTUP("Startup", Icons.Filled.PowerSettingsNew),
    MUSIC("Music & voice", Icons.Filled.MusicNote),
    WHEEL("Wheel buttons", Icons.Filled.Gamepad),
    NAVIGATION("Navigation", Icons.Filled.Navigation),
    TRAFFIC("Live traffic", Icons.Filled.Traffic),
    MAPS("Offline maps", Icons.Filled.Map),
    CARPLAY("CarPlay", Icons.Filled.PhoneIphone),
    SPLIT("Split view", Icons.Filled.VerticalSplit),
    ENGINE("Engine data", Icons.Filled.Speed),
    SYSTEM("System", Icons.Filled.Info),
    LOOK("Display", Icons.Filled.Palette),
    ABOUT("About", Icons.Filled.Info),
}

/** The sections the Driveline Maps app shows (no launcher-only settings). */
private val MAPS_APP_SECTIONS = listOf(SettingsSection.NAVIGATION, SettingsSection.LOOK, SettingsSection.MAPS,
    SettingsSection.TRAFFIC, SettingsSection.UNITS, SettingsSection.ABOUT)

@Composable
fun SettingsScreen(app: CarApp, mapsApp: Boolean = false, onBack: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    app.prefs.version.collectAsState().value
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(if (mapsApp) SettingsSection.NAVIGATION else SettingsSection.DISPLAY) }
    var importMsg by remember { mutableStateOf<String?>(null) }
    var importProgress by remember { mutableStateOf<Float?>(null) }

    // must be registered at the top level of the screen
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            importProgress = 0f; importMsg = "Copying…"
            scope.launch {
                importMsg = try {
                    app.pack.importFrom(uri) { p -> importProgress = p.fraction; importMsg = "${p.file}…" }
                } catch (e: Exception) { "Import failed: ${e.message}" }
                importProgress = null
            }
        }
    }

    var browse by remember { mutableStateOf<BrowseRequest?>(null) }
    val importDir: (java.io.File) -> Unit = { dir ->
        importProgress = 0f; importMsg = "Copying…"
        scope.launch {
            importMsg = try {
                app.pack.importFromDir(dir, { p -> importProgress = p.fraction; importMsg = "${p.file}…" })
            } catch (e: Exception) { "Import failed: ${e.message}" }
            importProgress = null
        }
    }
    Box(Modifier.fillMaxSize()) {
    androidx.compose.runtime.CompositionLocalProvider(LocalFileBrowser provides { browse = it }) {
    Row(Modifier.fillMaxSize().background(Ac.ScreenBg).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // ------------------------------------------------ category rail
        Panel(Modifier.width(260.dp).fillMaxHeight(), padding = 10.dp) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(46.dp).clip(CircleShape).background(Ac.PanelHi).border(1.dp, Ac.Line, CircleShape).clickable(onClick = onBack),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.ArrowBack, "Back", tint = Ac.Text) }
                    Spacer(Modifier.width(12.dp))
                    Text("Settings", color = Ac.Text, fontSize = 22.sp, fontWeight = FontWeight.Light)
                }
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (sec in (if (mapsApp) MAPS_APP_SECTIONS else SettingsSection.values().filter { it != SettingsSection.LOOK && it != SettingsSection.ABOUT })) {
                        val sel = sec == section
                        Row(
                            Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (sel) Ac.Blue.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable { section = sec }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.width(3.dp).height(22.dp).clip(RoundedCornerShape(2.dp)).background(if (sel) Ac.Blue else Color.Transparent))
                            Spacer(Modifier.width(10.dp))
                            Icon(sec.icon, null, tint = if (sel) Ac.Blue else Ac.SilverDim, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(sec.title, color = if (sel) Ac.Text else Ac.Silver, fontSize = 16.sp,
                                fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal)
                        }
                    }
                }
            }
        }
        // ------------------------------------------------ selected category
        Panel(Modifier.weight(1f).fillMaxHeight(), padding = 18.dp) {
            Column(Modifier.fillMaxSize()) {
                Text(section.title, color = Ac.Text, fontSize = 24.sp, fontWeight = FontWeight.Light)
                AccentLine(Modifier.width(120.dp).padding(top = 6.dp, bottom = 10.dp))
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    when (section) {
                        SettingsSection.DISPLAY -> DisplaySettings(app)
                        SettingsSection.WORDMARK -> WordmarkSettings(app)
                        SettingsSection.HOME -> HomeSettings(app)
                        SettingsSection.UNITS -> UnitSettings(app)
                        SettingsSection.STARTUP -> StartupSettings(app)
                        SettingsSection.MUSIC -> MusicSettings(app)
                        SettingsSection.WHEEL -> WheelSettings(app)
                        SettingsSection.NAVIGATION -> NavigationSettings(app)
                        SettingsSection.TRAFFIC -> TrafficSettings(app)
                        SettingsSection.MAPS -> OfflineMapsSettings(app, importMsg, importProgress, importDir) { picker.launch(null) }
                        SettingsSection.CARPLAY -> CarPlaySettings(app)
                        SettingsSection.SPLIT -> SplitSettings(app)
                        SettingsSection.ENGINE -> EngineSettings(app)
                        SettingsSection.SYSTEM -> SystemSettings(app)
                        SettingsSection.LOOK -> MapsAppLookSettings(app)
                        SettingsSection.ABOUT -> MapsAppAbout()
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
    }
    browse?.let { req ->
        FileBrowser(req.mode, req.title, onPick = { f -> browse = null; req.onPick(f) }, onCancel = { browse = null })
    }
    }
}

@Composable
internal fun Hint(text: String) = Text(text, color = Ac.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))

@Composable
internal fun SubHead(text: String) = Text(text, color = Ac.Silver, fontSize = 16.sp, modifier = Modifier.padding(top = 14.dp))

@Composable
private fun DisplaySettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    SubHead("Theme")
    val modes = buildList {
        add("auto" to "Sunrise / sunset")
        add("headlights" to "Headlights")
        if (app.light.hasLightSensor) add("sensor" to "Light sensor")
        add("day" to "Light grey")
        add("night" to "Dark")
    }
    Segmented(modes, app.prefs.themeMode) { app.prefs.themeMode = it }
    Hint(when (app.prefs.themeMode) {
        "headlights" -> "Dark whenever your headlights (including automatic headlights) are on. If it doesn't follow your lights, use Teach below."
        "sensor" -> "Dark when the head unit's light sensor sees it getting dark (waits 8 seconds so tunnels and bridges don't flip it)."
        "auto" -> "Light grey at sunrise, dark at sunset, worked out offline from your location."
        else -> "Always this theme."
    })
    LightSignalTest(app)
    SubHead("Text size")
    Segmented(listOf("1.0" to "Normal", "1.15" to "Large", "1.3" to "Extra large"), app.prefs.textScale.toString()) { app.prefs.textScale = it.toFloat() }
    AccentPicker(app)
    WallpaperSettings(app)
    BrightnessSettings(app)
    SubHead("Parked screensaver")
    Toggle("Show a dim clock when parked and idle", app.prefs.screensaver) { app.prefs.screensaver = it }
    if (app.prefs.screensaver) {
        Segmented(listOf("1" to "1 min", "3" to "3 min", "5" to "5 min", "10" to "10 min"), app.prefs.screensaverMin.toString()) {
            app.prefs.screensaverMin = it.toInt()
        }
        Hint("Only on the home screen, only when stopped. Touch to wake.")
    }
}

/** Live readout plus a 3-step "teach" so any head unit's headlight signal can be found. */
@Composable
private fun LightSignalTest(app: CarApp) {
    app.prefs.version.collectAsState().value
    val lights by app.light.headlights.collectAsState()
    val lux by app.light.lux.collectAsState()
    var teaching by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(12.dp)).background(Ac.PanelHi)
            .border(1.dp, Ac.Line, RoundedCornerShape(12.dp)).padding(12.dp),
    ) {
        Row {
            Text("Headlights: ", color = Ac.SilverDim, fontSize = 15.sp)
            Text(if (lights) "ON · night" else "off · day", color = if (lights) Ac.Blue else Ac.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Text(
            if (app.prefs.headlightKey.isEmpty()) "Signal: Android night mode (not taught yet)"
            else "Signal: ${app.prefs.headlightKey.substringAfter('|')} (taught)",
            color = Ac.Muted, fontSize = 13.sp,
        )
        Row(Modifier.padding(top = 2.dp)) {
            Text("Light sensor: ", color = Ac.SilverDim, fontSize = 15.sp)
            Text(if (!app.light.hasLightSensor) "none on this unit" else lux?.let { "${it.toInt()} lux" } ?: "waiting…",
                color = Ac.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Teach headlight signal", primary = app.prefs.headlightKey.isEmpty()) { teaching = true }
            if (app.prefs.headlightKey.isNotEmpty()) PillButton("Forget", primary = false) {
                app.prefs.headlightKey = ""; app.light.watchHeadlights()
            }
        }
        Hint("If Headlights doesn't follow your lights, tap Teach: you'll switch the lights off, on and off, and the app finds the signal your head unit uses.")
    }
    if (teaching) HeadlightTeacher(app) { teaching = false }
}

private fun signalScore(key: String): Int {
    val k = key.lowercase()
    var s = 0
    for (w in listOf("ill", "light", "lamp", "head", "night", "dark", "dim", "lux", "backlight", "dnmode", "daynight")) if (w in k) s += 10
    if ("bright" in k) s += 4
    if (k.startsWith("android|")) s += 6
    return s
}

@Composable
private fun HeadlightTeacher(app: CarApp, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(1) }
    var busy by remember { mutableStateOf(false) }
    var noisy by remember { mutableStateOf(setOf<String>()) }
    var off1 by remember { mutableStateOf(mapOf<String, String>()) }
    var on by remember { mutableStateOf(mapOf<String, String>()) }
    var found by remember { mutableStateOf(listOf<String>()) }

    fun next() {
        busy = true
        scope.launch {
            when (step) {
                1 -> {
                    val a = app.light.snapshot(); kotlinx.coroutines.delay(2500); val b = app.light.snapshot()
                    noisy = (a.keys + b.keys).filter { a[it] != b[it] }.toSet()
                    off1 = b; step = 2
                }
                2 -> { kotlinx.coroutines.delay(1500); on = app.light.snapshot(); step = 3 }
                3 -> {
                    kotlinx.coroutines.delay(1500)
                    val off2 = app.light.snapshot()
                    found = on.keys.filter { k -> k !in noisy && off1[k] != on[k] && off2[k] == off1[k] }
                        .sortedByDescending { signalScore(it) }
                    step = 4
                }
            }
            busy = false
        }
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(560.dp).clip(PanelShape).background(Ac.Panel).border(1.dp, Ac.Line, PanelShape).padding(22.dp)) {
            Text("Teach headlight signal", color = Ac.Text, fontSize = 22.sp)
            Text("Step ${minOf(step, 3)} of 3", color = Ac.Muted, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            when (step) {
                1 -> Text("Turn your headlights OFF (switch out of Auto to Off), then tap Next.", color = Ac.Silver, fontSize = 17.sp)
                2 -> Text("Now turn the headlights fully ON. Wait until the dash lights come on, then tap Next.", color = Ac.Silver, fontSize = 17.sp)
                3 -> Text("Turn them OFF again, then tap Next. (This rules out anything that changed by chance.)", color = Ac.Silver, fontSize = 17.sp)
                else -> {
                    if (found.isEmpty()) {
                        Text("No signal found.", color = Ac.Text, fontSize = 17.sp)
                        Hint("This head unit doesn't share the headlight state with apps. Check that its illumination (ILL) wire is connected, or use Sunrise / sunset or Light sensor instead.")
                    } else {
                        Text("Found ${found.size} setting${if (found.size == 1) "" else "s"} that follow your lights. The first is the most likely; tap one to use it.",
                            color = Ac.Silver, fontSize = 15.sp)
                        Column(Modifier.padding(top = 8.dp).height(220.dp).verticalScroll(rememberScrollState())) {
                            for (k in found.take(8)) {
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Ac.PanelHi).clickable {
                                        app.prefs.headlightKey = k
                                        app.prefs.headlightOnValue = on[k] ?: ""
                                        app.prefs.headlightOffValue = off1[k] ?: ""
                                        app.prefs.themeMode = "headlights"
                                        app.light.watchHeadlights()
                                        onClose()
                                    }.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(k.substringAfter('|'), color = Ac.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                                    Text("off ${off1[k] ?: "–"}  →  on ${on[k] ?: "–"}", color = Ac.SilverDim, fontSize = 13.sp)
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
                PillButton(if (step == 4) "Close" else "Cancel", primary = false, onClick = onClose)
                if (step < 4) {
                    Spacer(Modifier.width(8.dp))
                    PillButton(if (busy) "Reading…" else "Next") { if (!busy) next() }
                }
            }
        }
    }
}

@Composable
private fun AccentPicker(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    SubHead("Accent color")
    val cur = app.prefs.accent
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        for ((key, color) in Ac.ACCENTS) {
            val sel = key == cur
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(color)
                    .border(if (sel) 3.dp else 1.dp, if (sel) Ac.Text else Ac.Line, CircleShape).clickable { app.prefs.accent = key },
            )
        }
        val custom = cur.startsWith("hue:")
        Text("Custom", color = if (custom) Ac.Blue else Ac.Silver, fontSize = 15.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).border(1.dp, if (custom) Ac.Blue else Ac.Line, RoundedCornerShape(50))
                .clickable { if (!custom) app.prefs.accent = "hue:200" }.padding(horizontal = 14.dp, vertical = 10.dp))
    }
    if (cur.startsWith("hue:")) {
        var hue by remember { mutableFloatStateOf(cur.removePrefix("hue:").toFloatOrNull() ?: 200f) }
        Slider(
            value = hue, onValueChange = { hue = it; Ac.accentColor = Ac.accentFor("hue:${it.toInt()}") },
            onValueChangeFinished = { app.prefs.accent = "hue:${hue.toInt()}" },
            valueRange = 0f..359f, modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            colors = SliderDefaults.colors(thumbColor = Ac.Blue, activeTrackColor = Ac.Blue, inactiveTrackColor = Ac.PanelHi),
        )
    }
}

@Composable
private fun WallpaperSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            msg = "Loading…"
            if (Wallpaper.import(ctx, uri)) {
                app.prefs.wallpaperVersion = app.prefs.wallpaperVersion + 1
                app.prefs.wallpaperOn = true
                msg = null
            } else msg = "Couldn't read that picture."
        }
    }
    val browser = LocalFileBrowser.current
    val choose = {
        browser(BrowseRequest(BrowseMode.IMAGE, "Choose a photo") { f ->
            scope.launch {
                msg = "Loading…"
                if (Wallpaper.import(ctx, android.net.Uri.fromFile(f))) {
                    app.prefs.wallpaperVersion = app.prefs.wallpaperVersion + 1
                    app.prefs.wallpaperOn = true
                    msg = null
                } else msg = "Couldn't read that picture."
            }
        })
    }
    SubHead("Background wallpaper")
    Toggle("Show my photo behind the panels", app.prefs.wallpaperOn && Wallpaper.file(ctx).exists()) {
        if (it && !Wallpaper.file(ctx).exists()) choose() else app.prefs.wallpaperOn = it
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton("Choose photo", primary = false, icon = Icons.Filled.Image) { choose() }
        PillButton("Android picker", primary = false) { pick.launch("image/*") }
    }
    Hint("Photos are picked right here. \"Android picker\" uses the system picker instead, which can kick some head units back to the stock home screen.")
    msg?.let { Hint(it) }
    if (app.prefs.wallpaperOn) {
        Text("Darken: ${app.prefs.wallpaperDim}%", color = Ac.Silver, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        var dim by remember { mutableFloatStateOf(app.prefs.wallpaperDim.toFloat()) }
        Slider(
            value = dim, onValueChange = { dim = it }, onValueChangeFinished = { app.prefs.wallpaperDim = dim.toInt() },
            valueRange = 0f..90f, modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(thumbColor = Ac.Blue, activeTrackColor = Ac.Blue, inactiveTrackColor = Ac.PanelHi),
        )
    }
}

@Composable
private fun BrightnessSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    var canWrite by remember { mutableStateOf(com.dovy.carlauncher.service.Brightness.canWrite(ctx)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        canWrite = com.dovy.carlauncher.service.Brightness.canWrite(ctx)
        onPauseOrDispose { }
    }
    SubHead("Brightness")
    Toggle("Brightness follows day / night", app.prefs.brightFollow) {
        app.prefs.brightFollow = it
        com.dovy.carlauncher.service.Brightness.forget()
    }
    if (app.prefs.brightFollow) {
        if (!canWrite) PillButton("Allow brightness control") {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        LevelSlider("Daytime", app.prefs.brightDay) { app.prefs.brightDay = it; com.dovy.carlauncher.service.Brightness.forget() }
        LevelSlider("Night", app.prefs.brightNight) { app.prefs.brightNight = it; com.dovy.carlauncher.service.Brightness.forget() }
    }
}

@Composable
private fun LevelSlider(label: String, value: Int, onSet: (Int) -> Unit) {
    var v by remember { mutableFloatStateOf(value.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label ${v.toInt()}%", color = Ac.Silver, fontSize = 14.sp, modifier = Modifier.width(130.dp))
        Slider(
            value = v, onValueChange = { v = it }, onValueChangeFinished = { onSet(v.toInt()) },
            valueRange = 5f..100f, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Ac.Blue, activeTrackColor = Ac.Blue, inactiveTrackColor = Ac.PanelHi),
        )
    }
}

@Composable
private fun HomeSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    SubHead("Style")
    Segmented(listOf("cluster" to "Car carousel", "tiles" to "Clock and tiles"), app.prefs.homeStyle) { app.prefs.homeStyle = it }
    Hint(if (app.prefs.homeStyle == "cluster")
        "Tap or swipe the car panel for speed, compass and elevation, tires, engine and weather. Hold on tires, engine or weather to open the details. The car name under it is your wordmark (Settings → Display)."
        else "A clock, weather and four tiles you pick below.")
    if (app.prefs.homeStyle == "cluster") {
        Toggle("Borderless (no cards, map fades into the background)", app.prefs.borderless) { app.prefs.borderless = it }
        Hint("Looks best with the Light grey daytime map (Settings → Navigation). Not used while a wallpaper is set.")
    }
    SubHead("Layout")
    Segmented(listOf("left" to "Map left", "right" to "Map right"), if (app.prefs.mapRight) "right" else "left") {
        app.prefs.mapRight = it == "right"
    }
    if (app.prefs.homeStyle == "tiles") {
    SubHead("Home tiles")
    Hint("Four tiles sit under the clock. Tap a slot, then pick what goes in it.")
    val tiles = app.prefs.homeTiles
    var slot by remember { mutableStateOf<Int?>(null) }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.forEachIndexed { i, t ->
            val sel = slot == i
            Column(
                Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (sel) Ac.Blue.copy(alpha = 0.15f) else Ac.PanelHi)
                    .border(1.dp, if (sel) Ac.Blue else Ac.Line, RoundedCornerShape(12.dp))
                    .clickable { slot = if (sel) null else i }.padding(8.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Slot ${i + 1}", color = Ac.Muted, fontSize = 11.sp)
                Text(HomeTile.of(t).label, color = Ac.Text, fontSize = 14.sp, maxLines = 1)
            }
        }
    }
    slot?.let { s ->
        Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (t in HomeTile.values()) {
                Chip(t.label, selected = tiles[s] == t.name) {
                    val l = tiles.toMutableList()
                    val existing = l.indexOf(t.name)
                    if (existing >= 0 && existing != s) l[existing] = l[s] // swap
                    l[s] = t.name
                    app.prefs.homeTiles = l
                    if (t == HomeTile.ENGINE) app.prefs.torqueEnabled = true
                    slot = null
                }
            }
        }
    }
    PillButton("Reset tiles", primary = false, modifier = Modifier.padding(top = 8.dp)) {
        app.prefs.homeTiles = com.dovy.carlauncher.data.Prefs.DEFAULT_TILES
    }
    }
    SubHead("Gestures")
    Toggle("Swipe and double-tap shortcuts", app.prefs.gestures) { app.prefs.gestures = it }
    Hint("On the right side of the home screen: swipe up for All apps, swipe down for Quick settings. Double-tap the clock to open CarPlay.")
    SubHead("Dock")
    Hint("Long-press any dock button on the home screen to drag, reorder or replace buttons.")
    PillButton("Reset dock to default", primary = false, modifier = Modifier.padding(top = 8.dp)) {
        app.prefs.dock = com.dovy.carlauncher.data.Prefs.DEFAULT_DOCK
    }
    SubHead("Button apps")
    Text("CarPlay: ${app.prefs.androidAutoPkg ?: "not set"}\nMusic: ${app.prefs.musicPkg ?: "system default"}\nPhone: ${app.prefs.phonePkg ?: "system dialer"}",
        color = Ac.SilverDim, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
    Hint("Change these by long-pressing an app in All apps.")
}

@Composable
private fun NavigationSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    SubHead("Daytime map")
    Segmented(listOf("classic" to "Classic color", "theme" to "Light grey"), app.prefs.mapColors) { app.prefs.mapColors = it }
    Hint("At night (or whenever the dark theme is on) the map is always dark.")
    Toggle("3D map with buildings", app.prefs.map3d) { app.prefs.map3d = it }
    Toggle("Spoken directions", app.prefs.voice) { app.prefs.voice = it }
    Toggle("Lane arrows and exit signs", app.prefs.laneHints) { app.prefs.laneHints = it }

    SubHead("Your car on the map")
    Segmented(listOf("van" to "Car", "dot" to "Blue dot"), app.prefs.carIcon) { app.prefs.carIcon = it }
    if (app.prefs.carIcon == "van") {
        Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((name, hex) in CarIcon.COLORS) {
                val sel = app.prefs.carColor.equals(hex, true)
                val bmp = remember(hex) { CarIcon.van(android.graphics.Color.parseColor(hex), 1.2f).asImageBitmap() }
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(if (sel) Ac.Blue.copy(alpha = 0.16f) else Ac.PanelHi)
                        .border(if (sel) 2.dp else 1.dp, if (sel) Ac.Blue else Ac.Line, RoundedCornerShape(12.dp))
                        .clickable { app.prefs.carColor = hex }.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    androidx.compose.foundation.Image(bmp, name, Modifier.size(width = 30.dp, height = 52.dp))
                    Text(name, color = if (sel) Ac.Text else Ac.SilverDim, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }

    SubHead("Speed limits")
    Toggle("Show the speed limit", app.prefs.speedLimits) { app.prefs.speedLimits = it }
    if (app.prefs.speedLimits) {
        Text("Turn the speed red when over by", color = Ac.Silver, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        val u = Units.speedLabel
        Segmented(listOf("0" to "0 $u", "3" to "3 $u", "5" to "5 $u", "10" to "10 $u"), app.prefs.speedTolerance.toString()) {
            app.prefs.speedTolerance = it.toInt()
        }
        Toggle("Chime when going over", app.prefs.speedChime) { app.prefs.speedChime = it }
        Toggle("Estimate the limit when the map has none", app.prefs.speedEstimates) { app.prefs.speedEstimates = it }
        Hint("Posted limits come from your offline maps (OpenStreetMap). In the US many side streets and some main roads aren't tagged. With estimates on, those roads show a faded sign with the usual limit for that kind of road (for example 25 on residential streets). Faded signs never turn the speed red or chime. Maps added before this update need \"Update directions\" in Offline maps once.")
        val info by app.navigator.roadInfo.collectAsState()
        if (info.isNotEmpty()) Hint("Right now: $info")
    }
}

@Composable
private fun TrafficSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    var key by remember { mutableStateOf(app.prefs.tomtomKey) }
    Hint("Traffic delays use a free TomTom API key (developer.tomtom.com). Only used when the unit has internet.")
    OutlinedTextField(
        value = key, onValueChange = { key = it; app.prefs.tomtomKey = it }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp), placeholder = { Text("TomTom API key", color = Ac.Muted) },
        visualTransformation = PasswordVisualTransformation(),
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Ac.Blue, unfocusedBorderColor = Ac.Line,
            focusedTextColor = Ac.Text, unfocusedTextColor = Ac.Text),
    )
    Toggle("Traffic colors on the map", app.prefs.trafficOverlay) { app.prefs.trafficOverlay = it }
    val scope = rememberCoroutineScope()
    var testMsg by remember { mutableStateOf<String?>(null) }
    PillButton("Test key", primary = false, modifier = Modifier.padding(top = 10.dp)) {
        if (key.isBlank()) { testMsg = "Enter the key first."; return@PillButton }
        if (!app.connectivity.online.value) { testMsg = "The unit is offline: connect to Wi-Fi or a hotspot first."; return@PillButton }
        testMsg = "Testing…"
        scope.launch {
            val (lat, lon) = app.location.bestLatLon()
            val d = app.navigator.trafficDelay(lat, lon, lat + 0.05, lon + 0.05, key.trim())
            testMsg = if (d != null) "Key works: traffic is live (test route delay ${d / 60} min)." else
                "TomTom didn't accept the key. Check it was copied completely, and that Routing and Traffic are enabled for it in your TomTom dashboard."
        }
    }
    testMsg?.let { Hint(it) }
}

@Composable
private fun CarPlaySettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    Toggle("Show a speed bubble over CarPlay", app.prefs.carplayBar) { app.prefs.carplayBar = it }
    var overlayOk by remember { mutableStateOf(com.dovy.carlauncher.service.OverlayBar.canDraw(ctx)) }
    var usageOk by remember { mutableStateOf(com.dovy.carlauncher.service.OverlayBar.hasUsageAccess(ctx)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        overlayOk = com.dovy.carlauncher.service.OverlayBar.canDraw(ctx)
        usageOk = com.dovy.carlauncher.service.OverlayBar.hasUsageAccess(ctx)
        onPauseOrDispose { }
    }
    if (app.prefs.carplayBar) {
        SubHead("Bubble size")
        Segmented(listOf("s" to "Small", "m" to "Medium", "l" to "Large"), app.prefs.bubbleSize) { app.prefs.bubbleSize = it }
        Toggle("Hide bubble in split view", app.prefs.bubbleHideInSplit) { app.prefs.bubbleHideInSplit = it }
        Hint("The Dashboard pane already shows your speed, so the bubble steps aside while it's on screen.")
        SubHead("Permissions")
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(if (overlayOk) "Overlay allowed ✓" else "Allow display over apps", primary = !overlayOk) {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PillButton(if (usageOk) "Auto show/hide ✓" else "Allow auto show/hide", primary = false) {
                ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        Hint((if (usageOk) "Appears whenever your CarPlay app is in front. " else "Appears after you tap CarPlay and hides when you come back home. ") +
            "Drag it to move it. The ring turns red if a tire is low.")
        PillButton("Reset bubble position", primary = false, modifier = Modifier.padding(top = 8.dp)) {
            app.prefs.barX = -1; app.prefs.barY = -1
        }
    }
    SubHead("CarPlay app")
    Text(app.prefs.androidAutoPkg ?: "Not set", color = Ac.SilverDim, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
    Hint("Set it by long-pressing your CarPlay app in All apps → \"Use for the CarPlay button\".")
}

@Composable
private fun EngineSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    Toggle("Show live engine data on home screen", app.prefs.torqueEnabled) { app.prefs.torqueEnabled = it }
    val tq by app.torque.state.collectAsState()
    Hint(
        when (tq) {
            com.dovy.carlauncher.obd.TorqueState.OFF -> "Off. Needs Torque Pro (paid) and an OBD2 adapter paired in Torque."
            com.dovy.carlauncher.obd.TorqueState.NOT_INSTALLED -> "Torque Pro isn't installed (the free Lite version doesn't share data)."
            com.dovy.carlauncher.obd.TorqueState.CONNECTING -> "Connecting to Torque…"
            com.dovy.carlauncher.obd.TorqueState.NO_CAR -> "Torque is running but not connected to the car's OBD adapter."
            else -> "Live: coolant, battery, MPG, RPM and load."
        },
    )
    Hint("Warns out loud if coolant reaches 230°F or the battery isn't charging with the engine running.")
}

@Composable
private fun SystemSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    val pm = ctx.packageManager
    fun open(i: Intent): Boolean = try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false }

    SubHead("Head unit")
    var picking by remember { mutableStateOf(false) }
    val vendor = app.prefs.vendorSettingsPkg
    val vendorLabel = remember(vendor) {
        vendor.takeIf { it.isNotEmpty() }?.let { try { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() } catch (e: Exception) { null } }
    }
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton(if (vendorLabel != null) "Open $vendorLabel" else "Head unit settings (ATOTO)", icon = Icons.Filled.Tune) {
            val i = vendor.takeIf { it.isNotEmpty() }?.let { pm.getLaunchIntentForPackage(it) }
            if (i == null || !open(i)) picking = true
        }
        if (vendorLabel != null) Text("Change", color = Ac.SilverDim, fontSize = 14.sp, modifier = Modifier.clickable { picking = !picking }.padding(8.dp))
    }
    Hint("The unit maker's own settings (sound, steering-wheel learning, reverse camera, …). Works even if you hide that app from the app drawer.")
    if (picking) {
        // settings-like apps first; everything else below
        val apps = remember {
            val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(q, 0)
                .filter { it.activityInfo.packageName != ctx.packageName }
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                .distinctBy { it.first }
                .sortedWith(compareBy({
                    val s = (it.first + " " + it.second).lowercase()
                    when {
                        "atoto" in s && "setting" in s -> 0
                        it.first == "com.android.settings" -> 3
                        "setting" in s || "carsetting" in s || "vehicle" in s -> 1
                        "atoto" in s -> 2
                        else -> 4
                    }
                }, { it.second.lowercase() }))
        }
        Text("Which app is the head unit's settings?", color = Ac.Silver, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
        Column(Modifier.padding(top = 4.dp).fillMaxWidth().height(260.dp).clip(RoundedCornerShape(12.dp)).background(Ac.PanelHi.copy(alpha = 0.6f))
            .verticalScroll(rememberScrollState())) {
            for ((pkg, label) in apps) {
                Row(
                    Modifier.fillMaxWidth().clickable {
                        app.prefs.vendorSettingsPkg = pkg; picking = false
                        pm.getLaunchIntentForPackage(pkg)?.let { open(it) }
                    }.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Column {
                        Text(label, color = Ac.Text, fontSize = 15.sp)
                        Text(pkg, color = Ac.Muted, fontSize = 11.sp)
                    }
                }
            }
        }
    }

    SubHead("Android")
    PillButton("Android tablet settings", primary = false, icon = Icons.Filled.Android, modifier = Modifier.padding(top = 4.dp)) {
        // the stock Android Settings app itself (some head units redirect the generic "settings" shortcut to their own app)
        open(Intent(Intent.ACTION_MAIN).setClassName("com.android.settings", "com.android.settings.Settings")) ||
            open(Intent(Settings.ACTION_SETTINGS))
    }
    PillButton("Choose default launcher", primary = false, icon = Icons.Filled.Home, modifier = Modifier.padding(top = 10.dp)) {
        open(Intent(Settings.ACTION_HOME_SETTINGS)) || open(Intent(Settings.ACTION_SETTINGS))
    }
    PillButton("Developer options", primary = false, icon = Icons.Filled.Tune, modifier = Modifier.padding(top = 10.dp)) {
        // opens the page directly, for units where tapping Build number 7 times is blocked
        if (!open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) &&
            !open(Intent().setClassName("com.android.settings", "com.android.settings.Settings\$DevelopmentSettingsDashboardActivity")) &&
            !open(Intent().setClassName("com.android.settings", "com.android.settings.DevelopmentSettings"))
        ) android.widget.Toast.makeText(ctx, "This head unit doesn't allow opening Developer options", android.widget.Toast.LENGTH_LONG).show()
    }
    Hint("For split screen with apps that refuse it (like ZLink): turn on the switch at the top, then \"Force activities to be resizable\", and restart the unit.")
    SubHead("About")
    Hint("Driveline · personal build")
    Hint("Map data © OpenStreetMap contributors · Protomaps · OpenMapTiles · Weather by Open-Meteo.com")
}

@Composable
private fun WordmarkSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    var text by remember { mutableStateOf(app.prefs.wordmarkText) }
    // live preview
    Box(
        Modifier.fillMaxWidth().padding(top = 8.dp).height(86.dp).clip(RoundedCornerShape(14.dp))
            .background(Ac.Black).border(1.dp, Ac.Line, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (WordmarkStyle.shown && WordmarkStyle.text.isNotBlank()) Wordmark(size = 34)
        else Text("Hidden", color = Ac.Muted, fontSize = 14.sp)
    }
    OutlinedTextField(
        value = text, onValueChange = { text = it.take(16); app.prefs.wordmarkText = text }, singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp), placeholder = { Text("Your car's name, e.g. its make or model", color = Ac.Muted) },
        shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Ac.Blue, unfocusedBorderColor = Ac.Line,
            focusedTextColor = Ac.Text, unfocusedTextColor = Ac.Text, cursorColor = Ac.Blue),
    )
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (preset in WORDMARK_PRESETS.take(6)) {
            Text(preset, color = Ac.Silver, fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Ac.PanelHi).border(1.dp, Ac.Line, RoundedCornerShape(50))
                    .clickable { text = preset; app.prefs.wordmarkText = preset }.padding(horizontal = 12.dp, vertical = 7.dp))
        }
    }
    Text("Size", color = Ac.Silver, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
    Segmented(listOf("s" to "Small", "m" to "Medium", "l" to "Large"), app.prefs.wordmarkSize) { app.prefs.wordmarkSize = it }
    Text("Weight", color = Ac.Silver, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
    Segmented(listOf("light" to "Light", "regular" to "Regular", "bold" to "Bold"), app.prefs.wordmarkWeight) { app.prefs.wordmarkWeight = it }
    Text("Finish", color = Ac.Silver, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
    Segmented(listOf("silver" to "Brushed silver", "blue" to "Blue", "solid" to "Solid"), app.prefs.wordmarkFinish) { app.prefs.wordmarkFinish = it }
    Toggle("Blue line under the text", app.prefs.wordmarkLine) { app.prefs.wordmarkLine = it }
    Toggle("Show wordmark", app.prefs.wordmarkShown) { app.prefs.wordmarkShown = it }
}

@Composable
private fun SplitSettings(app: CarApp) {
    app.prefs.version.collectAsState().value
    val ctx = LocalContext.current
    var helper by remember { mutableStateOf(com.dovy.carlauncher.service.SplitView.helperReady()) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        helper = com.dovy.carlauncher.service.SplitView.helperReady()
        onPauseOrDispose { }
    }
    var picking by remember { mutableStateOf<String?>(null) } // "left" or "right"
    Hint("Show two things side by side, for example CarPlay next to the dashboard, or two apps. Open it from a dock button, Quick settings, or a wheel button. Drag the divider in the middle to resize.")
    SubHead("Left side")
    PaneRow(com.dovy.carlauncher.service.SplitView.label(ctx, app.prefs.splitLeft)) { picking = "left" }
    SubHead("Right side")
    PaneRow(com.dovy.carlauncher.service.SplitView.label(ctx, app.prefs.splitRight)) { picking = "right" }
    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton("Swap sides", primary = false, icon = Icons.Filled.SwapHoriz) {
            val l = app.prefs.splitLeft; app.prefs.splitLeft = app.prefs.splitRight; app.prefs.splitRight = l
        }
        PillButton("Try it", icon = Icons.Filled.VerticalSplit) {
            if (!com.dovy.carlauncher.service.SplitView.toggle(ctx))
                ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    SubHead("Helper")
    PillButton(if (helper) "Launcher helper on ✓" else "Turn on launcher helper", primary = !helper, modifier = Modifier.padding(top = 6.dp)) {
        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    Hint("Android only lets apps start split screen through an accessibility helper. It's the same \"Driveline wheel buttons\" switch in Accessibility settings.")
    Hint("Some apps refuse to run in split view; Android will say so. The launcher's own side is a separate Dashboard window, because Android never splits the home screen.")

    picking?.let { side ->
        PanePicker(app, onDismiss = { picking = null }) { choice ->
            if (side == "left") app.prefs.splitLeft = choice else app.prefs.splitRight = choice
            picking = null
        }
    }
}

@Composable
private fun PaneRow(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp).height(54.dp).clip(RoundedCornerShape(12.dp)).background(Ac.PanelHi)
            .border(1.dp, Ac.Line, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Ac.Text, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text("Change", color = Ac.Blue, fontSize = 14.sp)
    }
}

@Composable
private fun PanePicker(app: CarApp, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    LaunchedEffect(Unit) { apps = loadLaunchableApps(ctx, 96) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(480.dp).height(500.dp).clip(PanelShape).background(Ac.Panel).border(1.dp, Ac.Line, PanelShape).padding(16.dp)) {
            Text("Choose what goes here", color = Ac.Text, fontSize = 20.sp)
            Column(Modifier.weight(1f).padding(top = 8.dp).verticalScroll(rememberScrollState())) {
                for ((v, label) in listOf("dash" to "Dashboard (map & gauges)", "carplay" to "CarPlay")) {
                    Text(label, color = Ac.Blue, fontSize = 17.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable { onPick(v) }.padding(vertical = 14.dp, horizontal = 8.dp))
                }
                Label("Apps", Modifier.padding(top = 8.dp, bottom = 4.dp))
                for (a in apps) {
                    Row(
                        Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(10.dp)).clickable { onPick("a:${a.pkg}") }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (a.icon != null) androidx.compose.foundation.Image(a.icon, null, Modifier.size(34.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(a.label, color = Ac.Text, fontSize = 16.sp)
                    }
                }
            }
            PillButton("Cancel", primary = false, modifier = Modifier.align(Alignment.End), onClick = onDismiss)
        }
    }
}

@Composable
private fun UnitSettings(app: CarApp) {
    if (com.dovy.carlauncher.BuildConfig.MAPS_APP) {
        app.prefs.version.collectAsState().value
        SubHead("Speed & distance")
        Segmented(listOf("mph" to "mph · miles · feet", "kmh" to "km/h · km · metres"), app.prefs.speedUnit) { app.prefs.speedUnit = it }
        return
    }
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    SubHead("Speed & distance")
    Segmented(listOf("mph" to "mph · miles · feet", "kmh" to "km/h · km · metres"), app.prefs.speedUnit) { app.prefs.speedUnit = it }
    SubHead("Temperature")
    Segmented(listOf("f" to "°F", "c" to "°C"), app.prefs.tempUnit) { app.prefs.tempUnit = it }
    SubHead("Tire pressure")
    Segmented(listOf("psi" to "psi", "bar" to "bar", "kpa" to "kPa"), app.prefs.pressureUnit) { app.prefs.pressureUnit = it }
    SubHead("Clock")
    Segmented(listOf("12" to "12-hour (2:47 PM)", "24" to "24-hour (14:47)"), if (app.prefs.clock24) "24" else "12") { app.prefs.clock24 = it == "24" }
}

@Composable
private fun StartupSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    SubHead("Open CarPlay automatically")
    Toggle("Open CarPlay when the car starts", app.prefs.autoCarPlay) { app.prefs.autoCarPlay = it }
    if (app.prefs.autoCarPlay) {
        Segmented(listOf("3" to "After 3 s", "5" to "After 5 s", "10" to "After 10 s"), app.prefs.autoCarPlayDelay.toString()) {
            app.prefs.autoCarPlayDelay = it.toInt()
        }
        Toggle("Also when my phone connects", app.prefs.autoCarPlayOnBt) { app.prefs.autoCarPlayOnBt = it }
        Hint("A banner counts down with Cancel and Open now buttons. Set your CarPlay app under CarPlay.")
    }
    SubHead("Greeting")
    Toggle("Say good morning with the weather", app.prefs.greeting) { app.prefs.greeting = it }
    if (app.prefs.greeting) {
        var name by remember { mutableStateOf(app.prefs.greetingName) }
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(24); app.prefs.greetingName = name }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp), placeholder = { Text("Your name (optional)", color = Ac.Muted) },
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Ac.Blue, unfocusedBorderColor = Ac.Line,
                focusedTextColor = Ac.Text, unfocusedTextColor = Ac.Text),
        )
        Row(Modifier.padding(top = 6.dp)) {
            PillButton("Hear it", primary = false) {
                val n = app.prefs.greetingName.trim().let { if (it.isEmpty()) "" else ", $it" }
                app.voice.say("Good morning$n. It's 48 degrees and partly cloudy.", force = true)
            }
        }
    }
    SubHead("Music")
    Toggle("Resume music after startup", app.prefs.autoResumeMusic) { app.prefs.autoResumeMusic = it }
}

@Composable
private fun MusicSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    var picking by remember { mutableStateOf(false) }
    SubHead("Music sources")
    Hint("Up to four music apps appear as quick-switch buttons on the Now Playing tile.")
    val sources = app.prefs.musicSources
    for (pkg in sources) {
        val info = rememberAppInfo(pkg)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val icon = info?.second
            if (icon != null) androidx.compose.foundation.Image(icon, null, Modifier.size(32.dp))
            Spacer(Modifier.width(10.dp))
            Text(info?.first ?: pkg, color = Ac.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
            PillButton("Remove", primary = false) { app.prefs.musicSources = sources - pkg }
        }
    }
    if (sources.size < 4) PillButton("Add music app", primary = false, icon = Icons.Filled.MusicNote, modifier = Modifier.padding(top = 8.dp)) { picking = true }
    SubHead("Voice")
    Toggle("Spoken directions", app.prefs.voice) { app.prefs.voice = it }
    Toggle("Turn music down while the voice speaks", app.prefs.duckForVoice) { app.prefs.duckForVoice = it }

    if (picking) {
        var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
        LaunchedEffect(Unit) { apps = loadLaunchableApps(ctx, 96) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { picking = false }) {
            Column(Modifier.width(460.dp).height(480.dp).clip(PanelShape).background(Ac.Panel).border(1.dp, Ac.Line, PanelShape).padding(16.dp)) {
                Text("Add a music app", color = Ac.Text, fontSize = 20.sp)
                Column(Modifier.weight(1f).padding(top = 8.dp).verticalScroll(rememberScrollState())) {
                    for (a in apps.filter { it.pkg !in sources }) {
                        Row(
                            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(10.dp)).clickable {
                                app.prefs.musicSources = sources + a.pkg; picking = false
                            }.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (a.icon != null) androidx.compose.foundation.Image(a.icon, null, Modifier.size(34.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(a.label, color = Ac.Text, fontSize = 16.sp)
                        }
                    }
                }
                PillButton("Cancel", primary = false, modifier = Modifier.align(Alignment.End)) { picking = false }
            }
        }
    }
}

@Composable
private fun WheelSettings(app: CarApp) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    var learning by remember { mutableStateOf(false) }
    var learnedKey by remember { mutableStateOf<Int?>(null) }
    var serviceOn by remember { mutableStateOf(com.dovy.carlauncher.service.WheelKeys.serviceEnabled(ctx)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        serviceOn = com.dovy.carlauncher.service.WheelKeys.serviceEnabled(ctx)
        onPauseOrDispose { com.dovy.carlauncher.service.WheelKeys.learner = null }
    }
    Hint("Map a steering-wheel button to a launcher action. This only works for buttons your head unit passes on to apps; if pressing one here does nothing, the radio keeps that button for itself.")
    val map = app.prefs.wheelMap
    SubHead("Your buttons")
    if (map.isEmpty()) Hint("None yet.")
    for ((code, action) in map) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(com.dovy.carlauncher.service.WheelKeys.keyName(code), color = Ac.Text, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text("→  " + (com.dovy.carlauncher.service.WheelAction.values().firstOrNull { it.name == action }?.label ?: action),
                color = Ac.SilverDim, fontSize = 15.sp, modifier = Modifier.weight(1.2f))
            PillButton("Remove", primary = false) { app.prefs.wheelMap = map - code }
        }
    }
    PillButton("Add a button", icon = Icons.Filled.Gamepad, modifier = Modifier.padding(top = 10.dp)) {
        learnedKey = null; learning = true
        com.dovy.carlauncher.service.WheelKeys.learner = { code -> learnedKey = code }
    }
    SubHead("Work over CarPlay too")
    PillButton(if (serviceOn) "Enabled ✓" else "Enable in Accessibility settings", primary = !serviceOn, modifier = Modifier.padding(top = 6.dp)) {
        ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    Hint("Without this, shortcuts only work while the launcher is on screen. Turn on \"Driveline wheel buttons\" in the list. Split view uses the same switch.")

    if (learning) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { learning = false; com.dovy.carlauncher.service.WheelKeys.learner = null }) {
            Column(Modifier.width(480.dp).clip(PanelShape).background(Ac.Panel).border(1.dp, Ac.Line, PanelShape).padding(20.dp)) {
                val k = learnedKey
                if (k == null) {
                    Text("Press a steering-wheel button now…", color = Ac.Text, fontSize = 20.sp)
                    Hint("Waiting for a button. Volume and power buttons usually can't be used.")
                } else {
                    Text("Button: ${com.dovy.carlauncher.service.WheelKeys.keyName(k)}", color = Ac.Text, fontSize = 20.sp)
                    Hint("What should it do?")
                    for (a in com.dovy.carlauncher.service.WheelAction.values()) {
                        Text(a.label, color = Ac.Text, fontSize = 16.sp,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                                app.prefs.wheelMap = app.prefs.wheelMap + (k to a.name); learning = false
                            }.padding(vertical = 12.dp, horizontal = 8.dp))
                    }
                }
                PillButton("Cancel", primary = false, modifier = Modifier.align(Alignment.End).padding(top = 8.dp)) {
                    learning = false; com.dovy.carlauncher.service.WheelKeys.learner = null
                }
            }
        }
    }
}

@Composable
internal fun Segmented(options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    Row(Modifier.padding(top = 6.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            val sel = value == current
            Text(
                label, fontSize = 14.sp, color = if (sel) Ac.Blue else Ac.Silver,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (sel) Ac.Blue.copy(alpha = 0.15f) else Ac.PanelHi)
                    .border(1.dp, if (sel) Ac.Blue else Ac.Line, RoundedCornerShape(12.dp))
                    .clickable { onPick(value) }.padding(vertical = 12.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}

@Composable
internal fun StatusLine(label: String, ok: Boolean) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "●" else "○", color = if (ok) Ac.Green else Ac.Red, fontSize = 14.sp)
        Spacer(Modifier.width(8.dp))
        Text(label, color = Ac.Silver, fontSize = 14.sp)
    }
}

@Composable
internal fun Toggle(label: String, value: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ac.Silver, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(value, set, colors = SwitchDefaults.colors(checkedTrackColor = Ac.Blue))
    }
}


// ------------------------------------------------------------------ Driveline Maps app only
@Composable
private fun MapsAppLookSettings(app: CarApp) {
    app.prefs.version.collectAsState().value
    SubHead("Day / night")
    val modes = buildList {
        add("auto" to "Sunrise / sunset")
        add("headlights" to "Headlights")
        if (app.light.hasLightSensor) add("sensor" to "Light sensor")
        add("day" to "Always day")
        add("night" to "Always night")
    }
    Segmented(modes, app.prefs.themeMode) { app.prefs.themeMode = it }
    Hint(when (app.prefs.themeMode) {
        "headlights" -> "Dark map whenever your headlights are on. If it doesn't follow your lights (older cars), use Teach below."
        "sensor" -> "Dark when the head unit's light sensor sees it getting dark (waits 8 seconds so tunnels and bridges don't flip it)."
        "auto" -> "Day map at sunrise, dark map at sunset, worked out offline from your location."
        else -> "Always this map."
    })
    LightSignalTest(app)
    SubHead("Daytime map")
    Segmented(listOf("classic" to "Classic color", "theme" to "Light grey"), app.prefs.mapColors) { app.prefs.mapColors = it }
    SubHead("Text size")
    Segmented(listOf("1.0" to "Normal", "1.15" to "Large", "1.3" to "Extra large"), app.prefs.textScale.toString()) { app.prefs.textScale = it.toFloat() }
    AccentPicker(app)
}

@Composable
private fun MapsAppAbout() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(if (Ac.day) com.dovy.carlauncher.R.drawable.company_logo else com.dovy.carlauncher.R.drawable.company_logo_dark),
            "Rockland AutoTek", Modifier.padding(top = 8.dp).size(200.dp),
        )
        Text("Driveline Maps", color = Ac.Text, fontSize = 22.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp))
        Text("Version ${com.dovy.carlauncher.BuildConfig.VERSION_NAME}", color = Ac.SilverDim, fontSize = 13.sp)
        Text("Installed and supported by ${com.dovy.carlauncher.BuildConfig.COMPANY}. Questions? Call us:", color = Ac.Silver,
            fontSize = 16.sp, modifier = Modifier.padding(top = 18.dp))
        Text(com.dovy.carlauncher.BuildConfig.PHONE, color = Ac.Blue, fontSize = 26.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).clickable {
                try {
                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL,
                        android.net.Uri.parse("tel:" + com.dovy.carlauncher.BuildConfig.PHONE.filter { it.isDigit() || it == '+' }))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) { }
            }.padding(horizontal = 12.dp, vertical = 6.dp))
        Text("Map data © OpenStreetMap contributors (ODbL). Map tiles by Protomaps. Map display by MapLibre.",
            color = Ac.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 24.dp))
    }
}
