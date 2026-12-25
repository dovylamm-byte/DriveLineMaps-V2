package com.dovy.carlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Umbrella
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Place
import com.dovy.carlauncher.data.Units
import com.dovy.carlauncher.net.weatherText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun WeatherIcon(code: Int, isDay: Boolean, modifier: Modifier = Modifier) {
    val (icon, tint) = when (code) {
        0, 1 -> (if (isDay) Icons.Filled.WbSunny else Icons.Filled.NightsStay) to (if (isDay) Ac.Amber else Ac.Silver)
        2 -> Icons.Filled.WbCloudy to Ac.Silver
        3 -> Icons.Filled.Cloud to Ac.SilverDim
        45, 48 -> Icons.Filled.BlurOn to Ac.SilverDim
        in 51..67, in 80..82 -> Icons.Filled.Umbrella to Ac.Blue
        in 71..77, 85, 86 -> Icons.Filled.AcUnit to Ac.Text
        in 95..99 -> Icons.Filled.FlashOn to Ac.Amber
        else -> Icons.Filled.Cloud to Ac.SilverDim
    }
    Icon(icon, weatherText(code), tint = tint, modifier = modifier)
}

@Composable
fun WeatherScreen(app: CarApp, onBack: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    val report by app.weather.report.collectAsState()
    val error by app.weather.error.collectAsState()
    val loading by app.weather.loading.collectAsState()
    val online by app.connectivity.online.collectAsState()
    app.prefs.version.collectAsState().value
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf<List<Place>>(emptyList()) }

    LaunchedEffect(query) {
        val (lat, lon) = app.location.bestLatLon()
        matches = if (query.length >= 2) withContext(Dispatchers.IO) { app.poi.searchPlaces(query, lat, lon, 8) } else emptyList()
    }

    Row(Modifier.fillMaxSize().background(Ac.ScreenBg).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // ------------------------------------------ current conditions + location picker
        Panel(Modifier.weight(0.45f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.ArrowBack, "Back", tint = Ac.Silver, modifier = Modifier.clip(CircleShape).clickable(onClick = onBack).padding(6.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Weather", color = Ac.Text, fontSize = 20.sp, modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.Refresh, "Refresh", tint = if (loading) Ac.Blue else Ac.Silver,
                        modifier = Modifier.clip(CircleShape).clickable { scope.launch { app.weather.refresh() } }.padding(6.dp))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search a town", color = Ac.Muted) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = Ac.Blue) },
                    shape = RoundedCornerShape(50),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Ac.Blue, unfocusedBorderColor = Ac.Line,
                        focusedTextColor = Ac.Text, unfocusedTextColor = Ac.Text, cursorColor = Ac.Blue),
                )
                if (matches.isNotEmpty()) {
                    LazyColumn(Modifier.weight(1f)) {
                        items(matches) { p ->
                            Text("${p.name} · ${p.addr}", color = Ac.Silver, fontSize = 15.sp,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    app.prefs.weatherPlace = "${p.name}|${p.lat}|${p.lon}"
                                    query = ""; matches = emptyList()
                                    scope.launch { app.weather.fetch(p.lat, p.lon, p.name) }
                                }.padding(vertical = 10.dp, horizontal = 8.dp))
                        }
                    }
                } else {
                    Row(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).clickable {
                        app.prefs.weatherPlace = null
                        scope.launch { app.weather.refresh() }
                    }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.MyLocation, null, tint = if (app.prefs.weatherPlace == null) Ac.Blue else Ac.SilverDim, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Use current location", color = Ac.SilverDim, fontSize = 13.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    val w = report
                    if (w != null) {
                        Text(w.place, color = Ac.SilverDim, fontSize = 15.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            WeatherIcon(w.now.code, w.now.isDay, Modifier.size(64.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(Units.tempFromF(w.now.tempF), color = Ac.Text, fontSize = 72.sp, fontWeight = FontWeight.Thin)
                        }
                        Text(weatherText(w.now.code), color = Ac.Silver, fontSize = 20.sp)
                        Text("Feels ${Units.tempFromF(w.now.feelsF)} · Wind ${Units.windFromMph(w.now.windMph)} · Humidity ${w.now.humidity}%", color = Ac.SilverDim, fontSize = 13.sp)
                    }
                    val err = error
                    val msg = when {
                        !online -> "No internet — weather will update when the unit is online."
                        err != null -> err
                        w == null -> "Loading…"
                        else -> null
                    }
                    if (msg != null) Text(msg, color = Ac.SilverDim, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        // ------------------------------------------ forecast
        Column(Modifier.weight(0.55f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                Column {
                    Label("Next 24 hours")
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(report?.hours ?: emptyList()) { h ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(h.label, color = Ac.SilverDim, fontSize = 12.sp)
                                WeatherIcon(h.code, h.isDay, Modifier.size(26.dp).padding(vertical = 2.dp))
                                Text(Units.tempFromF(h.tempF), color = Ac.Text, fontSize = 16.sp)
                                Text(if (h.pop >= 10) "${h.pop}%" else " ", color = Ac.Blue, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            Panel(Modifier.fillMaxWidth().weight(1f)) {
                Column {
                    Label("7-day forecast")
                    val days = report?.days ?: emptyList()
                    val lo = days.minOfOrNull { it.loF } ?: 0
                    val hi = days.maxOfOrNull { it.hiF } ?: 1
                    LazyColumn {
                        items(days) { d ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(d.label, color = Ac.Text, fontSize = 15.sp, modifier = Modifier.width(64.dp))
                                WeatherIcon(d.code, true, Modifier.size(24.dp))
                                Text(if (d.pop >= 10) "${d.pop}%" else "", color = Ac.Blue, fontSize = 12.sp, modifier = Modifier.width(44.dp).padding(start = 6.dp))
                                Text(Units.tempFromF(d.loF), color = Ac.SilverDim, fontSize = 15.sp, modifier = Modifier.width(40.dp))
                                TempBar(d.loF, d.hiF, lo, hi, Modifier.weight(1f))
                                Text(Units.tempFromF(d.hiF), color = Ac.Text, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp).width(40.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TempBar(lo: Int, hi: Int, min: Int, max: Int, modifier: Modifier) {
    val span = (max - min).coerceAtLeast(1).toFloat()
    Row(modifier.height(6.dp).clip(RoundedCornerShape(3.dp)).background(Ac.PanelHi)) {
        val start = (lo - min) / span
        val width = ((hi - lo) / span).coerceAtLeast(0.04f)
        if (start > 0f) Spacer(Modifier.weight(start))
        Spacer(Modifier.weight(width).fillMaxHeight().clip(RoundedCornerShape(3.dp))
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Ac.Blue, Ac.Silver))))
        val rest = 1f - start - width
        if (rest > 0.001f) Spacer(Modifier.weight(rest))
    }
}

@Suppress("unused")
private fun tempString(t: Int) = String.format(Locale.US, "%d°", t)
