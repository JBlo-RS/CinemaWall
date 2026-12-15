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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.cinemawall.launcher.data.Series
import com.cinemawall.launcher.data.episodeKey
import com.cinemawall.launcher.data.matches
import com.cinemawall.launcher.ui.AppShell
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.Chip
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.EmptyNote
import com.cinemawall.launcher.ui.Eyebrow
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.PosterCard
import com.cinemawall.launcher.ui.QualityBadge
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.SceneArt
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.WideCard
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow

/** Full-width NexTV / Netflix cinematic banner showing the focused film or series. */
@Composable
private fun CinemaHero(
    eyebrow: String,
    title: String,
    quality: String,
    meta: String,
    poster: String?,
) {
    val cw = LocalCw.current
    val cleanTitle = DisplayNames.cleanTitle(title)
    Box(
        Modifier.fillMaxWidth().height(216.dp).clip(RoundedCornerShape(22.dp))
            .border(1.dp, Color(0x1CFFFFFF), RoundedCornerShape(22.dp))
    ) {
        SceneArt(cleanTitle, Modifier.fillMaxSize())
        if (!poster.isNullOrBlank()) {
            AsyncImage(
                poster, null,
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(360.dp),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to cw.tint.copy(alpha = 0.98f),
                    0.52f to cw.tint.copy(alpha = 0.85f),
                    0.82f to cw.tint.copy(alpha = 0.25f),
                    1f to Color.Transparent,
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.5f to Color.Transparent, 1f to cw.tint.copy(alpha = 0.85f))
            )
        )
        Column(
            Modifier.align(Alignment.CenterStart).padding(horizontal = 36.dp).widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Eyebrow(DisplayNames.cleanGroup(eyebrow))
                if (quality.isNotEmpty()) QualityBadge(quality)
            }
            Text(
                cleanTitle, color = Color.White, fontSize = 38.sp, lineHeight = 42.sp,
                fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(meta, color = cw.text2, fontSize = 15.sp, maxLines = 1)
        }
    }
}

@Composable
fun MoviesScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val lib = iptv.library
    val groups = remember(lib) { (listOf("All") + lib.movieGroups).distinct() }
    var group by remember { mutableStateOf("All") }
    val shown = remember(lib.version, group) { app.iptv.library.movies(group.takeIf { it != "All" }) }
    var focusedIdx by remember { mutableIntStateOf(0) }
    val featured = shown[focusedIdx] ?: shown[0]
    val first = remember { FocusRequester() }
    AutoFocus(first, group)

    AppShell(
        current = Tab.Movies,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        Column(Modifier.fillMaxSize().padding(start = 32.dp, end = 36.dp, top = 28.dp, bottom = 20.dp)) {
            if (lib.movies == 0) {
                Text("Movies", color = Color.White, fontSize = 30.sp, fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(18.dp))
                EmptyNote(
                    if (iptv.loading) "Loading films…" else "No films yet",
                    "Films appear here when your IPTV playlist includes video on demand (VOD).",
                )
            } else {
                CinemaHero(
                    eyebrow = featured?.group?.ifBlank { null } ?: "Film",
                    title = featured?.title ?: "",
                    quality = featured?.let { DisplayNames.qualityTag("${it.title} ${it.group}") }.orEmpty(),
                    meta = listOfNotNull(featured?.year, "Press OK to watch").joinToString("  ·  "),
                    poster = featured?.poster,
                )
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Movies", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text("  · ${shown.size}", color = cw.muted, fontSize = 15.sp)
                    Spacer(Modifier.width(22.dp))
                    LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(groups, key = { it }) { g -> Chip(DisplayNames.cleanGroup(g), g == group) { group = g; focusedIdx = 0 } }
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(7),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = RowPad,
                    modifier = Modifier.weight(1f).bleed(),
                ) {
                    items(shown.size) { i ->
                        val m = shown[i] ?: return@items
                        PosterCard(
                            m.title, m.poster, m.year,
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                            width = 136.dp,
                            onFocus = { focusedIdx = i },
                        ) { nav.go(Route.PlayVod(m.id, m.title, m.year ?: "Film", m.url, m.poster)) }
                    }
                }
            }
        }
    }
}

@Composable
fun SeriesScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val lib = iptv.library
    val groups = remember(lib) { (listOf("All") + lib.seriesGroups).distinct() }
    var group by remember { mutableStateOf("All") }
    val shown = remember(lib.version, group) { app.iptv.library.series(group.takeIf { it != "All" }) }
    var focusedIdx by remember { mutableIntStateOf(0) }
    val featured = shown[focusedIdx] ?: shown[0]
    val first = remember { FocusRequester() }
    AutoFocus(first, group)

    AppShell(
        current = Tab.Series,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        Column(Modifier.fillMaxSize().padding(start = 32.dp, end = 36.dp, top = 28.dp, bottom = 20.dp)) {
            if (lib.series == 0) {
                Text("Series", color = Color.White, fontSize = 30.sp, fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(18.dp))
                EmptyNote(
                    if (iptv.loading) "Loading series…" else "No series yet",
                    "Series appear here when your IPTV playlist includes TV shows with episode numbers.",
                )
            } else {
                CinemaHero(
                    eyebrow = featured?.group?.ifBlank { null } ?: "Series",
                    title = featured?.title ?: "",
                    quality = featured?.let { DisplayNames.qualityTag("${it.title} ${it.group}") }.orEmpty(),
                    meta = featured?.let {
                        if (it.episodeCount == 0) "Press OK for episodes"
                        else "${it.episodeCount} episodes  ·  Press OK for episodes"
                    } ?: "",
                    poster = featured?.poster,
                )
                Spacer(Modifier.height(18.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Series", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text("  · ${shown.size}", color = cw.muted, fontSize = 15.sp)
                    Spacer(Modifier.width(22.dp))
                    LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(groups, key = { it }) { g -> Chip(DisplayNames.cleanGroup(g), g == group) { group = g; focusedIdx = 0 } }
                    }
                }
                Spacer(Modifier.height(12.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(7),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = RowPad,
                    modifier = Modifier.weight(1f).bleed(),
                ) {
                    items(shown.size) { i ->
                        val s = shown[i] ?: return@items
                        PosterCard(
                            s.title, s.poster, if (s.episodeCount == 0) null else "${s.episodeCount} eps",
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                            width = 136.dp,
                            onFocus = { focusedIdx = i },
                        ) { nav.go(Route.SeriesDetail(s.id)) }
                    }
                }
            }
        }
    }
}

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
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val now = rememberNow()
    val series = remember(iptv.library.version, id) { app.iptv.library.seriesById(id) }

    if (series == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
    val allEpisodes = loaded ?: emptyList()
    val seasons = allEpisodes.map { it.season }.distinct().sorted()
    val lastUrl = prefs.lastEpisode(series.id)
    val resumeTarget = allEpisodes.firstOrNull { it.matches(series.id, lastUrl) } ?: allEpisodes.firstOrNull()
    var seasonPick by remember { mutableStateOf<Int?>(null) }
    val season = seasonPick ?: resumeTarget?.season ?: seasons.firstOrNull() ?: 1
    val episodes = allEpisodes.filter { it.season == season }
    val progress = prefs.resumeList().associateBy { it.key }
    val playFocus = remember { FocusRequester() }
    AutoFocus(playFocus, resumeTarget != null)

    Box(Modifier.fillMaxSize()) {
        SceneArt(cleanTitle, Modifier.fillMaxSize())
        if (!series.poster.isNullOrBlank()) {
            AsyncImage(
                series.poster, null, Modifier.align(Alignment.TopEnd).fillMaxHeight().width(520.dp),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to cw.tint.copy(alpha = 0.98f), 0.5f to cw.tint.copy(alpha = 0.78f), 0.88f to Color.Transparent)
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.45f to Color.Transparent, 1f to cw.base)
            )
        )

        Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("Back", icon = Icons.AutoMirrored.Filled.ArrowBack) { nav.back() }
                Spacer(Modifier.weight(1f))
                Text(clock(now), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.widthIn(max = 660.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Eyebrow(cleanGroup)
                    if (quality.isNotEmpty()) QualityBadge(quality)
                }
                Text(
                    cleanTitle, color = Color.White, fontSize = 50.sp, lineHeight = 54.sp, fontFamily = DisplayFont,
                    fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        loaded == null -> "Loading episodes…"
                        allEpisodes.isEmpty() -> "No episodes available"
                        else -> "${seasons.size} season${if (seasons.size == 1) "" else "s"}  ·  ${allEpisodes.size} episodes"
                    },
                    color = cw.text2, fontSize = 15.sp,
                )
                if (resumeTarget != null) {
                    val label = (if (lastUrl != null) "Resume" else "Play") + " S${resumeTarget.season} · E${resumeTarget.episode}"
                    Row(Modifier.padding(top = 6.dp)) {
                        Pill(label, Modifier.focusRequester(playFocus), primary = true, icon = Icons.Filled.PlayArrow) {
                            nav.go(episodeRoute(series, resumeTarget))
                        }
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(seasons, key = { it }) { s -> Chip("Season $s", s == season) { seasonPick = s } }
            }
            Spacer(Modifier.height(14.dp))
            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                itemsIndexed(episodes) { _, e ->
                    val p = progress[episodeKey(series.id, e)] ?: progress["e:${e.url}"]
                    val cleanEpTitle = DisplayNames.cleanTitle(e.title)
                    WideCard(
                        "E${e.episode} · $cleanEpTitle",
                        if (p != null) "${((p.duration - p.position) / 60_000L).coerceAtLeast(0)} min left" else null,
                        e.still ?: series.poster,
                        p?.progress,
                    ) { nav.go(episodeRoute(series, e)) }
                }
            }
        }
    }
}
