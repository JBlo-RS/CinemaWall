package com.cinemawall.launcher.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.MainActivity
import com.cinemawall.launcher.data.CrashGuard

/**
 * Fire TV doesn't let you choose a different home app, so this helper watches
 * for Amazon's home screen opening (or the Home key) and brings Cinema Wall
 * to the front instead. It only looks at which app's window opened; it never
 * reads what is on screen.
 */
class HomeButtonService : AccessibilityService() {

    private var lastLaunch = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) {
            inSystemSettings = false
            return
        }
        if (inSystemSettings) return
        val cls = event.className?.toString().orEmpty()
        if (cls.contains("Setting", ignoreCase = true) ||
            cls.contains("Manage", ignoreCase = true) ||
            cls.contains("Preference", ignoreCase = true) ||
            cls.contains("Dialog", ignoreCase = true)
        ) return
        if (pkg in AMAZON_HOME && enabled()) openCinemaWall()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_HOME && enabled()) {
            if (event.action == KeyEvent.ACTION_UP) {
                inSystemSettings = false
                openCinemaWall()
            }
            return true
        }
        return false
    }

    override fun onInterrupt() {}

    private fun enabled(): Boolean = try {
        // Stand down while Cinema Wall keeps crashing, so Amazon's home (and its
        // settings) stay reachable instead of relaunching a crashing app forever.
        CinemaWallApp.instance.prefs.homeOverride && !CrashGuard.recentlyLooping(this)
    } catch (_: Exception) {
        false
    }

    private fun openCinemaWall() {
        val t = SystemClock.elapsedRealtime()
        if (t - lastLaunch < 800) return
        lastLaunch = t
        launch(this)
    }

    companion object {
        /** True while the user intentionally opened Fire TV / Android Settings from Cinema Wall. */
        @Volatile var inSystemSettings: Boolean = false

        /** Package names Amazon has used for the Fire TV home screen. */
        val AMAZON_HOME = setOf(
            "com.amazon.tv.launcher",
            "com.amazon.firebat",
            "com.amazon.tv.leanbacklauncher",
        )

        fun launch(context: Context) {
            val i = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra(MainActivity.EXTRA_FROM_HOME_BUTTON, true)
            try { context.startActivity(i) } catch (_: Exception) {}
        }
    }
}

/** Opens Cinema Wall when the stick starts up. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val on = try {
            CinemaWallApp.instance.prefs.homeOverride && !CrashGuard.recentlyLooping(context)
        } catch (_: Exception) {
            false
        }
        if (on) HomeButtonService.launch(context)
    }
}
