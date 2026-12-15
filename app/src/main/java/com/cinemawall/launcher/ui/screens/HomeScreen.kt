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
import androidx.compose.runtime.mutableStateMapOf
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
import com.cinemawall.launcher.data.AppEntry
import com.cinemawall.launcher.data.Channel
import com.cinemawall.launcher.data.ChannelFilter
import com.cinemawall.launcher.data.DisplayNames
import com.cinemawall.launcher.data.IptvState
import com.cinemawall.launcher.data.MediaMeta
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
import kotlinx.coroutines.delay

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
    data class Film(val vod: Vod) : HeroTarget
    data class Show(val series: Series) : HeroTarget
    data class Live(val channel: Channel) : HeroTarget
}

private data class FeaturedPick(
    val id: String,
    val title: String,
    val poster: String?,
    val target: HeroTarget,
    val open: (Navigator) -> Unit,
)

@Composable
fun HomeScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val apps by app.apps.apps.collectAsState()
    val now = rememberNow()

    val favIds = prefs.favourites
    val favs = remember(iptv, favIds) { favIds.mapNotNull { iptv.channel(it) } }
    val homeRow = prefs.homeRow
    val hideNoGuide = prefs.hideNoGuide
    val (rowTitle, liveRow) = remember(iptv, homeRow, favs, hideNoGuide) {
        val (title, all) = homeRowChannels(iptv, homeRow, favs)
        title to (if (hideNoGuide) all.filter { iptv.epg.containsKey(it.id) } else all).take(30)
    }

    val englishOnly = prefs.englishVodOnly
    val recentSeries = remember(iptv.library.version, englishOnly) {
        if (englishOnly) app.iptv.library.recentEnglishSeries(10) else app.iptv.library.recentSeries(10)
    }
    val recentFilms = remember(iptv.library.version, englishOnly) {
        if (englishOnly) app.iptv.library.recentEnglishMovies(20) else app.iptv.library.recentMovies(20)
    }
    val resume = prefs.resumeList()

    // Watchlist items resolved from the SQLite library
    val watchIds = prefs.watchlist
    val watchlistItems = remember(iptv.library.version, watchIds) {
        watchIds.mapNotNull { id ->
            when {
                id.startsWith("xm:") -> app.iptv.library.movie(id)?.let { m ->
                    FeaturedPick(m.id, m.title, m.poster, HeroTarget.Film(m)) { it.go(Route.MovieDetail(m.id)) }
                }
                id.startsWith("xs:") -> app.iptv.library.seriesById(id)?.let { s ->
                    FeaturedPick(s.id, s.title, s.poster, HeroTarget.Show(s)) { it.go(Route.SeriesDetail(s.id)) }
                }
                else -> null
            }
        }
    }

    // NexTV "#1, #2, #3..." Featured row: latest series first (or movies if no series)
    val featured = remember(recentSeries, recentFilms) {
        val list = ArrayList<FeaturedPick>(10)
        recentSeries.take(8).forEach { s ->
            list.add(FeaturedPick(s.id, s.title, s.poster, HeroTarget.Show(s)) { it.go(Route.SeriesDetail(s.id)) })
        }
        if (list.size < 10) {
            recentFilms.take(10 - list.size).forEach { m ->
                list.add(FeaturedPick(m.id, m.title, m.poster, HeroTarget.Film(m)) { it.go(Route.MovieDetail(m.id)) })
            }
        }
        list
    }

    // Lightly prefetch widescreen backdrops for the first 3 visible featured cards so Home stays snappy
    val cardBackdrops = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(featured) {
        featured.take(3).forEach { item ->
            val cached = app.iptv.cachedMeta(item.id)
            if (cached?.backdrop != null) {
                cardBackdrops[item.id] = cached.backdrop
            } else {
                val meta = app.iptv.mediaMeta(item.id)
                if (!meta.backdrop.isNullOrBlank()) cardBackdrops[item.id] = meta.backdrop
            }
        }
    }

    val pinned = prefs.pinned
    val hiddenApps = prefs.hidden
    val dock = remember(apps, pinned, hiddenApps) { dockApps(apps, pinned, hiddenApps) }

    var hero by remember(featured, liveRow) {
        mutableStateOf<HeroTarget?>(
            featured.firstOrNull()?.target
                ?: recentFilms.firstOrNull()?.let { HeroTarget.Film(it) }
                ?: liveRow.firstOrNull()?.let { HeroTarget.Live(it) }
        )
    }

    // Fetch rich NexTV metadata (widescreen backdrop, rating, release date, synopsis) for the focused hero item
    val heroId = when (val h = hero) {
        is HeroTarget.Film -> h.vod.id
        is HeroTarget.Show -> h.series.id
        else -> null
    }
    val heroMeta by produceState<MediaMeta?>(heroId?.let { app.iptv.cachedMeta(it) }, heroId) {
        if (heroId == null) {
            value = null
        } else {
            value = app.iptv.cachedMeta(heroId)
            delay(280) // wait for D-pad to settle before hitting the network
            val loaded = app.iptv.mediaMeta(heroId)
            value = loaded
            if (!loaded.backdrop.isNullOrBlank()) cardBackdrops[heroId] = loaded.backdrop
        }
    }

    val featuredRF = rememberRowFocus()
    val liveRF = rememberRowFocus()
    val appsRF = rememberRowFocus()
    val firstFocus = remember { FocusRequester() }
    AutoFocus(firstFocus)

    // Resolve full-bleed hero backdrop image
    val heroBackdropUrl: String? = when (val h = hero) {
        is HeroTarget.Film -> heroMeta?.backdrop ?: cardBackdrops[h.vod.id] ?: h.vod.poster
        is HeroTarget.Show -> heroMeta?.backdrop ?: cardBackdrops[h.series.id] ?: h.series.poster
        is HeroTarget.Live -> h.channel.logo
        null -> null
    }
    val heroSeed = when (val h = hero) {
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
                // Left-to-right cinema feather into pure black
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
                // Bottom-to-top cinema feather into pure black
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

            // ----- Foreground layout (left padding keeps icons clear) -----
            Column(Modifier.fillMaxSize().padding(start = 74.dp, end = 36.dp, top = 40.dp, bottom = 18.dp)) {
                // ----- Hero text & NexTV frosted metadata pills -----
                Column(
                    Modifier.height(236.dp).widthIn(max = 600.dp),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    when (val h = hero) {
                        is HeroTarget.Show -> {
                            val cleanTitle = DisplayNames.cleanTitle(h.series.title)
                            val quality = DisplayNames.qualityTag("${h.series.title} ${h.series.group}")
                            Text(
                                cleanTitle.uppercase(),
                                color = Color.White, fontSize = 42.sp, lineHeight = 44.sp,
                                fontFamily = DisplayFont, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                heroMeta?.plot ?: heroMeta?.genre ?: DisplayNames.cleanGroup(h.series.group).ifBlank { "Series in your library" },
                                color = Color(0xFFD2D6E0), fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                GlassMetaPill("My library")
                                heroMeta?.rating?.let { GlassMetaPill("★ $it", highlight = true) }
                                heroMeta?.releaseDate?.let { GlassMetaPill(it) }
                                if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                            }
                        }
                        is HeroTarget.Film -> {
                            val cleanTitle = DisplayNames.cleanTitle(h.vod.title)
                            val quality = DisplayNames.qualityTag("${h.vod.title} ${h.vod.group}")
                            Text(
                                cleanTitle.uppercase(),
                                color = Color.White, fontSize = 42.sp, lineHeight = 44.sp,
                                fontFamily = DisplayFont, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                heroMeta?.plot ?: heroMeta?.genre ?: DisplayNames.cleanGroup(h.vod.group).ifBlank { "Film in your library" },
                                color = Color(0xFFD2D6E0), fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                GlassMetaPill("My library")
                                heroMeta?.rating?.let { GlassMetaPill("★ $it", highlight = true) }
                                (heroMeta?.releaseDate ?: h.vod.year)?.let { GlassMetaPill(it) }
                                heroMeta?.duration?.let { GlassMetaPill(it) }
                                if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                            }
                        }
                        is HeroTarget.Live -> {
                            val cleanName = DisplayNames.cleanChannel(h.channel.name)
                            val quality = DisplayNames.qualityTag(h.channel.name)
                            val prog = iptv.nowOn(h.channel, now)
                            val desc = remember(h.channel.id, prog?.start) {
                                prog?.let { app.iptv.description(h.channel, it) }
                            }
                            Text(
                                (prog?.title ?: cleanName).uppercase(),
                                color = Color.White, fontSize = 40.sp, lineHeight = 44.sp,
                                fontFamily = DisplayFont, fontWeight = FontWeight.Black,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                desc ?: if (prog != null) "${clock(prog.start)} – ${clock(prog.stop)} on $cleanName" else "Live on $cleanName",
                                color = Color(0xFFD2D6E0), fontSize = 14.sp, lineHeight = 20.sp,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                LiveBadge()
                                GlassMetaPill(cleanName)
                                if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                            }
                        }
                        null -> {
                            Text(
                                "CINEMA WALL", color = Color.White, fontSize = 44.sp,
                                fontFamily = DisplayFont, fontWeight = FontWeight.Black,
                            )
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

                Spacer(Modifier.height(24.dp))

                // ----- NexTV Horizontal Discovery Rows -----
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    var focusGiven = false
                    fun takeFocus(): Modifier = if (!focusGiven) { focusGiven = true; Modifier.focusRequester(firstFocus) } else Modifier

                    if (featured.isNotEmpty()) {
                        val rowFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Top picks in your library")
                            LazyRow(
                                modifier = Modifier.bleed().rowFocusGroup(featuredRF),
                                contentPadding = RowPad,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                itemsIndexed(featured, key = { _, f -> "feat-" + f.id }) { i, f ->
                                    RankedBackdropCard(
                                        rank = i + 1,
                                        title = f.title,
                                        imageUrl = cardBackdrops[f.id] ?: f.poster,
                                        modifier = (if (i == 0) rowFocus else Modifier).rowFocusItem(featuredRF, i),
                                        onFocus = { hero = f.target },
                                    ) { f.open(nav) }
                                }
                            }
                        }
                    }

                    if (resume.isNotEmpty()) {
                        val resumeFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Continue watching")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(resume, key = { _, r -> r.key }) { i, r ->
                                    WideCard(
                                        r.title, r.subtitle, r.art, r.progress,
                                        modifier = if (i == 0) resumeFocus else Modifier,
                                    ) {
                                        nav.go(Route.PlayVod(r.key, r.title, r.subtitle, r.url, r.art, r.seriesId))
                                    }
                                }
                            }
                        }
                    }

                    if (watchlistItems.isNotEmpty()) {
                        val wlFocus = takeFocus()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("My watchlist")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(watchlistItems, key = { _, w -> "wl-" + w.id }) { i, w ->
                                    PosterCard(
                                        w.title, w.poster, null,
                                        modifier = if (i == 0) wlFocus else Modifier,
                                        width = 136.dp,
                                        onFocus = { hero = w.target },
                                    ) { w.open(nav) }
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
