package com.dovy.carlauncher.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings as SysSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.service.Brightness
import kotlinx.coroutines.delay

/** Pull-down panel: brightness, volume and one-tap toggles. Swipe up or tap outside to close. */
@SuppressLint("MissingPermission")
@Composable
fun QuickSettings(app: CarApp, onClose: () -> Unit, openSettings: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val ctx = LocalContext.current
    val prefsV by app.prefs.version.collectAsState()
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableFloatStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
    var bright by remember { mutableFloatStateOf(Brightness.current(ctx).toFloat()) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2000); refresh++ } } // keep Wi-Fi/BT states fresh

    val wifiOn = remember(refresh) {
        try { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled } catch (e: Exception) { false }
    }
    val bt = remember { (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter }
    val btOn = remember(refresh) { try { bt?.isEnabled == true } catch (e: Exception) { false } }
    var drag by remember { mutableFloatStateOf(0f) }

    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
    ) {
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = 8.dp).width(760.dp)
                .clip(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp, topStart = 18.dp, topEnd = 18.dp))
                .background(Ac.Panel.copy(alpha = 0.97f)).border(1.dp, Ac.Line, RoundedCornerShape(18.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .pointerInput(Unit) {
                    detectVerticalDragGestures(onDragEnd = { if (drag < -60) onClose(); drag = 0f }) { _, d -> drag += d }
                }
                .padding(20.dp),
        ) {
            // sliders
            SliderRow(Icons.Filled.BrightnessMedium, "Brightness", bright, 5f..100f) { v ->
                bright = v
                if (Brightness.canWrite(ctx)) Brightness.apply(ctx, v.toInt())
            }
            if (!Brightness.canWrite(ctx)) Text("Tap to allow brightness control", color = Ac.Blue, fontSize = 13.sp,
                modifier = Modifier.padding(start = 40.dp).clickable {
                    ctx.startActivity(Intent(SysSettings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                })
            SliderRow(Icons.Filled.VolumeUp, "Volume", volume, 0f..maxVol.toFloat()) { v ->
                volume = v
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, v.toInt(), 0)
            }
            Spacer(Modifier.height(14.dp))
            // toggles
            prefsV.let { }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QsTile(Icons.Filled.Wifi, "Wi-Fi", wifiOn, Modifier.weight(1f)) {
                    val i = if (Build.VERSION.SDK_INT >= 29) Intent(SysSettings.Panel.ACTION_WIFI) else Intent(SysSettings.ACTION_WIFI_SETTINGS)
                    ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                QsTile(Icons.Filled.Bluetooth, "Bluetooth", btOn, Modifier.weight(1f)) {
                    @Suppress("DEPRECATION")
                    val ok = try { if (btOn) bt?.disable() == true else bt?.enable() == true } catch (e: Exception) { false }
                    if (!ok) ctx.startActivity(Intent(SysSettings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    refresh++
                }
                QsTile(Icons.Filled.WifiTethering, "Hotspot", false, Modifier.weight(1f)) {
                    val tether = Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings")
                    try { ctx.startActivity(tether.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    catch (e: Exception) { ctx.startActivity(Intent(SysSettings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                QsTile(if (Ac.day) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                    when (app.prefs.themeMode) { "day" -> "Light"; "night" -> "Dark"; else -> "Auto theme" }, true, Modifier.weight(1f)) {
                    app.prefs.themeMode = when (app.prefs.themeMode) { "auto" -> "day"; "day" -> "night"; else -> "auto" }
                }
                QsTile(if (app.prefs.voice) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff, "Directions voice", app.prefs.voice, Modifier.weight(1f)) {
                    app.prefs.voice = !app.prefs.voice
                }
                QsTile(Icons.Filled.Speed, "Speed bubble", app.prefs.carplayBar, Modifier.weight(1f)) {
                    app.prefs.carplayBar = !app.prefs.carplayBar
                }
                QsTile(Icons.Filled.VerticalSplit, "Split view", com.dovy.carlauncher.service.SplitView.active, Modifier.weight(1f)) {
                    onClose()
                    if (!com.dovy.carlauncher.service.SplitView.toggle(ctx))
                        ctx.startActivity(Intent(SysSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                QsTile(Icons.Filled.Settings, "Settings", false, Modifier.weight(1f)) { onClose(); openSettings() }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.align(Alignment.CenterHorizontally).width(60.dp).height(5.dp).clip(RoundedCornerShape(50)).background(Ac.Muted))
        }
    }
}

@Composable
private fun SliderRow(icon: ImageVector, label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, label, tint = Ac.Silver, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Slider(
            value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Ac.Blue, activeTrackColor = Ac.Blue, inactiveTrackColor = Ac.PanelHi),
        )
    }
}

@Composable
private fun QsTile(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(92.dp).clip(RoundedCornerShape(16.dp))
            .background(if (on) Ac.Blue.copy(alpha = 0.18f) else Ac.PanelHi)
            .border(1.dp, if (on) Ac.Blue else Ac.Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, label, tint = if (on) Ac.Blue else Ac.Silver, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(6.dp))
        Text(label, color = Ac.Text, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2, lineHeight = 14.sp,
            fontWeight = FontWeight.Medium)
    }
}
