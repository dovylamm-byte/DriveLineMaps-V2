package com.dovy.carlauncher.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.MainActivity
import com.dovy.carlauncher.service.SplitView

/**
 * The launcher's side of split view: live map plus your home tiles, laid out for half a screen.
 * (Android never puts the home screen itself into split view, so this is its own window.)
 */
class DashboardActivity : ComponentActivity() {
    private val app get() = application as CarApp

    override fun onStart() { super.onStart(); com.dovy.carlauncher.service.SplitView.dashShowing = isInMultiWindowMode }
    override fun onStop() { super.onStop(); com.dovy.carlauncher.service.SplitView.dashShowing = false }
    override fun onMultiWindowModeChanged(inMultiWindow: Boolean) {
        super.onMultiWindowModeChanged(inMultiWindow)
        com.dovy.carlauncher.service.SplitView.dashShowing = inMultiWindow
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val prefsV by app.prefs.version.collectAsState()
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // design for a ~520 dp wide pane and scale to whatever half-screen we get
                val fit = minOf(constraints.maxWidth / 520f, constraints.maxHeight / 600f).coerceAtLeast(0.5f)
                val textScale = remember(prefsV) { app.prefs.textScale }
                CompositionLocalProvider(LocalDensity provides Density(fit, textScale)) {
                    CarTheme { Dashboard() }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun Dashboard() {
        val prefsV by app.prefs.version.collectAsState()
        val nav by app.navigator.state.collectAsState()
        val tiles = remember(prefsV) { app.prefs.homeTiles }
        val threeD = remember(prefsV) { app.prefs.map3d }
        Column(Modifier.fillMaxSize().background(Ac.Black).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Panel(Modifier.fillMaxWidth().weight(1.15f), padding = 0.dp) {
                CarMap(app, Modifier.fillMaxSize(), threeD = threeD, navigating = nav.active, route = nav.route)
            }
            for (row in 0..1) {
                Row(Modifier.fillMaxWidth().weight(0.55f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (k in 0..1) {
                        val t = HomeTile.of(tiles[row * 2 + k])
                        val m = Modifier.weight(t.weight).fillMaxHeight()
                        when (t) {
                            HomeTile.SPEED -> SpeedPanel(app, m)
                            HomeTile.HEADING -> HeadingPanel(app, m)
                            HomeTile.SPEED_HEADING -> SpeedHeadingPanel(app, m)
                            HomeTile.MUSIC -> NowPlayingPanel(app, m, ::openMusic, ::openApp)
                            HomeTile.TIRES -> TpmsMini(app, m) {}
                            HomeTile.ENGINE -> EnginePanel(app, m) {}
                            HomeTile.WEATHER -> WeatherTile(app, m) {}
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Full screen", Modifier.weight(1f), primary = false, icon = Icons.Filled.Fullscreen) { SplitView.exit() }
                PillButton("Home", Modifier.weight(1f), primary = false, icon = Icons.Filled.Home) {
                    SplitView.exit()
                    startActivity(Intent(this@DashboardActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }
    }

    private fun openApp(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun openMusic() { app.prefs.musicPkg?.let { openApp(it) } }
}
