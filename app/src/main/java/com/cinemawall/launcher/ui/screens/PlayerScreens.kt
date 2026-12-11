package com.cinemawall.launcher.ui.screens

import android.content.Context
import android.view.KeyEvent
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cinemawall.launcher.R
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.ui.RowPad
import com.cinemawall.launcher.ui.bleed
import com.cinemawall.launcher.data.Channel
import com.cinemawall.launcher.data.IptvRepository
import com.cinemawall.launcher.data.Prefs
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.Eyebrow
import com.cinemawall.launcher.ui.LiveBadge
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.ProgressLine
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.tvFocusable
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// Player helpers
// ---------------------------------------------------------------------------

/**
 * [audioFocus]: the full-screen players take audio focus (other apps' sound
 * pauses, and they pause if another app starts playing). The small previews
 * don't, so they never interrupt anything.
 */
@OptIn(UnstableApi::class)
fun buildPlayer(context: Context, audioFocus: Boolean = false): ExoPlayer {
    val http = DefaultHttpDataSource.Factory()
        .setUserAgent(IptvRepository.USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(20_000)
    // If the main hardware decoder can't handle a stream, try the next one
    // instead of stuttering or failing. The device's own decoders (and Dolby
    // passthrough to a TV or soundbar) come first; the bundled FFmpeg audio
    // decoder is used only for sound the device can't play itself.
    val renderers = DefaultRenderersFactory(context)
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
    val player = ExoPlayer.Builder(context, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(http))
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            audioFocus,
        )
        .build()
    // Full-screen players say so when a programme's sound can't be played at
    // all, rather than showing the picture in silence.
    if (audioFocus) player.addListener(SilentAudioNotice(context.applicationContext))
    return player
}

private class SilentAudioNotice(private val context: Context) : Player.Listener {
    private var warned: Any? = null

    override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
        if (!tracks.containsType(C.TRACK_TYPE_AUDIO) || tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)) return
        val key = tracks.groups.map { it.mediaTrackGroup }
        if (warned == key) return
        warned = key
        val format = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }
            ?.getTrackFormat(0)?.sampleMimeType?.substringAfter('/')?.uppercase()
        android.widget.Toast.makeText(
            context,
            "This programme's sound" + (format?.let { " ($it)" } ?: "") + " can't be played on this device",
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }
}

/**
 * A media session for a full-screen player, so Alexa ("Alexa, pause") and the
 * remote's play/pause buttons reach it.
 */
@Composable
private fun PlayerMediaSession(player: ExoPlayer) {
    val context = LocalContext.current
    DisposableEffect(player) {
        val session = try {
            MediaSession.Builder(context, player).setId("cinemawall-" + SystemClock.elapsedRealtimeNanos()).build()
        } catch (_: Exception) {
            null
        }
        onDispose { session?.release() }
    }
}

/** True while Cinema Wall is on screen (between ON_START and ON_STOP). */
@Composable
private fun rememberInForeground(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var active by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> active = true
                Lifecycle.Event.ON_STOP -> active = false
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return active
}

fun mediaItemFor(url: String): MediaItem {
    val b = MediaItem.Builder().setUri(url)
    val u = url.lowercase().substringBefore('?')
    when {
        u.endsWith(".m3u8") || u.contains("/hls/") -> b.setMimeType(MimeTypes.APPLICATION_M3U8)
        u.endsWith(".ts") -> b.setMimeType(MimeTypes.VIDEO_MP2T)
    }
    return b.build()
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerSurface(player: ExoPlayer, modifier: Modifier = Modifier, controls: Boolean = false) {
    // Keep the screen awake while a video is open, so the Fire TV screensaver
    // doesn't cut in during playback.
    val keepAwakeView = LocalView.current
    DisposableEffect(Unit) {
        keepAwakeView.keepScreenOn = true
        onDispose { keepAwakeView.keepScreenOn = false }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = controls
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                if (controls) {
                    controllerShowTimeoutMs = 4000
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    isFocusable = true
                    post { requestFocus() }
                } else {
                    isFocusable = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            }
        },
        modifier = modifier,
    )
}

/** Small muted live preview used in the TV guide. */
@OptIn(UnstableApi::class)
@Composable
fun LivePreview(url: String?, modifier: Modifier = Modifier, enabled: Boolean = true, muted: Boolean = false) {
    val context = LocalContext.current
    val player = remember { buildPlayer(context).apply { playWhenReady = true } }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }

    // Stop the preview while another app is open, start it again on return.
    val active = rememberInForeground()

    LaunchedEffect(url, active, enabled) {
        player.stop()
        player.clearMediaItems()
        if (url != null && active && enabled) {
            delay(800) // wait until the remote settles on a channel
            player.setMediaItem(mediaItemFor(url))
            player.prepare()
        }
    }
    AndroidView(
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.preview_player, null) as PlayerView).apply {
                this.player = player
                isFocusable = false
                visibility = View.VISIBLE
            }
        },
        modifier = modifier,
    )
}

// ---------------------------------------------------------------------------
// Watching live TV
// ---------------------------------------------------------------------------

@Composable
fun LivePlayerScreen(nav: Navigator, channelId: String) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val cw = LocalCw.current
    val iptv by app.iptv.state.collectAsState()
    val context = LocalContext.current
    val now = rememberNow(10_000L)

    // The channel on screen now (changes as you zap). When the channel list is
    // refreshed while watching, stay on it rather than jumping back to the one
    // this screen was opened with.
    var playingId by remember { mutableStateOf(channelId) }
    val list = remember(iptv.channels, channelId) {
        val favs = prefs.favourites.mapNotNull { iptv.channel(it) }
        if (favs.any { it.id == channelId }) favs else iptv.channels
    }
    var index by remember(list) {
        mutableIntStateOf(
            list.indexOfFirst { it.id == playingId }.takeIf { it >= 0 }
                ?: list.indexOfFirst { it.id == channelId }.coerceAtLeast(0)
        )
    }
    val channel = list.getOrNull(index)
    // Stop streaming while another app is in front or the TV is asleep.
    val inForeground = rememberInForeground()

    val player = remember {
        buildPlayer(context, audioFocus = true).apply {
            playWhenReady = true
            setWakeMode(C.WAKE_MODE_NETWORK) // keep Wi-Fi awake for all-day viewing
        }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var attempts by remember { mutableIntStateOf(0) }
    var showBanner by remember { mutableStateOf(true) }
    var bannerToken by remember { mutableIntStateOf(0) }
    var showList by remember { mutableStateOf(false) }
    val rootFocus = remember { FocusRequester() }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = e.errorCodeName
                // Fell too far behind a live stream: jump back to live straight away.
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition()
                    player.prepare()
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) { error = null; attempts = 0 }
            }
        }
        player.addListener(listener)
        app.remote.playerActive = true
        onDispose {
            app.remote.playerActive = false
            app.remote.publishStatusNow()
            player.removeListener(listener)
            player.release()
        }
    }

    PlayerMediaSession(player)

    fun load(c: Channel) {
        error = null
        player.setMediaItem(mediaItemFor(c.url))
        player.prepare()
        player.play()
    }

    LaunchedEffect(inForeground) {
        if (!inForeground) {
            player.stop() // frees the stream (and the provider connection) until we're back
        }
    }

    val firstTune = remember { booleanArrayOf(true) }
    LaunchedEffect(channel?.id, inForeground) {
        if (channel == null || !inForeground) return@LaunchedEffect
        playingId = channel.id
        showBanner = true
        bannerToken++
        // Holding ▲/▼ steps through channels; only tune once the remote settles.
        if (!firstTune[0]) delay(350)
        firstTune[0] = false
        prefs.lastChannel = channel.id
        error = null
        attempts = 0
        load(channel)
    }

    // Reconnect only when playback has actually failed: the player reported
    // an error, or the live stream ended. Slow or jerky pictures are left
    // alone. Retries after 5s, 10s, 20s, 30s, then every minute, with no limit.
    LaunchedEffect(channel?.id, inForeground) {
        if (channel == null || !inForeground) return@LaunchedEffect
        var failedSince = 0L
        while (true) {
            delay(2_000)
            val failed = error != null || player.playbackState == Player.STATE_ENDED ||
                (player.playbackState == Player.STATE_IDLE && player.playerError != null)
            val t = SystemClock.elapsedRealtime()
            if (!failed) {
                failedSince = 0L
            } else if (failedSince == 0L) {
                failedSince = t
            } else {
                val wait = when (attempts) {
                    0 -> 5_000L
                    1 -> 10_000L
                    2 -> 20_000L
                    3 -> 30_000L
                    else -> 60_000L
                }
                if (t - failedSince >= wait) {
                    attempts++
                    failedSince = 0L
                    load(channel)
                }
            }
        }
    }

    // Tell the phone remote what's on and whether it's playing.
    LaunchedEffect(channel?.id, attempts, error) {
        val c = channel ?: return@LaunchedEffect
        app.remote.publishStatus(
            "${c.number} · ${c.name}",
            iptv.nowOn(c)?.title.orEmpty(),
            if (attempts > 0 || error != null) "Picture lost, reconnecting automatically" else "Playing",
        )
    }
    LaunchedEffect(bannerToken) {
        delay(5000)
        showBanner = false
    }
    LaunchedEffect(showList) {
        if (!showList) {
            delay(80)
            try { rootFocus.requestFocus() } catch (_: Exception) {}
        }
    }

    BackHandler(enabled = showList) { showList = false }
    // Back goes to the TV guide, which opens on this channel.
    BackHandler(enabled = !showList) { nav.leavePlayer() }

    fun step(d: Int) {
        if (list.isEmpty()) return
        index = (index + d + list.size) % list.size
    }

    // Commands from the phone remote while this screen is open.
    val currentChannel by rememberUpdatedState(channel)
    val currentStep by rememberUpdatedState<(Int) -> Unit>({ d -> step(d) })
    LaunchedEffect(Unit) {
        app.remote.playerCommands.collect { cmd ->
            when (cmd) {
                "next" -> currentStep(1)
                "prev" -> currentStep(-1)
                "reload" -> currentChannel?.let { attempts = 0; load(it) }
            }
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || showList) return@onKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    // ▲ / ▼ move up and down the channel list (as on screen); the
                    // remote's Channel + / − go to the next / previous number.
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> { step(-1); true }
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP -> { step(1); true }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { showList = true; true }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_INFO -> {
                        showBanner = true; bannerToken++; true
                    }
                    KeyEvent.KEYCODE_MENU -> {
                        // Once per press: holding the button must not flip it back and forth.
                        if (e.nativeKeyEvent.repeatCount == 0) channel?.let { prefs.toggleFavourite(it.id) }
                        showBanner = true; bannerToken++; true
                    }
                    else -> false
                }
            }
            .focusRequester(rootFocus)
            .focusable()
    ) {
        PlayerSurface(player, Modifier.fillMaxSize())

        if (channel == null) {
            Text("No channels yet — add a playlist in Settings.", color = Color.White, fontSize = 20.sp, modifier = Modifier.align(Alignment.Center))
        }

        if (channel != null && (error != null || attempts > 0)) {
            Column(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(18.dp)).background(Color(0xCC140D1C)).padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Picture lost — reconnecting automatically", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    (if (attempts > 0) "Attempt $attempts · " else "") + "keeps trying until it's back. ▲▼ to try another channel.",
                    color = cw.muted, fontSize = 15.sp,
                )
            }
        }

        if (showBanner && channel != null && !showList) {
            val prog = iptv.nowOn(channel, now)
            val next = iptv.nextAfter(channel, now)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xE60A0610))
                )
            )
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 48.dp, vertical = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(
                    Modifier.size(88.dp).clip(RoundedCornerShape(20.dp)).background(cw.surface2),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text("${channel.number}", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text(channel.name.take(10).uppercase(), color = cw.text2, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        LiveBadge()
                        Eyebrow(channel.name + if (prefs.isFavourite(channel.id)) "  ★" else "")
                    }
                    Text(
                        prog?.title ?: channel.name, color = Color.White, fontSize = 38.sp, fontFamily = DisplayFont,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (prog != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(clock(prog.start), color = cw.text2, fontSize = 14.sp)
                            ProgressLine(prog.progress(now), Modifier.weight(1f))
                            Text(clock(prog.stop), color = cw.text2, fontSize = 14.sp)
                        }
                    }
                    Text(
                        (if (next != null) "Next · ${clock(next.start)} ${next.title}   ·   " else "") +
                            "▲▼ change channel · OK channel list · ≡ favourite",
                        color = cw.text2, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (showList) {
            ChannelListOverlay(
                list = list,
                currentIndex = index,
                prefs = prefs,
                nowOf = { c -> iptv.nowOn(c, now)?.title },
                modifier = Modifier.align(Alignment.CenterEnd),
            ) { i ->
                index = i
                showList = false
            }
        }
    }
}

@Composable
private fun ChannelListOverlay(
    list: List<com.cinemawall.launcher.data.Channel>,
    currentIndex: Int,
    prefs: Prefs,
    nowOf: (com.cinemawall.launcher.data.Channel) -> String?,
    modifier: Modifier = Modifier,
    onPick: (Int) -> Unit,
) {
    val cw = LocalCw.current
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 3).coerceAtLeast(0))
    val first = remember { FocusRequester() }
    AutoFocus(first)
    Column(
        modifier.padding(28.dp).width(360.dp).fillMaxHeight()
            .clip(RoundedCornerShape(24.dp)).background(Color(0xE6140D1C)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Channels", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(6.dp))
        LazyColumn(state = state, contentPadding = PaddingValues(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
                val current = i == currentIndex
                Row(
                    Modifier.fillMaxWidth().height(58.dp)
                        .then(if (current) Modifier.focusRequester(first) else Modifier)
                        .tvFocusable(RoundedCornerShape(14.dp), scale = 1.02f) { onPick(i) }
                        .background(if (current) cw.surface2 else Color.Transparent)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("${c.number}", color = cw.muted, fontSize = 14.sp, modifier = Modifier.width(40.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            c.name + if (prefs.isFavourite(c.id)) " ★" else "", color = Color.White, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        nowOf(c)?.let { Text(it, color = cw.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Watching a film or episode
// ---------------------------------------------------------------------------

@Composable
fun VodPlayerScreen(nav: Navigator, r: Route.PlayVod) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val context = LocalContext.current
    val cw = LocalCw.current
    val player = remember { buildPlayer(context, audioFocus = true).apply { playWhenReady = true } }
    // The library's current address for this title (the saved one may carry an old login).
    val url = remember(r) { app.iptv.currentVodUrl(r.key, r.url) }
    var error by remember { mutableStateOf<String?>(null) }
    var retries by remember { mutableIntStateOf(0) }
    var retryToken by remember { mutableIntStateOf(0) }

    fun save() {
        val dur = player.duration.let { if (it == C.TIME_UNSET || it < 0) 0L else it }
        prefs.saveResume(
            Prefs.Resume(
                key = r.key, title = r.title, subtitle = r.subtitle, art = r.art, url = url,
                position = player.currentPosition.coerceAtLeast(0L), duration = dur,
                seriesId = r.seriesId, updated = System.currentTimeMillis(),
            )
        )
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = e.errorCodeName
                retryToken++
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) { error = null; retries = 0 }
            }
        }
        player.addListener(listener)
        r.seriesId?.let { prefs.setLastEpisode(it, r.key) }
        // Older versions saved episodes under "e:<address>".
        val start = prefs.resumePosition(r.key).takeIf { it > 0 } ?: prefs.resumePosition("e:${r.url}")
        player.setMediaItem(mediaItemFor(url), start)
        player.prepare()
        onDispose {
            save()
            player.removeListener(listener)
            player.release()
        }
    }
    // After an error, try again from the same point (up to 5 times).
    LaunchedEffect(retryToken) {
        if (retryToken == 0 || retries >= 5) return@LaunchedEffect
        delay(3_000L * (retries + 1))
        retries++
        player.prepare() // carries on from the current position
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            if (player.isPlaying) save()
        }
    }
    PlayerMediaSession(player)
    // Leaving for another app or sleep: remember the spot and pause (it stays paused on return).
    val inForeground = rememberInForeground()
    LaunchedEffect(inForeground) {
        if (!inForeground) {
            if (player.currentPosition > 0) save()
            player.pause()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        PlayerSurface(player, Modifier.fillMaxSize(), controls = true)
        error?.let {
            Column(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(18.dp)).background(Color(0xCC140D1C)).padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (retries < 5) "Playback problem — trying again ($it)" else "This title won't play right now ($it)",
                    color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (retries < 5) "Attempt ${retries + 1} of 5 · carries on where it stopped" else "Press Back to return.",
                    color = cw.muted, fontSize = 15.sp,
                )
            }
        }
    }
}
