package com.dovy.carlauncher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.data.Wallpaper
import com.dovy.carlauncher.service.WheelAction
import com.dovy.carlauncher.service.WheelKeys
import com.dovy.carlauncher.ui.Ac
import com.dovy.carlauncher.ui.PillButton
import com.dovy.carlauncher.ui.QuickSettings
import com.dovy.carlauncher.ui.Screensaver
import kotlinx.coroutines.delay
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.dovy.carlauncher.data.Category
import com.dovy.carlauncher.service.CarService
import com.dovy.carlauncher.ui.CarTheme
import com.dovy.carlauncher.ui.AppsScreen
import com.dovy.carlauncher.ui.HomeScreen
import com.dovy.carlauncher.ui.NavScreen
import com.dovy.carlauncher.ui.Screen
import com.dovy.carlauncher.ui.SettingsScreen
import com.dovy.carlauncher.ui.TpmsScreen
import com.dovy.carlauncher.ui.WeatherScreen
import com.dovy.carlauncher.ui.WelcomeScreen

class MainActivity : ComponentActivity() {
    private val app get() = application as CarApp
    private var screen by mutableStateOf(Screen.HOME)
    private var navCategory by mutableStateOf<Category?>(null)
    private var appsHint by mutableStateOf<String?>(null)
    private var showQs by mutableStateOf(false)
    private var showPlayer by mutableStateOf(false)
    private var lostHome by mutableStateOf(false)
    private var lostHomeDismissed = false

    /** True when Android's Home button points at some other launcher (ATOTO can reset this). */
    private fun isDefaultHome(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val r = packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY) ?: return true
        val pkg = r.activityInfo?.packageName ?: return true
        // "android" means the chooser is showing — no default picked
        return pkg == packageName
    }

    private fun openHomeSettings() {
        for (action in listOf(android.provider.Settings.ACTION_HOME_SETTINGS, "android.settings.MANAGE_DEFAULT_APPS_SETTINGS", android.provider.Settings.ACTION_SETTINGS)) {
            try { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
        }
    }
    private var saverOn by mutableStateOf(false)
    @Volatile private var lastTouch = System.currentTimeMillis()

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startServices()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissions()
        if (!app.prefs.setupDone) screen = Screen.WELCOME
        setContent {
            val prefsV by app.prefs.version.collectAsState()
            // Lay out on a fixed 1024x600 dp canvas and scale it to whatever the screen really is,
            // so the design fills a 10.1" unit edge to edge regardless of the unit's density setting.
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val fit = minOf(constraints.maxWidth / 1024f, constraints.maxHeight / 600f).coerceAtLeast(0.5f)
                val textScale = remember(prefsV) { app.prefs.textScale }
                CompositionLocalProvider(LocalDensity provides Density(fit, textScale)) {
            CarTheme {
                CompositionLocalProvider(com.dovy.carlauncher.ui.LocalOpenPlayer provides { showPlayer = true }) {
                    Root()
                }
            }
                }
            }
        }
        handleAction(intent)
    }

    @Composable
    private fun Root() {
        val prefsV by app.prefs.version.collectAsState()
        val wpVersion = remember(prefsV) { app.prefs.wallpaperVersion }
        val dim = remember(prefsV) { app.prefs.wallpaperDim }
        val wallpaper = remember(wpVersion, Ac.wallpaper) { if (Ac.wallpaper) Wallpaper.load(this)?.asImageBitmap() else null }
        val countdown by app.startup.countdown.collectAsState()
        val starter by app.starter.state.collectAsState()

        Box(
            Modifier.fillMaxSize().background(Ac.Black).pointerInput(Unit) {
                // any touch counts as activity for the screensaver (observed, never consumed)
                awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); lastTouch = System.currentTimeMillis() } }
            },
        ) {
            if (wallpaper != null) {
                Image(wallpaper, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Ac.Black.copy(alpha = dim / 100f)))
            }
            BackHandler(enabled = true) {
                if (showPlayer) { showPlayer = false; return@BackHandler }
                when {
                    showQs -> showQs = false
                    screen == Screen.WELCOME -> {}
                    screen != Screen.HOME -> screen = Screen.HOME
                }
            }
            when (screen) {
                Screen.HOME -> HomeScreen(
                    app, go = { screen = it },
                    openNav = { navCategory = it; screen = Screen.NAV },
                    launchCarPlay = ::launchCarPlay,
                    launchMusic = ::launchMusic,
                    launchPhone = ::launchPhone,
                    launchApp = { launchPkg(it) },
                    onQuickSettings = { showQs = true },
                    onSplit = ::toggleSplit,
                )
                Screen.NAV -> NavScreen(app, navCategory) { screen = Screen.HOME }
                Screen.TPMS -> TpmsScreen(app) { screen = Screen.HOME }
                Screen.WEATHER -> WeatherScreen(app) { screen = Screen.HOME }
                Screen.APPS -> AppsScreen(app, appsHint, { appsHint = null; screen = Screen.HOME }) { launchPkg(it) }
                Screen.SETTINGS -> SettingsScreen(app) { screen = Screen.HOME }
                Screen.WELCOME -> WelcomeScreen(app) { screen = Screen.HOME }
            }

            // "Opening CarPlay in 5…" banner
            val cd = countdown
            if (cd != null && screen == Screen.HOME) {
                Row(
                    Modifier.align(Alignment.TopCenter).padding(top = 14.dp).clip(RoundedCornerShape(50))
                        .background(Ac.Panel).border(1.dp, Ac.Blue, RoundedCornerShape(50)).padding(start = 22.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Opening CarPlay in $cd…", color = Ac.Text, fontSize = 17.sp)
                    Spacer(Modifier.width(14.dp))
                    PillButton("Cancel", primary = false) { app.startup.cancelCountdown() }
                    Spacer(Modifier.width(8.dp))
                    PillButton("Open now") { app.startup.cancelCountdown(); launchCarPlay() }
                }
            }

            AnimatedVisibility(
                visible = showQs,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
            ) {
                QuickSettings(app, onClose = { showQs = false }, openSettings = { screen = Screen.SETTINGS })
            }

            // "Installing your map…" banner for starter maps found on the unit / SD / USB
            starter?.let { st ->
                Column(
                    Modifier.align(Alignment.TopCenter).padding(top = 14.dp).width(460.dp).clip(RoundedCornerShape(18.dp))
                        .background(Ac.Panel).border(1.dp, Ac.Blue, RoundedCornerShape(18.dp)).padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Text(st.message ?: "Installing offline map…", color = Ac.Text, fontSize = 16.sp)
                    if (st.message == null && st.stage.isNotEmpty()) Text(st.stage, color = Ac.SilverDim, fontSize = 13.sp)
                    if (st.message == null) androidx.compose.material3.LinearProgressIndicator(
                        progress = { st.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = Ac.Blue, trackColor = Ac.PanelHi,
                    )
                }
            }

            // Home app was taken over (e.g. after a system screen) — offer a one-tap fix
            if (lostHome && screen == Screen.HOME) {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp).clip(RoundedCornerShape(50))
                        .background(Ac.Panel).border(1.dp, Ac.Amber, RoundedCornerShape(50)).padding(start = 22.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Driveline isn't your home app right now", color = Ac.Text, fontSize = 16.sp)
                    Spacer(Modifier.width(14.dp))
                    PillButton("Not now", primary = false) { lostHome = false; lostHomeDismissed = true }
                    Spacer(Modifier.width(8.dp))
                    PillButton("Make it home") { openHomeSettings() }
                }
            }

            if (showPlayer) com.dovy.carlauncher.ui.NowPlayingScreen(app, onClose = { showPlayer = false }) { launchPkg(it) }

            if (saverOn) Screensaver(app) { saverOn = false; lastTouch = System.currentTimeMillis() }
        }

        // Screensaver: parked + idle on the home screen for the chosen number of minutes
        LaunchedEffect(Unit) {
            while (true) {
                delay(5000)
                val now = System.currentTimeMillis()
                val moving = (app.location.fix.value?.speedMps ?: 0f) > 2.5f
                if (moving) {
                    lastTouch = now
                    if (saverOn) saverOn = false
                } else if (app.prefs.screensaver && !saverOn && !showQs && screen == Screen.HOME &&
                    !app.navigator.state.value.active && now - lastTouch > app.prefs.screensaverMin * 60_000L
                ) {
                    saverOn = true
                }
            }
        }
    }

    /** Steering-wheel buttons (when the launcher is in front, or while learning a button in Settings). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (WheelKeys.handle(this, event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** Actions sent by the wheel-button service or notifications. */
    private fun handleAction(i: Intent?) {
        val a = i?.getStringExtra(EXTRA_ACTION) ?: return
        i.removeExtra(EXTRA_ACTION)
        saverOn = false
        when (a) {
            WheelAction.HOME.name -> { showQs = false; screen = Screen.HOME }
            WheelAction.CARPLAY.name -> launchCarPlay()
            WheelAction.NAVIGATE.name -> { navCategory = null; screen = Screen.NAV }
            WheelAction.MUSIC.name -> launchMusic()
            WheelAction.PHONE.name -> launchPhone()
            WheelAction.APPS.name -> screen = Screen.APPS
            WheelAction.QUICK.name -> { screen = Screen.HOME; showQs = true }
            WheelAction.SPLIT.name -> toggleSplit()
        }
    }

    override fun onResume() {
        super.onResume()
        app.media.start()      // picks up notification access granted while we were away
        app.overlay.carPlayLaunched = false
        app.updateDayNight()
        lastTouch = System.currentTimeMillis()
        app.startup.openCarPlay = ::launchCarPlay
        app.startup.onLauncherShown()
        lostHome = app.prefs.setupDone && !lostHomeDismissed && !isDefaultHome()
    }

    override fun onPause() {
        super.onPause()
        app.startup.openCarPlay = null
        app.startup.cancelCountdown()
        saverOn = false
    }

    /** Pressing Home while the launcher is already showing returns to the main screen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra(EXTRA_ACTION)) { handleAction(intent); return }
        if (intent.action == android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            app.tpms.usb.connect()
            return
        }
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            showPlayer = false
            // keep the turn-by-turn map up if a route is running
            screen = when {
                !app.prefs.setupDone -> Screen.WELCOME
                app.navigator.state.value.active && screen == Screen.NAV -> Screen.NAV
                else -> Screen.HOME
            }
            showQs = false
            saverOn = false
        }
    }

    private fun requestPermissions() {
        val wanted = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 31) wanted += listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
        // storage: find starter maps / photos on the unit, SD and USB
        wanted += com.dovy.carlauncher.data.Storage.readPermission()
        if (Build.VERSION.SDK_INT <= 29) wanted += Manifest.permission.WRITE_EXTERNAL_STORAGE
        val missing = wanted.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) startServices() else permLauncher.launch(missing.toTypedArray())
    }

    private fun startServices() {
        app.startSensors()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            CarService.start(this)
        }
    }

    private fun launchPkg(pkg: String): Boolean {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        return if (i != null) {
            app.prefs.countLaunch(pkg)
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        } else {
            Toast.makeText(this, "App not found: $pkg", Toast.LENGTH_SHORT).show(); false
        }
    }

    private fun launchCarPlay() {
        app.overlay.carPlayLaunched = true
        val pkg = app.prefs.androidAutoPkg
        if (pkg != null && launchPkg(pkg)) return
                // Common CarPlay / phone-link apps on aftermarket units; first one installed wins
        val guesses = listOf("com.zjinnova.zlink", "com.zjinnova.zlink2", "com.syu.carlink", "com.suding.speedplay",
            "com.autokit.carlink", "cn.manstep.phonemirrorBox", "com.ts.carplay", "com.carlinkit.carplay", "com.carbit.carlink")
        for (g in guesses) if (packageManager.getLaunchIntentForPackage(g) != null) { app.prefs.androidAutoPkg = g; launchPkg(g); return }
        appsHint = "Long-press your CarPlay app (ZLink, AutoKit, CarLink…) and choose \"Use for the CarPlay button\"."
        screen = Screen.APPS
    }

    /** Split view on/off. The accessibility helper (Settings → Wheel buttons) is what asks Android to split. */
    private fun toggleSplit() {
        if (!com.dovy.carlauncher.service.SplitView.toggle(this)) {
            Toast.makeText(this, "Split view needs the launcher helper: turn on \"Driveline wheel buttons\" in Accessibility.", Toast.LENGTH_LONG).show()
            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun launchMusic() {
        app.prefs.musicPkg?.let { if (launchPkg(it)) return }
        try {
            startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            appsHint = "Long-press your music app and choose \"Use for the Music button\"."; screen = Screen.APPS
        }
    }

    private fun launchPhone() {
        app.prefs.phonePkg?.let { if (launchPkg(it)) return }
        try { startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { appsHint = "Long-press your phone/Bluetooth app and choose \"Use for the Phone button\"."; screen = Screen.APPS }
    }

    companion object {
        const val EXTRA_ACTION = "carlauncher.action"
    }
}
