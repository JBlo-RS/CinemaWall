package com.cinemawall.launcher.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.data.Channel
import com.cinemawall.launcher.data.DisplayNames
import com.cinemawall.launcher.data.Programme
import com.cinemawall.launcher.ui.AppShell
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.ChannelCard
import com.cinemawall.launcher.ui.Chip
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.EmptyNote
import com.cinemawall.launcher.ui.GlassMetaPill
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.tvFocusable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val WINDOW_MIN = 180
private const val CHANNEL_COL = 152

private enum class LiveMode(val label: String) { Epg("EPG grid"), Grid("Channels grid") }

private sealed interface Seg {
    val minutes: Float
    data class Show(val p: Programme, override val minutes: Float) : Seg
    data class Gap(override val minutes: Float) : Seg
}

private fun segments(progs: List<Programme>?, ws: Long, we: Long): List<Seg> {
    val out = ArrayList<Seg>()
    var cursor = ws
    progs?.filter { it.stop > ws && it.start < we }?.forEach { p ->
        val s = maxOf(p.start, ws)
        val e = minOf(p.stop, we)
        if (s > cursor) out.add(Seg.Gap((s - cursor) / 60_000f))
        if (e > s) out.add(Seg.Show(p, (e - s) / 60_000f))
        cursor = maxOf(cursor, e)
    }
    if (cursor < we) out.add(Seg.Gap((we - cursor) / 60_000f))
    return out
}

private val dayFormat = SimpleDateFormat("EEE d MMM", Locale.UK)
private fun formatDay(ms: Long): String = dayFormat.format(Date(ms))

@Composable
fun LiveScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val now = rememberNow(30_000L)
    val ws = now - now % (30 * 60_000L)
    val we = ws + WINDOW_MIN * 60_000L

    val favIds = prefs.favourites
    val hideNoGuide = prefs.hideNoGuide
    val favs = remember(iptv, favIds) { favIds.mapNotNull { iptv.channel(it) } }
    val groups = remember(iptv) { (listOf("Favourites", "All") + iptv.channelGroups).distinct() }
    fun channelsIn(g: String): List<Channel> = when (g) {
        "Favourites" -> favs
        "All" -> iptv.channels
        else -> iptv.channels.filter { it.group == g }
    }.let { l -> if (hideNoGuide) l.filter { iptv.epg.containsKey(it.id) } else l }

    val target = remember { iptv.channel(prefs.lastChannel) }
    var group by remember {
        mutableStateOf(
            nav.guideGroup?.takeIf { g -> g in groups && (target == null || channelsIn(g).any { it.id == target.id }) }
                ?: when {
                    target != null && favs.any { it.id == target.id } -> "Favourites"
                    target != null -> "All"
                    favs.isNotEmpty() -> "Favourites"
                    else -> "All"
                }
        )
    }
    var mode by remember { mutableStateOf(LiveMode.Epg) }
    val shown = remember(iptv, favs, group, hideNoGuide) { channelsIn(group) }
    var focusId by remember { mutableStateOf(target?.id) }
    val focusIdx = shown.indexOfFirst { it.id == focusId }.coerceAtLeast(0)
    val listState = remember(group) { LazyListState(firstVisibleItemIndex = (focusIdx - 2).coerceAtLeast(0)) }

    var selChannel by remember { mutableStateOf(target?.takeIf { t -> shown.any { it.id == t.id } }) }
    var selProg by remember { mutableStateOf<Programme?>(null) }
    val channel = selChannel ?: shown.firstOrNull()
    val prog = selProg ?: channel?.let { iptv.nowOn(it, now) }

    val firstFocus = remember { FocusRequester() }
    AutoFocus(firstFocus, group to mode)

    AppShell(
        current = Tab.Live,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        Column(
            Modifier.fillMaxSize().background(Color.Black)
                .padding(start = 74.dp, end = 36.dp, top = 22.dp, bottom = 18.dp)
        ) {
            // ----- Top centered NexTV view mode tabs (Channels grid | EPG grid) -----
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Chip("Favourites", group == "Favourites") {
                        group = "Favourites"; nav.guideGroup = "Favourites"; focusId = null; selChannel = null; selProg = null
                    }
                    Chip(LiveMode.Grid.label, mode == LiveMode.Grid) { mode = LiveMode.Grid }
                    Chip(LiveMode.Epg.label, mode == LiveMode.Epg) { mode = LiveMode.Epg }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (iptv.channels.isEmpty()) {
                EmptyNote(
                    if (iptv.loading) "Loading channels…" else "No live channels yet",
                    iptv.error ?: "Add your IPTV playlist (and optionally a TV guide) in Settings › Live TV & guide.",
                )
                Spacer(Modifier.height(16.dp))
                Row { Pill("Open settings", primary = true) { nav.go(Route.Settings) } }
                return@Column
            }

            // ----- Top full-width programme info header (exact NexTV EPG style) -----
            if (mode == LiveMode.Epg && channel != null) {
                val cleanName = DisplayNames.cleanChannel(channel.name)
                val quality = DisplayNames.qualityTag(channel.name)
                val desc = remember(channel.id, prog?.start) { prog?.let { app.iptv.description(channel, it) } }
                Column(Modifier.fillMaxWidth().height(114.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            prog?.title ?: cleanName,
                            color = Color.White, fontSize = 24.sp, fontFamily = DisplayFont,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        GlassMetaPill(cleanName)
                        if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                    }
                    if (prog != null) {
                        Text(
                            "${formatDay(prog.start)}  |  ${clock(prog.start)} – ${clock(prog.stop)}" +
                                if (prog.isOn(now)) "  ·  ${((prog.stop - now) / 60_000L).coerceAtLeast(0)} min left" else "",
                            color = Color(0xFFB8BECC), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        desc ?: "Press OK on any channel or programme to watch live · ≡ Menu to favourite.",
                        color = Color(0xFF9197A6), fontSize = 13.sp, lineHeight = 18.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
            }

            // ----- Channel group chips -----
            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(groups, key = { it }) { g ->
                    Chip(DisplayNames.cleanGroup(g), g == group) {
                        group = g; nav.guideGroup = g; focusId = null; selChannel = null; selProg = null
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (shown.isEmpty()) {
                EmptyNote(
                    if (group == "Favourites") "No favourites yet" else "Nothing in this group",
                    "Press ≡ Menu on any channel to add it to your favourites.",
                )
            } else if (mode == LiveMode.Grid) {
                // ----- NexTV Channels Grid mode -----
                LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = RowPad,
                    modifier = Modifier.weight(1f).bleed(),
                ) {
                    itemsIndexed(shown, key = { _, c -> c.id }) { i, c ->
                        ChannelCard(
                            channel = c,
                            programme = iptv.nowOn(c, now),
                            now = now,
                            favourite = prefs.isFavourite(c.id),
                            modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                            width = 216.dp,
                            onFocus = { selChannel = c; selProg = null },
                            onMenu = { prefs.toggleFavourite(c.id) },
                        ) { nav.go(Route.PlayLive(c.id)) }
                    }
                }
            } else {
                // ----- NexTV Full-Width EPG Timeline Grid -----
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Text(
                        formatDay(now), color = Color(0xFF9EA5B8), fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.width((CHANNEL_COL + 8).dp),
                    )
                    for (i in 0 until WINDOW_MIN / 30) {
                        Text(
                            clock(ws + i * 30 * 60_000L), color = Color(0xFF8C92A4), fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                        )
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val gridW = maxWidth - (CHANNEL_COL + 8).dp
                    LazyColumn(Modifier.bleed(), state = listState, contentPadding = RowPad, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        itemsIndexed(shown, key = { _, c -> c.id }) { i, c ->
                            NexEpgRow(
                                c, iptv.epg[c.id], ws, we, now,
                                focus = if (i == focusIdx) firstFocus else null,
                                onSelect = { p -> selChannel = c; selProg = p },
                                onPlay = { nav.go(Route.PlayLive(c.id)) },
                                onMenu = { prefs.toggleFavourite(c.id) },
                            )
                        }
                    }
                    val frac = ((now - ws).toFloat() / (we - ws)).coerceIn(0f, 1f)
                    Box(
                        Modifier.offset(x = (CHANNEL_COL + 8).dp + gridW * frac).width(2.dp).fillMaxHeight()
                            .background(Color(0xCCFFFFFF))
                    )
                }
            }
        }
    }
}

private val logoTints = listOf(
    Color(0xFF1A2A3A), Color(0xFF2D1E34), Color(0xFF1E3024),
    Color(0xFF332022), Color(0xFF22283A), Color(0xFF2E271A),
)

@Composable
private fun NexEpgRow(
    c: Channel,
    progs: List<Programme>?,
    ws: Long,
    we: Long,
    now: Long,
    focus: FocusRequester?,
    onSelect: (Programme?) -> Unit,
    onPlay: () -> Unit,
    onMenu: () -> Unit,
) {
    val segs = remember(progs, ws) { segments(progs, ws, we) }
    val cleanName = DisplayNames.cleanChannel(c.name)
    val tint = logoTints[(c.id.hashCode() and 0x7fffffff) % logoTints.size]

    Row(Modifier.fillMaxWidth().height(54.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        // Left square/compact channel logo tile (NexTV tinted tile, NO channel number)
        var chFocused by remember { mutableStateOf(false) }
        Row(
            Modifier.width(CHANNEL_COL.dp).fillMaxHeight()
                .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                .onFocusChanged { chFocused = it.isFocused }
                .tvFocusable(RoundedCornerShape(8.dp), scale = 1.02f, ring = false, onFocus = { onSelect(null) }, onMenu = onMenu, onClick = onPlay)
                .background(if (chFocused) Color.White else tint)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!c.logo.isNullOrBlank()) {
                AsyncImage(c.logo, cleanName, Modifier.size(32.dp), contentScale = ContentScale.Fit)
            }
            Text(
                cleanName,
                color = if (chFocused) Color.Black else Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(4.dp))
        segs.forEach { seg ->
            when (seg) {
                is Seg.Gap -> Box(
                    Modifier.weight(seg.minutes.coerceAtLeast(1f)).fillMaxHeight().clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF111216)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (progs.isNullOrEmpty() && seg.minutes > 60) {
                        Text("No guide data", color = Color(0xFF5D6373), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp))
                    }
                }
                is Seg.Show -> {
                    val on = seg.p.isOn(now)
                    var focused by remember { mutableStateOf(false) }
                    val bg = when {
                        focused -> Color.White // Exact NexTV stark white focused cell!
                        on -> Color(0xFF282A33)
                        else -> Color(0xFF17181E)
                    }
                    Box(
                        Modifier.weight(seg.minutes.coerceAtLeast(1f)).fillMaxHeight()
                            .onFocusChanged { focused = it.isFocused }
                            .tvFocusable(RoundedCornerShape(6.dp), scale = 1.02f, ring = false, onFocus = { onSelect(seg.p) }, onMenu = onMenu, onClick = onPlay)
                            .background(bg)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            seg.p.title,
                            color = if (focused) Color.Black else if (on) Color.White else Color(0xFFB5BBC9),
                            fontSize = 13.sp,
                            fontWeight = if (focused || on) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
