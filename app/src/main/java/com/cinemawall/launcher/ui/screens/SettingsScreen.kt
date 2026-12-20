@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.cinemawall.launcher.ui.screens

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import com.cinemawall.launcher.ui.LocalUpdateBannerFocus
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemawall.launcher.BuildConfig
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.data.AiLogic
import com.cinemawall.launcher.data.ChannelFilter
import com.cinemawall.launcher.data.PhoneSetupServer
import com.cinemawall.launcher.data.RemoteControl
import com.cinemawall.launcher.data.YouTubeTrailerExtractor
import com.cinemawall.launcher.service.HomeButtonService
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.Chip
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.SceneArt
import com.cinemawall.launcher.ui.Themes
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.tvFocusable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Section(val label: String) {
    Live("Live TV & guide"), Groups("Channel groups"), Home("Home screen"), HomeButton("Home button"), Remote("Phone remote"), Ai("AI Concierge"), Apps("Apps"), About("Updates & About")
}

@Composable
fun SettingsScreen(nav: Navigator) {
    val cw = LocalCw.current
    val now = rememberNow()
    var section by remember { mutableStateOf(Section.Live) }
    val first = remember { FocusRequester() }
    AutoFocus(first)

    Column(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Pill("Back", icon = Icons.AutoMirrored.Filled.ArrowBack) { nav.back() }
            Text("Settings", color = Color.White, fontSize = 34.sp, fontFamily = DisplayFont, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(clock(now), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(28.dp))
        // Only switch the page once the highlight rests on a menu item, so moving
        // down the menu doesn't build every page on the way (that was the lag).
        var hovered by remember { mutableStateOf<Section?>(null) }
        LaunchedEffect(hovered) {
            val target = hovered ?: return@LaunchedEffect
            delay(250)
            section = target
        }
        val bannerFocus = LocalUpdateBannerFocus.current
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Section.entries.forEachIndexed { i, s ->
                    var focused by remember { mutableStateOf(false) }
                    val selected = s == section
                    Box(
                        Modifier.fillMaxWidth().height(50.dp)
                            .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .onFocusChanged { focused = it.isFocused; if (it.isFocused) hovered = s }
                            .tvFocusable(RoundedCornerShape(14.dp), scale = 1.03f, ring = false) { section = s }
                            .background(
                                when {
                                    focused -> Color.White
                                    selected -> cw.surface2
                                    else -> Color.Transparent
                                }
                            )
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            s.label, fontSize = 17.sp,
                            color = if (focused) cw.base else Color.White,
                            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
            Column(
                Modifier.weight(1f)
                    // Pressing Up at the top of a page goes to the update bar if it's
                    // showing, otherwise nowhere (it used to jump into the side menu).
                    .focusProperties {
                        exit = { direction ->
                            if (direction == FocusDirection.Up) bannerFocus ?: FocusRequester.Cancel
                            else FocusRequester.Default
                        }
                    }
                    .focusGroup()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (section) {
                    Section.Live -> LiveSettings { section = Section.Groups }
                    Section.Groups -> GroupSettings()
                    Section.Home -> HomeSettings()
                    Section.HomeButton -> HomeButtonSettings()
                    Section.Remote -> RemoteSettings()
                    Section.Ai -> AiSettings()
                    Section.Apps -> AppsSettings()
                    Section.About -> AboutSettings()
                }
            }
        }
    }
}

@Composable
private fun Heading(title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(body, color = LocalCw.current.muted, fontSize = 15.sp)
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LocalCw.current.surface).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
fun ToggleRow(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(60.dp)
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(14.dp), scale = 1.02f) { onChange(!value) }
            .background(if (focused) cw.surface2 else cw.surface)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Box(
            Modifier.width(48.dp).height(28.dp).clip(RoundedCornerShape(50))
                .background(if (value) cw.accent else Color(0xFF4A3F57))
                .padding(4.dp),
            contentAlignment = if (value) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White))
        }
    }
}

/** Shows a value; press OK to edit it with the on-screen keyboard. */
@Composable
private fun EditableField(label: String, value: String, placeholder: String, secret: Boolean = false, onSave: (String) -> Unit) {
    val cw = LocalCw.current
    var editing by remember { mutableStateOf(false) }
    var hadFocus by remember { mutableStateOf(false) }
    var text by remember(value) { mutableStateOf(value) }
    val fieldFocus = remember { FocusRequester() }
    val boxFocus = remember { FocusRequester() }
    var everEdited by remember { mutableStateOf(false) }

    fun finish() {
        if (!editing) return
        editing = false
        hadFocus = false
        onSave(text.trim())
    }

    LaunchedEffect(editing) {
        delay(60)
        try {
            if (editing) fieldFocus.requestFocus() else if (everEdited) boxFocus.requestFocus()
        } catch (_: Exception) {}
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = cw.text2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (editing) {
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(cw.accent),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { finish() }),
                modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus)
                    .onFocusChanged {
                        if (it.isFocused) hadFocus = true else if (hadFocus) finish()
                    }
                    .clip(RoundedCornerShape(12.dp)).background(cw.surface2)
                    .border(2.dp, cw.accent, RoundedCornerShape(12.dp))
                    .padding(16.dp),
            )
        } else {
            var focused by remember { mutableStateOf(false) }
            Box(
                Modifier.fillMaxWidth().height(54.dp)
                    .focusRequester(boxFocus)
                    .onFocusChanged { focused = it.isFocused }
                    .tvFocusable(RoundedCornerShape(12.dp), scale = 1.02f) { everEdited = true; editing = true }
                    .background(if (focused) cw.surface2 else cw.surface)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    if (value.isBlank()) placeholder else if (secret) "•".repeat(value.length.coerceAtMost(16)) else value,
                    color = if (value.isBlank()) cw.muted else Color.White,
                    fontSize = 15.sp, fontFamily = if (value.isBlank()) FontFamily.Default else FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LiveSettings(onOpenGroups: () -> Unit) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val server = remember { PhoneSetupServer(prefs) { app.iptv.refresh() } }
    DisposableEffect(Unit) {
        server.start()
        onDispose { server.stop() }
    }

    Heading("Live TV & guide", "Your IPTV service fills the Home screen, Live TV, Movies and Series.")

    Card {
        Text("Easiest: set it up from your phone", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        val problem = server.problem.value
        val address = server.address
        val hasNetwork = remember { PhoneSetupServer.localIp() != null }
        Text(
            when {
                problem != null -> problem
                address != null -> "On a phone on the same Wi-Fi, open  $address  and paste your login or playlist link there."
                !hasNetwork -> "Connect the stick to Wi-Fi to set this up from your phone."
                else -> "Starting the phone page…"
            },
            color = if (problem != null) Color(0xFFFF8A8A) else cw.text2, fontSize = 15.sp,
        )
        if (address != null && problem == null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("One-time setup PIN for that page:", color = cw.text2, fontSize = 15.sp)
                Text(server.pin.value, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
            Text(
                "If the page won't open, the phone may be on a guest network that keeps devices apart — " +
                    "use the same Wi-Fi as the TV, or type the details below with the remote.",
                color = cw.muted, fontSize = 13.sp,
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("How your provider gave you access", color = cw.text2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Chip("Xtream Codes login", prefs.isXtream) {
                if (!prefs.isXtream) { prefs.sourceType = "xtream"; if (prefs.hasSource) app.iptv.refresh() }
            }
            Chip("M3U playlist link", !prefs.isXtream) {
                if (prefs.isXtream) { prefs.sourceType = "m3u"; if (prefs.hasSource) app.iptv.refresh() }
            }
        }
    }

    if (prefs.isXtream) {
        fun saved() { if (prefs.hasSource) app.iptv.refresh() }
        EditableField("Server address", prefs.xtServer, "e.g. http://example.com:8080") {
            if (it != prefs.xtServer) { prefs.xtServer = it; saved() }
        }
        EditableField("Username", prefs.xtUser, "Press OK to type it in") {
            if (it != prefs.xtUser) { prefs.xtUser = it; saved() }
        }
        EditableField("Password", prefs.xtPass, "Press OK to type it in", secret = true) {
            if (it != prefs.xtPass) { prefs.xtPass = it; saved() }
        }
    } else {
        EditableField("Playlist address (M3U)", prefs.m3uUrl, "Press OK to type it in") {
            if (it != prefs.m3uUrl) { prefs.m3uUrl = it; app.iptv.refresh() }
        }
    }
    EditableField(
        "TV guide address (XMLTV) — optional",
        prefs.epgUrl,
        if (prefs.isXtream) "Leave blank to use your provider's guide" else "Leave blank to use the one in your playlist",
    ) {
        if (it != prefs.epgUrl) { prefs.epgUrl = it; app.iptv.refresh() }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Pill(if (iptv.loading) "Updating…" else "Refresh now", icon = Icons.Filled.Refresh) { app.iptv.refresh() }
        Text(
            iptv.error ?: iptv.status.ifBlank { "Not loaded yet" } +
                if (prefs.lastRefresh > 0) " · updated ${clock(prefs.lastRefresh)}" else "",
            color = if (iptv.error != null) Color(0xFFFF8A8A) else cw.muted, fontSize = 14.sp,
            modifier = Modifier.weight(1f), maxLines = 2,
        )
    }

    Spacer(Modifier.height(4.dp))
    Text("Which channels to show", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Text(
        "These apply to Live TV, Home, Search and channel switching. " +
            "Showing ${iptv.channels.size} of ${iptv.totalChannels} channels.",
        color = cw.muted, fontSize = 15.sp,
    )
    EditableField(
        "Only channels from (country or keyword, e.g. UK)",
        prefs.liveKeywords,
        "Leave blank to show every country",
    ) {
        if (it != prefs.liveKeywords) { prefs.liveKeywords = it; app.iptv.applyFilters() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("When a channel comes in several versions (SD, HD, FHD, HEVC)", color = cw.text2, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(
                ChannelFilter.ALL to "Show every version",
                ChannelFilter.BEST to "Best picture only",
                ChannelFilter.HEVC to "Prefer HEVC",
            ).forEach { (mode, label) ->
                Chip(label, prefs.dupMode == mode) {
                    if (prefs.dupMode != mode) { prefs.dupMode = mode; app.iptv.applyFilters() }
                }
            }
        }
        Text(
            "HEVC streams look as good with less data, so they're steadier on Wi-Fi. If a channel has no HEVC version, the best one is used.",
            color = cw.muted, fontSize = 13.sp,
        )
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Pill("Choose channel groups") { onOpenGroups() }
        val hiddenCount = prefs.hiddenGroups.count { it in iptv.allGroups }
        Text(
            if (hiddenCount == 0) "All ${iptv.allGroups.size} groups shown"
            else "${iptv.allGroups.size - hiddenCount} of ${iptv.allGroups.size} groups shown",
            color = cw.muted, fontSize = 14.sp,
        )
    }

    Spacer(Modifier.height(4.dp))
    ToggleRow("English films & series only (hide foreign-language tags)", prefs.englishVodOnly) { prefs.englishVodOnly = it }
    ToggleRow("Show live channels on Home", prefs.showLiveOnHome) { prefs.showLiveOnHome = it }
    ToggleRow("Start on last channel when the TV turns on", prefs.startOnLastChannel) { prefs.startOnLastChannel = it }
    ToggleRow("Hide channels with no guide", prefs.hideNoGuide) { prefs.hideNoGuide = it }
    if (prefs.isXtream) {
        ToggleRow("Play live channels as HLS (try this if channels won't play)", prefs.xtHls) {
            prefs.xtHls = it
            app.iptv.refresh()
        }
    }
}

@Composable
private fun GroupSettings() {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    Heading(
        "Channel groups",
        if (prefs.liveKeywords.isBlank()) "Switch off any group you never watch."
        else "Groups matching “${prefs.liveKeywords}”. Switch off any you never watch.",
    )
    if (iptv.allGroups.isEmpty()) {
        Text("No channel groups yet — add your IPTV details under Live TV & guide.", color = cw.muted, fontSize = 15.sp)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill("Show all") {
                prefs.setHiddenGroups(prefs.hiddenGroups - iptv.allGroups.toSet())
                app.iptv.applyFilters()
            }
            Pill("Hide all") {
                prefs.setHiddenGroups(prefs.hiddenGroups + iptv.allGroups)
                app.iptv.applyFilters()
            }
        }
        val hidden = prefs.hiddenGroups
        // 40 switches at a time: building hundreds at once made Settings stutter.
        var shown by remember { mutableIntStateOf(40) }
        iptv.allGroups.take(shown).forEach { g ->
            ToggleRow(g, g !in hidden) { show ->
                prefs.setGroupHidden(g, !show)
                app.iptv.applyFilters()
            }
        }
        val left = iptv.allGroups.size - shown
        if (left > 0) {
            Pill("Show ${minOf(left, 40)} more groups ($left left)") { shown += 40 }
        }
    }
}

@Composable
private fun HomeSettings() {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    Heading("Home screen", "Pick a colour theme. Your dock of apps is arranged from the Apps tab.")
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Themes.forEach { t ->
            val selected = prefs.theme == t.name
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(110.dp)
                        .tvFocusable(RoundedCornerShape(14.dp)) { prefs.theme = t.name }
                        .border(if (selected) 3.dp else 0.dp, if (selected) t.accent else Color.Transparent, RoundedCornerShape(14.dp))
                ) {
                    SceneArt(t.name, Modifier.fillMaxSize(), scene = t.heroScene)
                    Box(Modifier.fillMaxSize().background(t.tint.copy(alpha = 0.45f)))
                    Box(Modifier.align(Alignment.BottomStart).padding(12.dp).size(22.dp).clip(CircleShape).background(t.accent))
                }
                Text(t.name + if (selected) " · in use" else "", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(t.blurb, color = cw.muted, fontSize = 13.sp)
            }
        }
    }
    Pill("Reset the app dock to default") { prefs.resetPinned() }

    Spacer(Modifier.height(8.dp))
    ToggleRow("Small live preview on Home", prefs.homePreview) { prefs.homePreview = it }
    ToggleRow("Sound on previews (Home and TV guide)", prefs.previewSound) { prefs.previewSound = it }

    val iptv by app.iptv.state.collectAsState()
    val favs = prefs.favourites.mapNotNull { iptv.channel(it) }
    val (currentTitle, _) = homeRowChannels(iptv, prefs.homeRow, favs)
    var choosing by remember { mutableStateOf(false) }
    Text("“On now” row on Home", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Pill(if (choosing) "Done" else "Choose what it shows") { choosing = !choosing }
        Text(
            (if (prefs.homeRow.isEmpty()) "Automatic: " else "") + currentTitle.removePrefix("On now · "),
            color = cw.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
    if (choosing) {
        RadioRow("Automatic — favourites, otherwise a sports group (HEVC first)", prefs.homeRow.isEmpty()) { prefs.homeRow = "" }
        RadioRow("My favourite channels", prefs.homeRow == FAVOURITES_ROW) { prefs.homeRow = FAVOURITES_ROW }
        iptv.channelGroups.forEach { g ->
            RadioRow(g, prefs.homeRow == g) { prefs.homeRow = g }
        }
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onPick: () -> Unit) {
    val cw = LocalCw.current
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(54.dp)
            .onFocusChanged { focused = it.isFocused }
            .tvFocusable(RoundedCornerShape(14.dp), scale = 1.02f) { onPick() }
            .background(if (focused) cw.surface2 else cw.surface)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .border(2.dp, if (selected) cw.accent else cw.muted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(12.dp).clip(CircleShape).background(cw.accent))
        }
        Text(label, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

fun isHomeServiceEnabled(context: Context): Boolean {
    val on = try {
        Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
    } catch (_: Exception) {
        true // some builds don't report it; fall back to the list below
    }
    val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    return on && enabled.split(':').any { it.startsWith(context.packageName + "/") }
}

@Composable
private fun HomeButtonSettings() {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val context = LocalContext.current
    val now = rememberNow(3_000L)
    val enabled = remember(now) { isHomeServiceEnabled(context) }

    Heading(
        "Home button",
        "Fire TV always opens Amazon's home screen. Cinema Wall can step in straight after, the same way Projectivy does.",
    )
    Card {
        Text(
            if (enabled) "✓  Home button helper is switched on" else "Home button helper is off",
            color = if (enabled) Color(0xFFB9F2C9) else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Turn on “${"Cinema Wall Home button"}” in Settings › Accessibility. If it isn't listed there, " +
                "run this once from a computer with ADB:",
            color = cw.text2, fontSize = 15.sp,
        )
        Text(
            "adb shell settings put secure enabled_accessibility_services ${context.packageName}/${HomeButtonService::class.java.name}\n" +
                "adb shell settings put secure accessibility_enabled 1",
            color = cw.accent, fontSize = 13.sp, fontFamily = FontFamily.Monospace,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Pill("Open accessibility settings", primary = true) {
            HomeButtonService.inSystemSettings = true
            val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { context.startActivity(i) } catch (_: Exception) { app.apps.openSystemSettings() }
        }
    }
    ToggleRow("Open Cinema Wall when Home is pressed", prefs.homeOverride) { prefs.homeOverride = it }
}

@Composable
private fun RemoteSettings() {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val connected by app.remote.connected.collectAsState()
    Heading(
        "Phone remote",
        "Control this TV from your phone — change channel, browse, and Ask AI. One phone can control all your TVs: " +
            "give each TV its own name and scan each one's QR code once.",
    )
    ToggleRow("Allow my phone to control the TV from anywhere", prefs.remoteEnabled) {
        prefs.remoteEnabled = it
        if (it) app.remote.start() else app.remote.stop()
    }
    if (prefs.remoteEnabled) {
        Text("This TV is called", color = cw.text2, fontSize = 15.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Living room", "Bedroom", "Spare room", "Kitchen").forEach { n ->
                Chip(n, selected = prefs.tvName == n) {
                    prefs.tvName = n
                    app.remote.publishStatusNow() // the phone picks up the new name
                }
            }
        }
        Card {
            Text(
                if (connected) "✓  Ready — listening for your phone" else "Connecting…",
                color = if (connected) Color(0xFFB9F2C9) else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                QrCode(app.remote.pageLink, Modifier.size(180.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Point your phone's camera at this code and tap the link. " +
                            "\"${app.remote.tvName}\" is added to your phone remote — nothing to type.",
                        color = Color.White, fontSize = 16.sp,
                    )
                    Text("Or open  ${RemoteControl.SITE.removePrefix("https://")}  and enter:", color = cw.text2, fontSize = 14.sp)
                    Text(app.remote.code, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
            }
            Text(
                "This is the only code you need — Ask AI on the phone and on the TV use it too. " +
                    "Anyone with it can change your channel, so keep it private.",
                color = cw.muted, fontSize = 13.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill("Make a new code") { app.remote.newCode() }
        }
        Text("A new code disconnects every phone using the old one.", color = cw.muted, fontSize = 13.sp)
        var usage by remember { mutableStateOf(app.remote.sentSummary()) }
        LaunchedEffect(Unit) {
            while (true) {
                kotlinx.coroutines.delay(5_000)
                usage = app.remote.sentSummary()
            }
        }
        Text(usage, color = cw.muted, fontSize = 13.sp)
    }
}

/** A QR code drawn square by square (black on white, with the quiet border scanners need). */
@Composable
private fun QrCode(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) {
        try {
            com.google.zxing.qrcode.QRCodeWriter().encode(
                text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 2),
            )
        } catch (_: Exception) { null }
    } ?: return
    androidx.compose.foundation.Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(Color.White)) {
        val n = matrix.width
        val cell = size.minDimension / n
        for (y in 0 until n) for (x in 0 until n) {
            if (matrix.get(x, y)) {
                drawRect(
                    Color.Black,
                    topLeft = androidx.compose.ui.geometry.Offset(x * cell, y * cell),
                    size = androidx.compose.ui.geometry.Size(cell + 0.5f, cell + 0.5f),
                )
            }
        }
    }
}

@Composable
private fun AiSettings() {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val scope = rememberCoroutineScope()
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf(false) }

    Heading(
        "AI Concierge",
        "Powers Ask AI on the TV and on your phone. It uses Cinema Wall's own AI Remote automatically — nothing to set up, no extra code.",
    )

    Card {
        Text(
            if (prefs.aiServerUrl.isBlank() && prefs.aiApiKey.isBlank()) "✓  Using Cinema Wall AI Remote (automatic)"
            else "Using your own AI settings below",
            color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Only change the fields below if you run your own AI server or want to use your own Gemini key. " +
                "Press Test connection to check it works.",
            color = cw.text2, fontSize = 15.sp,
        )
    }

    EditableField(
        "Your own AI server address (optional)",
        prefs.aiServerUrl,
        "e.g. https://cinemawall-remote.vercel.app",
    ) {
        prefs.aiServerUrl = AiLogic.normalizeServerUrl(it)
        testMessage = null
    }

    EditableField(
        "Or your own Google Gemini API key (optional)",
        prefs.aiApiKey,
        "Leave blank to use Cinema Wall AI Remote",
        secret = true,
    ) {
        prefs.aiApiKey = it
        testMessage = null
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Pill(if (testing) "Testing…" else "Test connection", primary = true) {
            if (!testing) {
                testing = true
                testMessage = null
                scope.launch {
                    val res = app.ai.testConnection()
                    testing = false
                    res.onSuccess { msg ->
                        testOk = true
                        testMessage = "✓  $msg"
                    }.onFailure { err ->
                        testOk = false
                        testMessage = err.message ?: "Connection failed."
                    }
                }
            }
        }
        if (prefs.aiServerUrl.isNotBlank() || prefs.aiApiKey.isNotBlank()) {
            Pill("Clear AI settings") {
                prefs.aiServerUrl = ""
                prefs.aiApiKey = ""
                testMessage = null
            }
        }
    }

    testMessage?.let { msg ->
        Text(
            msg,
            color = if (testOk) Color(0xFFB9F2C9) else Color(0xFFFF8A8A),
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun AppsSettings() {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val apps by app.apps.apps.collectAsState()
    Heading(
        "Apps",
        "Switch off any app you don't want to see. Hidden apps still work — they're just kept off the Home dock and the Apps tab (where they're listed at the bottom so you can switch them back on).",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Pill("Show all") { prefs.setHiddenApps(emptySet()) }
        Pill("Hide all") { prefs.setHiddenApps(apps.map { it.packageName }) }
        Pill("Open Fire TV settings") { app.apps.openSystemSettings() }
        Pill("Manage Fire TV apps") { app.apps.openFireTvAppsSettings() }
    }
    if (apps.isEmpty()) {
        Text("No apps found yet.", color = cw.muted, fontSize = 15.sp)
    } else {
        val hidden = prefs.hidden
        apps.forEach { a ->
            ToggleRow(a.label, a.packageName !in hidden) { show ->
                prefs.setHidden(a.packageName, !show)
                if (!show) {
                    val p = prefs.pinned ?: emptyList()
                    if (a.packageName in p) prefs.setPinned(p - a.packageName)
                }
            }
        }
    }
}

@Composable
private fun AboutSettings() {
    val app = CinemaWallApp.instance
    val cw = LocalCw.current
    val context = LocalContext.current
    val update by app.updater.state.collectAsState()
    Heading("About", "Cinema Wall ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")

    Card {
        Text("Updates", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            when {
                update.readyFile != null -> "Cinema Wall v${update.versionName} is downloaded and ready to install."
                update.downloading -> "Downloading v${update.versionName}… ${(update.progress * 100).toInt()}%"
                update.checkingNow -> "Checking GitHub for updates…"
                update.error != null -> update.error!!
                update.statusNote != null -> update.statusNote!!
                else -> "Cinema Wall checks GitHub automatically and lets you update in place without losing your IPTV login."
            },
            color = cw.text2, fontSize = 15.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (update.readyFile != null) {
                Pill("Install v${update.versionName}", primary = true) { app.updater.installReadyApk(context) }
            }
            Pill(if (update.checkingNow || update.downloading) "Checking…" else "Check for updates") {
                app.updater.checkForUpdates(manual = true)
            }
            Pill("Fire TV settings") { app.apps.openSystemSettings() }
            Pill("Manage apps") { app.apps.openFireTvAppsSettings() }
        }
    }

    Card {
        Text("Remote shortcuts", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "≡ Menu on a channel: add or remove a favourite\n" +
                "≡ Menu on an app: pin, move or hide it\n" +
                "While watching live: ▲▼ change channel, OK channel list, ◀▶ show what's on",
            color = cw.text2, fontSize = 15.sp, lineHeight = 22.sp,
        )
    }

    Card {
        Text("Last trailer attempt", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "What happened the last time a trailer tried to load. Take a photo of this if trailers don't play.",
            color = cw.text2, fontSize = 14.sp,
        )
        Text("Use ▲▼ to scroll through it.", color = cw.muted, fontSize = 13.sp)
        // Selectable blocks of lines: Down moves through the report (and the page
        // scrolls with it) instead of jumping back to the menu on the left.
        YouTubeTrailerExtractor.lastReport.lines().take(60).chunked(8).forEach { block ->
            Text(
                block.joinToString("\n"),
                color = cw.text2, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp,
                modifier = Modifier.fillMaxWidth()
                    .tvFocusable(RoundedCornerShape(8.dp), scale = 1.0f) {}
                    .padding(4.dp),
            )
        }
    }

    val crashFile = remember { java.io.File(context.filesDir, CinemaWallApp.CRASH_FILE) }
    var crash by remember { mutableStateOf(if (crashFile.exists()) crashFile.readText() else null) }
    crash?.let { text ->
        Card {
            Text("Last crash", color = Color(0xFFFF9A9A), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Take a photo of this and send it over so the cause can be fixed.",
                color = cw.text2, fontSize = 14.sp,
            )
            Text(
                text.lines().filter { it.isNotBlank() }.take(22).joinToString("\n"),
                color = cw.text2, fontSize = 11.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill("Clear crash report") { crashFile.delete(); crash = null }
        }
    }
}
