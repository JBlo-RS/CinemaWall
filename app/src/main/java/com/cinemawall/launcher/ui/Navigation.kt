package com.cinemawall.launcher.ui

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.data.UpdateState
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

    /** Last focused poster on Movies / Series (group to position), so Back returns to it. */
    var movieSpot: Pair<String, Int>? = null
    var seriesSpot: Pair<String, Int>? = null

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

val LocalUpdateBannerFocus = staticCompositionLocalOf<FocusRequester?> { null }

@Composable
fun CinemaWallRoot(nav: Navigator) {
    val app = CinemaWallApp.instance
    val theme = themeByName(app.prefs.theme)
    val base = LocalDensity.current
    val conf = LocalConfiguration.current
    // Lay everything out on a 1280-wide grid (the size the designs were drawn at)
    // and scale it to whatever TV the stick is plugged into.
    val density = Density(base.density * conf.screenWidthDp / 1280f, 1f)
    val update by app.updater.state.collectAsState()
    val r = nav.current
    val showBanner = update.available && !update.dismissed &&
        r !is Route.PlayLive && r !is Route.PlayVod
    val bannerFocus = remember { FocusRequester() }

    CompositionLocalProvider(
        LocalDensity provides density,
        LocalCw provides theme,
        LocalUpdateBannerFocus provides (if (showBanner) bannerFocus else null),
    ) {
        Box(Modifier.fillMaxSize().background(theme.base)) {
            // A launcher never closes on Back; it just steps back to Home.
            BackHandler { nav.back() }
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

            // Nuvio-style in-app GitHub update banner (never interrupts full-screen video playback)
            if (showBanner) {
                val ctx = LocalContext.current
                UpdateTopBanner(
                    state = update,
                    actionFocus = bannerFocus,
                    modifier = Modifier.align(Alignment.TopCenter),
                    onInstall = { app.updater.installReadyApk(ctx) },
                    onRetry = { app.updater.checkForUpdates(manual = true) },
                    onDismiss = { app.updater.dismiss() },
                )
            }
        }
    }
}

@Composable
private fun UpdateTopBanner(
    state: UpdateState,
    actionFocus: FocusRequester,
    modifier: Modifier = Modifier,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val sizeText = if (state.sizeBytes > 0L) Formatter.formatShortFileSize(ctx, state.sizeBytes) else ""
    val title = listOf("v${state.versionName}", sizeText).filter { it.isNotBlank() }.joinToString(" • ")
    val subtitle = when {
        state.error != null -> state.error
        state.downloading -> "Downloading update… ${(state.progress * 100).toInt()}%"
        state.readyFile != null -> "Download complete. Ready to install."
        else -> "Update available on GitHub."
    }

    Row(
        modifier
            .fillMaxWidth()
            .background(Color(0xEB0E1A30))
            .border(1.dp, Color(0x3376B0FF))
            .padding(horizontal = 36.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Cloud download glyph
        Canvas(Modifier.size(26.dp)) {
            val tint = Color(0xFF93C5FD)
            val s = Stroke(width = 2.dp.toPx())
            drawCircle(tint, radius = 6.dp.toPx(), center = Offset(size.width * 0.42f, size.height * 0.44f), style = s)
            drawCircle(tint, radius = 4.5.dp.toPx(), center = Offset(size.width * 0.66f, size.height * 0.50f), style = s)
            drawLine(tint, Offset(size.width * 0.5f, size.height * 0.45f), Offset(size.width * 0.5f, size.height * 0.85f), strokeWidth = 2.dp.toPx())
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Color(0xFFBFD6F8), fontSize = 12.5.sp)
        }

        if (state.readyFile != null) {
            var focused by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .focusRequester(actionFocus)
                    .onFocusChanged { focused = it.isFocused }
                    .tvFocusable(RoundedCornerShape(50), scale = 1.07f, ring = false, onClick = onInstall)
                    .background(if (focused) Color.White else Color(0xFF6BA6FF))
                    .height(38.dp)
                    .padding(horizontal = 22.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Install", color = Color(0xFF071122), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        } else if (state.error != null) {
            Pill("Retry", modifier = Modifier.focusRequester(actionFocus), onClick = onRetry)
        }

        var closeFocused by remember { mutableStateOf(false) }
        Box(
            Modifier
                .then(if (state.readyFile == null && state.error == null) Modifier.focusRequester(actionFocus) else Modifier)
                .size(38.dp)
                .onFocusChanged { closeFocused = it.isFocused }
                .tvFocusable(CircleShape, scale = 1.08f, ring = false, onClick = onDismiss)
                .background(if (closeFocused) Color.White else Color(0x2EFFFFFF)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Close, "Dismiss", tint = if (closeFocused) Color.Black else Color.White, modifier = Modifier.size(18.dp))
        }
    }
}
