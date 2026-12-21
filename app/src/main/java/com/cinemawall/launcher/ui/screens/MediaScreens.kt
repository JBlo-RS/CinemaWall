package com.cinemawall.launcher.ui.screens

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.data.DisplayNames
import com.cinemawall.launcher.data.Episode
import com.cinemawall.launcher.data.MediaMeta
import com.cinemawall.launcher.data.NetflixTop10Parser
import com.cinemawall.launcher.data.Series
import com.cinemawall.launcher.data.TrailerStream
import com.cinemawall.launcher.data.YouTubeTrailerExtractor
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
import com.cinemawall.launcher.ui.LocalRailFocus
import com.cinemawall.launcher.ui.LocalUpdateBannerFocus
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
import com.cinemawall.launcher.ui.tvFocusable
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

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun MoviesScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val bannerFocus = LocalUpdateBannerFocus.current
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
    // Back from a film lands on the poster you opened, not the top of the list.
    val restoreIdx = remember(group) {
        nav.movieSpot?.takeIf { it.first == group }?.second?.coerceIn(0, (shown.size - 1).coerceAtLeast(0)) ?: 0
    }
    var focusedIdx by remember(group) { mutableIntStateOf(restoreIdx) }
    var focusTarget by remember(group) { mutableIntStateOf(restoreIdx) }
    var refocus by remember { mutableIntStateOf(0) }
    val gridState = remember(group) { LazyGridState(restoreIdx - restoreIdx % 6) }
    val featured = shown[focusedIdx] ?: shown[0]
    val first = remember { FocusRequester() }
    AutoFocus(first, group to refocus)

    // ◀ from the first poster of any row opens the genres list (like Live TV's groups).
    var showGroups by remember { mutableStateOf(false) }
    BackHandler(enabled = showGroups) {
        focusTarget = focusedIdx
        try { first.requestFocus() } catch (_: Exception) {}
        showGroups = false
        refocus++
    }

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
            val railFocus = LocalRailFocus.current
            Column(Modifier.fillMaxSize().padding(start = 80.dp, end = 36.dp, top = 34.dp, bottom = 18.dp)) {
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
                                    modifier = Modifier
                                        .rowFocusItem(groupRF, idx)
                                        .focusProperties {
                                            up = bannerFocus ?: FocusRequester.Cancel
                                            if (idx == 0 && railFocus != null) left = railFocus
                                        },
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
                        columns = GridCells.Fixed(6),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        contentPadding = RowPad,
                        state = gridState,
                        modifier = Modifier.weight(1f).bleed(),
                    ) {
                        items(shown.size) { i ->
                            val m = shown[i] ?: return@items
                            PosterCard(
                                m.title, m.poster, m.year,
                                modifier = (if (i == focusTarget) Modifier.focusRequester(first) else Modifier)
                                    .onPreviewKeyEvent { e ->
                                        if (i % 6 == 0 && e.type == KeyEventType.KeyDown &&
                                            e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                                        ) {
                                            showGroups = true
                                            true
                                        } else false
                                    },
                                width = 166.dp,
                                onFocus = {
                                    focusedIdx = i
                                    nav.movieSpot = group to i
                                },
                            ) { nav.go(Route.MovieDetail(m.id)) }
                        }
                    }
                }
            }

            if (showGroups) {
                VodGroupsDrawer(
                    title = "Movie genres",
                    groups = groups,
                    currentGroup = group,
                    onPick = { g ->
                        showGroups = false
                        if (g == group) {
                            focusTarget = focusedIdx
                            refocus++
                        } else {
                            group = g
                            nav.movieGroup = g
                        }
                    },
                    onOpenSidebar = {
                        showGroups = false
                        try { railFocus?.requestFocus() } catch (_: Exception) {}
                    },
                    onLeave = { showGroups = false },
                )
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SeriesScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val bannerFocus = LocalUpdateBannerFocus.current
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
    // Back from a series lands on the poster you opened, not the top of the list.
    val restoreIdx = remember(group) {
        nav.seriesSpot?.takeIf { it.first == group }?.second?.coerceIn(0, (shown.size - 1).coerceAtLeast(0)) ?: 0
    }
    var focusedIdx by remember(group) { mutableIntStateOf(restoreIdx) }
    var focusTarget by remember(group) { mutableIntStateOf(restoreIdx) }
    var refocus by remember { mutableIntStateOf(0) }
    val gridState = remember(group) { LazyGridState(restoreIdx - restoreIdx % 6) }
    val featured = shown[focusedIdx] ?: shown[0]
    val first = remember { FocusRequester() }
    AutoFocus(first, group to refocus)

    // ◀ from the first poster of any row opens the genres list (like Live TV's groups).
    var showGroups by remember { mutableStateOf(false) }
    BackHandler(enabled = showGroups) {
        focusTarget = focusedIdx
        try { first.requestFocus() } catch (_: Exception) {}
        showGroups = false
        refocus++
    }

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
            val railFocus = LocalRailFocus.current
            Column(Modifier.fillMaxSize().padding(start = 80.dp, end = 36.dp, top = 34.dp, bottom = 18.dp)) {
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
                                    modifier = Modifier
                                        .rowFocusItem(groupRF, idx)
                                        .focusProperties {
                                            up = bannerFocus ?: FocusRequester.Cancel
                                            if (idx == 0 && railFocus != null) left = railFocus
                                        },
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
                        columns = GridCells.Fixed(6),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        contentPadding = RowPad,
                        state = gridState,
                        modifier = Modifier.weight(1f).bleed(),
                    ) {
                        items(shown.size) { i ->
                            val s = shown[i] ?: return@items
                            PosterCard(
                                s.title, s.poster, if (s.episodeCount == 0) null else "${s.episodeCount} eps",
                                modifier = (if (i == focusTarget) Modifier.focusRequester(first) else Modifier)
                                    .onPreviewKeyEvent { e ->
                                        if (i % 6 == 0 && e.type == KeyEventType.KeyDown &&
                                            e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                                        ) {
                                            showGroups = true
                                            true
                                        } else false
                                    },
                                width = 166.dp,
                                onFocus = {
                                    focusedIdx = i
                                    nav.seriesSpot = group to i
                                },
                            ) { nav.go(Route.SeriesDetail(s.id)) }
                        }
                    }
                }
            }

            if (showGroups) {
                VodGroupsDrawer(
                    title = "Series genres",
                    groups = groups,
                    currentGroup = group,
                    onPick = { g ->
                        showGroups = false
                        if (g == group) {
                            focusTarget = focusedIdx
                            refocus++
                        } else {
                            group = g
                            nav.seriesGroup = g
                        }
                    },
                    onOpenSidebar = {
                        showGroups = false
                        try { railFocus?.requestFocus() } catch (_: Exception) {}
                    },
                    onLeave = { showGroups = false },
                )
            }
        }
    }
}

/** Genres list that slides over Movies / Series, opened with ◀ from the first poster of a row. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun VodGroupsDrawer(
    title: String,
    groups: List<String>,
    currentGroup: String,
    onPick: (String) -> Unit,
    onOpenSidebar: () -> Unit,
    onLeave: () -> Unit,
) {
    val activeIdx = groups.indexOf(currentGroup).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (activeIdx - 2).coerceAtLeast(0))
    val first = remember { FocusRequester() }
    AutoFocus(first)
    var hadFocus by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color(0x99000000))) {
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 82.dp, top = 24.dp, bottom = 24.dp)
                .width(370.dp)
                .fillMaxHeight()
                // ◀ again moves directly to the active tab in the side menu (closing this).
                .onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown &&
                        e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                    ) {
                        onOpenSidebar()
                        true
                    } else false
                }
                .onFocusChanged { if (it.hasFocus) hadFocus = true else if (hadFocus) onLeave() }
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xF2101118))
                .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(20.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title.uppercase(), color = Color(0xFF9EA5B8), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(groups, key = { _, g -> g }) { i, g ->
                    val selected = g == currentGroup
                    var focused by remember { mutableStateOf(false) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(46.dp)
                            .then(if (i == activeIdx) Modifier.focusRequester(first) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .tvFocusable(RoundedCornerShape(10.dp), scale = 1.02f, ring = false) { onPick(g) }
                            .background(
                                when {
                                    focused -> Color.White
                                    selected -> Color(0x2BFFFFFF)
                                    else -> Color(0xFF191B24)
                                }
                            )
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            DisplayNames.cleanGroup(g),
                            color = if (focused) Color.Black else Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (selected) {
                            Text("✓", color = if (focused) Color.Black else LocalCw.current.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Text("Press Back to close  ·  ◀ from the first poster of a row to reopen", color = Color(0xFF7D8496), fontSize = 11.sp)
        }
    }
}

// ---------------------------------------------------------------------------
// Nuvio-style Detail Building Blocks (Action Bar, Auto-Trailer, Circular Cast)
// ---------------------------------------------------------------------------

@Composable
private fun NuvioPlayButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = if (focused) Color.White else Color(0xD9D4E6FF)
    val fg = Color(0xFF0A0F1A)
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(50), scale = 1.07f, ring = false, onClick = onClick)
            .background(bg)
            .height(48.dp)
            .padding(horizontal = 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Filled.PlayArrow, null, tint = fg, modifier = Modifier.size(22.dp))
        Text(label, color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun NuvioCircleButton(
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable (Color) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> Color.White
        active -> Color(0x554D9BFF)
        else -> Color(0x36FFFFFF)
    }
    val fg = if (focused) Color(0xFF0A0F1A) else Color.White
    Box(
        modifier
            .size(48.dp)
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(CircleShape, scale = 1.10f, ring = false, onClick = onClick)
            .background(bg)
            .border(1.dp, if (focused) Color.White else Color(0x33FFFFFF), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        content(fg)
    }
}

@Composable
private fun EyeGlyph(tint: Color, slashed: Boolean) {
    Canvas(Modifier.size(20.dp)) {
        val s = Stroke(width = 1.8.dp.toPx())
        val cy = size.height / 2f
        val p = Path().apply {
            moveTo(1.5.dp.toPx(), cy)
            quadraticTo(size.width / 2f, 2.dp.toPx(), size.width - 1.5.dp.toPx(), cy)
            quadraticTo(size.width / 2f, size.height - 2.dp.toPx(), 1.5.dp.toPx(), cy)
            close()
        }
        drawPath(p, tint, style = s)
        drawCircle(tint, radius = 3.dp.toPx(), center = Offset(size.width / 2f, cy))
        if (slashed) {
            drawLine(tint, Offset(3.dp.toPx(), 3.dp.toPx()), Offset(size.width - 3.dp.toPx(), size.height - 3.dp.toPx()), strokeWidth = 1.8.dp.toPx())
        }
    }
}

@Composable
private fun TrailerGlyph(tint: Color, playing: Boolean, muted: Boolean) {
    Canvas(Modifier.size(20.dp)) {
        val s = Stroke(width = 1.7.dp.toPx())
        drawRoundRect(
            tint,
            topLeft = Offset(1.dp.toPx(), 3.5.dp.toPx()),
            size = Size(size.width - 2.dp.toPx(), size.height - 7.dp.toPx()),
            cornerRadius = CornerRadius(4.dp.toPx()),
            style = s,
        )
        val tri = Path().apply {
            moveTo(8.dp.toPx(), 7.dp.toPx())
            lineTo(14.dp.toPx(), size.height / 2f)
            lineTo(8.dp.toPx(), size.height - 7.dp.toPx())
            close()
        }
        drawPath(tri, tint)
        if (playing && !muted) {
            drawCircle(Color(0xFF4ADE80), radius = 2.6.dp.toPx(), center = Offset(size.width - 2.5.dp.toPx(), 3.5.dp.toPx()))
        }
    }
}

@Composable
private fun RatingPillBadge(rating: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFFF5C518))
                .padding(horizontal = 6.dp, vertical = 1.5.dp)
        ) {
            Text("TMDB", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.2.sp)
        }
        Text(rating, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun NuvioDetailLogoOrTitle(title: String, logoUrl: String, detailsLoaded: Boolean) {
    // Show the title logo once it has actually downloaded (fading in), instead of
    // flashing the title as plain text first. Plain text is only used when there
    // is no logo, the logo fails, or the details take more than 2.5 s to arrive.
    var waitedLong by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(2_500)
        waitedLong = true
    }
    var logoState by remember(logoUrl) { mutableIntStateOf(0) } // 0 loading, 1 shown, 2 failed
    val showText = when {
        logoUrl.isNotBlank() -> logoState == 2
        else -> detailsLoaded || waitedLong
    }
    val logoAlpha by animateFloatAsState(if (logoState == 1) 1f else 0f, tween(350), label = "logoFade")
    val textAlpha by animateFloatAsState(if (showText) 1f else 0f, tween(350), label = "titleFade")
    Box(Modifier.heightIn(min = 88.dp), contentAlignment = Alignment.BottomStart) {
        if (logoUrl.isNotBlank() && logoState != 2) {
            AsyncImage(
                model = logoUrl,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                onSuccess = { logoState = 1 },
                onError = { logoState = 2 },
                modifier = Modifier.heightIn(max = 88.dp).widthIn(max = 420.dp).alpha(logoAlpha),
            )
        }
        if (showText) {
            Text(
                title.uppercase(),
                color = Color(0xFFEAF2FF), fontSize = 42.sp, lineHeight = 46.sp,
                fontFamily = DisplayFont, fontWeight = FontWeight.Black, letterSpacing = 4.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alpha(textAlpha),
            )
        }
    }
}

@Composable
private fun SectionTabLabel(label: String, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val color = when {
        focused -> Color.White
        selected -> Color.White
        else -> Color(0x88D0D8E8)
    }
    Text(
        label,
        color = color,
        fontSize = 18.sp,
        fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(8.dp), scale = 1.04f, ring = focused, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun CastCarousel(cast: List<NetflixTop10Parser.CastMember>, fallbackNames: String?) {
    val members = remember(cast, fallbackNames) {
        if (cast.isNotEmpty()) cast
        else fallbackNames.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(10)
            .map { NetflixTop10Parser.CastMember(name = it) }
    }
    if (members.isEmpty()) {
        Text("Cast details will appear once loaded from TMDB.", color = Color(0x99D0D8E8), fontSize = 14.sp)
        return
    }
    LazyRow(
        modifier = Modifier.bleed(),
        contentPadding = RowPad,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        itemsIndexed(members, key = { i, c -> "${c.name}-$i" }) { _, person ->
            Column(
                Modifier.width(120.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier
                        .size(108.dp)
                        .tvFocusable(CircleShape, scale = 1.08f, ring = true) {}
                        .background(Color(0xFF1D4F91))
                        .border(1.5.dp, Color(0x33FFFFFF), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (person.photo.isNotBlank()) {
                        AsyncImage(
                            model = person.photo,
                            contentDescription = person.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                        )
                    } else {
                        Text(
                            person.name.take(1).uppercase(),
                            color = Color.White,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Text(
                    person.name,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                if (person.character.isNotBlank()) {
                    Text(
                        person.character,
                        color = Color(0x99C8D4E8),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailBackdropWithAutoTrailer(
    backdropUrl: String?,
    seed: String,
    trailerKey: String,
    trailerRequested: Boolean,
    trailerMuted: Boolean,
    onTrailerState: (playing: Boolean) -> Unit,
    onTrailerEnded: () -> Unit,
    shadeAlpha: Float = 1f,
) {
    var stream by remember(trailerKey) { mutableStateOf<TrailerStream?>(null) }
    var videoReady by remember(trailerKey) { mutableStateOf(false) }
    var failNote by remember(trailerKey) { mutableStateOf(false) }
    LaunchedEffect(failNote) {
        if (failNote) {
            delay(6_000)
            failNote = false
        }
    }

    // Auto-start trailer after idling 4 seconds on the detail screen (or immediately if user clicked Trailer)
    LaunchedEffect(trailerKey, trailerRequested) {
        videoReady = false
        if (trailerKey.isBlank()) {
            stream = null
            onTrailerState(false)
            return@LaunchedEffect
        }
        if (!trailerRequested) {
            delay(4_000)
        }
        val resolved = YouTubeTrailerExtractor.resolve(trailerKey)
        stream = resolved
        if (resolved == null) {
            onTrailerState(false)
            failNote = true
        }
    }

    val backdropAlpha by animateFloatAsState(
        targetValue = if (videoReady) 0f else 1f,
        animationSpec = tween(durationMillis = 650),
        label = "trailerCrossfade",
    )

    Box(Modifier.fillMaxSize().background(Color(0xFF060A12))) {
        val activeStream = stream
        if (activeStream != null) {
            TrailerBackgroundPlayer(
                stream = activeStream,
                muted = trailerMuted,
                modifier = Modifier.fillMaxSize(),
                onReady = { ready ->
                    videoReady = ready
                    onTrailerState(ready)
                },
                onEnded = {
                    videoReady = false
                    stream = null
                    onTrailerState(false)
                    onTrailerEnded()
                },
                onFailed = { failNote = true },
            )
        }

        Box(Modifier.fillMaxSize().alpha(backdropAlpha)) {
            DarkBackdropFallback(seed, Modifier.fillMaxSize())
            if (!backdropUrl.isNullOrBlank()) {
                AsyncImage(backdropUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }

        // Nuvio cinematic dark-blue/black vignette scrim so hero text stays crisp over video or art
        Box(
            Modifier.fillMaxSize().alpha(shadeAlpha).background(
                Brush.horizontalGradient(
                    0f to Color(0xEB070C18),
                    0.44f to Color(0xA6070C18),
                    0.78f to Color(0x33070C18),
                    1f to Color(0x1A070C18),
                )
            )
        )
        Box(
            Modifier.fillMaxSize().alpha(shadeAlpha).background(
                Brush.verticalGradient(
                    0f to Color(0x4D070C18),
                    0.42f to Color.Transparent,
                    0.80f to Color(0xD9070C18),
                    1f to Color(0xF7070C18),
                )
            )
        )

        // Say so when a trailer can't play, instead of silently showing nothing.
        if (failNote) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 32.dp)
                    .clip(RoundedCornerShape(50)).background(Color(0xCC0E1626))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    "Trailer unavailable · details in Settings › About",
                    color = Color(0xFFD0D8E8), fontSize = 13.sp,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Nuvio-style Movie Detail Screen (Full-bleed + Auto-Trailer + Circular Cast)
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
    val knownTmdbId = remember(movie.id) { app.top10.knownTmdbIdForMovie(movie.id) }
    val tmdb by produceState(
        app.top10.cachedDetail("movie", cleanTitle, movie.year, knownTmdbId),
        movie.id,
        cleanTitle,
        knownTmdbId,
    ) {
        if (value == null) value = app.top10.fetchDetail("movie", cleanTitle, movie.year, knownTmdbId)
    }

    val resumePos = prefs.resumePosition(movie.id)
    val inWatchlist = prefs.isInWatchlist(movie.id)
    val isWatched = prefs.isWatched(movie.id)
    val playFocus = remember { FocusRequester() }
    AutoFocus(playFocus)

    var trailerEnabled by remember { mutableStateOf(true) }
    var trailerRequested by remember { mutableStateOf(false) }
    var trailerPlaying by remember { mutableStateOf(false) }
    var trailerMuted by remember { mutableStateOf(false) }
    var detailTab by remember { mutableIntStateOf(0) } // 0 = Creator and Cast, 1 = Trailer

    // Full-screen trailer: once the picture is showing, the text and shading
    // fade away. Back stops the trailer and brings everything back; any other
    // button shows the text again for a few seconds without stopping it.
    var revealToken by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(revealToken) {
        if (revealToken > 0) {
            revealed = true
            delay(6_000)
            revealed = false
        }
    }
    val theatre = trailerPlaying && !revealed
    val textAlpha by animateFloatAsState(if (theatre) 0f else 1f, tween(700), label = "trailerTheatre")
    BackHandler(enabled = trailerPlaying) {
        trailerEnabled = false
        trailerRequested = false
        trailerPlaying = false
        revealed = false
    }
    val theatreKeys = Modifier.onPreviewKeyEvent { e ->
        if (!trailerPlaying || e.type != KeyEventType.KeyDown || e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            false
        } else {
            revealToken++
            theatre // while hidden, the first press only brings the text back
        }
    }

    val backdrop = tmdb?.backdrop?.ifBlank { null } ?: meta.backdrop ?: movie.poster
    val logoUrl = tmdb?.logo.orEmpty()
    val trailerKey = if (trailerEnabled) tmdb?.trailerKey.orEmpty() else ""
    val director = tmdb?.director.orEmpty()
    val synopsis = tmdb?.synopsis?.ifBlank { null } ?: meta.plot ?: "Ready to stream in $cleanGroup."
    val genres = tmdb?.genres?.ifBlank { null } ?: meta.genre?.replace(", ", " • ").orEmpty()
    val releaseDate = tmdb?.releaseDate?.ifBlank { null } ?: meta.releaseDate ?: movie.year.orEmpty()
    val rating = tmdb?.rating?.ifBlank { null } ?: meta.rating.orEmpty()
    val runtime = tmdb?.runtime?.ifBlank { null } ?: meta.duration.orEmpty()
    val countries = tmdb?.countries.orEmpty()

    Box(Modifier.fillMaxSize().background(Color(0xFF060A12)).then(theatreKeys)) {
        DetailBackdropWithAutoTrailer(
            backdropUrl = backdrop,
            seed = cleanTitle,
            trailerKey = trailerKey,
            trailerRequested = trailerRequested,
            trailerMuted = trailerMuted,
            onTrailerState = { trailerPlaying = it },
            onTrailerEnded = { trailerRequested = false },
            shadeAlpha = textAlpha,
        )

        Column(
            Modifier
                .fillMaxSize()
                .alpha(textAlpha)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 56.dp, vertical = 30.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassActionPill("Back", icon = Icons.AutoMirrored.Filled.ArrowBack) { nav.back() }
                Spacer(Modifier.weight(1f))
                if (trailerPlaying) {
                    GlassMetaPill(if (trailerMuted) "Trailer playing · Muted" else "Trailer playing", highlight = true)
                    Spacer(Modifier.width(14.dp))
                }
                Text(clock(now), color = Color(0xCCFFFFFF), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(225.dp))

            Column(Modifier.widthIn(max = 650.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                NuvioDetailLogoOrTitle(cleanTitle, logoUrl, detailsLoaded = tmdb != null)

                // Nuvio-style circular + pill action bar
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NuvioPlayButton(
                        label = if (resumePos > 30_000L) "Resume" else "Play",
                        modifier = Modifier.focusRequester(playFocus),
                    ) {
                        trailerEnabled = false
                        nav.go(Route.PlayVod(movie.id, movie.title, movie.year ?: "Film", movie.url, backdrop))
                    }
                    NuvioCircleButton(active = inWatchlist, onClick = { prefs.toggleWatchlist(movie.id) }) { fg ->
                        Icon(if (inWatchlist) Icons.Filled.Check else Icons.Filled.Add, null, tint = fg, modifier = Modifier.size(22.dp))
                    }
                    NuvioCircleButton(active = isWatched, onClick = { prefs.toggleWatched(movie.id) }) { fg ->
                        EyeGlyph(fg, slashed = !isWatched)
                    }
                    if (!tmdb?.trailerKey.isNullOrBlank()) {
                        NuvioCircleButton(
                            active = trailerPlaying,
                            onClick = {
                                if (!trailerEnabled || !trailerPlaying) {
                                    trailerEnabled = true
                                    trailerMuted = false
                                    trailerRequested = true
                                } else {
                                    trailerMuted = !trailerMuted
                                }
                            },
                        ) { fg ->
                            TrailerGlyph(fg, playing = trailerPlaying, muted = trailerMuted)
                        }
                    }
                }

                if (director.isNotBlank()) {
                    Text(
                        "Director: $director",
                        color = Color(0xFFD6E4FF),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                Text(
                    synopsis,
                    color = Color(0xFFF0F4FA),
                    fontSize = 14.5.sp,
                    lineHeight = 21.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )

                // Primary metadata row: Genres • Date • TMDB Rating
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val primaryMeta = listOf(genres, releaseDate).filter { it.isNotBlank() }.joinToString("  •  ")
                    if (primaryMeta.isNotBlank()) {
                        Text(primaryMeta, color = Color(0xFFD4DCEE), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    if (rating.isNotBlank()) {
                        RatingPillBadge(rating)
                    }
                }

                // Secondary metadata row: Runtime • Countries • Quality
                val secondaryMeta = listOf(runtime, countries).filter { it.isNotBlank() }.joinToString("  •  ")
                if (secondaryMeta.isNotBlank() || quality.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (secondaryMeta.isNotBlank()) {
                            Text(secondaryMeta, color = Color(0xFFB4C0D8), fontSize = 12.5.sp)
                        }
                        if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                    }
                }
            }

            Spacer(Modifier.height(34.dp))

            // Scrollable Nuvio lower section: Creator and Cast | Trailer
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTabLabel("Creator and Cast", selected = detailTab == 0) { detailTab = 0 }
                Text("|", color = Color(0x55FFFFFF), fontSize = 18.sp)
                SectionTabLabel("Trailer", selected = detailTab == 1) { detailTab = 1 }
            }
            Spacer(Modifier.height(16.dp))

            if (detailTab == 0) {
                CastCarousel(tmdb?.cast.orEmpty(), meta.cast)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (tmdb?.trailerKey.isNullOrBlank()) {
                        Text("No official trailer found on TMDB for this title.", color = Color(0x99D0D8E8), fontSize = 14.sp)
                    } else {
                        GlassActionPill(
                            label = if (trailerPlaying) (if (trailerMuted) "Unmute trailer" else "Mute trailer") else "Play trailer now",
                            icon = Icons.Filled.PlayArrow,
                        ) {
                            if (trailerPlaying) {
                                trailerMuted = !trailerMuted
                            } else {
                                trailerEnabled = true
                                trailerMuted = false
                                trailerRequested = true
                            }
                        }
                        if (trailerPlaying) {
                            GlassActionPill("Stop trailer") {
                                trailerEnabled = false
                                trailerRequested = false
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(36.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// Nuvio-style Series Detail Screen (Auto-Trailer + Episodes + Circular Cast)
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
    val knownTmdbId = remember(series.id) { app.top10.knownTmdbIdForSeries(series.id) }
    val tmdb by produceState(
        app.top10.cachedDetail("tv", cleanTitle, null, knownTmdbId),
        series.id,
        cleanTitle,
        knownTmdbId,
    ) {
        if (value == null) value = app.top10.fetchDetail("tv", cleanTitle, null, knownTmdbId)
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
    val isWatched = prefs.isWatched(series.id)
    val playFocus = remember { FocusRequester() }
    AutoFocus(playFocus, resumeTarget != null)

    var trailerEnabled by remember { mutableStateOf(true) }
    var trailerRequested by remember { mutableStateOf(false) }
    var trailerPlaying by remember { mutableStateOf(false) }
    var trailerMuted by remember { mutableStateOf(false) }
    var detailTab by remember { mutableIntStateOf(0) } // 0 = Episodes, 1 = Creator and Cast, 2 = Trailer

    // Full-screen trailer: once the picture is showing, the text and shading
    // fade away. Back stops the trailer and brings everything back; any other
    // button shows the text again for a few seconds without stopping it.
    var revealToken by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }
    LaunchedEffect(revealToken) {
        if (revealToken > 0) {
            revealed = true
            delay(6_000)
            revealed = false
        }
    }
    val theatre = trailerPlaying && !revealed
    val textAlpha by animateFloatAsState(if (theatre) 0f else 1f, tween(700), label = "trailerTheatre")
    BackHandler(enabled = trailerPlaying) {
        trailerEnabled = false
        trailerRequested = false
        trailerPlaying = false
        revealed = false
    }
    val theatreKeys = Modifier.onPreviewKeyEvent { e ->
        if (!trailerPlaying || e.type != KeyEventType.KeyDown || e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            false
        } else {
            revealToken++
            theatre // while hidden, the first press only brings the text back
        }
    }

    val backdrop = tmdb?.backdrop?.ifBlank { null } ?: meta.backdrop ?: series.poster
    val logoUrl = tmdb?.logo.orEmpty()
    val trailerKey = if (trailerEnabled) tmdb?.trailerKey.orEmpty() else ""
    val creator = tmdb?.director.orEmpty()
    val synopsis = tmdb?.synopsis?.ifBlank { null } ?: meta.plot ?: when {
        loaded == null -> "Loading episodes and details…"
        allEpisodes.isEmpty() -> "No episodes available."
        else -> "$cleanGroup · ${seasons.size} season${if (seasons.size == 1) "" else "s"}, ${allEpisodes.size} episodes."
    }
    val genres = tmdb?.genres?.ifBlank { null } ?: meta.genre?.replace(", ", " • ").orEmpty()
    val releaseDate = tmdb?.releaseDate?.ifBlank { null } ?: meta.releaseDate.orEmpty()
    val rating = tmdb?.rating?.ifBlank { null } ?: meta.rating.orEmpty()
    val runtime = tmdb?.runtime.orEmpty()
    val countries = tmdb?.countries.orEmpty()

    Box(Modifier.fillMaxSize().background(Color(0xFF060A12)).then(theatreKeys)) {
        DetailBackdropWithAutoTrailer(
            backdropUrl = backdrop,
            seed = cleanTitle,
            trailerKey = trailerKey,
            trailerRequested = trailerRequested,
            trailerMuted = trailerMuted,
            onTrailerState = { trailerPlaying = it },
            onTrailerEnded = { trailerRequested = false },
            shadeAlpha = textAlpha,
        )

        Column(
            Modifier
                .fillMaxSize()
                .alpha(textAlpha)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 56.dp, vertical = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassActionPill("Back", icon = Icons.AutoMirrored.Filled.ArrowBack) { nav.back() }
                Spacer(Modifier.weight(1f))
                if (trailerPlaying) {
                    GlassMetaPill(if (trailerMuted) "Trailer playing · Muted" else "Trailer playing", highlight = true)
                    Spacer(Modifier.width(14.dp))
                }
                Text(clock(now), color = Color(0xCCFFFFFF), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(170.dp))

            Column(Modifier.widthIn(max = 650.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                NuvioDetailLogoOrTitle(cleanTitle, logoUrl, detailsLoaded = tmdb != null)

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (resumeTarget != null) {
                        val label = if (lastUrl != null) "Resume · S${resumeTarget.season}E${resumeTarget.episode}" else "Play · S${resumeTarget.season}E${resumeTarget.episode}"
                        NuvioPlayButton(
                            label = label,
                            modifier = Modifier.focusRequester(playFocus),
                        ) {
                            trailerEnabled = false
                            nav.go(episodeRoute(series, resumeTarget))
                        }
                    }
                    NuvioCircleButton(
                        active = inWatchlist,
                        modifier = if (resumeTarget == null) Modifier.focusRequester(playFocus) else Modifier,
                        onClick = { prefs.toggleWatchlist(series.id) },
                    ) { fg ->
                        Icon(if (inWatchlist) Icons.Filled.Check else Icons.Filled.Add, null, tint = fg, modifier = Modifier.size(22.dp))
                    }
                    NuvioCircleButton(active = isWatched, onClick = { prefs.toggleWatched(series.id) }) { fg ->
                        EyeGlyph(fg, slashed = !isWatched)
                    }
                    if (!tmdb?.trailerKey.isNullOrBlank()) {
                        NuvioCircleButton(
                            active = trailerPlaying,
                            onClick = {
                                if (!trailerEnabled || !trailerPlaying) {
                                    trailerEnabled = true
                                    trailerMuted = false
                                    trailerRequested = true
                                } else {
                                    trailerMuted = !trailerMuted
                                }
                            },
                        ) { fg ->
                            TrailerGlyph(fg, playing = trailerPlaying, muted = trailerMuted)
                        }
                    }
                }

                if (creator.isNotBlank()) {
                    Text(
                        "Creator: $creator",
                        color = Color(0xFFD6E4FF),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                Text(
                    synopsis,
                    color = Color(0xFFF0F4FA),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val primaryMeta = listOf(genres, releaseDate).filter { it.isNotBlank() }.joinToString("  •  ")
                    if (primaryMeta.isNotBlank()) {
                        Text(primaryMeta, color = Color(0xFFD4DCEE), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    if (rating.isNotBlank()) RatingPillBadge(rating)
                }

                val epInfo = if (allEpisodes.isNotEmpty()) "${seasons.size} Season${if (seasons.size == 1) "" else "s"} · ${allEpisodes.size} Episodes" else ""
                val secondaryMeta = listOf(epInfo, runtime, countries).filter { it.isNotBlank() }.joinToString("  •  ")
                if (secondaryMeta.isNotBlank() || quality.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (secondaryMeta.isNotBlank()) {
                            Text(secondaryMeta, color = Color(0xFFB4C0D8), fontSize = 12.5.sp)
                        }
                        if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                    }
                }
            }

            Spacer(Modifier.height(26.dp))

            // Scrollable Nuvio lower tabs: Episodes | Creator and Cast | Trailer
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionTabLabel("Episodes", selected = detailTab == 0) { detailTab = 0 }
                Text("|", color = Color(0x55FFFFFF), fontSize = 18.sp)
                SectionTabLabel("Creator and Cast", selected = detailTab == 1) { detailTab = 1 }
                Text("|", color = Color(0x55FFFFFF), fontSize = 18.sp)
                SectionTabLabel("Trailer", selected = detailTab == 2) { detailTab = 2 }
            }
            Spacer(Modifier.height(14.dp))

            when (detailTab) {
                0 -> {
                    LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(seasons, key = { it }) { s -> Chip("Season $s", s == season) { seasonPick = s } }
                    }
                    Spacer(Modifier.height(12.dp))
                    LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(episodes) { _, e ->
                            val p = progress[episodeKey(series.id, e)] ?: progress["e:${e.url}"]
                            val cleanEpTitle = DisplayNames.cleanTitle(e.title)
                            WideCard(
                                "E${e.episode} · $cleanEpTitle",
                                if (p != null) "${((p.duration - p.position) / 60_000L).coerceAtLeast(0)} min left" else null,
                                e.still ?: backdrop,
                                p?.progress,
                                width = 228.dp,
                            ) {
                                trailerEnabled = false
                                nav.go(episodeRoute(series, e))
                            }
                        }
                    }
                }
                1 -> CastCarousel(tmdb?.cast.orEmpty(), meta.cast)
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (tmdb?.trailerKey.isNullOrBlank()) {
                            Text("No official trailer found on TMDB for this show.", color = Color(0x99D0D8E8), fontSize = 14.sp)
                        } else {
                            GlassActionPill(
                                label = if (trailerPlaying) (if (trailerMuted) "Unmute trailer" else "Mute trailer") else "Play trailer now",
                                icon = Icons.Filled.PlayArrow,
                            ) {
                                if (trailerPlaying) {
                                    trailerMuted = !trailerMuted
                                } else {
                                    trailerEnabled = true
                                    trailerMuted = false
                                    trailerRequested = true
                                }
                            }
                            if (trailerPlaying) {
                                GlassActionPill("Stop trailer") {
                                    trailerEnabled = false
                                    trailerRequested = false
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(36.dp))
        }
    }
}
