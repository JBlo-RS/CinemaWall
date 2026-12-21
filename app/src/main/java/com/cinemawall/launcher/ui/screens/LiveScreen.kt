@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinemawall.launcher.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.EmptyNote
import com.cinemawall.launcher.ui.GlassMetaPill
import com.cinemawall.launcher.ui.LiveBadge
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.LocalRailFocus
import com.cinemawall.launcher.ui.LocalUpdateBannerFocus
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.Tab
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.tvFocusable
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val WINDOW_MIN = 180
private const val STEP_MIN = 120
private const val MAX_OFFSET_MIN = 24 * 60
private const val CHANNEL_COL = 152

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
    val bannerFocus = LocalUpdateBannerFocus.current
    val iptv by app.iptv.state.collectAsState()
    val now = rememberNow(30_000L)
    var offsetMin by remember { mutableIntStateOf(0) }
    var shiftDir by remember { mutableIntStateOf(0) }
    val baseWs = now - now % (30 * 60_000L)
    val ws = baseWs + offsetMin * 60_000L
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

    // Default channel: last watched (e.g. Sky Sports)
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
    var showGroupMenu by remember { mutableStateOf(false) }

    val shown = remember(iptv, favs, group, hideNoGuide) { channelsIn(group) }
    var focusId by remember { mutableStateOf(target?.id) }
    val focusIdx = shown.indexOfFirst { it.id == focusId }.coerceAtLeast(0)
    val listState = remember(group) { LazyListState(firstVisibleItemIndex = (focusIdx - 2).coerceAtLeast(0)) }

    // The channel currently HIGHLIGHTED in the EPG (updates top-left description only)
    var selChannel by remember { mutableStateOf(target?.takeIf { t -> shown.any { it.id == t.id } }) }
    var selProg by remember { mutableStateOf<Programme?>(null) }
    val focusedChannel = selChannel ?: shown.firstOrNull()
    val focusedProg = selProg ?: focusedChannel?.let { iptv.nowOn(it, now) }

    // The channel PLAYING in the top-right preview (stays playing while you scroll!)
    var previewChannelId by remember { mutableStateOf(target?.id ?: shown.firstOrNull()?.id) }
    val previewChannel = previewChannelId?.let { iptv.channel(it) } ?: target ?: shown.firstOrNull()

    val firstFocus = remember { FocusRequester() }
    val shiftFocus = remember { FocusRequester() }
    AutoFocus(firstFocus, group)

    LaunchedEffect(offsetMin) {
        if (shiftDir != 0) {
            delay(40)
            try { shiftFocus.requestFocus() } catch (_: Exception) {
                try { firstFocus.requestFocus() } catch (_: Exception) {}
            }
            shiftDir = 0
        }
    }

    // Back closes the Groups / Actions drawer first, or jumps back to Now if scrolled ahead
    BackHandler(enabled = showGroupMenu) { showGroupMenu = false }
    BackHandler(enabled = !showGroupMenu && offsetMin > 0) {
        shiftDir = -1
        offsetMin = 0
    }

    // Pressing OK on a channel:
    // - If it's a different channel, switch the top-right preview to it (stays in EPG).
    // - If it's already playing in the top-right preview, open full-screen Live TV.
    fun onSelectChannel(c: Channel) {
        if (previewChannel?.id == c.id) {
            nav.go(Route.PlayLive(c.id))
        } else {
            previewChannelId = c.id
            prefs.lastChannel = c.id
        }
    }

    AppShell(
        current = Tab.Live,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        val railFocus = LocalRailFocus.current
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            Column(
                Modifier.fillMaxSize()
                    .padding(start = 80.dp, end = 36.dp, top = 24.dp, bottom = 16.dp),
            ) {
                if (iptv.channels.isEmpty()) {
                    EmptyNote(
                        if (iptv.loading) "Loading channels…" else "No live channels yet",
                        iptv.error ?: "Add your IPTV playlist (and optionally a TV guide) in Settings › Live TV & guide.",
                    )
                    Spacer(Modifier.height(16.dp))
                    Row { Pill("Open settings", primary = true) { nav.go(Route.Settings) } }
                } else {
                    // ----- Top Split Header: LEFT = focused programme details, RIGHT = steady live preview -----
                    Row(
                        Modifier.fillMaxWidth().height(176.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Top-left: description & details for whichever channel/show is highlighted
                        Column(
                            Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (focusedChannel != null) {
                                val cleanName = DisplayNames.cleanChannel(focusedChannel.name)
                                val quality = DisplayNames.qualityTag(focusedChannel.name)
                                val isPlayingThis = previewChannel?.id == focusedChannel.id
                                val desc = remember(focusedChannel.id, focusedProg?.start) {
                                    focusedProg?.let { app.iptv.description(focusedChannel, it) }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        GlassMetaPill(cleanName, highlight = isPlayingThis)
                                        if (quality.isNotEmpty()) GlassMetaPill(quality, highlight = true)
                                        GlassMetaPill(DisplayNames.cleanGroup(group))
                                        if (isPlayingThis) LiveBadge("PLAYING")
                                    }
                                    Text(
                                        focusedProg?.title ?: cleanName,
                                        color = Color.White, fontSize = 26.sp, fontFamily = DisplayFont,
                                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    if (focusedProg != null) {
                                        Text(
                                            "${formatDay(focusedProg.start)}  |  ${clock(focusedProg.start)} – ${clock(focusedProg.stop)}" +
                                                if (focusedProg.isOn(now)) "  ·  ${((focusedProg.stop - now) / 60_000L).coerceAtLeast(0)} min left" else "",
                                            color = Color(0xFFB8BECC), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Text(
                                        desc ?: "No programme description available.",
                                        color = Color(0xFF9399A8), fontSize = 13.sp, lineHeight = 18.sp,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    when {
                                        offsetMin > 0 -> "Back for Now  ·  ◀▶ browse guide (up to 24h)  ·  OK to watch"
                                        isPlayingThis -> "OK for full screen  ·  ◀ on logo for groups  ·  ▶ browse up to 24h ahead"
                                        else -> "OK to play in preview  ·  ◀ on logo for groups  ·  ▶ browse up to 24h ahead"
                                    },
                                    color = cw.muted, fontSize = 12.sp,
                                )
                            }
                        }

                        // Top-right: steady live preview (keeps playing while you browse the EPG!)
                        Box(
                            Modifier
                                .size(312.dp, 176.dp)
                                .focusProperties { up = bannerFocus ?: FocusRequester.Cancel }
                                .tvFocusable(RoundedCornerShape(14.dp), scale = 1.03f) {
                                    previewChannel?.let { nav.go(Route.PlayLive(it.id)) }
                                }
                                .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(14.dp))
                                .background(Color.Black)
                        ) {
                            if (previewChannel != null) {
                                val cleanPreview = DisplayNames.cleanChannel(previewChannel.name)
                                Artwork(previewChannel.logo, cleanPreview, Modifier.fillMaxSize(), logo = true)
                                LivePreview(previewChannel.url, Modifier.fillMaxSize(), muted = !prefs.previewSound)
                                Row(
                                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                                        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xD9000000)))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    LiveBadge()
                                    Text(
                                        cleanPreview, color = Color.White, fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    if (shown.isEmpty()) {
                        EmptyNote(
                            if (group == "Favourites") "No favourites yet" else "Nothing in this group",
                            "Press ◀ or ≡ Menu to switch groups or add favourites.",
                        )
                    } else {
                        // ----- Full-Width NexTV EPG Timeline Grid (scrollable 24h ahead at zero extra RAM) -----
                        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (offsetMin > 0) "${formatDay(ws)}  (+${offsetMin / 60}h)" else formatDay(ws),
                                color = if (offsetMin > 0) cw.accent else Color(0xFF9EA5B8),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.width((CHANNEL_COL + 8).dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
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
                                        c = c,
                                        progs = iptv.epg[c.id],
                                        ws = ws,
                                        we = we,
                                        now = now,
                                        offsetMin = offsetMin,
                                        isPlaying = previewChannel?.id == c.id,
                                        isTopRow = i == 0,
                                        bannerFocus = bannerFocus,
                                        focus = if (i == focusIdx) firstFocus else null,
                                        shiftFocus = if (i == focusIdx) shiftFocus else null,
                                        shiftDir = shiftDir,
                                        onShiftTime = { delta ->
                                            val next = (offsetMin + delta).coerceIn(0, MAX_OFFSET_MIN)
                                            if (next != offsetMin) {
                                                focusId = c.id
                                                selChannel = c
                                                shiftDir = if (delta > 0) 1 else -1
                                                offsetMin = next
                                            }
                                        },
                                        onSelect = { p -> selChannel = c; selProg = p; focusId = c.id },
                                        onPlay = { onSelectChannel(c) },
                                        onMenu = { selChannel = c; showGroupMenu = true },
                                    )
                                }
                            }
                            if (now in ws..we) {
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

            // ----- Instant Groups & Quick Actions Drawer (opens via ◀ on logo or ≡ Menu from ANY row!) -----
            if (showGroupMenu) {
                Box(Modifier.fillMaxSize().background(Color(0x99000000))) {
                    LiveGroupsDrawer(
                        groups = groups,
                        currentGroup = group,
                        focusedChannel = focusedChannel,
                        isFav = focusedChannel != null && prefs.isFavourite(focusedChannel.id),
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 82.dp, top = 24.dp, bottom = 24.dp),
                        onOpenSidebar = {
                            showGroupMenu = false
                            try { railFocus?.requestFocus() } catch (_: Exception) {}
                        },
                        onWatchFullScreen = {
                            showGroupMenu = false
                            focusedChannel?.let { nav.go(Route.PlayLive(it.id)) }
                        },
                        onToggleFav = {
                            focusedChannel?.let { prefs.toggleFavourite(it.id) }
                            showGroupMenu = false
                        },
                        onPickGroup = { g ->
                            group = g
                            nav.guideGroup = g
                            focusId = null
                            selChannel = null
                            selProg = null
                            showGroupMenu = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveGroupsDrawer(
    groups: List<String>,
    currentGroup: String,
    focusedChannel: Channel?,
    isFav: Boolean,
    modifier: Modifier = Modifier,
    onOpenSidebar: () -> Unit,
    onWatchFullScreen: () -> Unit,
    onToggleFav: () -> Unit,
    onPickGroup: (String) -> Unit,
) {
    val activeIdx = groups.indexOf(currentGroup).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (activeIdx - 2).coerceAtLeast(0))
    val first = remember { FocusRequester() }
    AutoFocus(first)

    Column(
        modifier
            .width(370.dp)
            .fillMaxHeight()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown &&
                    e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                ) {
                    onOpenSidebar()
                    true
                } else false
            }
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xF2101118))
            .border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(20.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (focusedChannel != null) {
            val cleanName = DisplayNames.cleanChannel(focusedChannel.name)
            Text(cleanName, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Full screen", Modifier.weight(1f), primary = true) { onWatchFullScreen() }
                Pill(if (isFav) "★ Remove fav" else "☆ Favourite", Modifier.weight(1f)) { onToggleFav() }
            }
            Spacer(Modifier.height(4.dp))
        }

        Text("Channel groups", color = Color(0xFF9EA5B8), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)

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
                        .tvFocusable(RoundedCornerShape(10.dp), scale = 1.02f, ring = false) { onPickGroup(g) }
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
        Text("Press Back to close  ·  ◀ from any channel logo to reopen", color = Color(0xFF7D8496), fontSize = 11.sp)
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
    offsetMin: Int,
    isPlaying: Boolean,
    isTopRow: Boolean,
    bannerFocus: FocusRequester?,
    focus: FocusRequester?,
    shiftFocus: FocusRequester?,
    shiftDir: Int,
    onShiftTime: (Int) -> Unit,
    onSelect: (Programme?) -> Unit,
    onPlay: () -> Unit,
    onMenu: () -> Unit,
) {
    val segs = remember(progs, ws) { segments(progs, ws, we) }
    val firstShowIdx = segs.indexOfFirst { it is Seg.Show }
    val lastShowIdx = segs.indexOfLast { it is Seg.Show }
    val cleanName = DisplayNames.cleanChannel(c.name)
    val tint = logoTints[(c.id.hashCode() and 0x7fffffff) % logoTints.size]

    Row(Modifier.fillMaxWidth().height(54.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        var chFocused by remember { mutableStateOf(false) }
        Row(
            Modifier.width(CHANNEL_COL.dp).fillMaxHeight()
                .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                .then(if (isTopRow) Modifier.focusProperties { up = bannerFocus ?: FocusRequester.Cancel } else Modifier)
                .onFocusChanged { chFocused = it.isFocused }
                .onPreviewKeyEvent { e ->
                    // Samsung One Remote & any CEC remote: pressing Left from the channel logo
                    // opens the Channel Groups & Favourites drawer right where you are!
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) {
                        onMenu()
                        true
                    } else false
                }
                .tvFocusable(RoundedCornerShape(8.dp), scale = 1.02f, ring = false, onFocus = { onSelect(null) }, onMenu = onMenu, onClick = onPlay)
                .background(if (chFocused) Color.White else if (isPlaying) Color(0xFF2E3342) else tint)
                .border(if (isPlaying && !chFocused) 1.dp else 0.dp, if (isPlaying && !chFocused) LocalCw.current.accent else Color.Transparent, RoundedCornerShape(8.dp))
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
        segs.forEachIndexed { idx, seg ->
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
                        focused -> Color.White
                        on -> Color(0xFF282A33)
                        else -> Color(0xFF17181E)
                    }
                    val attachShift = shiftFocus != null && (
                        (shiftDir > 0 && idx == firstShowIdx) ||
                            (shiftDir < 0 && idx == lastShowIdx)
                        )
                    Box(
                        Modifier.weight(seg.minutes.coerceAtLeast(1f)).fillMaxHeight()
                            .then(if (attachShift) Modifier.focusRequester(shiftFocus!!) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (e.nativeKeyEvent.keyCode) {
                                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        if (idx == lastShowIdx && offsetMin < MAX_OFFSET_MIN) {
                                            onShiftTime(STEP_MIN)
                                            true
                                        } else false
                                    }
                                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        if (idx == firstShowIdx && offsetMin > 0) {
                                            onShiftTime(-STEP_MIN)
                                            true
                                        } else false
                                    }
                                    else -> false
                                }
                            }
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
