package com.cinemawall.launcher.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.data.AppEntry
import com.cinemawall.launcher.ui.AppTile
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.ChannelCard
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.Eyebrow
import com.cinemawall.launcher.ui.LiveBadge
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.PosterCard
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.SceneArt
import com.cinemawall.launcher.ui.SectionTitle
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.TopBar
import com.cinemawall.launcher.ui.WideCard
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.tvFocusable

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

@Composable
fun HomeScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val apps by app.apps.apps.collectAsState()
    val now = rememberNow()

    val favs = prefs.favourites.mapNotNull { iptv.channel(it) }
    val liveRow = (favs.ifEmpty { iptv.channels.take(15) }).let { list ->
        if (prefs.hideNoGuide) list.filter { iptv.epg.containsKey(it.id) } else list
    }
    val resume = prefs.resumeList()
    val recentFilms = iptv.movies.sortedByDescending { it.added }.take(15)
    val dock = dockApps(apps, prefs.pinned, prefs.hidden)

    var heroId by remember { mutableStateOf(iptv.channel(prefs.lastChannel)?.id ?: liveRow.firstOrNull()?.id) }
    val hero = heroId?.let { iptv.channel(it) } ?: liveRow.firstOrNull()
    val heroProg = hero?.let { iptv.nowOn(it, now) }

    val firstFocus = remember { FocusRequester() }
    AutoFocus(firstFocus)

    Box(Modifier.fillMaxSize()) {
        SceneArt(
            heroProg?.title ?: hero?.name ?: "home",
            Modifier.fillMaxSize(),
            scene = if (hero == null) cw.heroScene else null,
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to cw.tint.copy(alpha = 0.92f), 0.45f to cw.tint.copy(alpha = 0.55f), 0.8f to Color.Transparent,
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.25f to Color.Transparent, 0.55f to cw.tint.copy(alpha = 0.6f), 1f to cw.tint.copy(alpha = 0.97f))
            )
        )

        Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
            TopBar(
                Tab.Home,
                onTab = { nav.tab(it) },
                onSearch = { nav.go(Route.Search) },
                onSettings = { nav.go(Route.Settings) },
            )
            Spacer(Modifier.weight(1f))

            // ----- hero -----
            Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (hero != null && prefs.showLiveOnHome) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiveBadge()
                        Eyebrow("On now · ${hero.number} ${hero.name}")
                    }
                    Text(
                        heroProg?.title ?: hero.name, color = Color.White, fontSize = 50.sp, lineHeight = 54.sp,
                        fontFamily = DisplayFont, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val meta = if (heroProg != null) {
                        val left = ((heroProg.stop - now) / 60_000L).coerceAtLeast(0)
                        "${clock(heroProg.start)} – ${clock(heroProg.stop)} · $left min left"
                    } else hero.group.ifBlank { "Live channel" }
                    Text(meta, color = cw.text2, fontSize = 16.sp)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Pill("Watch live", primary = true, icon = Icons.Filled.PlayArrow) { nav.go(Route.PlayLive(hero.id)) }
                        Pill("TV guide") { nav.tab(Tab.Live) }
                    }
                } else {
                    Eyebrow(if (iptv.loading) "Loading your channels…" else "Welcome")
                    Text(
                        "Cinema Wall", color = Color.White, fontSize = 50.sp, fontFamily = DisplayFont,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (prefs.m3uUrl.isBlank()) "Add your IPTV playlist in Settings to bring live TV, films and series in here. Your apps are just below."
                        else iptv.error ?: iptv.status,
                        color = cw.text2, fontSize = 16.sp, maxLines = 2,
                    )
                    if (prefs.m3uUrl.isBlank()) {
                        Row(Modifier.padding(top = 6.dp)) {
                            Pill("Add playlist", primary = true) { nav.go(Route.Settings) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))

            // ----- rows -----
            Column(
                Modifier.fillMaxWidth().height(250.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                var focusGiven = false
                fun takeFocus(): Modifier = if (!focusGiven) { focusGiven = true; Modifier.focusRequester(firstFocus) } else Modifier

                if (liveRow.isNotEmpty() && prefs.showLiveOnHome) {
                    val rowFocus = takeFocus()
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle(if (favs.isNotEmpty()) "On now · Favourite channels" else "On now")
                        LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            itemsIndexed(liveRow, key = { _, c -> c.id }) { i, c ->
                                ChannelCard(
                                    c, iptv.nowOn(c, now), now, prefs.isFavourite(c.id),
                                    modifier = if (i == 0) rowFocus else Modifier,
                                    onFocus = { heroId = c.id },
                                    onMenu = { prefs.toggleFavourite(c.id) },
                                ) { nav.go(Route.PlayLive(c.id)) }
                            }
                        }
                    }
                }

                val appsFocus = takeFocus()
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle("Your apps")
                    LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(dock, key = { _, a -> a.packageName }) { i, a ->
                            AppTile(
                                a, 150.dp,
                                (if (i == 0) appsFocus else Modifier)
                                    .tvFocusable(RoundedCornerShape(12.dp), onMenu = { nav.tab(Tab.Apps) }) { app.apps.launch(a) },
                            )
                        }
                        item(key = "all-apps") {
                            Box(
                                Modifier.width(150.dp).height(84.dp)
                                    .tvFocusable(RoundedCornerShape(12.dp)) { nav.tab(Tab.Apps) }
                                    .background(cw.surface2),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("All apps", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (resume.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle("Continue watching")
                        LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            itemsIndexed(resume, key = { _, r -> r.key }) { _, r ->
                                WideCard(r.title, r.subtitle, r.art, r.progress) {
                                    nav.go(Route.PlayVod(r.key, r.title, r.subtitle, r.url, r.art, r.seriesId))
                                }
                            }
                        }
                    }
                }

                if (recentFilms.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SectionTitle("Recently added films")
                        LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            itemsIndexed(recentFilms, key = { _, m -> m.id }) { _, m ->
                                PosterCard(m.title, m.poster, m.year) {
                                    nav.go(Route.PlayVod(m.id, m.title, m.year ?: "Film", m.url, m.poster))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
