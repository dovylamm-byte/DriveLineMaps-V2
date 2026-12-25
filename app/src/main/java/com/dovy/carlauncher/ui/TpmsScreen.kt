package com.dovy.carlauncher.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.TirePos
import com.dovy.carlauncher.data.Units
import com.dovy.carlauncher.tpms.TireReading
import com.dovy.carlauncher.tpms.TireStatus
import kotlinx.coroutines.delay

@Composable
fun TpmsScreen(app: CarApp, onBack: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val readings by app.tpms.readings.collectAsState()
    val scanState by app.tpms.scanState.collectAsState()
    val usbState by app.tpms.usb.status.collectAsState()
    val usbDevices by app.tpms.usb.devices.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // the head unit's own tire app, if installed, so it can still be opened from here
    val atotoTpms = remember {
        val pm = ctx.packageManager
        pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
            .firstOrNull {
                val l = it.loadLabel(pm).toString().lowercase()
                it.activityInfo.packageName != ctx.packageName && ("tpms" in l || "tire" in l || "tyre" in l)
            }?.activityInfo?.packageName
    }
    val prefsV by app.prefs.version.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(5000) } }
    var assigning by remember { mutableStateOf<TirePos?>(null) }

    Row(Modifier.fillMaxSize().background(Ac.ScreenBg).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // -------------------------------------------- car + four tires
        Panel(Modifier.weight(0.6f).fillMaxHeight()) {
            Row(Modifier.align(Alignment.TopStart), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.ArrowBack, "Back", tint = Ac.Silver, modifier = Modifier.clip(CircleShape).clickable(onClick = onBack).padding(6.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Tire Pressure", color = Ac.Text, fontSize = 20.sp)
                    Text("Bluetooth: $scanState · USB: $usbState", color = Ac.SilverDim, fontSize = 12.sp)
                }
            }
            Wordmark(Modifier.align(Alignment.TopEnd), size = 16)
            Box(Modifier.fillMaxSize().padding(top = 56.dp)) {
                val k = prefsV + readings.hashCode()
                CarTopView(app, Modifier.align(Alignment.Center).size(width = 120.dp, height = 250.dp), k)
                TireCard(app, TirePos.FL, now, Modifier.align(Alignment.TopStart), k) { assigning = TirePos.FL }
                TireCard(app, TirePos.FR, now, Modifier.align(Alignment.TopEnd), k) { assigning = TirePos.FR }
                TireCard(app, TirePos.RL, now, Modifier.align(Alignment.BottomStart), k) { assigning = TirePos.RL }
                TireCard(app, TirePos.RR, now, Modifier.align(Alignment.BottomEnd), k) { assigning = TirePos.RR }
            }
        }
        // -------------------------------------------- thresholds + pairing
        Column(Modifier.weight(0.4f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                Column {
                    Label("Warn below")
                    Stepper(app.prefs.lowPsi, { app.prefs.lowPsi = it.coerceIn(10f, 60f) })
                    Spacer(Modifier.height(8.dp))
                    Label("Warn above")
                    Stepper(app.prefs.highPsi, { app.prefs.highPsi = it.coerceIn(20f, 80f) })
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Sensors read absolute pressure", color = Ac.Silver, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Switch(app.prefs.tpmsAbsolute, { app.prefs.tpmsAbsolute = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = Ac.Blue))
                    }
                    Text("Turn on if every tire shows ~15 psi too high.", color = Ac.Muted, fontSize = 12.sp)
                    if (atotoTpms != null) {
                        Spacer(Modifier.height(8.dp))
                        PillButton("Open the unit's tire app", primary = false) {
                            ctx.packageManager.getLaunchIntentForPackage(atotoTpms)?.let {
                                ctx.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                    }
                }
            }
            Panel(Modifier.fillMaxWidth().weight(1f)) {
                Column {
                    val target = assigning
                    Label(if (target != null) "Choose sensor for ${target.label}" else "Nearby sensors")
                    Text(
                        if (target != null) "Tip: the sensor on that wheel updates when you let a little air out or drive."
                        else "Tap a wheel to assign a sensor to it.",
                        color = Ac.Muted, fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(6.dp))
                    val list = readings.values.sortedByDescending { it.time }
                    if (list.isEmpty()) {
                        Text("No sensors heard yet. Sensors only report while the wheels are rolling or pressure changes.",
                            color = Ac.SilverDim, fontSize = 13.sp)
                        if (usbDevices.isNotEmpty()) Text("USB devices: " + usbDevices.joinToString(" · "), color = Ac.Muted, fontSize = 11.sp)
                    }
                    LazyColumn {
                        items(list, key = { it.id }) { r ->
                            val assignedTo = TirePos.values().firstOrNull { app.prefs.sensorFor(it) == r.id }
                            SensorRow(r, assignedTo, now, enabled = target != null) {
                                if (target != null) { app.prefs.setSensor(target, r.id); assigning = null }
                            }
                        }
                    }
                    if (target != null) {
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("Unassign", primary = false) { app.prefs.setSensor(target, null); assigning = null }
                            PillButton("Cancel", primary = false) { assigning = null }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Stepper(value: Float, set: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Remove, "Less", tint = Ac.Silver,
            modifier = Modifier.size(40.dp).clip(CircleShape).background(Ac.PanelHi).clickable { set(value - Units.pressureStepPsi) }.padding(8.dp))
        Text("${Units.pressure(value, decimals = Units.pressure != "psi")} ${Units.pressureLabel}", color = Ac.Text, fontSize = 22.sp, modifier = Modifier.padding(horizontal = 16.dp))
        Icon(Icons.Filled.Add, "More", tint = Ac.Silver,
            modifier = Modifier.size(40.dp).clip(CircleShape).background(Ac.PanelHi).clickable { set(value + Units.pressureStepPsi) }.padding(8.dp))
    }
}

private fun statusColor(s: TireStatus) = when (s) {
    TireStatus.OK -> Ac.Green; TireStatus.LOW -> Ac.Red; TireStatus.HIGH -> Ac.Amber
    TireStatus.STALE -> Ac.SilverDim; TireStatus.UNASSIGNED -> Ac.Muted
}

private fun ago(t: Long, now: Long): String {
    val s = (now - t) / 1000
    return when { s < 60 -> "just now"; s < 3600 -> "${s / 60} min ago"; else -> "${s / 3600} hr ago" }
}

@Composable
private fun TireCard(app: CarApp, pos: TirePos, now: Long, modifier: Modifier, @Suppress("UNUSED_PARAMETER") key: Int, onClick: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val st = app.tpms.status(pos)
    val r = app.tpms.readingFor(pos)
    val c = statusColor(st)
    Column(
        modifier.width(170.dp).clip(RoundedCornerShape(16.dp)).background(Ac.PanelHi)
            .border(if (st == TireStatus.LOW) 2.dp else 1.dp, if (st == TireStatus.LOW || st == TireStatus.HIGH) c else Ac.Line, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(12.dp),
    ) {
        Label(pos.label)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(r?.psi?.let { Units.pressure(it) } ?: "--", color = if (st == TireStatus.OK) Ac.Text else c,
                fontSize = 34.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.width(4.dp))
            Text(Units.pressureLabel, color = Ac.SilverDim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
        }
        Text(
            when (st) {
                TireStatus.UNASSIGNED -> "Tap to assign sensor"
                TireStatus.STALE -> if (r == null) "Waiting for sensor" else "Last seen ${ago(r.time, now)}"
                else -> listOfNotNull(
                    r?.tempC?.let { Units.tempFromC(it) },
                    r?.batteryPct?.let { "batt $it%" },
                    r?.let { ago(it.time, now) },
                ).joinToString(" · ")
            },
            color = if (st == TireStatus.LOW) Ac.Red else Ac.SilverDim, fontSize = 12.sp,
        )
    }
}

@Composable
private fun CarTopView(app: CarApp, modifier: Modifier, @Suppress("UNUSED_PARAMETER") key: Int) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val colors = TirePos.values().associateWith { statusColor(app.tpms.status(it)) }
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val bodyL = w * 0.14f; val bodyW = w * 0.72f
        // wheels
        val tw = w * 0.16f; val th = h * 0.17f
        fun wheel(x: Float, y: Float, col: Color) =
            drawRoundRect(col, Offset(x, y), Size(tw, th), CornerRadius(8f, 8f))
        wheel(0f, h * 0.15f, colors.getValue(TirePos.FL))
        wheel(w - tw, h * 0.15f, colors.getValue(TirePos.FR))
        wheel(0f, h * 0.68f, colors.getValue(TirePos.RL))
        wheel(w - tw, h * 0.68f, colors.getValue(TirePos.RR))
        // body
        drawRoundRect(Ac.Panel, Offset(bodyL, 0f), Size(bodyW, h), CornerRadius(w * 0.22f, w * 0.22f))
        drawRoundRect(Ac.Silver.copy(alpha = 0.55f), Offset(bodyL, 0f), Size(bodyW, h), CornerRadius(w * 0.22f, w * 0.22f), style = Stroke(3f))
        // windshield, roof, rear glass
        drawRoundRect(Ac.Blue.copy(alpha = 0.25f), Offset(bodyL + bodyW * 0.12f, h * 0.24f), Size(bodyW * 0.76f, h * 0.13f), CornerRadius(10f, 10f))
        drawRoundRect(Ac.PanelHi, Offset(bodyL + bodyW * 0.12f, h * 0.39f), Size(bodyW * 0.76f, h * 0.32f), CornerRadius(10f, 10f))
        drawRoundRect(Ac.Blue.copy(alpha = 0.18f), Offset(bodyL + bodyW * 0.14f, h * 0.73f), Size(bodyW * 0.72f, h * 0.1f), CornerRadius(10f, 10f))
    }
}

@Composable
private fun SensorRow(r: TireReading, assignedTo: TirePos?, now: Long, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${Units.pressure(r.psi)} ${Units.pressureLabel}" + (r.tempC?.let { " · ${Units.tempFromC(it)}" } ?: ""), color = Ac.Text, fontSize = 15.sp)
            Text("${r.id} · type ${r.type} · ${r.rssi} dBm · ${ago(r.time, now)}", color = Ac.Muted, fontSize = 11.sp)
        }
        Text(assignedTo?.short ?: "", color = Ac.Blue, fontWeight = FontWeight.Bold)
    }
}
