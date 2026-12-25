package com.dovy.carlauncher

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dovy.carlauncher.ui.Ac
import com.dovy.carlauncher.ui.CarTheme
import com.dovy.carlauncher.ui.NavScreen
import com.dovy.carlauncher.ui.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Driveline Maps: the launcher's offline map and turn-by-turn navigation as its own app.
 * On the very first start the maps that ship inside the APK are unpacked (about a minute), then the
 * app opens straight on the map. The gear button (top right) opens settings.
 */
class MapsActivity : ComponentActivity() {
    private val app get() = application as CarApp
    private var screen by mutableStateOf("nav")

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        app.startSensors()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val wanted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val missing = wanted.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) app.startSensors() else permLauncher.launch(missing.toTypedArray())

        setContent {
            val prefsV by app.prefs.version.collectAsState()
            // same fixed 1024x600 dp canvas as the launcher, scaled to the real screen
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val fit = minOf(constraints.maxWidth / 1024f, constraints.maxHeight / 600f).coerceAtLeast(0.5f)
                val textScale = remember(prefsV) { app.prefs.textScale }
                CompositionLocalProvider(LocalDensity provides Density(fit, textScale)) {
                    CarTheme { Root() }
                }
            }
        }
    }

    @Composable
    private fun Root() {
        var ready by remember { mutableStateOf(!BundledPacks.needsInstall(this)) }
        var progress by remember { mutableStateOf(0f) }
        var error by remember { mutableStateOf<String?>(null) }
        if (!ready) {
            LaunchedEffect(Unit) {
                error = withContext(Dispatchers.IO) { BundledPacks.install(app) { progress = it } }
                app.pack.refresh()
                ready = true
            }
            SetupScreen(progress)
            return
        }
        Box(Modifier.fillMaxSize().background(Ac.Black)) {
            when (screen) {
                "settings" -> {
                    BackHandler { screen = "nav" }
                    SettingsScreen(app, onBack = { screen = "nav" }, mapsApp = true)
                }
                else -> NavScreen(app, null, onBack = { screen = "settings" }, backIcon = Icons.Filled.Settings)
            }
            error?.let { msg ->
                Text(msg, Modifier.align(Alignment.BottomCenter).padding(16.dp).background(Ac.Panel).padding(12.dp),
                    color = Ac.Red, fontSize = 14.sp)
            }
        }
    }

    @Composable
    private fun SetupScreen(progress: Float) {
        Column(
            Modifier.fillMaxSize().background(Ac.Black).padding(40.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(if (Ac.day) R.drawable.company_logo else R.drawable.company_logo_dark), null, Modifier.size(170.dp))
            Text("Driveline Maps", color = Ac.Text, fontSize = 30.sp, fontWeight = FontWeight.Light, modifier = Modifier.padding(top = 18.dp))
            Text("by ${BuildConfig.COMPANY}", color = Ac.SilverDim, fontSize = 16.sp)
            Text("Setting up your offline maps… ${(progress * 100).toInt()}%", color = Ac.Silver, fontSize = 18.sp,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 36.dp))
            LinearProgressIndicator(progress = { progress }, Modifier.padding(top = 14.dp).width(420.dp).height(6.dp), color = Ac.Blue)
            Text("This happens once, it takes about a minute.", color = Ac.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
