package com.cinemawall.launcher.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.cinemawall.launcher.data.DisplayNames
import com.cinemawall.launcher.data.Episode
import com.cinemawall.launcher.data.MediaMeta
import com.cinemawall.launcher.data.Series
import com.cinemawall.launcher.data.episodeKey
import com.cinemawall.launcher.data.matches
import com.cinemawall.launcher.ui.AppShell
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.Chip
import com.cinemawall.launcher.ui.DarkBackdropFallback
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.EmptyNote
import com.cinemawall.launcher.ui.GlassActionPill
import com.cinemawall.launcher.ui.GlassMetaPill
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.PosterCard
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.WideCard
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.rememberRowFocus
import com.cinemawall.launcher.ui.rowFocusGroup
import com.cinemawall.launcher.ui.rowFocusItem
import kotlinx.coroutines.delay

/** Full-bleed NexTV backdrop behind the top of Movies and Series browsers. */
@Composable
private fun FullBleedBackdrop(imageUrl: String?, seed: String, heightFraction: Float = 0.56f) {
    Box(Modifier.fillMaxWidth().fillMaxHeight(heightFraction)) {
        DarkBackdropFallback(seed, Modifier.fillMaxSize())
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(imageUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color.Black,
                    0.38f to Color(0xDB000000),
                    0.70f to Color(0x40000000),
                    1f to Color.Transparent,
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color(0x45000000),
                    0.50f to Color.Transparent,
                    0.84f to Color(0xDB000000),
                    1f to Color.Black,
                )
            )
        )
    }
}

@Composable
fun MoviesScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val lib = iptv.library
    val englishOnly = prefs.englishVodOnly
    val allowedGroups = remember(lib, englishOnly) {
        if (englishOnly) lib.movieGroups.filter { DisplayNames.isEnglishGroup(it) } else lib.movieGroups
    }
    val groups = remember(allowedGroups) { (listOf("All") + allowedGroups).distinct() }
    var group by remember(groups) {
        mutableStateOf(nav.movieGroup?.takeIf { it in groups } ?: "All")
    }
    val selectedGroupIdx = groups.indexOf(group).coerceAtLeast(0)
    val groupRF = rememberRowFocus()
    val groupRowState = rememberLazyListState(initialFirstVisibleItemIndex = (selectedGroupIdx - 1).coerceAtLeast(0))
    LaunchedEffect(selectedGroupIdx) {
        groupRF.last = selectedGroupIdx
        try { groupRowState.animateScrollToItem((selectedGroupIdx - 1).coerceAtLeast(0)) } catch (_: Exception) {}
    }

    val shown = remember(lib.version, group, allowedGroups, englishOnly) {
        when {
            group != "All" -> app.iptv.library.movies(group)
            englishOnly && allowedGroups.isNotEmpty() -> app.iptv.library.moviesInGroups(allowedGroups)
            else -> app.iptv.library.movies(null)
        }
    }
    var focusedIdx by remember { mutableIntStateOf(0) }
    val featured = shown[focusedIdx] ?: shown[0]
    val first = remember { FocusRequester() }
    AutoFocus(first, group)

    val featId = featured?.id
    val featMeta by produceState<MediaMeta?>(featId?.let { app.iptv.cachedMeta(it) }, featId) {
        if (featId == null) value = null else {
            value = app.iptv.cachedMeta(featId)
            delay(280)
            value = app.iptv.mediaMeta(featId)
        }
    }

    AppShell(
        current = Tab.Movies,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (featured != null) {
                FullBleedBackdrop(featMeta?.backdrop ?: featured.poster, featured.title)
            }
            Column(Modifier.fillMaxSize().padding(start = 74.dp, end = 36.dp, top = 34.dp, bottom = 18.dp)) {
                if (lib.movies == 0) {
                    Text("Movies", color = Color.White, fontSize = 30.sp, fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(18.dp))
                    EmptyNote(
                        if (iptv.loading) "Loading films…" else "No films yet",
                        "Films appear here when your IPTV playlist includes video on demand (VOD).",
                    )
                } else {
                    Column(Modifier.height(190.dp).widthIn(max = 620.dp), verticalArrangement = Arrangement.Bottom) {
                        val cleanTitle = featured?.let { DisplayNames.cleanTitle(it.title) }.orEmpty()
                        val quality = featured?.let { DisplayNames.qualityTag("${it.title} ${it.group}") }.orEmpty()
                        Text(
                            cleanTitle.uppercase(), color = Color.White, fontSize = 36.sp, lineHeight = 40.sp,
                            fontFamily = DisplayFont, fontWeight = FontWeight.Black,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            featMeta?.plot ?: featMeta?.genre ?: featured?.group?.let { DisplayNames.cleanGroup(it) }.orEmpty(),
                            color = Color(0xFFD0D4DE), fontSize = 13.sp, lineHeight = 19.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassMetaPill("My library")
                            featMeta?.rating?.let { GlassMetaPill("★ $it", highlight = true) }
                            (featMeta?.releaseDate ?: featured?.year)?.let { GlassMetaPill(it) }
                            featMeta?.duration?.let { GlassMetaPill(it) }
                            if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                        }
                    }

                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Movies", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("  · ${shown.size}", color = cw.muted, fontSize = 14.sp)
                        Spacer(Modifier.width(20.dp))
                        LazyRow(
                            state = groupRowState,
                            modifier = Modifier.bleed().rowFocusGroup(groupRF),
                            contentPadding = RowPad,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(groups, key = { _, g -> g }) { idx, g ->
                                Chip(
                                    label = DisplayNames.cleanGroup(g),
                                    selected = g == group,
                                    modifier = Modifier.rowFocusItem(groupRF, idx),
                                ) {
                                    group = g
                                    nav.movieGroup = g
                                    groupRF.last = idx
                                    focusedIdx = 0
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(7),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = RowPad,
                        modifier = Modifier.weight(1f).bleed(),
                    ) {
                        items(shown.size) { i ->
                            val m = shown[i] ?: return@items
                            PosterCard(
                                m.title, m.poster, m.year,
                                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                                width = 134.dp,
                                onFocus = { focusedIdx = i },
                            ) { nav.go(Route.MovieDetail(m.id)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SeriesScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val lib = iptv.library
    val englishOnly = prefs.englishVodOnly
    val allowedGroups = remember(lib, englishOnly) {
        if (englishOnly) lib.seriesGroups.filter { DisplayNames.isEnglishGroup(it) } else lib.seriesGroups
    }
    val groups = remember(allowedGroups) { (listOf("All") + allowedGroups).distinct() }
    var group by remember(groups) {
        mutableStateOf(nav.seriesGroup?.takeIf { it in groups } ?: "All")
    }
    val selectedGroupIdx = groups.indexOf(group).coerceAtLeast(0)
    val groupRF = rememberRowFocus()
    val groupRowState = rememberLazyListState(initialFirstVisibleItemIndex = (selectedGroupIdx - 1).coerceAtLeast(0))
    LaunchedEffect(selectedGroupIdx) {
        groupRF.last = selectedGroupIdx
        try { groupRowState.animateScrollToItem((selectedGroupIdx - 1).coerceAtLeast(0)) } catch (_: Exception) {}
    }

    val shown = remember(lib.version, group, allowedGroups, englishOnly) {
        when {
            group != "All" -> app.iptv.library.series(group)
            englishOnly && allowedGroups.isNotEmpty() -> app.iptv.library.seriesInGroups(allowedGroups)
            else -> app.iptv.library.series(null)
        }
    }
    var focusedIdx by remember { mutableIntStateOf(0) }
    val featured = shown[focusedIdx] ?: shown[0]
    val first = remember { FocusRequester() }
    AutoFocus(first, group)

    val featId = featured?.id
    val featMeta by produceState<MediaMeta?>(featId?.let { app.iptv.cachedMeta(it) }, featId) {
        if (featId == null) value = null else {
            value = app.iptv.cachedMeta(featId)
            delay(280)
            value = app.iptv.mediaMeta(featId)
        }
    }

    AppShell(
        current = Tab.Series,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (featured != null) {
                FullBleedBackdrop(featMeta?.backdrop ?: featured.poster, featured.title)
            }
            Column(Modifier.fillMaxSize().padding(start = 74.dp, end = 36.dp, top = 34.dp, bottom = 18.dp)) {
                if (lib.series == 0) {
                    Text("Series", color = Color.White, fontSize = 30.sp, fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(18.dp))
                    EmptyNote(
                        if (iptv.loading) "Loading series…" else "No series yet",
                        "Series appear here when your IPTV playlist includes TV shows with episode numbers.",
                    )
                } else {
                    Column(Modifier.height(190.dp).widthIn(max = 620.dp), verticalArrangement = Arrangement.Bottom) {
                        val cleanTitle = featured?.let { DisplayNames.cleanTitle(it.title) }.orEmpty()
                        val quality = featured?.let { DisplayNames.qualityTag("${it.title} ${it.group}") }.orEmpty()
                        Text(
                            cleanTitle.uppercase(), color = Color.White, fontSize = 36.sp, lineHeight = 40.sp,
                            fontFamily = DisplayFont, fontWeight = FontWeight.Black,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            featMeta?.plot ?: featMeta?.genre ?: featured?.group?.let { DisplayNames.cleanGroup(it) }.orEmpty(),
                            color = Color(0xFFD0D4DE), fontSize = 13.sp, lineHeight = 19.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassMetaPill("My library")
                            featMeta?.rating?.let { GlassMetaPill("★ $it", highlight = true) }
                            featMeta?.releaseDate?.let { GlassMetaPill(it) }
                            if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                        }
                    }

                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Series", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text("  · ${shown.size}", color = cw.muted, fontSize = 14.sp)
                        Spacer(Modifier.width(20.dp))
                        LazyRow(
                            state = groupRowState,
                            modifier = Modifier.bleed().rowFocusGroup(groupRF),
                            contentPadding = RowPad,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(groups, key = { _, g -> g }) { idx, g ->
                                Chip(
                                    label = DisplayNames.cleanGroup(g),
                                    selected = g == group,
                                    modifier = Modifier.rowFocusItem(groupRF, idx),
                                ) {
                                    group = g
                                    nav.seriesGroup = g
                                    groupRF.last = idx
                                    focusedIdx = 0
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(7),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = RowPad,
                        modifier = Modifier.weight(1f).bleed(),
                    ) {
                        items(shown.size) { i ->
                            val s = shown[i] ?: return@items
                            PosterCard(
                                s.title, s.poster, if (s.episodeCount == 0) null else "${s.episodeCount} eps",
                                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                                width = 134.dp,
                                onFocus = { focusedIdx = i },
                            ) { nav.go(Route.SeriesDetail(s.id)) }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// NexTV-style Movie Detail Screen (House of the Dragon layout)
// ---------------------------------------------------------------------------

@Composable
fun MovieDetailScreen(nav: Navigator, id: String) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val iptv by app.iptv.state.collectAsState()
    val now = rememberNow()
    val movie = remember(iptv.library.version, id) { app.iptv.library.movie(id) }

    if (movie == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("This film isn't in your playlist any more.", color = Color.White, fontSize = 20.sp)
        }
        return
    }

    val cleanTitle = DisplayNames.cleanTitle(movie.title)
    val cleanGroup = DisplayNames.cleanGroup(movie.group).ifBlank { "Film" }
    val quality = DisplayNames.qualityTag("${movie.title} ${movie.group}")
    val meta by produceState(app.iptv.cachedMeta(movie.id) ?: MediaMeta(), movie.id) {
        value = app.iptv.mediaMeta(movie.id)
    }
    val resumePos = prefs.resumePosition(movie.id)
    val inWatchlist = prefs.isInWatchlist(movie.id)
    val playFocus = remember { FocusRequester() }
    AutoFocus(playFocus)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Full-bleed widescreen backdrop across the entire screen
        DarkBackdropFallback(cleanTitle, Modifier.fillMaxSize())
        val backdrop = meta.backdrop ?: movie.poster
        if (!backdrop.isNullOrBlank()) {
            AsyncImage(backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color(0xF0000000),
                    0.46f to Color(0xB8000000),
                    0.82f to Color(0x33000000),
                    1f to Color.Transparent,
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color(0x45000000), 0.55f to Color.Transparent, 1f to Color(0xEB000000))
            )
        )

        Column(Modifier.fillMaxSize().padding(horizontal = 52.dp, vertical = 34.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassActionPill("Back", icon = Icons.AutoMirrored.Filled.ArrowBack) { nav.back() }
                Spacer(Modifier.weight(1f))
                Text(clock(now), color = Color(0xCCFFFFFF), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.weight(1f))

            Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    cleanTitle.uppercase(),
                    color = Color.White, fontSize = 50.sp, lineHeight = 52.sp,
                    fontFamily = DisplayFont, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )

                // NexTV frosted metadata pills
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassMetaPill("My library")
                    meta.rating?.let { GlassMetaPill("★ $it", highlight = true) }
                    (meta.releaseDate ?: movie.year)?.let { GlassMetaPill(it) }
                    meta.duration?.let { GlassMetaPill(it) }
                    if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                }

                // NexTV frosted dark-glass synopsis box
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x6E121318))
                        .border(1.dp, Color(0x2BFFFFFF), RoundedCornerShape(14.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        meta.plot ?: "Ready to stream in $cleanGroup.",
                        color = Color(0xFFE4E7EF), fontSize = 14.sp, lineHeight = 21.sp,
                        maxLines = 5, overflow = TextOverflow.Ellipsis,
                    )
                    val extra = listOfNotNull(
                        meta.genre,
                        meta.cast?.let { "Cast: $it" },
                    ).joinToString("  ·  ")
                    if (extra.isNotBlank()) {
                        Text(extra, color = Color(0xFF9EA5B8), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }

                // NexTV frosted action buttons
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassActionPill(
                        label = if (resumePos > 30_000L) "Resume film" else "Play film",
                        modifier = Modifier.focusRequester(playFocus),
                        icon = Icons.Filled.PlayArrow,
                    ) {
                        nav.go(Route.PlayVod(movie.id, movie.title, movie.year ?: "Film", movie.url, meta.backdrop ?: movie.poster))
                    }
                    GlassActionPill(
                        label = if (inWatchlist) "✓ In my watchlist" else "+ Add to my watchlist",
                    ) {
                        prefs.toggleWatchlist(movie.id)
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// NexTV-style Series Detail Screen (House of the Dragon layout)
// ---------------------------------------------------------------------------

private fun episodeRoute(s: Series, e: Episode) = Route.PlayVod(
    key = episodeKey(s.id, e),
    title = s.title,
    subtitle = "S${e.season} · E${e.episode}",
    url = e.url,
    art = e.still ?: s.poster,
    seriesId = s.id,
)

@Composable
fun SeriesDetailScreen(nav: Navigator, id: String) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val iptv by app.iptv.state.collectAsState()
    val now = rememberNow()
    val series = remember(iptv.library.version, id) { app.iptv.library.seriesById(id) }

    if (series == null) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text("This series isn't in your playlist any more.", color = Color.White, fontSize = 20.sp)
        }
        return
    }

    val cleanTitle = DisplayNames.cleanTitle(series.title)
    val cleanGroup = DisplayNames.cleanGroup(series.group).ifBlank { "Series" }
    val quality = DisplayNames.qualityTag("${series.title} ${series.group}")

    val loaded by produceState<List<Episode>?>(series.episodes.ifEmpty { null }, series.id) {
        value = try { app.iptv.episodes(series) } catch (_: Exception) { emptyList() }
    }
    val meta by produceState(app.iptv.cachedMeta(series.id) ?: MediaMeta(), series.id, loaded) {
        value = app.iptv.cachedMeta(series.id) ?: app.iptv.mediaMeta(series.id)
    }

    val allEpisodes = loaded ?: emptyList()
    val seasons = allEpisodes.map { it.season }.distinct().sorted()
    val lastUrl = prefs.lastEpisode(series.id)
    val resumeTarget = allEpisodes.firstOrNull { it.matches(series.id, lastUrl) } ?: allEpisodes.firstOrNull()
    var seasonPick by remember { mutableStateOf<Int?>(null) }
    val season = seasonPick ?: resumeTarget?.season ?: seasons.firstOrNull() ?: 1
    val episodes = allEpisodes.filter { it.season == season }
    val progress = prefs.resumeList().associateBy { it.key }
    val inWatchlist = prefs.isInWatchlist(series.id)
    val playFocus = remember { FocusRequester() }
    AutoFocus(playFocus, resumeTarget != null)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        DarkBackdropFallback(cleanTitle, Modifier.fillMaxSize())
        val backdrop = meta.backdrop ?: series.poster
        if (!backdrop.isNullOrBlank()) {
            AsyncImage(backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Color(0xF0000000),
                    0.48f to Color(0xBA000000),
                    0.85f to Color(0x2E000000),
                    1f to Color.Transparent,
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color(0x40000000), 0.45f to Color.Transparent, 0.85f to Color(0xE8000000), 1f to Color.Black)
            )
        )

        Column(Modifier.fillMaxSize().padding(horizontal = 52.dp, vertical = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassActionPill("Back", icon = Icons.AutoMirrored.Filled.ArrowBack) { nav.back() }
                Spacer(Modifier.weight(1f))
                Text(clock(now), color = Color(0xCCFFFFFF), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.weight(1f))

            Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    cleanTitle.uppercase(),
                    color = Color.White, fontSize = 46.sp, lineHeight = 48.sp,
                    fontFamily = DisplayFont, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )

                // NexTV frosted metadata pills
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassMetaPill("My library")
                    meta.rating?.let { GlassMetaPill("★ $it", highlight = true) }
                    meta.releaseDate?.let { GlassMetaPill(it) }
                    if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                    if (allEpisodes.isNotEmpty()) {
                        GlassMetaPill("${seasons.size}S · ${allEpisodes.size} eps")
                    }
                }

                // NexTV frosted dark-glass synopsis box
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0x6E121318))
                        .border(1.dp, Color(0x2BFFFFFF), RoundedCornerShape(14.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        meta.plot ?: when {
                            loaded == null -> "Loading episodes and details…"
                            allEpisodes.isEmpty() -> "No episodes available."
                            else -> "$cleanGroup · ${seasons.size} season${if (seasons.size == 1) "" else "s"}, ${allEpisodes.size} episodes."
                        },
                        color = Color(0xFFE4E7EF), fontSize = 13.5.sp, lineHeight = 20.sp,
                        maxLines = 4, overflow = TextOverflow.Ellipsis,
                    )
                    meta.genre?.let {
                        Text(it, color = Color(0xFF9EA5B8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // NexTV frosted action buttons
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (resumeTarget != null) {
                        val label = (if (lastUrl != null) "Resume" else "Season ${resumeTarget.season} episode ${resumeTarget.episode}")
                        GlassActionPill(
                            label = label,
                            modifier = Modifier.focusRequester(playFocus),
                            icon = Icons.Filled.PlayArrow,
                        ) {
                            nav.go(episodeRoute(series, resumeTarget))
                        }
                    }
                    GlassActionPill(
                        label = if (inWatchlist) "✓ In my watchlist" else "+ Add to my watchlist",
                        modifier = if (resumeTarget == null) Modifier.focusRequester(playFocus) else Modifier,
                    ) {
                        prefs.toggleWatchlist(series.id)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Seasons + horizontal 16:9 episode strip
            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(seasons, key = { it }) { s -> Chip("Season $s", s == season) { seasonPick = s } }
            }
            Spacer(Modifier.height(10.dp))
            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                itemsIndexed(episodes) { _, e ->
                    val p = progress[episodeKey(series.id, e)] ?: progress["e:${e.url}"]
                    val cleanEpTitle = DisplayNames.cleanTitle(e.title)
                    WideCard(
                        "E${e.episode} · $cleanEpTitle",
                        if (p != null) "${((p.duration - p.position) / 60_000L).coerceAtLeast(0)} min left" else null,
                        e.still ?: meta.backdrop ?: series.poster,
                        p?.progress,
                        width = 216.dp,
                    ) { nav.go(episodeRoute(series, e)) }
                }
            }
        }
    }
}
