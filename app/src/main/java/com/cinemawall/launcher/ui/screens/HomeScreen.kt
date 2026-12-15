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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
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
import com.cinemawall.launcher.data.AiLogic
import com.cinemawall.launcher.data.AppEntry
import com.cinemawall.launcher.data.Channel
import com.cinemawall.launcher.data.ChannelFilter
import com.cinemawall.launcher.data.DisplayNames
import com.cinemawall.launcher.data.IptvState
import com.cinemawall.launcher.data.MediaMeta
import com.cinemawall.launcher.data.NetflixTop10Parser
import com.cinemawall.launcher.data.Series
import com.cinemawall.launcher.data.Vod
import com.cinemawall.launcher.ui.AppShell
import com.cinemawall.launcher.ui.AppTile
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.ChannelCard
import com.cinemawall.launcher.ui.DarkBackdropFallback
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.GlassMetaPill
import com.cinemawall.launcher.ui.LiveBadge
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.PosterCard
import com.cinemawall.launcher.ui.RankedBackdropCard
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.SectionTitle
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.WideCard
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.rememberRowFocus
import com.cinemawall.launcher.ui.rowFocusGroup
import com.cinemawall.launcher.ui.rowFocusItem
import com.cinemawall.launcher.ui.tvFocusable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Apps put in the dock the first time, if installed (in this order). */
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
    data class Film(val vod: Vod) : HeroTarget
    data class Show(val series: Series) : HeroTarget
    data class Live(val channel: Channel) : HeroTarget
}

private data class Top10FilmHit(val displayRank: Int, val entry: NetflixTop10Parser.Entry, val vod: Vod)
private data class Top10SeriesHit(val displayRank: Int, val entry: NetflixTop10Parser.Entry, val series: Series)

@Composable
fun HomeScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val chart by app.top10.chart.collectAsState()
    val apps by app.apps.apps.collectAsState()
    val now = rememberNow()

    LaunchedEffect(Unit) { app.top10.refreshIfStale() }

    val favIds = prefs.favourites
    val hideNoGuide = prefs.hideNoGuide
    val favs = remember(iptv, favIds) { favIds.mapNotNull { iptv.channel(it) } }
    val homeRow = prefs.homeRow
    val (rowTitle, liveRow) = remember(iptv, homeRow, favs, hideNoGuide) {
        val (title, all) = homeRowChannels(iptv, homeRow, favs)
        title to (if (hideNoGuide) all.filter { iptv.epg.containsKey(it.id) } else all).take(30)
    }

    val isTmdb = chart.source == "tmdb"

    // Strictly separate: TMDB Top Movies matched only against IPTV Movies
    val topMovies by produceState<List<Top10FilmHit>>(emptyList(), chart.movies, iptv.library.version) {
        value = withContext(Dispatchers.IO) {
            val out = ArrayList<Top10FilmHit>()
            val seenIds = HashSet<String>()
            for (e in chart.movies) {
                if (out.size >= 10) break
                if (!NetflixTop10Parser.isHomeFriendly(e.searchTitle)) continue
                val cands = app.iptv.library.searchMovies(e.searchTitle, 25)
                val best = AiLogic.pickBestMovie(cands, e.searchTitle, e.year, allowForeign = false)
                if (best != null && seenIds.add(best.id)) {
                    out.add(Top10FilmHit(out.size + 1, e, best))
                }
            }
            out
        }
    }

    // Strictly separate: TMDB Top TV Shows matched only against IPTV Series
    val topSeries by produceState<List<Top10SeriesHit>>(emptyList(), chart.series, iptv.library.version) {
        value = withContext(Dispatchers.IO) {
            val out = ArrayList<Top10SeriesHit>()
            val seenIds = HashSet<String>()
            for (e in chart.series) {
                if (out.size >= 10) break
                if (!NetflixTop10Parser.isHomeFriendly(e.searchTitle)) continue
                val cands = app.iptv.library.searchSeries(e.searchTitle, 25)
                val best = AiLogic.pickBestSeries(cands, e.searchTitle, allowForeign = false)
                if (best != null && seenIds.add(best.id)) {
                    out.add(Top10SeriesHit(out.size + 1, e, best))
                }
            }
            out
        }
    }

    val englishOnly = prefs.englishVodOnly
    val recentFilms = remember(iptv.library.version, englishOnly) {
        if (englishOnly) app.iptv.library.recentEnglishMovies(18) else app.iptv.library.recentMovies(18)
    }
    val recentSeries = remember(iptv.library.version, englishOnly) {
        if (englishOnly) app.iptv.library.recentEnglishSeries(18) else app.iptv.library.recentSeries(18)
    }

    // Strictly separate Continue Watching rows (never mix Movies and Series)
    val resumeAll = prefs.resumeList()
    val resumeMovies = remember(resumeAll) { resumeAll.filter { it.seriesId == null } }
    val resumeSeries = remember(resumeAll) { resumeAll.filter { it.seriesId != null } }

    // Strictly separate Watchlist rows (never mix Movies and Series)
    val watchIds = prefs.watchlist
    val watchlistMovies = remember(iptv.library.version, watchIds) {
        watchIds.filter { it.startsWith("xm:") }.mapNotNull { app.iptv.library.movie(it) }
    }
    val watchlistSeries = remember(iptv.library.version, watchIds) {
        watchIds.filter { it.startsWith("xs:") }.mapNotNull { app.iptv.library.seriesById(it) }
    }

    val pinned = prefs.pinned
    val hiddenApps = prefs.hidden
    val dock = remember(apps, pinned, hiddenApps) { dockApps(apps, pinned, hiddenApps) }

    var hero by remember(topMovies.isNotEmpty(), topSeries.isNotEmpty(), recentFilms.isNotEmpty(), liveRow.isNotEmpty()) {
        mutableStateOf<HeroTarget?>(
            topMovies.firstOrNull()?.let { HeroTarget.TopFilm(it.vod, it.entry) }
                ?: topSeries.firstOrNull()?.let { HeroTarget.TopShow(it.series, it.entry) }
                ?: recentFilms.firstOrNull()?.let { HeroTarget.Film(it) }
                ?: liveRow.firstOrNull()?.let { HeroTarget.Live(it) }
        )
    }

    val heroMetaId = when (val h = hero) {
        is HeroTarget.Film -> h.vod.id
        is HeroTarget.Show -> h.series.id
        else -> null
    }
    val heroMeta by produceState<MediaMeta?>(heroMetaId?.let { app.iptv.cachedMeta(it) }, heroMetaId) {
        if (heroMetaId == null) {
            value = null
        } else {
            value = app.iptv.cachedMeta(heroMetaId)
            delay(280)
            value = app.iptv.mediaMeta(heroMetaId)
        }
    }

    val topMoviesRF = rememberRowFocus()
    val topSeriesRF = rememberRowFocus()
    val liveRF = rememberRowFocus()
    val appsRF = rememberRowFocus()
    val firstFocus = remember { FocusRequester() }
    AutoFocus(firstFocus, topMovies.isNotEmpty() to topSeries.isNotEmpty())

    val heroBackdropUrl: String? = when (val h = hero) {
        is HeroTarget.TopFilm -> h.entry.backdrop.ifBlank { h.vod.poster }
        is HeroTarget.TopShow -> h.entry.backdrop.ifBlank { h.series.poster }
        is HeroTarget.Film -> heroMeta?.backdrop ?: h.vod.poster
        is HeroTarget.Show -> heroMeta?.backdrop ?: h.series.poster
        is HeroTarget.Live -> h.channel.logo
        null -> null
    }
    val heroSeed = when (val h = hero) {
        is HeroTarget.TopFilm -> h.entry.title
        is HeroTarget.TopShow -> h.entry.title
        is HeroTarget.Film -> h.vod.title
        is HeroTarget.Show -> h.series.title
        is HeroTarget.Live -> h.channel.name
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
                        contentScale = if (hero is HeroTarget.Live) ContentScale.Fit else ContentScale.Crop,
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
                        is HeroTarget.Film -> {
                            val cleanTitle = DisplayNames.cleanTitle(h.vod.title)
                            val quality = DisplayNames.qualityTag("${h.vod.title} ${h.vod.group}")
                            HeroTitleOrLogo(cleanTitle, "")
                            Spacer(Modifier.height(10.dp))
                            Text(
                                heroMeta?.plot ?: heroMeta?.genre ?: DisplayNames.cleanGroup(h.vod.group).ifBlank { "Movie in your library" },
                                color = Color(0xFFD2D6E0), fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                GlassMetaPill("My library")
                                heroMeta?.rating?.let { GlassMetaPill("★ $it", highlight = true) }
                                (heroMeta?.releaseDate ?: h.vod.year)?.let { GlassMetaPill(it) }
                                if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                            }
                        }
                        is HeroTarget.Show -> {
                            val cleanTitle = DisplayNames.cleanTitle(h.series.title)
                            val quality = DisplayNames.qualityTag("${h.series.title} ${h.series.group}")
                            HeroTitleOrLogo(cleanTitle, "")
                            Spacer(Modifier.height(10.dp))
                            Text(
                                heroMeta?.plot ?: heroMeta?.genre ?: DisplayNames.cleanGroup(h.series.group).ifBlank { "Series in your library" },
                                color = Color(0xFFD2D6E0), fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                GlassMetaPill("My library")
                                heroMeta?.rating?.let { GlassMetaPill("★ $it", highlight = true) }
                                heroMeta?.releaseDate?.let { GlassMetaPill(it) }
                                if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                            }
                        }
                        is HeroTarget.Live -> {
                            val cleanName = DisplayNames.cleanChannel(h.channel.name)
                            val quality = DisplayNames.qualityTag(h.channel.name)
                            val prog = iptv.nowOn(h.channel, now)
                            val desc = remember(h.channel.id, prog?.start) { prog?.let { app.iptv.description(h.channel, it) } }
                            HeroTitleOrLogo(prog?.title ?: cleanName, "")
                            Spacer(Modifier.height(10.dp))
                            Text(
                                desc ?: if (prog != null) "${clock(prog.start)} – ${clock(prog.stop)} on $cleanName" else "Live on $cleanName",
                                color = Color(0xFFD2D6E0), fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                LiveBadge()
                                GlassMetaPill(cleanName)
                                if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                            }
                        }
                        null -> {
                            Text("CINEMA WALL", color = Color.White, fontSize = 44.sp, fontFamily = DisplayFont, fontWeight = FontWeight.Black)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (!prefs.hasSource) "Add your IPTV playlist in Settings to bring live TV, films and series here."
                                else iptv.error ?: iptv.status,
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

                // ----- Discovery Rows (Movies & Series ALWAYS strictly separate!) -----
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    var focusGiven = false
                    fun takeFocus(): Modifier = if (!focusGiven) { focusGiven = true; Modifier.focusRequester(firstFocus) } else Modifier

                    if (topMovies.isNotEmpty()) {
                        val rowFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle(if (isTmdb) "TMDB's top movies of the week" else "Netflix UK · Top 10 movies")
                            LazyRow(
                                modifier = Modifier.bleed().rowFocusGroup(topMoviesRF),
                                contentPadding = RowPad,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                itemsIndexed(topMovies, key = { _, hit -> "topm-" + hit.vod.id }) { i, hit ->
                                    RankedBackdropCard(
                                        rank = hit.displayRank,
                                        title = hit.entry.searchTitle,
                                        imageUrl = hit.entry.backdrop.ifBlank { hit.vod.poster },
                                        modifier = (if (i == 0) rowFocus else Modifier).rowFocusItem(topMoviesRF, i),
                                        onFocus = { hero = HeroTarget.TopFilm(hit.vod, hit.entry) },
                                    ) { nav.go(Route.MovieDetail(hit.vod.id)) }
                                }
                            }
                        }
                    }

                    if (topSeries.isNotEmpty()) {
                        val rowFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle(if (isTmdb) "TMDB's top TV shows of the week" else "Netflix UK · Top 10 TV shows")
                            LazyRow(
                                modifier = Modifier.bleed().rowFocusGroup(topSeriesRF),
                                contentPadding = RowPad,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                itemsIndexed(topSeries, key = { _, hit -> "tops-" + hit.series.id }) { i, hit ->
                                    RankedBackdropCard(
                                        rank = hit.displayRank,
                                        title = hit.entry.searchTitle,
                                        imageUrl = hit.entry.backdrop.ifBlank { hit.series.poster },
                                        modifier = (if (i == 0) rowFocus else Modifier).rowFocusItem(topSeriesRF, i),
                                        onFocus = { hero = HeroTarget.TopShow(hit.series, hit.entry) },
                                    ) { nav.go(Route.SeriesDetail(hit.series.id)) }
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

                    if (watchlistMovies.isNotEmpty()) {
                        val wlFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Watchlist · Movies")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(watchlistMovies, key = { _, m -> "wlm-" + m.id }) { i, m ->
                                    PosterCard(
                                        m.title, m.poster, m.year,
                                        modifier = if (i == 0) wlFocus else Modifier,
                                        width = 136.dp,
                                        onFocus = { hero = HeroTarget.Film(m) },
                                    ) { nav.go(Route.MovieDetail(m.id)) }
                                }
                            }
                        }
                    }

                    if (watchlistSeries.isNotEmpty()) {
                        val wlFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Watchlist · Series")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(watchlistSeries, key = { _, s -> "wls-" + s.id }) { i, s ->
                                    PosterCard(
                                        s.title, s.poster, null,
                                        modifier = if (i == 0) wlFocus else Modifier,
                                        width = 136.dp,
                                        onFocus = { hero = HeroTarget.Show(s) },
                                    ) { nav.go(Route.SeriesDetail(s.id)) }
                                }
                            }
                        }
                    }

                    if (recentFilms.isNotEmpty()) {
                        val moviesFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Latest movies")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(recentFilms, key = { _, m -> m.id }) { i, m ->
                                    PosterCard(
                                        m.title, m.poster, m.year,
                                        modifier = if (i == 0) moviesFocus else Modifier,
                                        width = 136.dp,
                                        onFocus = { hero = HeroTarget.Film(m) },
                                    ) { nav.go(Route.MovieDetail(m.id)) }
                                }
                            }
                        }
                    }

                    if (recentSeries.isNotEmpty()) {
                        val seriesFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Latest series")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(recentSeries, key = { _, s -> s.id }) { i, s ->
                                    PosterCard(
                                        s.title, s.poster, if (s.episodeCount == 0) null else "${s.episodeCount} eps",
                                        modifier = if (i == 0) seriesFocus else Modifier,
                                        width = 136.dp,
                                        onFocus = { hero = HeroTarget.Show(s) },
                                    ) { nav.go(Route.SeriesDetail(s.id)) }
                                }
                            }
                        }
                    }

                    if (liveRow.isNotEmpty() && prefs.showLiveOnHome) {
                        val liveFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle(rowTitle)
                            LazyRow(
                                modifier = Modifier.bleed().rowFocusGroup(liveRF),
                                contentPadding = RowPad,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                itemsIndexed(liveRow, key = { _, c -> c.id }) { i, c ->
                                    ChannelCard(
                                        c, iptv.nowOn(c, now), now, prefs.isFavourite(c.id),
                                        modifier = (if (i == 0) liveFocus else Modifier).rowFocusItem(liveRF, i),
                                        onFocus = { hero = HeroTarget.Live(c) },
                                        onMenu = { prefs.toggleFavourite(c.id) },
                                    ) { nav.go(Route.PlayLive(c.id)) }
                                }
                            }
                        }
                    }

                    val appsFocus = takeFocus()
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Apps")
                        LazyRow(
                            modifier = Modifier.bleed().rowFocusGroup(appsRF),
                            contentPadding = RowPad,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            itemsIndexed(dock, key = { _, a -> a.packageName }) { i, a ->
                                AppTile(
                                    a, 146.dp,
                                    (if (i == 0) appsFocus else Modifier)
                                        .rowFocusItem(appsRF, i)
                                        .tvFocusable(RoundedCornerShape(12.dp), onMenu = { nav.tab(Tab.Apps) }) { app.apps.launch(a) },
                                )
                            }
                            item(key = "all-apps") {
                                Box(
                                    Modifier.width(146.dp).height(82.dp)
                                        .rowFocusItem(appsRF, dock.size)
                                        .tvFocusable(RoundedCornerShape(12.dp)) { nav.tab(Tab.Apps) }
                                        .background(cw.surface2),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("All apps", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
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
