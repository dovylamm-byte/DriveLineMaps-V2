package com.dovy.carlauncher.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader

/** The car marker on the map: a top-down minivan in the colour picked in Settings, nose pointing up. */
object CarIcon {
    val COLORS = listOf(
        "Silver" to "#C9CED6", "White" to "#F4F5F7", "Black" to "#1B1F24", "Gray" to "#6B7280",
        "Red" to "#C62828", "Maroon" to "#6D1F2B", "Blue" to "#1E5AA8", "Green" to "#2E6B3A",
        "Gold" to "#C9A227", "Beige" to "#CDBA96",
    )

    private fun shade(c: Int, f: Float): Int {
        fun ch(v: Int) = (if (f < 1) v * f else v + (255 - v) * (f - 1)).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ch((c shr 16) and 255) shl 16) or (ch((c shr 8) and 255) shl 8) or ch(c and 255)
    }

    fun van(color: Int, scale: Float = 2.5f): Bitmap {
        val W = 52f; val H = 92f
        val bmp = Bitmap.createBitmap((W * scale).toInt(), (H * scale).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val dark = shade(color, 0.62f); val light = shade(color, 1.25f)
        val lum = (0.3 * ((color shr 16) and 255) + 0.59 * ((color shr 8) and 255) + 0.11 * (color and 255)) / 255
        val glass = if (lum < 0.22) 0xFF3A4A5E.toInt() else 0xFF141A22.toInt()   // tinted glass still shows on a black van

        // soft shadow
        p.color = 0x66000000; p.maskFilter = BlurMaskFilter(4f, BlurMaskFilter.Blur.NORMAL)
        c.drawRoundRect(RectF(7f, 8f, 47f, 88f), 13f, 13f, p)
        p.maskFilter = null

        // mirrors
        p.color = dark
        c.drawRoundRect(RectF(3f, 24f, 8f, 30f), 2f, 2f, p)
        c.drawRoundRect(RectF(44f, 24f, 49f, 30f), 2f, 2f, p)

        // body with a little side-to-side shading
        p.shader = LinearGradient(6f, 0f, 46f, 0f, intArrayOf(dark, color, light, color, dark), floatArrayOf(0f, 0.22f, 0.5f, 0.78f, 1f), Shader.TileMode.CLAMP)
        val body = RectF(6f, 4f, 46f, 86f)
        c.drawRoundRect(body, 13f, 13f, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = shade(color, 0.45f)
        c.drawRoundRect(body, 13f, 13f, p)
        p.style = Paint.Style.FILL

        // headlights / taillights
        p.color = 0xFFFFF4C8.toInt()
        c.drawRoundRect(RectF(9f, 6f, 17f, 10f), 2f, 2f, p); c.drawRoundRect(RectF(35f, 6f, 43f, 10f), 2f, 2f, p)
        p.color = 0xFFD32F2F.toInt()
        c.drawRoundRect(RectF(8f, 81f, 15f, 85f), 2f, 2f, p); c.drawRoundRect(RectF(37f, 81f, 44f, 85f), 2f, 2f, p)

        // windshield (short minivan hood, so it sits near the front)
        p.color = glass
        val ws = Path().apply { moveTo(11f, 19f); lineTo(41f, 19f); lineTo(37.5f, 31f); lineTo(14.5f, 31f); close() }
        c.drawPath(ws, p)
        // side windows
        c.drawRoundRect(RectF(9f, 33f, 12f, 70f), 1.5f, 1.5f, p)
        c.drawRoundRect(RectF(40f, 33f, 43f, 70f), 1.5f, 1.5f, p)
        // rear window
        c.drawRoundRect(RectF(14f, 73f, 38f, 80f), 3f, 3f, p)
        // roof
        p.color = shade(color, 1.08f)
        c.drawRoundRect(RectF(13.5f, 32f, 38.5f, 72f), 6f, 6f, p)
        // windshield glint
        p.color = 0x33FFFFFF
        c.drawPath(Path().apply { moveTo(14f, 20.5f); lineTo(22f, 20.5f); lineTo(19f, 29f); lineTo(16f, 29f); close() }, p)
        return bmp
    }
}
