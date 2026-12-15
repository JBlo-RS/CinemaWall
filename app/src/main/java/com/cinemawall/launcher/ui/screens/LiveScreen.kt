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
import com.cinemawall.launcher.ui.Artwork
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.Chip
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.EmptyNote
import com.cinemawall.launcher.ui.Eyebrow
import com.cinemawall.launcher.ui.LiveBadge
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.QualityBadge
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.tvFocusable

private const val WINDOW_MIN = 120
private const val CHANNEL_COL = 196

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
    val shown = remember(iptv, favs, group, hideNoGuide) { channelsIn(group) }
    var focusId by remember { mutableStateOf(target?.id) }
    val focusIdx = shown.indexOfFirst { it.id == focusId }.coerceAtLeast(0)
    val listState = remember(group) { LazyListState(firstVisibleItemIndex = (focusIdx - 2).coerceAtLeast(0)) }

    var selChannel by remember { mutableStateOf(target?.takeIf { t -> shown.any { it.id == t.id } }) }
    var selProg by remember { mutableStateOf<Programme?>(null) }
    val channel = selChannel ?: shown.firstOrNull()
    val prog = selProg ?: channel?.let { iptv.nowOn(it, now) }

    val firstFocus = remember { FocusRequester() }
    AutoFocus(firstFocus, group)

    AppShell(
        current = Tab.Live,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        Column(Modifier.fillMaxSize().padding(start = 32.dp, end = 36.dp, top = 28.dp, bottom = 24.dp)) {
            Text("Live TV", color = Color.White, fontSize = 30.sp, fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(16.dp))

            if (iptv.channels.isEmpty()) {
                EmptyNote(
                    if (iptv.loading) "Loading channels…" else "No live channels yet",
                    iptv.error ?: "Add your IPTV playlist (and optionally a TV guide) in Settings › Live TV & guide.",
                )
                Spacer(Modifier.height(16.dp))
                Row { Pill("Open settings", primary = true) { nav.go(Route.Settings) } }
            } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                // ----- preview and details -----
                Column(Modifier.width(380.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(
                        Modifier.size(380.dp, 214.dp).clip(RoundedCornerShape(18.dp))
                            .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(18.dp))
                            .background(Color.Black)
                    ) {
                        if (channel != null) {
                            val cleanName = DisplayNames.cleanChannel(channel.name)
                            Artwork(channel.logo, cleanName, Modifier.fillMaxSize(), logo = true)
                            LivePreview(channel.url, Modifier.fillMaxSize(), muted = !prefs.previewSound)
                        }
                        Box(Modifier.padding(12.dp)) { LiveBadge() }
                    }
                    if (channel != null) {
                        val cleanName = DisplayNames.cleanChannel(channel.name)
                        val quality = DisplayNames.qualityTag(channel.name)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Eyebrow(cleanName)
                                if (quality.isNotEmpty()) QualityBadge(quality)
                            }
                            Text(
                                prog?.title ?: cleanName, color = Color.White, fontSize = 28.sp, fontFamily = DisplayFont,
                                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 32.sp,
                            )
                            if (prog != null) {
                                val tail = if (prog.isOn(now)) " · ${((prog.stop - now) / 60_000L).coerceAtLeast(0)} min left" else ""
                                Text("${clock(prog.start)} – ${clock(prog.stop)}$tail", color = cw.text2, fontSize = 14.sp)
                                remember(channel.id, prog.start) { app.iptv.description(channel, prog) }?.let {
                                    Text(it, color = cw.muted, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, lineHeight = 20.sp)
                                }
                            } else {
                                Text("No guide information for this channel.", color = cw.muted, fontSize = 14.sp)
                            }
                            Text(
                                "OK to watch · ≡ Menu to ${if (prefs.isFavourite(channel.id)) "remove from" else "add to"} favourites",
                                color = cw.muted, fontSize = 12.sp,
                            )
                        }
                    }
                }

                // ----- modern grid guide -----
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(groups, key = { it }) { g ->
                            Chip(DisplayNames.cleanGroup(g), g == group) {
                                group = g; nav.guideGroup = g; focusId = null; selChannel = null; selProg = null
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth()) {
                        Text("Channels", color = cw.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width((CHANNEL_COL + 8).dp))
                        for (i in 0 until WINDOW_MIN / 30) {
                            Text(clock(ws + i * 30 * 60_000L), color = cw.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        }
                    }
                    if (shown.isEmpty()) {
                        EmptyNote(
                            if (group == "Favourites") "No favourites yet" else "Nothing in this group",
                            "Press ≡ Menu on any channel to add it to your favourites.",
                        )
                    } else {
                        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                            val gridW = maxWidth - (CHANNEL_COL + 8).dp
                            LazyColumn(Modifier.bleed(), state = listState, contentPadding = RowPad, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                itemsIndexed(shown, key = { _, c -> c.id }) { i, c ->
                                    GuideRow(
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
                                    .background(cw.accent)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideRow(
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
    val cw = LocalCw.current
    val segs = remember(progs, ws) { segments(progs, ws, we) }
    val cleanName = DisplayNames.cleanChannel(c.name)
    val quality = DisplayNames.qualityTag(c.name)
    Row(Modifier.fillMaxWidth().height(58.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            Modifier.width(CHANNEL_COL.dp).fillMaxHeight()
                .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                .tvFocusable(RoundedCornerShape(12.dp), scale = 1.03f, onFocus = { onSelect(null) }, onMenu = onMenu, onClick = onPlay)
                .background(cw.surface)
                .border(1.dp, Color(0x14FFFFFF), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(cw.surface2), contentAlignment = Alignment.Center) {
                if (!c.logo.isNullOrBlank()) AsyncImage(c.logo, null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
                else Text(cleanName.take(1).uppercase(), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(cleanName, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (quality.isNotEmpty()) {
                    Text(quality, color = cw.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.width(3.dp))
        segs.forEach { seg ->
            when (seg) {
                is Seg.Gap -> Box(
                    Modifier.weight(seg.minutes.coerceAtLeast(1f)).fillMaxHeight().clip(RoundedCornerShape(10.dp))
                        .background(cw.surface.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (progs.isNullOrEmpty() && seg.minutes > 60) {
                        Text("No guide information", color = cw.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
                    }
                }
                is Seg.Show -> {
                    val on = seg.p.isOn(now)
                    Column(
                        Modifier.weight(seg.minutes.coerceAtLeast(1f)).fillMaxHeight()
                            .tvFocusable(RoundedCornerShape(10.dp), scale = 1.03f, onFocus = { onSelect(seg.p) }, onMenu = onMenu, onClick = onPlay)
                            .background(if (on) cw.surface2 else cw.surface)
                            .border(1.dp, if (on) Color(0x28FFFFFF) else Color(0x10FFFFFF), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(seg.p.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(clock(seg.p.start), color = cw.muted, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
