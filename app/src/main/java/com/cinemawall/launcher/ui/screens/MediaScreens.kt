package com.cinemawall.launcher.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.data.Episode
import com.cinemawall.launcher.data.Series
import com.cinemawall.launcher.data.episodeKey
import com.cinemawall.launcher.data.matches
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.Chip
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.EmptyNote
import com.cinemawall.launcher.ui.Eyebrow
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.PosterCard
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.SceneArt
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.TopBar
import com.cinemawall.launcher.ui.WideCard
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow

/** The banner at the top of Movies and Series showing whatever is focused. */
@Composable
private fun FeatureBanner(eyebrow: String, title: String, meta: String, poster: String?) {
    val cw = LocalCw.current
    Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(22.dp))) {
        SceneArt(title, Modifier.fillMaxSize())
        if (!poster.isNullOrBlank()) {
            AsyncImage(
                poster, null, Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(134.dp),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to cw.tint.copy(alpha = 0.94f), 0.45f to cw.tint.copy(alpha = 0.6f), 0.75f to Color.Transparent)
            )
        )
        Column(
            Modifier.align(Alignment.CenterStart).padding(horizontal = 40.dp).widthIn(max = 700.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Eyebrow(eyebrow)
            Text(
                title, color = Color.White, fontSize = 40.sp, lineHeight = 44.sp, fontFamily = DisplayFont,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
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
    // Worked out once per library or group change, not on every remote press.
    val groups = remember(iptv.movies) { (listOf("All") + iptv.movies.map { it.group }.filter { it.isNotBlank() }).distinct() }
    var group by remember { mutableStateOf("All") }
    val shown = remember(iptv.movies, group) {
        (if (group == "All") iptv.movies else iptv.movies.filter { it.group == group }).sortedByDescending { it.added }
    }
    var focusedIdx by remember { mutableIntStateOf(0) }
    val featured = shown.getOrNull(focusedIdx) ?: shown.firstOrNull()
    val first = remember { FocusRequester() }
    AutoFocus(first, group)

    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
        TopBar(Tab.Movies, { nav.tab(it) }, { nav.go(Route.Search) }, { nav.go(Route.Settings) })
        Spacer(Modifier.height(20.dp))
        if (iptv.movies.isEmpty()) {
            EmptyNote(
                if (iptv.loading) "Loading films…" else "No films yet",
                "Films appear here when your IPTV playlist includes video on demand (VOD).",
            )
        } else {
            FeatureBanner(
                eyebrow = featured?.group?.ifBlank { null } ?: "Film",
                title = featured?.title ?: "",
                meta = listOfNotNull(featured?.year, "From your IPTV library", "OK to play").joinToString(" · "),
                poster = featured?.poster,
            )
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Films", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("  · ${shown.size}", color = cw.muted, fontSize = 16.sp)
                Spacer(Modifier.width(24.dp))
                LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(groups, key = { it }) { g -> Chip(g, g == group) { group = g; focusedIdx = 0 } }
                }
            }
            Spacer(Modifier.height(14.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = RowPad,
                modifier = Modifier.weight(1f).bleed(),
            ) {
                itemsIndexed(shown, key = { _, m -> m.id }) { i, m ->
                    PosterCard(
                        m.title, m.poster, m.year,
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        width = 126.dp,
                        onFocus = { focusedIdx = i },
                    ) { nav.go(Route.PlayVod(m.id, m.title, m.year ?: "Film", m.url, m.poster)) }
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
    val groups = remember(iptv.series) { (listOf("All") + iptv.series.map { it.group }.filter { it.isNotBlank() }).distinct() }
    var group by remember { mutableStateOf("All") }
    val shown = remember(iptv.series, group) {
        (if (group == "All") iptv.series else iptv.series.filter { it.group == group }).sortedByDescending { it.added }
    }
    var focusedIdx by remember { mutableIntStateOf(0) }
    val featured = shown.getOrNull(focusedIdx) ?: shown.firstOrNull()
    val first = remember { FocusRequester() }
    AutoFocus(first, group)

    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
        TopBar(Tab.Series, { nav.tab(it) }, { nav.go(Route.Search) }, { nav.go(Route.Settings) })
        Spacer(Modifier.height(20.dp))
        if (iptv.series.isEmpty()) {
            EmptyNote(
                if (iptv.loading) "Loading series…" else "No series yet",
                "Series appear here when your IPTV playlist includes TV shows with episode numbers (S01 E01).",
            )
        } else {
            FeatureBanner(
                eyebrow = featured?.group?.ifBlank { null } ?: "Series",
                title = featured?.title ?: "",
                meta = featured?.let {
                    if (it.episodes.isEmpty()) "OK for episodes"
                    else "${it.seasons.size} season${if (it.seasons.size == 1) "" else "s"} · ${it.episodes.size} episodes · OK for episodes"
                } ?: "",
                poster = featured?.poster,
            )
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Series", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("  · ${shown.size}", color = cw.muted, fontSize = 16.sp)
                Spacer(Modifier.width(24.dp))
                LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(groups, key = { it }) { g -> Chip(g, g == group) { group = g; focusedIdx = 0 } }
                }
            }
            Spacer(Modifier.height(14.dp))
            LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = RowPad,
                modifier = Modifier.weight(1f).bleed(),
            ) {
                itemsIndexed(shown, key = { _, s -> s.id }) { i, s ->
                    PosterCard(
                        s.title, s.poster, if (s.episodes.isEmpty()) null else "${s.episodes.size} eps",
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        width = 126.dp,
                        onFocus = { focusedIdx = i },
                    ) { nav.go(Route.SeriesDetail(s.id)) }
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
    val series = iptv.series.firstOrNull { it.id == id }

    if (series == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("This series isn't in your playlist any more.", color = Color.White, fontSize = 20.sp)
        }
        return
    }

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
        SceneArt(series.title, Modifier.fillMaxSize())
        if (!series.poster.isNullOrBlank()) {
            AsyncImage(
                series.poster, null, Modifier.align(Alignment.TopEnd).fillMaxHeight().width(480.dp),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to cw.tint.copy(alpha = 0.96f), 0.5f to cw.tint.copy(alpha = 0.75f), 0.85f to cw.tint.copy(alpha = 0.1f))
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.45f to Color.Transparent, 1f to cw.tint.copy(alpha = 0.95f))
            )
        )

        Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("Series", icon = Icons.AutoMirrored.Filled.ArrowBack) { nav.back() }
                Spacer(Modifier.weight(1f))
                Text(clock(now), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Eyebrow(series.group.ifBlank { "Series" })
                Text(
                    series.title, color = Color.White, fontSize = 52.sp, lineHeight = 56.sp, fontFamily = DisplayFont,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    when {
                        loaded == null -> "Loading episodes…"
                        allEpisodes.isEmpty() -> "No episodes available"
                        else -> "${seasons.size} season${if (seasons.size == 1) "" else "s"} · ${allEpisodes.size} episodes"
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
            Spacer(Modifier.height(16.dp))
            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                itemsIndexed(episodes) { _, e ->
                    // Older versions saved episodes under their address.
                    val p = progress[episodeKey(series.id, e)] ?: progress["e:${e.url}"]
                    WideCard(
                        "E${e.episode} · ${e.title}",
                        if (p != null) "${((p.duration - p.position) / 60_000L).coerceAtLeast(0)} min left" else null,
                        e.still ?: series.poster,
                        p?.progress,
                    ) { nav.go(episodeRoute(series, e)) }
                }
            }
        }
    }
}
