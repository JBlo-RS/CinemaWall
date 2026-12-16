package com.cinemawall.launcher

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.cinemawall.launcher.service.HomeButtonService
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
        // Not again when the activity is re-created: the instruction was already followed.
        if (savedInstanceState == null) handleRemote(intent)
        setContent { CinemaWallRoot(nav) }
    }

    /** Instructions sent from the phone remote (see RemoteControl). */
    private fun handleRemote(intent: Intent?) {
        intent ?: return
        // Only Cinema Wall itself (the phone remote) may ask for playback. The
        // activity is exported (it is the launcher), so other apps could
        // otherwise make it play any address.
        if (intent.getStringExtra(EXTRA_TOKEN) != INTERNAL_TOKEN) return
        val play = intent.getStringExtra(EXTRA_PLAY_CHANNEL)
        if (!play.isNullOrBlank()) {
            nav.home()
            nav.go(Route.PlayLive(play))
        } else if (!intent.getStringExtra(EXTRA_VOD_URL).isNullOrBlank()) {
            nav.home()
            nav.go(
                Route.PlayVod(
                    key = intent.getStringExtra(EXTRA_VOD_KEY).orEmpty(),
                    title = intent.getStringExtra(EXTRA_VOD_TITLE).orEmpty(),
                    subtitle = intent.getStringExtra(EXTRA_VOD_SUBTITLE).orEmpty(),
                    url = intent.getStringExtra(EXTRA_VOD_URL).orEmpty(),
                    art = intent.getStringExtra(EXTRA_VOD_ART),
                    seriesId = intent.getStringExtra(EXTRA_VOD_SERIES),
                )
            )
        } else if (intent.getBooleanExtra(EXTRA_GO_HOME, false)) {
            nav.home()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home while already in Cinema Wall goes back to the Home screen.
        if (intent.hasCategory(Intent.CATEGORY_HOME) || intent.getBooleanExtra(EXTRA_FROM_HOME_BUTTON, false)) {
            nav.home()
        }
        handleRemote(intent)
    }

    override fun onResume() {
        super.onResume()
        HomeButtonService.inSystemSettings = false
        CinemaWallApp.instance.apps.reload()
        // Catches up if the playlist or guide went stale while the TV was idle.
        CinemaWallApp.instance.iptv.refreshIfStale()
        CinemaWallApp.instance.updater.checkIfDue()
    }

    companion object {
        const val EXTRA_FROM_HOME_BUTTON = "from_home_button"
        const val EXTRA_PLAY_CHANNEL = "play_channel"
        const val EXTRA_GO_HOME = "go_home"
        const val EXTRA_VOD_KEY = "vod_key"
        const val EXTRA_VOD_TITLE = "vod_title"
        const val EXTRA_VOD_SUBTITLE = "vod_subtitle"
        const val EXTRA_VOD_URL = "vod_url"
        const val EXTRA_VOD_ART = "vod_art"
        const val EXTRA_VOD_SERIES = "vod_series"
        const val EXTRA_TOKEN = "cw_token"

        /** Random for each run of the app, so only intents built inside Cinema Wall carry it. */
        val INTERNAL_TOKEN: String = java.util.UUID.randomUUID().toString()
    }
}
