package com.dovy.carlauncher.service

import android.content.Context
import android.provider.Settings

/**
 * Sets the head unit's screen brightness for day and night. Needs the "Modify system settings"
 * permission (Settings → Display → Brightness follows day/night → Allow).
 */
object Brightness {
    private var lastApplied = -1

    fun canWrite(ctx: Context) = Settings.System.canWrite(ctx)

    fun apply(ctx: Context, percent: Int) {
        if (!canWrite(ctx)) return
        val v = (percent.coerceIn(5, 100) * 255 / 100)
        if (v == lastApplied) return
        try {
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
            lastApplied = v
        } catch (e: Exception) { }
    }

    /** Current system brightness 0..100, for the quick settings slider. */
    fun current(ctx: Context): Int = try {
        Settings.System.getInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS) * 100 / 255
    } catch (e: Exception) { 70 }

    fun forget() { lastApplied = -1 }
}
