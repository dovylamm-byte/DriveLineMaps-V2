package com.dovy.carlauncher.service

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.dovy.carlauncher.CarApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Round speed bubble drawn over the CarPlay app (ring turns red when a tire is low).
 * Needs "Display over other apps". With "Usage access" also granted it shows/hides itself
 * automatically whenever CarPlay is in front; without it, it shows after the CarPlay button
 * is pressed and hides when you return to the launcher.
 */
class OverlayBar(private val app: CarApp) {
    private val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: FrameLayout? = null
    private var shownSize: String? = null
    private var tSpeed: TextView? = null
    private var tUnit: TextView? = null
    private var job: Job? = null
    private var lastForeground: String? = null
    private var lastAlert: Boolean? = null

    /** Set by MainActivity: true after the CarPlay button is pressed, false when the launcher is back. */
    @Volatile var carPlayLaunched = false

    fun start() {
        if (job != null) return
        job = app.scope.launch {
            while (isActive) {
                tick()
                delay(500)
            }
        }
    }

    private fun tick() {
        val p = app.prefs
        val want = p.carplayBar && canDraw(app) && carPlayInFront() &&
            !(p.bubbleHideInSplit && SplitView.dashShowing)
        if (!want) { hide(); return }
        if (shownSize != p.bubbleSize) hide() // size changed in Settings: rebuild
        show()
        val fix = app.location.fix.value
        tSpeed?.text = fix?.let { com.dovy.carlauncher.data.Units.speed(it.speedMps).toString() } ?: "--"
        tUnit?.text = com.dovy.carlauncher.data.Units.speedLabel.uppercase()
        val alert = app.tpms.lowTires.value.isNotEmpty()
        if (alert != lastAlert) { view?.background = ring(alert); lastAlert = alert }
    }

    private fun carPlayInFront(): Boolean {
        val cp = app.prefs.androidAutoPkg ?: return carPlayLaunched
        if (!hasUsageAccess(app)) return carPlayLaunched
        val usm = app.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val ev = usm.queryEvents(now - 15_000, now)
        val e = UsageEvents.Event()
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            @Suppress("DEPRECATION")
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) lastForeground = e.packageName
        }
        return lastForeground == cp
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun show() {
        if (view != null) return
        val sizeKey = app.prefs.bubbleSize
        val d = dp(when (sizeKey) { "s" -> 84; "l" -> 140; else -> 110 })

        val bubble = FrameLayout(app).apply {
            background = ring(app.tpms.lowTires.value.isNotEmpty())
            elevation = dp(8).toFloat()
        }
        val column = LinearLayout(app).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val number = TextView(app).apply {
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, d * 0.44f)
            includeFontPadding = false
            gravity = Gravity.CENTER
            isSingleLine = true
            text = "--"
        }
        val unit = TextView(app).apply {
            setTextColor(Color.parseColor("#C9CED6"))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, d * 0.12f)
            letterSpacing = 0.2f
            includeFontPadding = false
            gravity = Gravity.CENTER
            text = "MPH"
        }
        column.addView(number)
        column.addView(unit)
        bubble.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val lp = WindowManager.LayoutParams(
            d, d, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, // minSdk is 26
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = app.prefs.barX.takeIf { it >= 0 } ?: (app.resources.displayMetrics.widthPixels - d - dp(24))
            y = app.prefs.barY.takeIf { it >= 0 } ?: dp(24)
        }
        // drag to move; position is remembered
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        bubble.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY; startX = lp.x; startY = lp.y; true }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (startX + ev.rawX - downX).toInt().coerceAtLeast(0)
                    lp.y = (startY + ev.rawY - downY).toInt().coerceAtLeast(0)
                    try { wm.updateViewLayout(bubble, lp) } catch (e: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(ev.rawX - downX) > 8 || abs(ev.rawY - downY) > 8) { app.prefs.barX = lp.x; app.prefs.barY = lp.y }
                    true
                }
                else -> false
            }
        }
        try {
            wm.addView(bubble, lp)
            view = bubble; tSpeed = number; tUnit = unit; shownSize = sizeKey; lastAlert = null
        } catch (e: Exception) { view = null }
    }

    fun hide() {
        view?.let { v -> try { wm.removeView(v) } catch (e: Exception) { } }
        view = null; tSpeed = null; tUnit = null; shownSize = null
    }

    /** Perfect circle: dark glass fill with a blue ring (red when a tire is low). */
    private fun ring(alert: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor("#E607090C"))
        setStroke(dp(4), if (alert) Color.parseColor("#FF4D4F") else com.dovy.carlauncher.ui.Ac.accentColor.toArgb())
    }

    private fun dp(v: Int) = (v * app.resources.displayMetrics.density).toInt()

    companion object {
        fun canDraw(ctx: Context) = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

        fun hasUsageAccess(ctx: Context): Boolean {
            val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            @Suppress("DEPRECATION")
            val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
            return mode == AppOpsManager.MODE_ALLOWED
        }
    }
}
