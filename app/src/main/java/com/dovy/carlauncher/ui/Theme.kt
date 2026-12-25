package com.dovy.carlauncher.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Launcher palette. Night = near-black with silver; day = light grey with graphite text.
 * Reading any color inside a composable subscribes it to [day], so the whole UI
 * repaints when the theme flips at sunrise/sunset.
 */
object Ac {
    var day by mutableStateOf(false)
    /** User-chosen accent (Settings → Display). Named Blue because blue is the default. */
    var accentColor by mutableStateOf(Color(0xFF2F8CFF))
    /** True when a wallpaper is showing: screens go transparent and panels turn to glass. */
    var wallpaper by mutableStateOf(false)

    val Blue get() = if (day && accentColor.luminance() > 0.8f) Color(0xFF2B323C) else accentColor
    val BlueDeep get() = lerp(Blue, Color.Black, 0.6f)
    val Red = Color(0xFFE5393B)
    val Amber = Color(0xFFF5A000)
    val Green = Color(0xFF22B573)

    /** Root background of each screen: see-through when a wallpaper is set. */
    val ScreenBg get() = if (wallpaper) Color.Transparent else Black

    /** Screen background (name kept from the original night-only design). */
    val Black get() = if (day) Color(0xFFE6E8EC) else Color(0xFF07090C)
    // day: soft white cards floating on a pale grey gradient, with a faint shadow instead of a hard border
    val Panel get() = (if (day) Color(0xFFFBFBFC) else Color(0xFF0E1217)).copy(alpha = if (wallpaper) 0.82f else 1f)
    val PanelHi get() = if (day) Color(0xFFEEF0F3) else Color(0xFF151A21)
    val Line get() = if (day) Color(0x12202833) else Color(0x26C9CED6)
    /** Primary text / big numbers */
    val Text get() = if (day) Color(0xFF1C2128) else Color.White
    /** Secondary text, icons */
    val Silver get() = if (day) Color(0xFF3A424D) else Color(0xFFC9CED6)
    val SilverDim get() = if (day) Color(0xFF6B7480) else Color(0xFF8A929E)
    val Muted get() = if (day) Color(0xFF9EA5AE) else Color(0xFF5C6470)

    /** Whole-screen background for the home screen. */
    val screenBrush get() = if (day)
        Brush.verticalGradient(listOf(Color(0xFFF3F4F6), Color(0xFFE4E6EA), Color(0xFFD9DCE1)))
    else Brush.verticalGradient(listOf(Color(0xFF0A0D12), Color(0xFF07090C)))
    val BannerA get() = if (day) Color(0xF0E8F1FD) else Color(0xF00B1626)
    val BannerB get() = if (day) Color(0xF0F2F3F5) else Color(0xF007090C)

    val silverBrush get() = if (day)
        Brush.linearGradient(listOf(Color(0xFF2B323C), Color(0xFF6B7480), Color(0xFF1B2028)))
    else Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFF9BA3AE), Color(0xFFE9ECEF)))
    val panelBrush get(): Brush {
        val a = if (wallpaper) 0.80f else 1f
        return if (day) Brush.verticalGradient(listOf(Color(0xFFFFFFFF).copy(alpha = a), Color(0xFFF5F6F8).copy(alpha = a)))
        else Brush.verticalGradient(listOf(Color(0xFF12171D).copy(alpha = a), Color(0xFF0A0D11).copy(alpha = a)))
    }
    val blueGlow get() = Brush.horizontalGradient(listOf(Color.Transparent, Blue, Color.Transparent))

    /** Accent presets offered in Settings. */
    val ACCENTS = listOf(
        "blue" to Color(0xFF2F8CFF), "red" to Color(0xFFE8353B), "white" to Color(0xFFE6E9ED),
        "teal" to Color(0xFF1FC7B6), "amber" to Color(0xFFF5A000), "purple" to Color(0xFF8B5CF6),
    )

    fun accentFor(key: String): Color =
        if (key.startsWith("hue:")) Color.hsv((key.removePrefix("hue:").toFloatOrNull() ?: 210f).coerceIn(0f, 359f), 0.75f, 1f)
        else ACCENTS.firstOrNull { it.first == key }?.second ?: Color(0xFF2F8CFF)

    fun hex(c: Color): String = "#%06X".format(c.toArgb() and 0xFFFFFF)
}

@Composable
fun CarTheme(content: @Composable () -> Unit) {
    val base = MaterialTheme.typography
    MaterialTheme(
        colorScheme = if (Ac.day) lightColorScheme(
            primary = Ac.Blue, onPrimary = Color.White, secondary = Ac.Silver,
            background = Ac.Black, surface = Ac.Panel, onBackground = Ac.Text, onSurface = Ac.Text,
            surfaceVariant = Ac.PanelHi, onSurfaceVariant = Ac.SilverDim, outline = Ac.Line, error = Ac.Red,
        ) else darkColorScheme(
            primary = Ac.Blue, onPrimary = Color.White, secondary = Ac.Silver,
            background = Ac.Black, surface = Ac.Panel, onBackground = Ac.Silver, onSurface = Ac.Silver,
            surfaceVariant = Ac.PanelHi, onSurfaceVariant = Ac.SilverDim, outline = Ac.Line, error = Ac.Red,
        ),
        typography = base.copy(
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp, color = Ac.Silver),
            bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 17.sp, color = Ac.Silver),
            titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 18.sp, color = Ac.Silver),
            labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, letterSpacing = 1.5.sp, color = Ac.SilverDim),
        ),
        content = content,
    )
}
