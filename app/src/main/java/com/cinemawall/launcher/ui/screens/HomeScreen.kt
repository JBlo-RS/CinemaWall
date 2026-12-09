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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.clip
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
import com.cinemawall.launcher.data.Channel
import com.cinemawall.launcher.data.ChannelFilter
import com.cinemawall.launcher.data.IptvState
import com.cinemawall.launcher.ui.AppTile
import com.cinemawall.launcher.ui.Artwork
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.rememberRowFocus
import com.cinemawall.launcher.ui.rowFocusGroup
import com.cinemawall.launcher.ui.rowFocusItem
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

/**
 * Channels for the Home "On now" row and its title. Automatic means your
 * favourites if you have any, otherwise a sports group (HEVC first).
 */
fun homeRowChannels(iptv: IptvState, choice: String, favs: List<Channel>): Pair<String, List<Channel>> {
    fun group(g: String) = iptv.channels.filter { it.group == g }
    return when {
        choice == FAVOURITES_ROW && favs.isNotEmpty() -> "On now · Favourite channels" to favs
        choice.isNotEmpty() && choice != FAVOURITES_ROW && iptv.channels.any { it.group == choice } -> "On now · $choice" to group(choice)
        favs.isNotEmpty() -> "On now · Favourite channels" to favs
        else -> {
            val sports = iptv.channelGroups
                .filter { ChannelFilter.plain(it).contains("SPORT") }
                .maxByOrNull { g ->
                    val p = ChannelFilter.plain(g)
                    (if (Regex("HEVC|H\\.?265").containsMatchIn(p)) 2 else 0) + (if (Regex("\\bUK\\b").containsMatchIn(p)) 1 else 0)
                }
            if (sports != null) "On now · $sports" to group(sports) else "On now" to iptv.channels.take(15)
        }
    }
}

const val FAVOURITES_ROW = "*fav"

@Composable
fun HomeScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val apps by app.apps.apps.collectAsState()
    val now = rememberNow()

    // Each list is rebuilt only when what it depends on changes; moving the
    // focus around Home (which changes the hero) must stay cheap.
    val favIds = prefs.favourites
    val favs = remember(iptv, favIds) { favIds.mapNotNull { iptv.channel(it) } }
    val homeRow = prefs.homeRow
    val hideNoGuide = prefs.hideNoGuide
    val (rowTitle, liveRow) = remember(iptv, homeRow, favs, hideNoGuide) {
        val (title, all) = homeRowChannels(iptv, homeRow, favs)
        title to (if (hideNoGuide) all.filter { iptv.epg.containsKey(it.id) } else all).take(40)
    }
    val resume = prefs.resumeList()
    val recentFilms = remember(iptv.movies) { iptv.movies.sortedByDescending { it.added }.take(15) }
    val pinned = prefs.pinned
    val hiddenApps = prefs.hidden
    val dock = remember(apps, pinned, hiddenApps) { dockApps(apps, pinned, hiddenApps) }

    var heroId by remember { mutableStateOf(iptv.channel(prefs.lastChannel)?.id ?: liveRow.firstOrNull()?.id) }
    // The live preview only decodes video while the channel ("On now") row has focus,
    // so moving around the app dock and other rows stays snappy on low-power sticks.
    var onChannels by remember { mutableStateOf(true) }
    val liveRF = rememberRowFocus()
    val appsRF = rememberRowFocus()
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

        if (hero != null && prefs.showLiveOnHome && prefs.homePreview) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 104.dp, end = 48.dp).size(400.dp, 225.dp)
                    .clip(RoundedCornerShape(18.dp)).background(Color.Black)
            ) {
                Artwork(hero.logo, hero.name, Modifier.fillMaxSize(), logo = true)
                LivePreview(hero.url, Modifier.fillMaxSize(), enabled = onChannels, muted = !prefs.previewSound)
                Row(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xCC0A0610)))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiveBadge()
                    Text(
                        hero.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
            TopBar(
                Tab.Home,
                onTab = { nav.tab(it) },
                onSearch = { nav.go(Route.Search) },
                onSettings = { nav.go(Route.Settings) },
            )
            Spacer(Modifier.weight(1f))

            // ----- hero -----
            Column(Modifier.widthIn(max = 700.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                        if (!prefs.hasSource) "Add your IPTV playlist in Settings to bring live TV, films and series in here. Your apps are just below."
                        else iptv.error ?: iptv.status,
                        color = cw.text2, fontSize = 16.sp, maxLines = 2,
                    )
                    if (!prefs.hasSource) {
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
                        SectionTitle(rowTitle)
                        LazyRow(modifier = Modifier.bleed().rowFocusGroup(liveRF), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            itemsIndexed(liveRow, key = { _, c -> c.id }) { i, c ->
                                ChannelCard(
                                    c, iptv.nowOn(c, now), now, prefs.isFavourite(c.id),
                                    modifier = (if (i == 0) rowFocus else Modifier).rowFocusItem(liveRF, i),
                                    onFocus = { heroId = c.id; onChannels = true },
                                    onMenu = { prefs.toggleFavourite(c.id) },
                                ) { nav.go(Route.PlayLive(c.id)) }
                            }
                        }
                    }
                }

                val appsFocus = takeFocus()
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle("Your apps")
                    LazyRow(modifier = Modifier.bleed().rowFocusGroup(appsRF), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(dock, key = { _, a -> a.packageName }) { i, a ->
                            AppTile(
                                a, 150.dp,
                                (if (i == 0) appsFocus else Modifier)
                                    .rowFocusItem(appsRF, i)
                                    .tvFocusable(RoundedCornerShape(12.dp), onFocus = { onChannels = false }, onMenu = { nav.tab(Tab.Apps) }) { app.apps.launch(a) },
                            )
                        }
                        item(key = "all-apps") {
                            Box(
                                Modifier.width(150.dp).height(84.dp)
                                    .rowFocusItem(appsRF, dock.size)
                                    .tvFocusable(RoundedCornerShape(12.dp), onFocus = { onChannels = false }) { nav.tab(Tab.Apps) }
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
