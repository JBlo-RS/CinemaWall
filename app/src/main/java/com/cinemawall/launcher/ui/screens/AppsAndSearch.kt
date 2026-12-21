@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinemawall.launcher.ui.screens

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.data.AppEntry
import com.cinemawall.launcher.ui.AppShell
import com.cinemawall.launcher.ui.AppTile
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.ChannelCard
import com.cinemawall.launcher.ui.DisplayFont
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

// ---------------------------------------------------------------------------
// Apps
// ---------------------------------------------------------------------------

@Composable
private fun LabelledApp(app: AppEntry, modifier: Modifier, dim: Boolean = false, onMenu: () -> Unit, onClick: () -> Unit) {
    Column(
        Modifier.width(150.dp).then(if (dim) Modifier.alpha(0.45f) else Modifier),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppTile(app, 150.dp, modifier.tvFocusable(RoundedCornerShape(12.dp), onMenu = onMenu, onClick = onClick))
        Text(app.label, color = LocalCw.current.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AppsScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val apps by app.apps.apps.collectAsState()
    val hidden = prefs.hidden
    val dock = dockApps(apps, prefs.pinned, hidden)
    val dockPkgs = dock.map { it.packageName }
    val visible = apps.filter { it.packageName !in hidden }
    val hiddenApps = apps.filter { it.packageName in hidden }
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }
    val first = remember { FocusRequester() }
    val bannerFocus = LocalUpdateBannerFocus.current
    AutoFocus(first)

    AppShell(
        current = Tab.Apps,
        onTab = { nav.tab(it) },
        onSearch = { nav.go(Route.Search) },
        onSettings = { nav.go(Route.Settings) },
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize()
                    .padding(start = 74.dp, end = 36.dp, top = 28.dp, bottom = 20.dp)
                    .focusProperties {
                        exit = { dir ->
                            if (dir == FocusDirection.Up) bannerFocus ?: FocusRequester.Cancel
                            else FocusRequester.Default
                        }
                    },
            ) {
                Text("Apps", color = Color.White, fontSize = 30.sp, fontFamily = DisplayFont, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(18.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(7),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = RowPad,
                    modifier = Modifier.weight(1f).bleed(),
                ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle("Pinned to Home")
                        Spacer(Modifier.weight(1f))
                        Text("Press ≡ Menu (or hold OK) on an app to pin, move or hide it", color = cw.muted, fontSize = 14.sp)
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (dock.isEmpty()) {
                        Text("Nothing pinned yet.", color = cw.muted, fontSize = 15.sp)
                    } else {
                        LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            itemsIndexed(dock, key = { _, a -> "dock-" + a.packageName }) { i, a ->
                                LabelledApp(
                                    a, if (i == 0) Modifier.focusRequester(first) else Modifier,
                                    onMenu = { menuFor = a },
                                ) { app.apps.launch(a) }
                            }
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = 10.dp)) {
                        SectionTitle("All apps")
                        Text("  · ${visible.size} installed", color = cw.muted, fontSize = 15.sp)
                    }
                }
                itemsIndexed(visible, key = { _, a -> a.packageName }) { i, a ->
                    LabelledApp(
                        a, if (dock.isEmpty() && i == 0) Modifier.focusRequester(first) else Modifier,
                        onMenu = { menuFor = a },
                    ) { app.apps.launch(a) }
                }
                if (hiddenApps.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(Modifier.padding(top = 10.dp)) {
                            SectionTitle("Hidden")
                            Text("  · press ≡ Menu to show again", color = cw.muted, fontSize = 15.sp)
                        }
                    }
                    itemsIndexed(hiddenApps, key = { _, a -> "hidden-" + a.packageName }) { _, a ->
                        LabelledApp(a, Modifier, dim = true, onMenu = { menuFor = a }) { app.apps.launch(a) }
                    }
                }
            }
        }

            menuFor?.let { a ->
                AppOptions(
                    a,
                    pinned = a.packageName in dockPkgs,
                    hidden = a.packageName in hidden,
                    onDismiss = { menuFor = null },
                    onOpen = { menuFor = null; app.apps.launch(a) },
                    onPin = { pin ->
                        prefs.setPinned(if (pin) dockPkgs + a.packageName else dockPkgs - a.packageName)
                        menuFor = null
                    },
                    onMove = { d ->
                        val l = dockPkgs.toMutableList()
                        val i = l.indexOf(a.packageName)
                        val j = i + d
                        if (i >= 0 && j in l.indices) {
                            l[i] = l[j]; l[j] = a.packageName
                            prefs.setPinned(l)
                        }
                    },
                    onHide = { hide ->
                        prefs.setHidden(a.packageName, hide)
                        if (hide && a.packageName in dockPkgs) prefs.setPinned(dockPkgs - a.packageName)
                        menuFor = null
                    },
                    onInfo = { menuFor = null; app.apps.openAppInfo(a.packageName) },
                )
            }
        }
    }
}

@Composable
private fun AppOptions(
    a: AppEntry,
    pinned: Boolean,
    hidden: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onPin: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
    onHide: (Boolean) -> Unit,
    onInfo: () -> Unit,
) {
    val cw = LocalCw.current
    val first = remember { FocusRequester() }
    AutoFocus(first)
    BackHandler { onDismiss() }
    Box(Modifier.fillMaxSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(420.dp).clip(RoundedCornerShape(24.dp)).background(cw.surface).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                AppTile(a, 120.dp)
                Text(a.label, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            }
            Spacer(Modifier.height(4.dp))
            Pill("Open", Modifier.fillMaxWidth().focusRequester(first), primary = true) { onOpen() }
            if (!hidden) {
                Pill(if (pinned) "Remove from Home" else "Pin to Home", Modifier.fillMaxWidth()) { onPin(!pinned) }
            }
            if (pinned) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Pill("◀ Move left", Modifier.weight(1f)) { onMove(-1) }
                    Pill("Move right ▶", Modifier.weight(1f)) { onMove(1) }
                }
            }
            Pill(if (hidden) "Show in launcher" else "Hide from launcher", Modifier.fillMaxWidth()) { onHide(!hidden) }
            Pill("App info", Modifier.fillMaxWidth()) { onInfo() }
        }
    }
}

// ---------------------------------------------------------------------------
// Search
// ---------------------------------------------------------------------------

private val keyRows = listOf("abcdef", "ghijkl", "mnopqr", "stuvwx", "yz1234", "567890")

@Composable
fun SearchScreen(nav: Navigator) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val apps by app.apps.apps.collectAsState()
    val now = rememberNow()
    val bannerFocus = LocalUpdateBannerFocus.current
    var query by remember { mutableStateOf("") }
    var fieldFocused by remember { mutableStateOf(false) }
    val q = query.trim().lowercase()
    val englishOnly = prefs.englishVodOnly
    val firstKey = remember { FocusRequester() }
    AutoFocus(firstKey)

    val chans = if (q.length < 2) emptyList() else iptv.channels.filter { c ->
        c.name.lowercase().contains(q) || iptv.nowOn(c, now)?.title?.lowercase()?.contains(q) == true
    }.take(20)
    // Searched in the library database, filtered to English when englishVodOnly is enabled.
    val films = remember(q, iptv.library.version, englishOnly) {
        if (q.length < 2) emptyList() else app.iptv.library.searchMovies(q, 30, englishOnly = englishOnly)
    }
    val shows = remember(q, iptv.library.version, englishOnly) {
        if (q.length < 2) emptyList() else app.iptv.library.searchSeries(q, 30, englishOnly = englishOnly)
    }
    val appHits = if (q.isEmpty()) emptyList() else apps.filter { it.label.lowercase().contains(q) }.take(12)

    AppShell(
        current = null,
        activeSearch = true,
        onTab = { nav.tab(it) },
        onSearch = {},
        onSettings = { nav.go(Route.Settings) },
    ) {
        Column(
            Modifier.fillMaxSize()
                .padding(start = 74.dp, end = 36.dp, top = 28.dp, bottom = 20.dp)
                .onPreviewKeyEvent { e ->
                    // Let hardware keyboards (tablet/computer/Bluetooth) type directly anywhere on Search
                    if (fieldFocused || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val native = e.nativeKeyEvent
                    when (native.keyCode) {
                        KeyEvent.KEYCODE_DEL -> {
                            if (query.isNotEmpty()) query = query.dropLast(1)
                            true
                        }
                        KeyEvent.KEYCODE_SPACE -> {
                            query += " "
                            true
                        }
                        else -> {
                            val ch = native.unicodeChar
                            if (ch > 0 && !Character.isISOControl(ch) &&
                                native.keyCode != KeyEvent.KEYCODE_DPAD_CENTER &&
                                native.keyCode != KeyEvent.KEYCODE_ENTER
                            ) {
                                query += ch.toChar()
                                true
                            } else false
                        }
                    }
                }
                .focusProperties {
                    exit = { dir ->
                        if (dir == FocusDirection.Up) bannerFocus ?: FocusRequester.Cancel
                        else FocusRequester.Default
                    }
                },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("Search", color = Color.White, fontSize = 32.sp, fontFamily = DisplayFont, fontWeight = FontWeight.Bold)
                Text(
                    if (englishOnly) "Live TV, English films, series and apps" else "Live TV, films, series and apps",
                    color = cw.muted, fontSize = 14.sp,
                )
            }
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().height(56.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .border(
                                width = if (fieldFocused) 2.5.dp else 0.dp,
                                color = if (fieldFocused) cw.accent else Color.Transparent,
                                shape = RoundedCornerShape(16.dp),
                            )
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Filled.Search, null, tint = cw.base)
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    "Type with keyboard or keys below",
                                    color = Color(0xFF8A8494),
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = TextStyle(color = cw.base, fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                                cursorBrush = SolidColor(cw.accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { fieldFocused = it.isFocused }
                                    .focusProperties { up = bannerFocus ?: FocusRequester.Cancel },
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    keyRows.forEachIndexed { r, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEachIndexed { c, ch ->
                                Key(
                                    ch.toString(),
                                    Modifier.weight(1f).then(if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier),
                                ) { query += ch }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Key("Space", Modifier.weight(1f)) { query += " " }
                        BackspaceKey(Modifier.weight(1f)) { if (query.isNotEmpty()) query = query.dropLast(1) }
                        Key("Clear all", Modifier.weight(1f)) { query = "" }
                    }
                }

                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    if (q.isEmpty()) {
                        Text("Start typing to search everything at once.", color = cw.muted, fontSize = 16.sp)
                    } else if (chans.isEmpty() && films.isEmpty() && shows.isEmpty() && appHits.isEmpty()) {
                        Text("Nothing found for “$query”.", color = cw.muted, fontSize = 16.sp)
                    }
                    if (chans.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("On live TV")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(chans, key = { _, c -> c.id }) { _, c ->
                                    ChannelCard(c, iptv.nowOn(c, now), now, prefs.isFavourite(c.id), width = 200.dp) {
                                        nav.go(Route.PlayLive(c.id))
                                    }
                                }
                            }
                        }
                    }
                    if (films.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Movies")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(films, key = { _, m -> m.id }) { _, m ->
                                    PosterCard(m.title, m.poster, m.year ?: "Film", width = 124.dp) {
                                        nav.go(Route.MovieDetail(m.id))
                                    }
                                }
                            }
                        }
                    }
                    if (shows.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Series")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(shows, key = { _, s -> s.id }) { _, s ->
                                    PosterCard(s.title, s.poster, "Series", width = 124.dp) { nav.go(Route.SeriesDetail(s.id)) }
                                }
                            }
                        }
                    }
                    if (appHits.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            SectionTitle("Apps")
                            LazyRow(modifier = Modifier.bleed(), contentPadding = RowPad, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                itemsIndexed(appHits, key = { _, a -> a.packageName }) { _, a ->
                                    LabelledApp(a, Modifier, onMenu = {}) { app.apps.launch(a) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackspaceKey(modifier: Modifier, onClick: () -> Unit) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    val fg = if (focused) cw.base else Color.White
    Box(
        modifier.height(50.dp)
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(12.dp), scale = 1.08f, ring = false, onClick = onClick)
            .background(if (focused) cw.accent else cw.surface),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            val stroke = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val p = Path().apply {
                moveTo(8.5.dp.toPx(), 5.dp.toPx())
                lineTo(20.5.dp.toPx(), 5.dp.toPx())
                lineTo(20.5.dp.toPx(), 19.dp.toPx())
                lineTo(8.5.dp.toPx(), 19.dp.toPx())
                lineTo(3.dp.toPx(), 12.dp.toPx())
                close()
            }
            drawPath(p, fg, style = stroke)
            drawLine(fg, Offset(11.5.dp.toPx(), 9.dp.toPx()), Offset(17.dp.toPx(), 15.dp.toPx()), strokeWidth = 2.1.dp.toPx(), cap = StrokeCap.Round)
            drawLine(fg, Offset(17.dp.toPx(), 9.dp.toPx()), Offset(11.5.dp.toPx(), 15.dp.toPx()), strokeWidth = 2.1.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun Key(label: String, modifier: Modifier, onClick: () -> Unit) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier.height(50.dp)
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(12.dp), scale = 1.08f, ring = false, onClick = onClick)
            .background(if (focused) cw.accent else cw.surface),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, color = if (focused) cw.base else Color.White,
            fontSize = if (label.length == 1) 18.sp else 14.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}
