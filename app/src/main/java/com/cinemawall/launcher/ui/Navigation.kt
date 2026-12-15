package com.cinemawall.launcher.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.ui.screens.AppsScreen
import com.cinemawall.launcher.ui.screens.AskAiScreen
import com.cinemawall.launcher.ui.screens.HomeScreen
import com.cinemawall.launcher.ui.screens.LiveScreen
import com.cinemawall.launcher.ui.screens.LivePlayerScreen
import com.cinemawall.launcher.ui.screens.MovieDetailScreen
import com.cinemawall.launcher.ui.screens.MoviesScreen
import com.cinemawall.launcher.ui.screens.SearchScreen
import com.cinemawall.launcher.ui.screens.SeriesDetailScreen
import com.cinemawall.launcher.ui.screens.SeriesScreen
import com.cinemawall.launcher.ui.screens.SettingsScreen
import com.cinemawall.launcher.ui.screens.VodPlayerScreen

sealed interface Route {
    data object Home : Route
    data object Live : Route
    data object Movies : Route
    data object SeriesList : Route
    data object Ask : Route
    data object Apps : Route
    data object Search : Route
    data object Settings : Route
    data class MovieDetail(val id: String) : Route
    data class SeriesDetail(val id: String) : Route
    data class PlayLive(val channelId: String) : Route
    data class PlayVod(
        val key: String,
        val title: String,
        val subtitle: String,
        val url: String,
        val art: String?,
        val seriesId: String? = null,
    ) : Route
}

class Navigator {
    val stack = mutableStateListOf<Route>(Route.Home)
    val current: Route get() = stack.last()

    fun go(r: Route) {
        stack.add(r)
    }

    fun tab(t: Tab) {
        home()
        when (t) {
            Tab.Home -> Unit
            Tab.Live -> stack.add(Route.Live)
            Tab.Movies -> stack.add(Route.Movies)
            Tab.Series -> stack.add(Route.SeriesList)
            Tab.Ask -> stack.add(Route.Ask)
            Tab.Apps -> stack.add(Route.Apps)
        }
    }

    fun back(): Boolean {
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            return true
        }
        return false
    }

    /** The channel, movie and series groups last picked, kept while the app runs. */
    var guideGroup: String? = null
    var movieGroup: String? = null
    var seriesGroup: String? = null

    /** Last focused row & item on Home (0 = TMDB Movies, 1 = TMDB TV) so Back returns right where you left off. */
    var homeRow: Int = 0
    var homeIndex: Int = 0

    /** Back from full-screen live TV: always land on the TV guide. */
    fun leavePlayer() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (current != Route.Live) stack.add(Route.Live)
    }

    fun home() {
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
    }
}

@Composable
fun CinemaWallRoot(nav: Navigator) {
    val app = CinemaWallApp.instance
    val theme = themeByName(app.prefs.theme)
    val base = LocalDensity.current
    val conf = LocalConfiguration.current
    // Lay everything out on a 1280-wide grid (the size the designs were drawn at)
    // and scale it to whatever TV the stick is plugged into.
    val density = Density(base.density * conf.screenWidthDp / 1280f, 1f)

    CompositionLocalProvider(LocalDensity provides density, LocalCw provides theme) {
        Box(Modifier.fillMaxSize().background(theme.base)) {
            // A launcher never closes on Back; it just steps back to Home.
            BackHandler { nav.back() }
            val r = nav.current
            key(r) {
                when (r) {
                    Route.Home -> HomeScreen(nav)
                    Route.Live -> LiveScreen(nav)
                    Route.Movies -> MoviesScreen(nav)
                    Route.SeriesList -> SeriesScreen(nav)
                    Route.Ask -> AskAiScreen(nav)
                    Route.Apps -> AppsScreen(nav)
                    Route.Search -> SearchScreen(nav)
                    Route.Settings -> SettingsScreen(nav)
                    is Route.MovieDetail -> MovieDetailScreen(nav, r.id)
                    is Route.SeriesDetail -> SeriesDetailScreen(nav, r.id)
                    is Route.PlayLive -> LivePlayerScreen(nav, r.channelId)
                    is Route.PlayVod -> VodPlayerScreen(nav, r)
                }
            }
        }
    }
}
