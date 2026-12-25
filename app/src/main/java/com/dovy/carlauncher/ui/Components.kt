package com.dovy.carlauncher.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

val PanelShape = RoundedCornerShape(18.dp)

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    border: Color = Ac.Line,
    padding: Dp = 14.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    // day theme: a soft drop shadow lifts the white cards off the background
    val lift = if (Ac.day && !Ac.wallpaper) Modifier.shadow(10.dp, PanelShape, ambientColor = Color(0x33202833), spotColor = Color(0x22202833)) else Modifier
    var m = modifier.then(lift).clip(PanelShape).background(Ac.panelBrush).border(1.dp, border, PanelShape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(m.padding(padding), content = content)
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Ac.SilverDim) =
    Text(text.uppercase(), modifier = modifier, fontSize = 12.sp, letterSpacing = 2.sp, color = color, fontWeight = FontWeight.Medium)

/** Thin blue accent line used under headings. */
@Composable
fun AccentLine(modifier: Modifier = Modifier) =
    Box(modifier.height(2.dp).fillMaxWidth().background(Ac.blueGlow))

/** Quick picks for the wordmark text (plain text, no logos). */
val WORDMARK_PRESETS = listOf("ACURA", "HONDA", "TOYOTA", "LEXUS", "NISSAN", "INFINITI", "MAZDA", "SUBARU", "HYUNDAI", "KIA",
    "FORD", "CHEVROLET", "GMC", "JEEP", "RAM", "DODGE", "BMW", "AUDI", "VOLKSWAGEN", "MERCEDES", "VOLVO", "TESLA")

/** Live wordmark settings, mirrored from Prefs by [CarApp] so every screen updates instantly. */
object WordmarkStyle {
    var text by mutableStateOf("")
    var size by mutableStateOf("m")
    var weight by mutableStateOf("bold")
    var finish by mutableStateOf("silver")
    var line by mutableStateOf(true)
    var shown by mutableStateOf(true)

    fun load(p: com.dovy.carlauncher.data.Prefs) {
        text = p.wordmarkText; size = p.wordmarkSize; weight = p.wordmarkWeight
        finish = p.wordmarkFinish; line = p.wordmarkLine; shown = p.wordmarkShown
    }
}

/**
 * The wordmark: letter-spaced text in brushed silver (or blue / solid), with an optional blue line.
 * [size] is the base size for the spot it sits in; the user's Small/Medium/Large setting scales it,
 * and long text shrinks and tightens so it still fits.
 */
@Composable
fun Wordmark(modifier: Modifier = Modifier, size: Int = 26, @Suppress("UNUSED_PARAMETER") bold: Boolean = false) {
    val w = WordmarkStyle
    if (!w.shown || w.text.isBlank()) return
    val len = w.text.length
    val scale = when (w.size) { "s" -> 0.75f; "l" -> 1.25f; else -> 1f }
    val fit = if (len > 7) 7f / len else 1f
    val fontSize = size * scale * maxOf(fit, 0.45f)
    val spacing = fontSize * when { len <= 6 -> 0.55f; len <= 9 -> 0.35f; else -> 0.15f }
    val brush = when (w.finish) {
        "blue" -> Brush.linearGradient(listOf(Color(0xFF7DB8FF), Ac.Blue, Color(0xFF1F6FD6)))
        "solid" -> androidx.compose.ui.graphics.SolidColor(Ac.Text)
        else -> Ac.silverBrush
    }
    Column(modifier.width(IntrinsicSize.Max), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            w.text, maxLines = 1, softWrap = false,
            style = TextStyle(
                brush = brush, fontSize = fontSize.sp, letterSpacing = spacing.sp,
                fontWeight = when (w.weight) { "light" -> FontWeight.Light; "regular" -> FontWeight.Normal; else -> FontWeight.Medium },
            ),
            // letter spacing also trails the last letter; pull it back so the text stays centered
            modifier = Modifier.padding(start = spacing.dp),
        )
        if (w.line) {
            Spacer(Modifier.height(4.dp))
            AccentLine(Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun DockButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, highlight: Boolean = false, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 6.dp, horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape)
                .background(if (highlight) Ac.Blue.copy(alpha = 0.18f) else Ac.PanelHi)
                .border(1.dp, if (highlight) Ac.Blue else Ac.Line, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, tint = if (highlight) Ac.Blue else Ac.Silver, modifier = Modifier.size(24.dp)) }
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 12.sp, color = Ac.SilverDim, maxLines = 1)
    }
}

@Composable
fun Chip(text: String, icon: ImageVector? = null, selected: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) Ac.Blue.copy(alpha = 0.2f) else Ac.PanelHi,
        border = BorderStroke(1.dp, if (selected) Ac.Blue else Ac.Line),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = if (selected) Ac.Blue else Ac.Silver, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, fontSize = 14.sp, color = Ac.Silver)
        }
    }
}

@Composable
fun PillButton(text: String, modifier: Modifier = Modifier, primary: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier,
        shape = RoundedCornerShape(50),
        color = if (primary) Ac.Blue else Ac.PanelHi,
        border = if (primary) null else BorderStroke(1.dp, Ac.Line),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            if (icon != null) { Icon(icon, null, tint = if (primary) Color.White else Ac.Silver, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, color = if (primary) Color.White else Ac.Silver, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** Rotating compass card with a fixed blue lubber line at the top. */
@Composable
fun CompassDial(heading: Float?, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer()
    // high contrast: a light dial on the dark theme, a dark dial on the light theme
    val face = if (Ac.day) Color(0xFF1B2028) else Color(0xFFF2F4F7)
    val ink = if (Ac.day) Color(0xFFF2F4F7) else Color(0xFF151A21)
    val inkSoft = ink.copy(alpha = 0.55f)
    val north = Color(0xFFE5393B)
    Canvas(modifier) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(face, r, c)
        drawCircle(Ac.Blue.copy(alpha = 0.6f), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.06f))
        rotate(-(heading ?: 0f), c) {
            for (deg in 0 until 360 step 10) {
                val major = deg % 30 == 0
                val a = Math.toRadians(deg.toDouble() - 90)
                val r0 = r * if (major) 0.76f else 0.85f
                val r1 = r * 0.93f
                drawLine(
                    if (deg == 0) north else if (major) ink else inkSoft,
                    Offset(c.x + r0 * cos(a).toFloat(), c.y + r0 * sin(a).toFloat()),
                    Offset(c.x + r1 * cos(a).toFloat(), c.y + r1 * sin(a).toFloat()),
                    strokeWidth = if (major) r * 0.07f else r * 0.035f, cap = StrokeCap.Round,
                )
            }
        }
        // letters stay upright (easier to read at a glance); only their positions turn with the dial
        for ((deg, s) in listOf(0 to "N", 90 to "E", 180 to "S", 270 to "W")) {
            val a = Math.toRadians(deg.toDouble() - (heading ?: 0f) - 90)
            val res = tm.measure(s, TextStyle(fontSize = (r / 4.2f).toSp(), color = if (deg == 0) north else ink, fontWeight = FontWeight.Bold))
            val rr = r * 0.52f
            val p = Offset(c.x + rr * cos(a).toFloat() - res.size.width / 2f, c.y + rr * sin(a).toFloat() - res.size.height / 2f)
            drawText(res, topLeft = p)
        }
        // lubber line: which way the car points
        drawLine(Ac.Blue, Offset(c.x, c.y - r * 1.0f), Offset(c.x, c.y - r * 0.68f), strokeWidth = r * 0.1f, cap = StrokeCap.Round)
    }
}

