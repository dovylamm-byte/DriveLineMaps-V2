package com.dovy.carlauncher.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.ui.DashboardActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Side-by-side apps using Android's own split screen. The launcher can't be a split pane itself
 * (Android never splits the home screen), so the launcher's side is a separate Dashboard window.
 *
 * Sequence: open the LEFT app full screen → ask Android to split (through the accessibility helper,
 * the same one the wheel buttons use) → open the RIGHT app into the other half.
 */
object SplitView {
    /** True while the Dashboard pane is on screen next to another app (it already shows speed). */
    @Volatile var dashShowing = false
    @Volatile var active = false
        private set

    fun helperReady() = WheelKeyService.instance != null

    /** Turns split view on with the panes chosen in Settings, or off if it's on. Returns false if the helper is off. */
    fun toggle(ctx: Context): Boolean {
        val svc = WheelKeyService.instance ?: return false
        val app = ctx.applicationContext as CarApp
        if (active) {
            active = false
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            return true
        }
        val left = intentFor(ctx, app.prefs.splitLeft) ?: return true
        val right = intentFor(ctx, app.prefs.splitRight) ?: return true
        app.scope.launch {
            ctx.startActivity(left.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            delay(1200) // let it come to the front before docking it
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            delay(900)
            ctx.startActivity(
                right.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
            )
            active = true
        }
        return true
    }

    /** Leaves split view, keeping whichever app is on the left full screen. */
    fun exit() {
        if (!active) return
        active = false
        WheelKeyService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
    }

    fun label(ctx: Context, choice: String): String {
        val app = ctx.applicationContext as CarApp
        return when {
            choice == "dash" -> "Dashboard (map & gauges)"
            choice == "carplay" -> "CarPlay" + (app.prefs.androidAutoPkg?.let { "" } ?: " (not set)")
            choice.startsWith("a:") -> try {
                val pm = ctx.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(choice.removePrefix("a:"), 0)).toString()
            } catch (e: Exception) { choice.removePrefix("a:") }
            else -> choice
        }
    }

    private fun intentFor(ctx: Context, choice: String): Intent? {
        val app = ctx.applicationContext as CarApp
        return when {
            choice == "dash" -> Intent(ctx, DashboardActivity::class.java)
            choice == "carplay" -> app.prefs.androidAutoPkg?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
            choice.startsWith("a:") -> ctx.packageManager.getLaunchIntentForPackage(choice.removePrefix("a:"))
            else -> null
        }
    }
}
