package com.dovy.carlauncher.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.dovy.carlauncher.CarApp
import com.dovy.carlauncher.MainActivity

/** What a steering-wheel button can do. */
enum class WheelAction(val label: String) {
    HOME("Home screen"), CARPLAY("Open CarPlay"), NAVIGATE("Navigate"), MUSIC("Music app"),
    PHONE("Phone"), APPS("All apps"), QUICK("Quick settings"), MUTE("Mute / unmute directions"),
    SPLIT("Split view on / off"),
}

object WheelKeys {
    /** When non-null, the next key press is reported here instead of being acted on (Settings "learn" mode). */
    @Volatile var learner: ((Int) -> Unit)? = null

    /** Returns true if the key was used. Call for both DOWN and UP; acts on UP. */
    fun handle(ctx: Context, e: KeyEvent): Boolean {
        val app = ctx.applicationContext as CarApp
        learner?.let { l ->
            if (e.action == KeyEvent.ACTION_UP && !isSystemKey(e.keyCode)) { learner = null; l(e.keyCode) }
            return !isSystemKey(e.keyCode)
        }
        val action = app.prefs.wheelMap[e.keyCode]?.let { a -> WheelAction.values().firstOrNull { it.name == a } } ?: return false
        if (e.action == KeyEvent.ACTION_UP) perform(ctx, action)
        return true
    }

    private fun isSystemKey(code: Int) = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_HOME

    fun perform(ctx: Context, action: WheelAction) {
        val app = ctx.applicationContext as CarApp
        if (action == WheelAction.SPLIT) {
            if (!SplitView.toggle(ctx)) app.voice.say("Turn on the launcher helper in accessibility settings to use split view", force = true)
            return
        }
        if (action == WheelAction.MUTE) {
            app.prefs.voice = !app.prefs.voice
            app.voice.say(if (app.prefs.voice) "Directions on" else "Directions muted", force = true)
            return
        }
        ctx.startActivity(
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_ACTION, action.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    fun keyName(code: Int): String = KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").replace('_', ' ').lowercase()
        .replaceFirstChar { it.uppercase() }

    fun serviceEnabled(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(ctx, WheelKeyService::class.java).flattenToString()
        return enabled.split(':').any { it.equals(me, ignoreCase = true) }
    }
}

/**
 * Optional accessibility service: lets steering-wheel shortcuts work even while CarPlay or another
 * app is in front. It only looks at key presses that you've mapped; everything else passes through.
 */
class WheelKeyService : AccessibilityService() {
    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onKeyEvent(event: KeyEvent): Boolean = WheelKeys.handle(this, event)
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object {
        /** Running instance (null when the helper is turned off in Accessibility settings). */
        @Volatile var instance: WheelKeyService? = null
    }
}
