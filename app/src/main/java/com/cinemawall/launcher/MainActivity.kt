package com.cinemawall.launcher

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.cinemawall.launcher.ui.CinemaWallRoot
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Route

class MainActivity : ComponentActivity() {

    private val nav = Navigator()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = CinemaWallApp.instance.prefs
        if (savedInstanceState == null && prefs.startOnLastChannel && prefs.lastChannel.isNotBlank()) {
            nav.go(Route.PlayLive(prefs.lastChannel))
        }
        setContent { CinemaWallRoot(nav) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home while already in Cinema Wall goes back to the Home screen.
        if (intent.hasCategory(Intent.CATEGORY_HOME) || intent.getBooleanExtra(EXTRA_FROM_HOME_BUTTON, false)) {
            nav.home()
        }
    }

    override fun onResume() {
        super.onResume()
        CinemaWallApp.instance.apps.reload()
    }

    companion object {
        const val EXTRA_FROM_HOME_BUTTON = "from_home_button"
    }
}
