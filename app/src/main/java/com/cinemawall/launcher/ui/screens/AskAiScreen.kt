@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinemawall.launcher.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.data.AiResults
import com.cinemawall.launcher.data.DisplayNames
import com.cinemawall.launcher.ui.AppShell
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.ChannelCard
import com.cinemawall.launcher.ui.Chip
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.EmptyNote
import com.cinemawall.launcher.ui.Eyebrow
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.LocalUpdateBannerFocus
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.PosterCard
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.SectionTitle
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.tvFocusable
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class QuickPrompt(val label: String, val query: String)

private val quickPrompts = listOf(
    QuickPrompt("Sport on now", "What football or live sport is on right now in HD?"),
    QuickPrompt("Best on live TV", "What is good on live TV right now?"),
    QuickPrompt("90s thriller", "Recommend a gritty 90s crime or heist thriller film"),
    QuickPrompt("Easy comedy", "Easy-going comedy film for tonight"),
    QuickPrompt("Binge series", "Binge-worthy drama or thriller series"),
    QuickPrompt("Under 100 mins", "Great film under 100 minutes"),
    QuickPrompt("Sci-fi & action", "Top sci-fi or action film in 4K or HD"),
    QuickPrompt("Surprise me", "Surprise me with great things to watch across live TV and films"),
)

private data class Spotlight(val eyebrow: String, val title: String, val detail: String)

@Composable
fun AskAiScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val bannerFocus = LocalUpdateBannerFocus.current
    val now = rememberNow()
    val scope = rememberCoroutineScope()

    val configured = app.ai.isConfigured
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var hadFieldFocus by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<AiResults?>(null) }
    var activeChip by remember { mutableStateOf<String?>(null) }
    var spotlight by remember { mutableStateOf<Spotlight?>(null) }
    var activeJob by remember { mutableStateOf<Job?>(null) }

    val firstFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    AutoFocus(firstFocus)

    LaunchedEffect(editing) {
        if (editing) {
            delay(60)
            try { fieldFocus.requestFocus() } catch (_: Exception) {}
        }
    }

    fun submit(prompt: String, chipLabel: String? = null) {
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        query = clean
        activeChip = chipLabel
        editing = false
        hadFieldFocus = false
        error = null
        loading = true
        spotlight = null
        activeJob?.cancel()
        activeJob = scope.launch {
            val res = app.ai.ask(clean)
            loading = false
            res.onSuccess { r ->
                results = r
                spotlight = when {
                    r.live.isNotEmpty() -> {
                        val h = r.live.first()
                        Spotlight("LIVE TV PICK", DisplayNames.cleanChannel(h.channel.name), h.reason.ifBlank { h.now?.title.orEmpty() })
                    }
                    r.movies.isNotEmpty() -> {
                        val h = r.movies.first()
                        Spotlight("FILM PICK", DisplayNames.cleanTitle(h.vod.title), h.reason)
                    }
                    r.series.isNotEmpty() -> {
                        val h = r.series.first()
                        Spotlight("SERIES PICK", DisplayNames.cleanTitle(h.series.title), h.reason)
                    }
                    else -> null
                }
            }.onFailure { e ->
                error = e.message ?: "Couldn't reach the AI concierge."
            }
        }
    }

    AppShell(
        current = Tab.Ask,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        Column(
            Modifier.fillMaxSize()
                .padding(start = 74.dp, end = 36.dp, top = 28.dp, bottom = 20.dp)
                .focusProperties {
                    exit = { dir ->
                        if (dir == FocusDirection.Up) bannerFocus ?: FocusRequester.Cancel
                        else FocusRequester.Default
                    }
                }
                .focusGroup(),
        ) {
            Text("Ask AI", color = Color.White, fontSize = 30.sp, fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(16.dp))

            if (!configured) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cw.surface)
                        .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(22.dp)).padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Eyebrow("AI Concierge")
                    Text(
                        "Ask your TV what to watch",
                        color = Color.White, fontSize = 32.sp, fontFamily = DisplayFont, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Connect your Vercel AI Remote address (recommended) or a Google Gemini API key in Settings › AI Concierge. " +
                            "Once connected, pick a mood below or ask by voice from your phone.",
                        color = cw.text2, fontSize = 16.sp, lineHeight = 23.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Pill("Open Settings", Modifier.focusRequester(firstFocus), primary = true) {
                            nav.go(Route.Settings)
                        }
                    }
                }
                return@Column
            }

            // ----- prompt input bar -----
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (editing) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium),
                        cursorBrush = SolidColor(cw.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit(query) }, onDone = { submit(query) }),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .focusRequester(fieldFocus)
                            .onFocusChanged {
                                if (it.isFocused) hadFieldFocus = true
                                else if (hadFieldFocus) {
                                    editing = false
                                    hadFieldFocus = false
                                }
                            }
                            .clip(RoundedCornerShape(16.dp))
                            .background(cw.surface2)
                            .border(2.dp, cw.accent, RoundedCornerShape(16.dp))
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                    )
                } else {
                    var boxFocused by remember { mutableStateOf(false) }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(52.dp)
                            .onFocusChanged { boxFocused = it.isFocused }
                            .tvFocusable(RoundedCornerShape(16.dp), scale = 1.01f) { editing = true }
                            .background(if (boxFocused) cw.surface2 else cw.surface)
                            .border(1.dp, Color(0x18FFFFFF), RoundedCornerShape(16.dp))
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            query.ifBlank { "Press OK to type a request, or pick a mood below…" },
                            color = if (query.isBlank()) cw.muted else Color.White,
                            fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Pill(if (loading) "Thinking…" else "Ask AI", primary = true, icon = Icons.Filled.Search) {
                    if (!loading) submit(query.ifBlank { "What is good on live TV right now?" })
                }
            }

            Spacer(Modifier.height(14.dp))

            // ----- one-click D-pad mood chips -----
            LazyRow(
                modifier = Modifier.bleed(),
                contentPadding = RowPad,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(quickPrompts, key = { _, p -> p.label }) { i, p ->
                    Chip(
                        label = p.label,
                        selected = activeChip == p.label,
                        modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    ) {
                        submit(p.query, p.label)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // ----- results area -----
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (loading) {
                    EmptyNote(
                        "Checking your library & live guide…",
                        "Asking Gemini for the best picks for “$query”.",
                        Modifier.fillMaxWidth(),
                    )
                } else if (error != null) {
                    EmptyNote(
                        "Couldn't get AI recommendations",
                        error.orEmpty(),
                        Modifier.fillMaxWidth(),
                    )
                } else if (results == null) {
                    EmptyNote(
                        "Pick a mood above — or ask from your phone",
                        "Every suggestion is checked against your actual library and live TV guide, preferring UK and best-quality streams.",
                        Modifier.fillMaxWidth(),
                    )
                } else {
                    val r = results!!
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(cw.surface)
                            .border(1.dp, Color(0x18FFFFFF), RoundedCornerShape(18.dp)).padding(18.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Eyebrow(spotlight?.eyebrow ?: "AI Concierge")
                            Text(
                                spotlight?.title ?: r.summary,
                                color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            val sub = spotlight?.detail?.ifBlank { r.summary } ?: ""
                            if (sub.isNotBlank() && sub != spotlight?.title) {
                                Text(sub, color = cw.text2, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (spotlight != null && r.summary.isNotBlank()) {
                            Text(
                                r.summary,
                                color = cw.muted, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.width(340.dp),
                            )
                        }
                    }

                    if (r.live.isEmpty() && r.movies.isEmpty() && r.series.isEmpty()) {
                        EmptyNote(
                            "No playable matches found in your library",
                            "Try one of the broader mood buttons above, or check Settings › Live TV & guide if your channels aren't loaded yet.",
                            Modifier.fillMaxWidth(),
                        )
                    }

                    if (r.live.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("On Live TV Now · ${r.live.size}")
                            LazyRow(
                                modifier = Modifier.bleed(),
                                contentPadding = RowPad,
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                itemsIndexed(r.live, key = { _, h -> "ai-live-" + h.channel.id }) { _, h ->
                                    val cleanName = DisplayNames.cleanChannel(h.channel.name)
                                    val badge = DisplayNames.qualityTag(h.channel.name)
                                    ChannelCard(
                                        channel = h.channel,
                                        programme = h.now,
                                        now = now,
                                        favourite = prefs.isFavourite(h.channel.id),
                                        width = 220.dp,
                                        onFocus = {
                                            val label = if (badge.isNotEmpty()) "LIVE · $badge" else "LIVE TV"
                                            spotlight = Spotlight(
                                                label,
                                                cleanName,
                                                listOfNotNull(h.now?.title, h.reason.ifBlank { null }).distinct().joinToString(" — "),
                                            )
                                        },
                                        onMenu = { prefs.toggleFavourite(h.channel.id) },
                                    ) { nav.go(Route.PlayLive(h.channel.id)) }
                                }
                            }
                        }
                    }

                    if (r.movies.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Films in Your Library · ${r.movies.size}")
                            LazyRow(
                                modifier = Modifier.bleed(),
                                contentPadding = RowPad,
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                itemsIndexed(r.movies, key = { _, h -> "ai-movie-" + h.vod.id }) { _, h ->
                                    val m = h.vod
                                    val cleanName = DisplayNames.cleanTitle(m.title)
                                    PosterCard(
                                        title = m.title,
                                        poster = m.poster,
                                        badge = m.year,
                                        width = 136.dp,
                                        onFocus = {
                                            spotlight = Spotlight(
                                                listOfNotNull("FILM", m.year).joinToString(" · "),
                                                cleanName,
                                                h.reason.ifBlank { DisplayNames.cleanGroup(m.group) },
                                            )
                                        },
                                    ) {
                                        nav.go(Route.MovieDetail(m.id))
                                    }
                                }
                            }
                        }
                    }

                    if (r.series.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Series in Your Library · ${r.series.size}")
                            LazyRow(
                                modifier = Modifier.bleed(),
                                contentPadding = RowPad,
                                horizontalArrangement = Arrangement.spacedBy(18.dp),
                            ) {
                                itemsIndexed(r.series, key = { _, h -> "ai-series-" + h.series.id }) { _, h ->
                                    val s = h.series
                                    PosterCard(
                                        title = s.title,
                                        poster = s.poster,
                                        badge = "Series",
                                        width = 136.dp,
                                        onFocus = {
                                            spotlight = Spotlight(
                                                "SERIES",
                                                DisplayNames.cleanTitle(s.title),
                                                h.reason.ifBlank { DisplayNames.cleanGroup(s.group) },
                                            )
                                        },
                                    ) { nav.go(Route.SeriesDetail(s.id)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
