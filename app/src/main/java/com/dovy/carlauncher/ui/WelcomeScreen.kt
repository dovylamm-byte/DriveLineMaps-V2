package com.dovy.carlauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dovy.carlauncher.CarApp

/** First launch: name the car (wordmark) and confirm units. Everything can be changed later in Settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WelcomeScreen(app: CarApp, onDone: () -> Unit) {
    app.prefs.version.collectAsState().value // redraw immediately when any setting changes
    app.prefs.version.collectAsState().value
    var name by remember { mutableStateOf(app.prefs.wordmarkText) }
    Row(Modifier.fillMaxSize().background(Ac.ScreenBg).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel(Modifier.weight(1f).fillMaxSize(), padding = 24.dp) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Welcome", color = Ac.Text, fontSize = 40.sp, fontWeight = FontWeight.Thin)
                AccentLine(Modifier.width(160.dp).padding(vertical = 10.dp))
                Text("Let's make this screen yours. You can change any of this later in Settings.",
                    color = Ac.SilverDim, fontSize = 16.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(30.dp))
                Box(
                    Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(16.dp)).background(Ac.Black)
                        .border(1.dp, Ac.Line, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (name.isNotBlank()) Wordmark(size = 38, bold = true)
                    else Text("Your car's name shows here", color = Ac.Muted, fontSize = 16.sp)
                }
            }
        }
        Panel(Modifier.weight(1f).fillMaxSize(), padding = 20.dp) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Label("Your car")
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(16); app.prefs.wordmarkText = name },
                    singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    placeholder = { Text("Make or model, e.g. ACURA", color = Ac.Muted) },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Ac.Blue, unfocusedBorderColor = Ac.Line,
                        focusedTextColor = Ac.Text, unfocusedTextColor = Ac.Text, cursorColor = Ac.Blue),
                )
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in WORDMARK_PRESETS) {
                        Text(p, color = if (p == name) Ac.Blue else Ac.Silver, fontSize = 13.sp,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (p == name) Ac.Blue.copy(alpha = 0.15f) else Ac.PanelHi)
                                .border(1.dp, if (p == name) Ac.Blue else Ac.Line, RoundedCornerShape(50))
                                .clickable { name = p; app.prefs.wordmarkText = p }.padding(horizontal = 12.dp, vertical = 7.dp))
                    }
                }
                Spacer(Modifier.height(18.dp))
                Label("Units")
                WelcomeChoice(listOf("mph" to "mph · miles", "kmh" to "km/h · km"), app.prefs.speedUnit) { app.prefs.speedUnit = it }
                WelcomeChoice(listOf("f" to "°F", "c" to "°C"), app.prefs.tempUnit) { app.prefs.tempUnit = it }
                WelcomeChoice(listOf("psi" to "psi", "bar" to "bar", "kpa" to "kPa"), app.prefs.pressureUnit) { app.prefs.pressureUnit = it }
                Spacer(Modifier.height(18.dp))
                Label("Next steps")
                Text("• Import an offline map pack for your region (Settings → Offline maps)\n" +
                    "• Long-press your CarPlay app in All apps → \"Use for the CarPlay button\"\n" +
                    "• Pair tire sensors on the Tires screen", color = Ac.SilverDim, fontSize = 14.sp, lineHeight = 21.sp,
                    modifier = Modifier.padding(top = 6.dp))
                Spacer(Modifier.height(18.dp))
                PillButton("Let's go", Modifier.align(Alignment.End)) {
                    app.prefs.setupDone = true
                    onDone()
                }
            }
        }
    }
}

@Composable
private fun WelcomeChoice(options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((v, label) in options) {
            val sel = v == current
            Text(label, color = if (sel) Ac.Blue else Ac.Silver, fontSize = 15.sp, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .background(if (sel) Ac.Blue.copy(alpha = 0.15f) else Ac.PanelHi)
                    .border(1.dp, if (sel) Ac.Blue else Ac.Line, RoundedCornerShape(12.dp))
                    .clickable { onPick(v) }.padding(vertical = 12.dp))
        }
    }
}
