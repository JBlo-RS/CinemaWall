@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinemawall.launcher.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.ui.NoAutoScroll
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.lazy.LazyListState
import com.cinemawall.launcher.data.AppEntry
import com.cinemawall.launcher.data.Channel
import com.cinemawall.launcher.data.ChannelFilter
import com.cinemawall.launcher.data.DisplayNames
import com.cinemawall.launcher.data.IptvState
import com.cinemawall.launcher.data.NetflixTop10Parser
import com.cinemawall.launcher.data.Series
import com.cinemawall.launcher.data.Vod
import com.cinemawall.launcher.ui.AppShell
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.DarkBackdropFallback
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.GlassMetaPill
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.LocalUpdateBannerFocus
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.RankedPosterCard
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.SectionTitle
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.WideCard
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.ui.rememberRowFocus
import com.cinemawall.launcher.ui.rowFocusGroup
import com.cinemawall.launcher.ui.rowFocusItem

/** Apps put in the dock the first time, if installed (in this order). Shared with AppsScreen. */
private val defaultDock = listOf(
    "com.netflix.ninja", "com.amazon.firetv.youtube", "com.google.android.youtube.tv", "com.amazon.avod",
    "com.disney.disneyplus", "com.plexapp.android", "uk.co.bbc.iplayer", "com.spotify.tv.android", "org.xbmc.kodi",
)

fun dockApps(all: List<AppEntry>, pinned: List<String>?, hidden: Set<String>): List<AppEntry> {
    val visible = all.filter { it.packageName !in hidden }
    return if (pinned != null) {
        pinned.mapNotNull { p -> visible.firstOrNull { it.packageName == p } }
    } else {
        val known = defaultDock.mapNotNull { p -> visible.firstOrNull { it.packageName == p } }
        (known + visible.filter { it !in known }).take(9)
    }
}

/** Shared with SettingsScreen for the Live TV row preference. */
fun homeRowChannels(iptv: IptvState, choice: String, favs: List<Channel>): Pair<String, List<Channel>> {
    fun group(g: String) = iptv.channels.filter { it.group == g }
    return when {
        choice == FAVOURITES_ROW && favs.isNotEmpty() -> "Live TV · Favourites" to favs
        choice.isNotEmpty() && choice != FAVOURITES_ROW && iptv.channels.any { it.group == choice } ->
            "Live TV · ${DisplayNames.cleanGroup(choice)}" to group(choice)
        favs.isNotEmpty() -> "Live TV · Favourites" to favs
        else -> {
            val sports = iptv.channelGroups
                .filter { ChannelFilter.plain(it).contains("SPORT") }
                .maxByOrNull { g ->
                    val p = ChannelFilter.plain(g)
                    (if (Regex("HEVC|H\\.?265").containsMatchIn(p)) 2 else 0) + (if (Regex("\\bUK\\b").containsMatchIn(p)) 1 else 0)
                }
            if (sports != null) "Live TV · ${DisplayNames.cleanGroup(sports)}" to group(sports) else "Live TV · On now" to iptv.channels.take(15)
        }
    }
}

const val FAVOURITES_ROW = "*fav"

private sealed interface HeroTarget {
    data class TopFilm(val vod: Vod, val entry: NetflixTop10Parser.Entry) : HeroTarget
    data class TopShow(val series: Series, val entry: NetflixTop10Parser.Entry) : HeroTarget
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val matched by app.top10.matched.collectAsState()

    LaunchedEffect(Unit) { app.top10.refreshIfStale() }

    val topMovies = matched.movies
    val topSeries = matched.series
    val isTmdb = matched.source == "tmdb"

    // Strictly separate Continue Watching rows (never mix Movies and Series)
    val resumeAll = prefs.resumeList()
    val resumeMovies = remember(resumeAll) { resumeAll.filter { it.seriesId == null } }
    val resumeSeries = remember(resumeAll) { resumeAll.filter { it.seriesId != null } }

    // Remember which TMDB row & card the viewer opened so Back returns right there
    val restoreRow = when {
        nav.homeRow == 1 && topSeries.isNotEmpty() -> 1
        topMovies.isNotEmpty() -> 0
        topSeries.isNotEmpty() -> 1
        else -> -1
    }
    val restoreMovieIdx = if (topMovies.isNotEmpty()) nav.homeIndex.coerceIn(0, topMovies.lastIndex) else 0
    val restoreSeriesIdx = if (topSeries.isNotEmpty()) nav.homeIndex.coerceIn(0, topSeries.lastIndex) else 0

    var hero by remember(topMovies.isNotEmpty(), topSeries.isNotEmpty()) {
        mutableStateOf<HeroTarget?>(
            when (restoreRow) {
                0 -> topMovies.getOrNull(restoreMovieIdx)?.let { HeroTarget.TopFilm(it.vod, it.entry) }
                1 -> topSeries.getOrNull(restoreSeriesIdx)?.let { HeroTarget.TopShow(it.series, it.entry) }
                else -> null
            } ?: topMovies.firstOrNull()?.let { HeroTarget.TopFilm(it.vod, it.entry) }
                ?: topSeries.firstOrNull()?.let { HeroTarget.TopShow(it.series, it.entry) }
        )
    }

    val moviesListState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (restoreRow == 0) restoreMovieIdx else 0,
    )
    val seriesListState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (restoreRow == 1) restoreSeriesIdx else 0,
    )
    // Keep the selected poster in the third slot, scrolling by tile position
    // (not by measured size, which changes while posters grow and shrink).
    val pinScope = rememberCoroutineScope()
    var pinJob by remember { mutableStateOf<Job?>(null) }
    fun pinTo(state: LazyListState, index: Int) {
        val target = (index - 2).coerceAtLeast(0)
        pinJob?.cancel()
        pinJob = pinScope.launch {
            state.animateScrollToItem(target)
            delay(230) // once the poster has finished growing, settle (matters at the row's end)
            state.animateScrollToItem(target)
        }
    }
    val topMoviesRF = rememberRowFocus(if (restoreRow == 0) restoreMovieIdx else 0)
    val topSeriesRF = rememberRowFocus(if (restoreRow == 1) restoreSeriesIdx else 0)
    val firstFocus = remember { FocusRequester() }
    AutoFocus(firstFocus, Triple(topMovies.isNotEmpty(), topSeries.isNotEmpty(), resumeAll.isNotEmpty()))

    val heroBackdropUrl: String? = when (val h = hero) {
        is HeroTarget.TopFilm -> h.entry.backdrop.ifBlank { h.vod.poster }
        is HeroTarget.TopShow -> h.entry.backdrop.ifBlank { h.series.poster }
        null -> null
    }
    val heroSeed = when (val h = hero) {
        is HeroTarget.TopFilm -> h.entry.title
        is HeroTarget.TopShow -> h.entry.title
        null -> "home"
    }

    AppShell(
        current = Tab.Home,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            // ----- Top 62% Full-Bleed NexTV Widescreen Hero Backdrop -----
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.62f).align(Alignment.TopCenter)) {
                DarkBackdropFallback(heroSeed, Modifier.fillMaxSize())
                if (!heroBackdropUrl.isNullOrBlank()) {
                    AsyncImage(
                        heroBackdropUrl,
                        null,
                        Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(
                            0f to Color.Black,
                            0.36f to Color(0xD9000000),
                            0.64f to Color(0x40000000),
                            1f to Color.Transparent,
                        )
                    )
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color(0x40000000),
                            0.55f to Color.Transparent,
                            0.86f to Color(0xD9000000),
                            1f to Color.Black,
                        )
                    )
                )
            }

            Column(Modifier.fillMaxSize().padding(start = 74.dp, end = 36.dp, top = 36.dp, bottom = 18.dp)) {
                // ----- Hero Info (Official PNG Title Logo + Synopsis + Frosted Glass Pills) -----
                Column(
                    Modifier.height(232.dp).widthIn(max = 600.dp),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    when (val h = hero) {
                        is HeroTarget.TopFilm -> {
                            val quality = DisplayNames.qualityTag("${h.vod.title} ${h.vod.group}")
                            HeroTitleOrLogo(DisplayNames.cleanTitle(h.entry.searchTitle), h.entry.logo)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                h.entry.synopsis.ifBlank { DisplayNames.cleanGroup(h.vod.group) },
                                color = Color(0xFFD6DAE4), fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                GlassMetaPill("My library")
                                if (h.entry.rating.isNotBlank()) GlassMetaPill(if (isTmdb) "★ ${h.entry.rating}" else h.entry.rating, highlight = true)
                                val datePill = h.entry.releaseDate.ifBlank { h.entry.year }
                                if (datePill.isNotBlank()) GlassMetaPill(datePill)
                                if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                            }
                        }
                        is HeroTarget.TopShow -> {
                            val quality = DisplayNames.qualityTag("${h.series.title} ${h.series.group}")
                            HeroTitleOrLogo(DisplayNames.cleanTitle(h.entry.searchTitle), h.entry.logo)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                h.entry.synopsis.ifBlank { DisplayNames.cleanGroup(h.series.group) },
                                color = Color(0xFFD6DAE4), fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                GlassMetaPill("My library")
                                if (h.entry.rating.isNotBlank()) GlassMetaPill(if (isTmdb) "★ ${h.entry.rating}" else h.entry.rating, highlight = true)
                                val datePill = h.entry.releaseDate.ifBlank { h.entry.year }
                                if (datePill.isNotBlank()) GlassMetaPill(datePill)
                                if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                            }
                        }
                        null -> {
                            Text("CINEMA WALL", color = Color.White, fontSize = 44.sp, fontFamily = DisplayFont, fontWeight = FontWeight.Black)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                when {
                                    !prefs.hasSource -> "Add your IPTV playlist in Settings to bring live TV, films and series here."
                                    !matched.ready -> "Loading TMDB recommendations…"
                                    else -> iptv.error ?: iptv.status.ifBlank { "Use the left menu to browse Live TV, Movies, Series and Apps." }
                                },
                                color = cw.text2, fontSize = 15.sp, maxLines = 2,
                            )
                            if (!prefs.hasSource) {
                                Spacer(Modifier.height(14.dp))
                                Row { Pill("Add playlist", primary = true) { nav.go(Route.Settings) } }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))

                // ----- Clean Home: ONLY TMDB Recommendations + Continue Watching (Movies & Series strictly separate) -----
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    var focusGiven = false
                    fun takeFocus(): Modifier = if (!focusGiven) { focusGiven = true; Modifier.focusRequester(firstFocus) } else Modifier
                    val bannerFocus = LocalUpdateBannerFocus.current
                    var topRowUpBound = false
                    fun topRowUpTarget(): FocusRequester? = if (!topRowUpBound) {
                        topRowUpBound = true
                        bannerFocus ?: FocusRequester.Cancel
                    } else null

                    if (topMovies.isNotEmpty()) {
                        val giveHere = restoreRow == 0
                        val targetIdx = if (giveHere) restoreMovieIdx else 0
                        val rowFocus = if (giveHere || restoreRow == -1) takeFocus() else Modifier
                        val upTarget = topRowUpTarget()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle(if (isTmdb) "TMDB's top movies of the week" else "Netflix UK · Top 10 movies")
                            // No automatic scrolling here: the row scrolls by tile position (pinTo),
                            // so the growing/shrinking posters can't make it flick back and forth.
                            CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
                                LazyRow(
                                    state = moviesListState,
                                    modifier = Modifier.bleed().rowFocusGroup(topMoviesRF),
                                    contentPadding = RowPad,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    itemsIndexed(topMovies, key = { _, hit -> "topm-" + hit.vod.id }) { i, hit ->
                                        RankedPosterCard(
                                            rank = hit.displayRank,
                                            title = hit.entry.searchTitle,
                                            posterUrl = hit.entry.poster.ifBlank { hit.vod.poster } ?: hit.entry.backdrop,
                                            backdropUrl = hit.entry.backdrop.ifBlank { null },
                                            modifier = (if (i == targetIdx) rowFocus else Modifier).rowFocusItem(topMoviesRF, i),
                                            upTarget = upTarget,
                                            onFocus = {
                                                nav.homeRow = 0
                                                nav.homeIndex = i
                                                hero = HeroTarget.TopFilm(hit.vod, hit.entry)
                                                pinTo(moviesListState, i)
                                            },
                                        ) {
                                            nav.homeRow = 0
                                            nav.homeIndex = i
                                            nav.go(Route.MovieDetail(hit.vod.id))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (topSeries.isNotEmpty()) {
                        val giveHere = restoreRow == 1 || !focusGiven
                        val targetIdx = if (restoreRow == 1) restoreSeriesIdx else 0
                        val rowFocus = if (giveHere) takeFocus() else Modifier
                        val upTarget = topRowUpTarget()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle(if (isTmdb) "TMDB's top TV shows of the week" else "Netflix UK · Top 10 TV shows")
                            // No automatic scrolling here: the row scrolls by tile position (pinTo),
                            // so the growing/shrinking posters can't make it flick back and forth.
                            CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
                                LazyRow(
                                    state = seriesListState,
                                    modifier = Modifier.bleed().rowFocusGroup(topSeriesRF),
                                    contentPadding = RowPad,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    itemsIndexed(topSeries, key = { _, hit -> "tops-" + hit.series.id }) { i, hit ->
                                        RankedPosterCard(
                                            rank = hit.displayRank,
                                            title = hit.entry.searchTitle,
                                            posterUrl = hit.entry.poster.ifBlank { hit.series.poster } ?: hit.entry.backdrop,
                                            backdropUrl = hit.entry.backdrop.ifBlank { null },
                                            modifier = (if (i == targetIdx) rowFocus else Modifier).rowFocusItem(topSeriesRF, i),
                                            upTarget = upTarget,
                                            onFocus = {
                                                nav.homeRow = 1
                                                nav.homeIndex = i
                                                hero = HeroTarget.TopShow(hit.series, hit.entry)
                                                pinTo(seriesListState, i)
                                            },
                                        ) {
                                            nav.homeRow = 1
                                            nav.homeIndex = i
                                            nav.go(Route.SeriesDetail(hit.series.id))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (resumeMovies.isNotEmpty()) {
                        val rowFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Continue watching · Movies")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(resumeMovies, key = { _, r -> r.key }) { i, r ->
                                    WideCard(
                                        r.title, r.subtitle, r.art, r.progress,
                                        modifier = if (i == 0) rowFocus else Modifier,
                                    ) {
                                        nav.go(Route.PlayVod(r.key, r.title, r.subtitle, r.url, r.art, null))
                                    }
                                }
                            }
                        }
                    }

                    if (resumeSeries.isNotEmpty()) {
                        val rowFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Continue watching · Series")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(resumeSeries, key = { _, r -> r.key }) { i, r ->
                                    WideCard(
                                        r.title, r.subtitle, r.art, r.progress,
                                        modifier = if (i == 0) rowFocus else Modifier,
                                    ) {
                                        nav.go(Route.PlayVod(r.key, r.title, r.subtitle, r.url, r.art, r.seriesId))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Shows the official transparent PNG title logo if available, or bold uppercase typography. */
@Composable
private fun HeroTitleOrLogo(title: String, logoUrl: String) {
    if (logoUrl.isNotBlank()) {
        AsyncImage(
            model = logoUrl,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.BottomStart,
            modifier = Modifier.heightIn(max = 86.dp).widthIn(max = 380.dp),
        )
    } else {
        Text(
            title.uppercase(),
            color = Color.White, fontSize = 42.sp, lineHeight = 44.sp,
            fontFamily = DisplayFont, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}
