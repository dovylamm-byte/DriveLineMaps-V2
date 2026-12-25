package com.dovy.carlauncher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.data.Units
import com.dovy.carlauncher.net.weatherText
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Parked screensaver: big dim clock, date, weather and any tire warning on pure black.
 * The block drifts slowly to avoid burn-in. Touch anywhere to wake.
 */
@Composable
fun Screensaver(app: CarApp, onWake: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    var step by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { now = LocalDateTime.now(); if (now.second == 0) step++; delay(1000) }
    }
    val w by app.weather.report.collectAsState()
    val low by app.tpms.lowTires.collectAsState()
    val fadeIn by animateFloatAsState(1f, tween(1200), label = "fade")
    // slow drift around the screen centre
    val dx = listOf(0, 90, 160, 60, -80, -150, -40)[step % 7]
    val dy = listOf(0, -40, 30, 70, 40, -30, -70)[step % 7]

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onWake),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.offset(dx.dp, dy.dp).alpha(fadeIn * 0.85f), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(now.format(DateTimeFormatter.ofPattern(Units.clockPattern)), fontSize = 150.sp, lineHeight = 150.sp,
                    fontWeight = FontWeight.Thin, color = Color(0xFFDDE1E6))
                if (!Units.clock24) Text(now.format(DateTimeFormatter.ofPattern("a")), fontSize = 28.sp, color = Color(0xFF7E8794),
                    modifier = Modifier.padding(start = 10.dp, bottom = 26.dp))
            }
            Text(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), fontSize = 24.sp, color = Color(0xFF8A929E))
            Spacer(Modifier.height(18.dp))
            w?.let { r ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WeatherIcon(r.now.code, r.now.isDay, Modifier.size(34.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("${Units.tempFromF(r.now.tempF)}  ${weatherText(r.now.code)} · ${r.place}", fontSize = 22.sp, color = Color(0xFFAEB6C2))
                }
            }
            if (low.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("⚠ Low tire pressure: " + low.joinToString(", ") { it.label }, fontSize = 20.sp, color = Color(0xFFFF6B6D))
            }
            Spacer(Modifier.height(26.dp))
            Wordmark(size = 22)
        }
    }
}
