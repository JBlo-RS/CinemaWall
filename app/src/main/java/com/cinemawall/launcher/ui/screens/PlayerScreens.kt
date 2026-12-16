package com.cinemawall.launcher.ui.screens

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.VideoSize
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import java.io.IOException
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.imageLoader
import com.cinemawall.launcher.CinemaWallApp
import com.cinemawall.launcher.R
import com.cinemawall.launcher.data.Channel
import com.cinemawall.launcher.data.DisplayNames
import com.cinemawall.launcher.data.Episode
import com.cinemawall.launcher.data.IptvRepository
import com.cinemawall.launcher.data.Prefs
import com.cinemawall.launcher.data.TrailerStream
import com.cinemawall.launcher.data.YouTubeChunkedDataSource
import com.cinemawall.launcher.data.YouTubeTrailerExtractor
import com.cinemawall.launcher.data.episodeKey
import com.cinemawall.launcher.data.matches
import com.cinemawall.launcher.ui.AutoFocus
import com.cinemawall.launcher.ui.DisplayFont
import com.cinemawall.launcher.ui.Eyebrow
import com.cinemawall.launcher.ui.LiveBadge
import com.cinemawall.launcher.ui.LocalCw
import com.cinemawall.launcher.ui.Navigator
import com.cinemawall.launcher.ui.Pill
import com.cinemawall.launcher.ui.ProgressLine
import com.cinemawall.launcher.ui.QualityBadge
import com.cinemawall.launcher.ui.Route
import com.cinemawall.launcher.ui.clock
import com.cinemawall.launcher.ui.rememberNow
import com.cinemawall.launcher.ui.tvFocusable
import kotlinx.coroutines.delay
import java.util.Locale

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
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(12_000)
    // Hardware decoders (and Dolby passthrough to a TV/soundbar) come first;
    // the bundled FFmpeg audio decoder steps in for formats the device can't decode.
    val renderers = DefaultRenderersFactory(context)
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
    // Keep ExoPlayer's Java-heap media buffer strictly bounded on Firesticks
    // (Fire OS 6 has a tight heap where an unbounded 50s MKV buffer causes OOM/ANR).
    val isOldAndroid = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
    val loadControl = if (audioFocus) {
        DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(12_000, 22_000, 2_000, 4_000)
            .setTargetBufferBytes(if (isOldAndroid) 24 * 1024 * 1024 else 32 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(0, false)
            .build()
    } else {
        DefaultLoadControl.Builder()
            .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(4_000, 8_000, 1_500, 2_500)
            .setTargetBufferBytes(6 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(0, false)
            .build()
    }
    val player = ExoPlayer.Builder(context, renderers)
        .setLoadControl(loadControl)
        .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(http))
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            audioFocus,
        )
        .build()
    // Always prefer English audio when streams carry multiple languages (e.g. Russian + English).
    player.trackSelectionParameters = player.trackSelectionParameters
        .buildUpon()
        .setPreferredAudioLanguages("en", "eng", "en-GB", "en-US")
        .build()
    if (audioFocus) player.addListener(SilentAudioNotice(context.applicationContext))
    return player
}

/**
 * Automatically switches to an English audio track if the container put another
 * language (like Russian) first or labelled the English track without a standard
 * ISO code ("und" + "English"). Stops interfering once the viewer picks a track.
 */
@OptIn(UnstableApi::class)
private class EnglishAudioSelector(
    private val player: ExoPlayer,
    private val isManual: () -> Boolean,
) : Player.Listener {
    private var handledKey: Any? = null

    override fun onTracksChanged(tracks: Tracks) {
        if (isManual()) return
        val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audioGroups.isEmpty()) return
        val key = audioGroups.map { it.mediaTrackGroup }
        if (handledKey == key) return

        // If an English audio track is already selected, leave it alone.
        for (g in audioGroups) {
            for (i in 0 until g.length) {
                if (g.isTrackSelected(i)) {
                    val f = g.getTrackFormat(i)
                    if (DisplayNames.isEnglishAudio(f.language, f.label)) {
                        handledKey = key
                        return
                    }
                }
            }
        }

        // Otherwise find the first supported English track (by language code or label).
        for (g in audioGroups) {
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                if (DisplayNames.isEnglishAudio(f.language, f.label)) {
                    handledKey = key
                    player.trackSelectionParameters = player.trackSelectionParameters
                        .buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                        .addOverride(TrackSelectionOverride(g.mediaTrackGroup, i))
                        .build()
                    return
                }
            }
        }
        handledKey = key
    }
}

private class SilentAudioNotice(private val context: Context) : Player.Listener {
    private var warned: Any? = null

    override fun onTracksChanged(tracks: Tracks) {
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
fun PlayerSurface(player: ExoPlayer, modifier: Modifier = Modifier) {
    val keepAwakeView = LocalView.current
    DisposableEffect(Unit) {
        keepAwakeView.keepScreenOn = true
        onDispose { keepAwakeView.keepScreenOn = false }
    }
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                this.player = player
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                isFocusable = false
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        },
        modifier = modifier,
    )
}

/** Small live preview used on Home and in the TV guide. */
@OptIn(UnstableApi::class)
@Composable
fun LivePreview(url: String?, modifier: Modifier = Modifier, enabled: Boolean = true, muted: Boolean = false) {
    val context = LocalContext.current
    val player = remember { buildPlayer(context).apply { playWhenReady = true } }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }

    val active = rememberInForeground()

    LaunchedEffect(url, active, enabled) {
        player.stop()
        player.clearMediaItems()
        if (url != null && active && enabled) {
            delay(800)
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

/**
 * What each of the player's worker threads is doing right now (top few steps),
 * for the trailer report: shows exactly where a stuck player is waiting.
 */
fun playerThreadsReport(): String = try {
    Thread.getAllStackTraces().entries
        .filter { it.key.name.startsWith("ExoPlayer") }
        .take(5)
        .joinToString("\n") { (thread, stack) ->
            "[${thread.name}] " + stack.take(5).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}" }
        }
        .ifBlank { "[no player threads]" }
} catch (e: Exception) {
    "[threads unavailable: ${e.javaClass.simpleName}]"
}

/**
 * Player for trailers. Unlike the shared [buildPlayer] trailer setting (a 6 MB
 * buffer meant for small previews), it keeps a normal trailer-sized buffer,
 * and it waits at most half a second when the picture is taken away or the
 * player is closed, so leaving a page never freezes the app.
 */
@OptIn(UnstableApi::class)
fun buildTrailerPlayer(context: Context): ExoPlayer {
    val isOld = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
    val loadControl = DefaultLoadControl.Builder()
        .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
        .setBufferDurationsMs(8_000, 20_000, 2_500, 5_000)
        .setTargetBufferBytes(if (isOld) 16 * 1024 * 1024 else 32 * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(false)
        .setBackBuffer(0, false)
        .build()
    // Decode trailer video in software first. The report showed the player
    // stuck inside MediaCodec.native_setup waiting for one of the Firestick's
    // few hardware video decoders; software decoders have no such limit, and a
    // 720p trailer is light enough for them. Films and live TV keep hardware.
    val softwareFirst = MediaCodecSelector { mimeType, requiresSecure, requiresTunneling ->
        val decoders = MediaCodecUtil.getDecoderInfos(mimeType, requiresSecure, requiresTunneling)
        if (mimeType.startsWith("video/")) decoders.sortedBy { if (it.softwareOnly) 0 else 1 } else decoders
    }
    val renderers = DefaultRenderersFactory(context)
        .setEnableDecoderFallback(true)
        .setMediaCodecSelector(softwareFirst)
    return ExoPlayer.Builder(context, renderers)
        .setLoadControl(loadControl)
        .setDetachSurfaceTimeoutMs(500)
        .setReleaseTimeoutMs(500)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            false,
        )
        .build()
}

/**
 * Full-bleed Nuvio-style background trailer player with a tiny 6 MB buffer cap.
 * Smoothly notifies [onReady] on first rendered frame and releases immediately on exit.
 */
@OptIn(UnstableApi::class)
@Composable
fun TrailerBackgroundPlayer(
    stream: TrailerStream,
    muted: Boolean,
    modifier: Modifier = Modifier,
    onReady: (Boolean) -> Unit = {},
    onEnded: () -> Unit = {},
    onFailed: () -> Unit = {},
) {
    val context = LocalContext.current
    val player = remember(stream.videoUrl) {
        buildTrailerPlayer(context).apply {
            playWhenReady = true
            val isOld = Build.VERSION.SDK_INT < Build.VERSION_CODES.O
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredVideoMimeType(MimeTypes.VIDEO_H264)
                .setMaxVideoSize(if (isOld) 1280 else 1920, if (isOld) 720 else 1080)
                .build()
        }
    }
    val active = rememberInForeground()
    var firstFrame by remember(stream.videoUrl) { mutableStateOf(false) }
    // The trailer's video layer is only put on screen during a full window
    // layout. Compose keeps the player's own layout requests from reaching the
    // window, so on the Firestick the trailer played with sound but no picture
    // until a button press happened to cause one. Ask the window directly.
    val viewRef = remember { arrayOfNulls<PlayerView>(1) }
    fun relayout() {
        val v = viewRef[0] ?: return
        v.post {
            if (v.width > 0 && v.height > 0) {
                v.measure(
                    View.MeasureSpec.makeMeasureSpec(v.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(v.height, View.MeasureSpec.EXACTLY),
                )
                v.layout(v.left, v.top, v.right, v.bottom)
            }
            v.videoSurfaceView?.requestLayout()
            v.requestLayout()
            v.invalidate()
            v.rootView.requestLayout()
            v.rootView.invalidate()
        }
    }
    var onHls by remember(stream.videoUrl) { mutableStateOf(stream.isHls) }
    val downloaded = remember(stream.videoUrl) { java.util.concurrent.atomic.AtomicLong(0) }
    val startedAt = remember(stream.videoUrl) { SystemClock.elapsedRealtime() }
    fun event(text: String) {
        val secs = (SystemClock.elapsedRealtime() - startedAt) / 100 / 10.0
        YouTubeTrailerExtractor.note("+${secs}s $text")
    }

    // Trailer media is downloaded with the player's plain default identity, as
    // Nuvio does. Claiming to be Safari or the YouTube app here got the
    // download throttled to ~20 KB/s, so the trailer never finished buffering.
    val factory = remember(stream.videoUrl) {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(15_000)
            .setTransferListener(object : TransferListener {
                override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
                override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
                override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                    downloaded.addAndGet(bytesTransferred.toLong())
                }
                override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {}
            })
        // YouTube files are fetched in 10 MB pieces; whole-file requests get throttled or cut off.
        DefaultMediaSourceFactory(context).setDataSourceFactory(YouTubeChunkedDataSource.Factory(http))
    }

    fun load(hls: Boolean) {
        val hlsUrl = if (stream.isHls) stream.videoUrl else stream.hlsFallback
        when {
            hls && hlsUrl != null -> player.setMediaSource(
                factory.createMediaSource(MediaItem.Builder().setUri(hlsUrl).setMimeType(MimeTypes.APPLICATION_M3U8).build())
            )
            !stream.audioUrl.isNullOrBlank() -> player.setMediaSource(
                MergingMediaSource(
                    factory.createMediaSource(MediaItem.fromUri(stream.videoUrl)),
                    factory.createMediaSource(MediaItem.fromUri(stream.audioUrl)),
                )
            )
            else -> player.setMediaSource(factory.createMediaSource(MediaItem.fromUri(stream.videoUrl)))
        }
        player.prepare()
    }

    // Never sit forever on a trailer that won't show a picture. After 20 s with
    // no picture, switch from the separate files to HLS if there is one;
    // otherwise give up cleanly (while still on the page) and say so.
    LaunchedEffect(player, onHls) {
        val startBytes = downloaded.get()
        delay(20_000)
        if (firstFrame) return@LaunchedEffect
        val kb = (downloaded.get() - startBytes) / 1024
        val line = "No picture after 20 s on ${if (onHls) "HLS" else "separate files"} " +
            "(player state ${player.playbackState}, buffered ${player.totalBufferedDuration / 1000}s, downloaded $kb KB)"
        YouTubeTrailerExtractor.note(playerThreadsReport())
        if (!onHls && stream.hlsFallback != null) {
            YouTubeTrailerExtractor.note("$line — trying HLS.")
            load(true)
            onHls = true
        } else {
            YouTubeTrailerExtractor.note("$line — gave up.")
            onReady(false)
            onFailed()
            onEnded()
        }
    }

    LaunchedEffect(muted, player) {
        player.volume = if (muted) 0f else 1f
    }

    LaunchedEffect(active, player) {
        if (!active) player.pause() else player.play()
    }

    // Safety net: while the sound is playing but no picture has appeared yet,
    // keep asking for a window layout (twice a second, for up to 15 s).
    LaunchedEffect(player) {
        var noted = false
        repeat(30) {
            delay(500)
            if (firstFrame) return@LaunchedEffect
            if (player.isPlaying) {
                if (!noted) {
                    noted = true
                    event("sound playing before picture - refreshing the screen layout")
                }
                relayout()
            }
        }
    }

    DisposableEffect(player, stream.videoUrl) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                relayout()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && !firstFrame) relayout()
            }
            override fun onRenderedFirstFrame() {
                relayout()
                if (!firstFrame) {
                    YouTubeTrailerExtractor.note("Picture showing (${if (onHls) "HLS" else "separate files"}, ${downloaded.get() / 1024} KB downloaded).")
                }
                firstFrame = true
                onReady(true)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    onReady(false)
                    onEnded()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                val why = "Player stopped: ${error.errorCodeName}" + (error.cause?.message?.let { " ($it)" } ?: "")
                if (!onHls && !firstFrame && stream.hlsFallback != null) {
                    YouTubeTrailerExtractor.note("$why — trying HLS.")
                    load(true)
                    onHls = true
                    return
                }
                YouTubeTrailerExtractor.note(why)
                onReady(false)
                onFailed()
                onEnded()
            }
        }
        player.addListener(listener)
        val analytics = object : AnalyticsListener {
            override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
                event("state ${when (state) { 1 -> "idle"; 2 -> "loading"; 3 -> "ready"; 4 -> "ended"; else -> "$state" }}")
            }
            override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                event("video ${format.sampleMimeType} ${format.width}x${format.height} ${format.frameRate.toInt()}fps ${format.codecs ?: ""}")
            }
            override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                event("audio ${format.sampleMimeType} ${format.sampleRate}Hz ${format.channelCount}ch")
            }
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                event("video decoder $decoderName ready (${initializationDurationMs} ms)")
            }
            override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                event("audio decoder $decoderName ready (${initializationDurationMs} ms)")
            }
            override fun onLoadError(
                eventTime: AnalyticsListener.EventTime,
                loadEventInfo: LoadEventInfo,
                mediaLoadData: MediaLoadData,
                error: IOException,
                wasCanceled: Boolean,
            ) {
                event("download error: ${error.javaClass.simpleName} ${error.message.orEmpty().take(80)}")
            }
        }
        player.addAnalyticsListener(analytics)
        player.volume = if (muted) 0f else 1f
        load(onHls)
        onDispose {
            onReady(false)
            player.removeListener(listener)
            player.removeAnalyticsListener(analytics)
            player.release()
        }
    }

    AndroidView(
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.trailer_player, null) as PlayerView).also { viewRef[0] = it }.apply {
                this.player = player
                isFocusable = false
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                visibility = View.VISIBLE
                addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(view: View) { relayout() }
                    override fun onViewDetachedFromWindow(view: View) {}
                })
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
    val inForeground = rememberInForeground()

    val player = remember {
        buildPlayer(context, audioFocus = true).apply {
            playWhenReady = true
            setWakeMode(C.WAKE_MODE_NETWORK)
            // Land seeks directly on the nearest keyframe so Fire OS 6's MediaTek H.264
            // decoder never stalls decoding hundreds of inter-frames after a flush.
            setSeekParameters(SeekParameters.PREVIOUS_SYNC)
        }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var attempts by remember { mutableIntStateOf(0) }
    var showBanner by remember { mutableStateOf(true) }
    var bannerToken by remember { mutableIntStateOf(0) }
    var showControls by remember { mutableStateOf(false) }
    var controlsToken by remember { mutableIntStateOf(0) }
    var showList by remember { mutableStateOf(false) }
    var liveMenu by remember { mutableStateOf(VodMenu.None) }
    var manualAudio by remember { mutableStateOf(false) }
    var subsDisabled by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    val rootFocus = remember { FocusRequester() }
    val controlsFocus = remember { FocusRequester() }

    fun refreshTracks() {
        val t = player.currentTracks
        audioTracks = extractAudioTracks(t)
        subtitleTracks = extractSubtitleTracks(t, subsDisabled)
    }

    DisposableEffect(Unit) {
        val engSelector = EnglishAudioSelector(player) { manualAudio }
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = e.errorCodeName
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition()
                    player.prepare()
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) { error = null; attempts = 0 }
            }
            override fun onTracksChanged(tracks: Tracks) {
                refreshTracks()
            }
        }
        player.addListener(engSelector)
        player.addListener(listener)
        app.iptv.playbackActive = true
        app.remote.playerActive = true
        try { context.imageLoader.memoryCache?.clear() } catch (_: Exception) {}
        onDispose {
            app.iptv.playbackActive = false
            app.remote.playerActive = false
            app.remote.publishStatusNow()
            player.removeListener(engSelector)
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
        if (!inForeground) player.stop()
    }

    val firstTune = remember { booleanArrayOf(true) }
    LaunchedEffect(channel?.id, inForeground) {
        if (channel == null || !inForeground) return@LaunchedEffect
        playingId = channel.id
        showBanner = true
        bannerToken++
        if (!firstTune[0]) delay(350)
        firstTune[0] = false
        prefs.lastChannel = channel.id
        error = null
        attempts = 0
        load(channel)
    }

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

    LaunchedEffect(channel?.id, attempts, error) {
        val c = channel ?: return@LaunchedEffect
        app.remote.publishStatus(
            DisplayNames.cleanChannel(c.name),
            iptv.nowOn(c)?.title.orEmpty(),
            if (attempts > 0 || error != null) "Picture lost, reconnecting automatically" else "Playing",
        )
    }
    LaunchedEffect(bannerToken) {
        delay(4500)
        showBanner = false
    }
    LaunchedEffect(controlsToken, showControls, liveMenu, showList) {
        if (showControls && liveMenu == VodMenu.None && !showList) {
            delay(6000)
            showControls = false
        }
    }
    LaunchedEffect(showList, showControls, liveMenu) {
        delay(60)
        try {
            when {
                showList || liveMenu != VodMenu.None -> Unit // drawer handles its own AutoFocus
                showControls -> controlsFocus.requestFocus()
                else -> rootFocus.requestFocus()
            }
        } catch (_: Exception) {}
    }

    // Single unambiguous Back handler: always closes any open overlay in 1 press!
    BackHandler {
        when {
            liveMenu != VodMenu.None -> { liveMenu = VodMenu.None; showControls = true; controlsToken++ }
            showList -> showList = false
            showControls -> showControls = false
            showBanner -> showBanner = false
            else -> nav.leavePlayer()
        }
    }

    fun step(d: Int) {
        if (list.isEmpty()) return
        manualAudio = false
        index = (index + d + list.size) % list.size
    }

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

    val activeAudioLabel = audioTracks.firstOrNull { it.selected }?.label?.substringBefore(" · ") ?: "Auto"
    val activeSubLabel = subtitleTracks.firstOrNull { it.selected }?.label ?: "Off"

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                if (showList || liveMenu != VodMenu.None) return@onKeyEvent false
                if (showControls) {
                    controlsToken++
                    return@onKeyEvent false
                }
                when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> { step(-1); true }
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP -> { step(1); true }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        showBanner = false
                        showControls = true
                        controlsToken++
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        showBanner = false
                        showControls = false
                        showList = true
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_INFO -> {
                        showBanner = true; bannerToken++; true
                    }
                    KeyEvent.KEYCODE_MENU -> {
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
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(18.dp)).background(Color(0xD90A0B0F)).padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Picture lost — reconnecting automatically", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    (if (attempts > 0) "Attempt $attempts · " else "") + "keeps trying until it's back. ▲▼ to try another channel.",
                    color = cw.muted, fontSize = 15.sp,
                )
            }
        }

        if ((showBanner || showControls) && channel != null && !showList && liveMenu == VodMenu.None) {
            val cleanName = DisplayNames.cleanChannel(channel.name)
            val quality = DisplayNames.qualityTag(channel.name)
            val prog = iptv.nowOn(channel, now)
            val next = iptv.nextAfter(channel, now)
            val isFav = prefs.isFavourite(channel.id)
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.48f to Color.Transparent, 1f to Color(0xF0050609))
                )
            )
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 48.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(
                        Modifier.size(84.dp).clip(RoundedCornerShape(18.dp)).background(cw.surface2),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!channel.logo.isNullOrBlank()) {
                            AsyncImage(channel.logo, cleanName, Modifier.fillMaxSize().padding(10.dp), contentScale = ContentScale.Fit)
                        } else {
                            Text(cleanName.take(2).uppercase(), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            LiveBadge()
                            if (quality.isNotEmpty()) QualityBadge(quality)
                            Eyebrow(cleanName + if (isFav) "  ★" else "")
                        }
                        Text(
                            prog?.title ?: cleanName, color = Color.White, fontSize = 34.sp, fontFamily = DisplayFont,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (prog != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(clock(prog.start), color = cw.text2, fontSize = 13.sp)
                                ProgressLine(prog.progress(now), Modifier.weight(1f))
                                Text(clock(prog.stop), color = cw.text2, fontSize = 13.sp)
                            }
                        }
                        if (!showControls) {
                            Text(
                                (if (next != null) "Next · ${clock(next.start)} ${next.title}   ·   " else "") +
                                    "OK options  ·  ◀ channels  ·  ▲▼ zap",
                                color = cw.text2, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (showControls) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Pill("Channels", Modifier.focusRequester(controlsFocus), primary = true) {
                            showControls = false
                            showList = true
                        }
                        Pill("TV Guide") { nav.leavePlayer() }
                        Pill("Audio · $activeAudioLabel") {
                            refreshTracks()
                            showControls = false
                            liveMenu = VodMenu.Audio
                        }
                        if (subtitleTracks.size > 1) {
                            Pill("Subtitles · $activeSubLabel") {
                                refreshTracks()
                                showControls = false
                                liveMenu = VodMenu.Subtitles
                            }
                        }
                        Pill(if (isFav) "★ Remove fav" else "☆ Favourite") {
                            prefs.toggleFavourite(channel.id)
                            controlsToken++
                        }
                        Pill("⟳ Reload") {
                            attempts = 0
                            load(channel)
                            showControls = false
                        }
                    }
                }
            }
        }

        if (showList) {
            ChannelListOverlay(
                list = list,
                currentIndex = index,
                prefs = prefs,
                nowOf = { c -> iptv.nowOn(c, now)?.title },
                modifier = Modifier.align(Alignment.CenterStart),
                onDismiss = { showList = false },
            ) { i ->
                manualAudio = false
                index = i
                showList = false
            }
        }

        if (liveMenu != VodMenu.None) {
            val isAudio = liveMenu == VodMenu.Audio
            val options = if (isAudio) audioTracks else subtitleTracks
            TrackPickerDrawer(
                title = if (isAudio) "Audio track" else "Subtitles",
                subtitle = "Press Back to close",
                options = options,
                modifier = Modifier.align(Alignment.CenterEnd),
                onPick = { opt ->
                    if (isAudio && opt.group != null) {
                        manualAudio = true
                        player.trackSelectionParameters = player.trackSelectionParameters
                            .buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .addOverride(TrackSelectionOverride(opt.group, opt.trackIndex))
                            .build()
                    } else if (!isAudio) {
                        if (opt.group == null) {
                            subsDisabled = true
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .build()
                        } else {
                            subsDisabled = false
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .addOverride(TrackSelectionOverride(opt.group, opt.trackIndex))
                                .build()
                        }
                    }
                    refreshTracks()
                    liveMenu = VodMenu.None
                    showControls = false
                },
            )
        }
    }
}

@Composable
private fun ChannelListOverlay(
    list: List<Channel>,
    currentIndex: Int,
    prefs: Prefs,
    nowOf: (Channel) -> String?,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 3).coerceAtLeast(0))
    val first = remember { FocusRequester() }
    AutoFocus(first)
    // NexTV-style floating translucent frosted glass channel list on the LEFT over live video
    Column(
        modifier
            .padding(start = 24.dp, top = 24.dp, bottom = 24.dp)
            .width(356.dp)
            .fillMaxHeight()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown &&
                    (e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || e.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_BACK)
                ) {
                    onDismiss()
                    true
                } else false
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LazyColumn(state = state, contentPadding = PaddingValues(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(list, key = { _, c -> c.id }) { i, c ->
                val current = i == currentIndex
                val cleanName = DisplayNames.cleanChannel(c.name)
                val quality = DisplayNames.qualityTag(c.name)
                Row(
                    Modifier.fillMaxWidth().height(64.dp)
                        .then(if (current) Modifier.focusRequester(first) else Modifier)
                        .tvFocusable(RoundedCornerShape(12.dp), scale = 1.03f) { onPick(i) }
                        .background(if (current) Color(0xD9323642) else Color(0xB814161D))
                        .border(1.dp, if (current) Color(0x55FFFFFF) else Color(0x22FFFFFF), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x55000000)), contentAlignment = Alignment.Center) {
                        if (!c.logo.isNullOrBlank()) AsyncImage(c.logo, cleanName, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
                        else Text(cleanName.take(2).uppercase(), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                cleanName.uppercase() + if (prefs.isFavourite(c.id)) " ★" else "",
                                color = Color.White, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (quality.isNotEmpty()) QualityBadge(quality)
                        }
                        nowOf(c)?.let {
                            Text(it, color = Color(0xFFBDC2D0), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Watching a film or episode (custom Netflix-style TV player)
// ---------------------------------------------------------------------------

private enum class VodMenu { None, Audio, Subtitles }

private data class TrackOption(
    val group: TrackGroup?, // null = "Off" (subtitles)
    val trackIndex: Int,
    val label: String,
    val detail: String,
    val selected: Boolean,
)

private fun formatLanguage(code: String?): String {
    val c = code.orEmpty().trim()
    if (c.isEmpty() || c.equals("und", ignoreCase = true) || c.equals("unknown", ignoreCase = true)) return ""
    return try {
        val loc = Locale.forLanguageTag(c.replace('_', '-'))
        loc.getDisplayLanguage(Locale.ENGLISH).replaceFirstChar { it.uppercase() }.ifBlank { c.uppercase() }
    } catch (_: Exception) {
        c.uppercase()
    }
}

private fun audioTrackLabel(f: Format, idx: Int): Pair<String, String> {
    val lang = formatLanguage(f.language)
    val lbl = f.label.orEmpty().trim()
    val main = when {
        lang.isNotEmpty() && lbl.isNotEmpty() && !lbl.equals(lang, ignoreCase = true) -> "$lang · $lbl"
        lang.isNotEmpty() -> lang
        lbl.isNotEmpty() -> lbl
        else -> "Audio track ${idx + 1}"
    }
    val ch = when (f.channelCount) {
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> if (f.channelCount > 0) "${f.channelCount}ch" else ""
    }
    val codec = f.sampleMimeType?.substringAfter('/')?.uppercase()?.replace("EAC3", "Dolby Digital+")?.replace("AC3", "Dolby Digital").orEmpty()
    val detail = listOf(ch, codec).filter { it.isNotEmpty() }.joinToString(" · ")
    return main to detail
}

private fun subtitleTrackLabel(f: Format, idx: Int): String {
    val lang = formatLanguage(f.language)
    val lbl = f.label.orEmpty().trim()
    return when {
        lang.isNotEmpty() && lbl.isNotEmpty() && !lbl.equals(lang, ignoreCase = true) -> "$lang ($lbl)"
        lang.isNotEmpty() -> lang
        lbl.isNotEmpty() -> lbl
        else -> "Subtitles ${idx + 1}"
    }
}

private fun extractAudioTracks(tracks: Tracks): List<TrackOption> {
    val out = ArrayList<TrackOption>()
    var idx = 0
    for (g in tracks.groups) {
        if (g.type != C.TRACK_TYPE_AUDIO) continue
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val (main, detail) = audioTrackLabel(g.getTrackFormat(i), idx++)
            out.add(TrackOption(g.mediaTrackGroup, i, main, detail, g.isTrackSelected(i)))
        }
    }
    return out
}

private fun extractSubtitleTracks(tracks: Tracks, disabled: Boolean): List<TrackOption> {
    val items = ArrayList<TrackOption>()
    var anySelected = false
    var idx = 0
    for (g in tracks.groups) {
        if (g.type != C.TRACK_TYPE_TEXT) continue
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val sel = !disabled && g.isTrackSelected(i)
            if (sel) anySelected = true
            items.add(TrackOption(g.mediaTrackGroup, i, subtitleTrackLabel(g.getTrackFormat(i), idx++), "", sel))
        }
    }
    return listOf(TrackOption(null, -1, "Off", "No subtitles", !anySelected)) + items
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) String.format(Locale.UK, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.UK, "%d:%02d", m, s)
}

@OptIn(UnstableApi::class)
@Composable
fun VodPlayerScreen(nav: Navigator, r: Route.PlayVod) {
    val app = CinemaWallApp.instance
    val prefs = app.prefs
    val context = LocalContext.current
    val cw = LocalCw.current
    val now = rememberNow()

    val cleanTitle = remember(r.title) { DisplayNames.cleanTitle(r.title) }
    val url = remember(r) { app.iptv.currentVodUrl(r.key, r.url) }
    val player = remember {
        buildPlayer(context, audioFocus = true).apply {
            playWhenReady = true
            setWakeMode(C.WAKE_MODE_NETWORK)
            // Land seeks directly on the nearest keyframe so Fire OS 6's MediaTek H.264
            // decoder never stalls decoding hundreds of inter-frames after a flush.
            setSeekParameters(SeekParameters.PREVIOUS_SYNC)
        }
    }

    var error by remember { mutableStateOf<String?>(null) }
    var retries by remember { mutableIntStateOf(0) }
    var retryToken by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }

    var showControls by remember { mutableStateOf(true) }
    var controlsToken by remember { mutableIntStateOf(0) }
    var openMenu by remember { mutableStateOf(VodMenu.None) }
    var skipNotice by remember { mutableStateOf<String?>(null) }
    var skipToken by remember { mutableIntStateOf(0) }

    var manualAudio by remember { mutableStateOf(false) }
    var subsDisabled by remember { mutableStateOf(false) }
    var audioTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }
    var subtitleTracks by remember { mutableStateOf<List<TrackOption>>(emptyList()) }

    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }

    // Find next episode if watching a series
    val nextEpisode by produceState<Pair<com.cinemawall.launcher.data.Series, Episode>?>(null, r.seriesId, r.key) {
        val sid = r.seriesId ?: return@produceState
        val s = app.iptv.library.seriesById(sid) ?: return@produceState
        val eps = try { app.iptv.episodes(s) } catch (_: Exception) { emptyList() }
        val idx = eps.indexOfFirst { it.matches(sid, r.key) }
        if (idx >= 0 && idx + 1 < eps.size) value = s to eps[idx + 1]
    }

    fun save() {
        val dur = player.duration.let { if (it == C.TIME_UNSET || it < 0) 0L else it }
        prefs.saveResume(
            Prefs.Resume(
                key = r.key, title = cleanTitle, subtitle = r.subtitle, art = r.art, url = url,
                position = player.currentPosition.coerceAtLeast(0L), duration = dur,
                seriesId = r.seriesId, updated = System.currentTimeMillis(),
            )
        )
    }

    fun refreshTracks() {
        val t = player.currentTracks
        audioTracks = extractAudioTracks(t)
        subtitleTracks = extractSubtitleTracks(t, subsDisabled)
    }

    fun bumpControls() {
        positionMs = player.currentPosition.coerceAtLeast(0L)
        val d = player.duration
        if (d != C.TIME_UNSET && d > 0) durationMs = d
        showControls = true
        controlsToken++
    }

    fun seekBy(deltaMs: Long) {
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: Long.MAX_VALUE
        val target = (player.currentPosition + deltaMs).coerceIn(0L, dur)
        player.seekTo(target)
        positionMs = target
        skipNotice = if (deltaMs > 0) "+${deltaMs / 1000}s" else "${deltaMs / 1000}s"
        skipToken++
        bumpControls()
    }

    fun togglePlayPause() {
        if (player.isPlaying) {
            player.pause()
            isPlaying = false
            save()
        } else {
            player.play()
            isPlaying = true
        }
        bumpControls()
    }

    DisposableEffect(Unit) {
        val engSelector = EnglishAudioSelector(player) { manualAudio }
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = e.errorCodeName
                retryToken++
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) { error = null; retries = 0 }
            }
            override fun onTracksChanged(tracks: Tracks) {
                refreshTracks()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    durationMs = player.duration.coerceAtLeast(0L)
                    refreshTracks()
                }
            }
        }
        player.addListener(engSelector)
        player.addListener(listener)
        app.iptv.playbackActive = true
        try { context.imageLoader.memoryCache?.clear() } catch (_: Exception) {}
        r.seriesId?.let { prefs.setLastEpisode(it, r.key) }
        val start = prefs.resumePosition(r.key).takeIf { it > 0 } ?: prefs.resumePosition("e:${r.url}")
        player.setMediaItem(mediaItemFor(url), start)
        player.prepare()
        onDispose {
            app.iptv.playbackActive = false
            save()
            player.removeListener(engSelector)
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(retryToken) {
        if (retryToken == 0 || retries >= 5) return@LaunchedEffect
        delay(3_000L * (retries + 1))
        retries++
        player.prepare()
    }

    fun reloadAtCurrentPos() {
        val pos = player.currentPosition.coerceAtLeast(0L)
        error = null
        retries = 0
        player.stop()
        player.setMediaItem(mediaItemFor(url), pos)
        player.prepare()
        player.play()
        skipNotice = "Reloading…"
        skipToken++
    }

    // Live position ticker (only recomposes UI while controls are visible),
    // periodic resume save, AND frozen-picture watchdog (if audio plays while
    // video frames stop rendering for >5s on Fire OS MediaTek, auto-recover).
    val controlsVisible by rememberUpdatedState(showControls)
    LaunchedEffect(Unit) {
        var ticks = 0
        var lastPos = -1L
        var lastRendered = -1
        var frozenSeconds = 0
        while (true) {
            val pos = player.currentPosition.coerceAtLeast(0L)
            if (controlsVisible) {
                positionMs = pos
                val d = player.duration
                if (d != C.TIME_UNSET && d > 0) durationMs = d
            }
            if (player.isPlaying) {
                val rendered = player.videoDecoderCounters?.renderedOutputBufferCount ?: -1
                if (rendered >= 0 && lastRendered >= 0 && pos > lastPos + 400L && rendered == lastRendered) {
                    frozenSeconds++
                    if (frozenSeconds >= 5) {
                        frozenSeconds = 0
                        reloadAtCurrentPos()
                    }
                } else {
                    frozenSeconds = 0
                }
                lastPos = pos
                lastRendered = rendered
            } else {
                frozenSeconds = 0
            }
            ticks++
            if (ticks % 15 == 0 && player.isPlaying) save()
            delay(1_000)
        }
    }

    // Auto-hide controls 5s after last interaction while playing (never while paused or a menu is open)
    LaunchedEffect(controlsToken, isPlaying, openMenu, showControls) {
        if (showControls && isPlaying && openMenu == VodMenu.None) {
            delay(5_000)
            showControls = false
        }
    }

    // Clear the brief ±10s skip indicator
    LaunchedEffect(skipToken) {
        if (skipToken > 0) {
            delay(1_200)
            skipNotice = null
        }
    }

    // Always restore D-pad focus cleanly so OK/Center NEVER stops working!
    LaunchedEffect(showControls, openMenu) {
        delay(60)
        try {
            when {
                openMenu != VodMenu.None -> Unit // menu drawer handles its own AutoFocus
                showControls -> playFocus.requestFocus()
                else -> rootFocus.requestFocus()
            }
        } catch (_: Exception) {}
    }

    PlayerMediaSession(player)

    val inForeground = rememberInForeground()
    LaunchedEffect(inForeground) {
        if (!inForeground) {
            if (player.currentPosition > 0) save()
            player.pause()
        }
    }

    // Single unambiguous Back handler: closes menu -> hides controls -> exits video
    BackHandler {
        when {
            openMenu != VodMenu.None -> { openMenu = VodMenu.None; bumpControls() }
            showControls -> showControls = false
            else -> { save(); nav.back() }
        }
    }

    val activeAudioLabel = audioTracks.firstOrNull { it.selected }?.label?.substringBefore(" · ") ?: "Auto"
    val activeSubLabel = subtitleTracks.firstOrNull { it.selected }?.label ?: "Off"
    val progress = if (durationMs > 0) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val code = e.nativeKeyEvent.keyCode
                // Hardware media keys work even when controls are hidden or shown
                when (code) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePlayPause(); return@onKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); isPlaying = true; bumpControls(); return@onKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); isPlaying = false; save(); bumpControls(); return@onKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-10_000L); return@onKeyEvent true }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(10_000L); return@onKeyEvent true }
                }
                if (showControls || openMenu != VodMenu.None) {
                    // Any D-pad activity resets the auto-hide timer
                    controlsToken++
                    return@onKeyEvent false
                }
                when (code) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE -> {
                        togglePlayPause()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { seekBy(-10_000L); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { seekBy(10_000L); true }
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> {
                        bumpControls()
                        true
                    }
                    else -> false
                }
            }
            .focusRequester(rootFocus)
            .focusable()
    ) {
        PlayerSurface(player, Modifier.fillMaxSize())

        // Brief skip badge (-10s / +10s)
        skipNotice?.let { badge ->
            Box(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(999.dp))
                    .background(Color(0xCC0A0B0F)).padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(badge, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Playback error card
        error?.let {
            Column(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(18.dp)).background(Color(0xDD0A0B0F)).padding(28.dp),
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

        // Custom Netflix-style VOD controls overlay
        if (showControls && openMenu == VodMenu.None) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color(0xCC07080C),
                        0.25f to Color.Transparent,
                        0.62f to Color.Transparent,
                        1f to Color(0xF007080C),
                    )
                )
            )

            // Top title bar
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 48.dp, vertical = 32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Eyebrow(if (isPlaying) "NOW PLAYING" else "PAUSED")
                    Text(
                        cleanTitle, color = Color.White, fontSize = 30.sp, fontFamily = DisplayFont,
                        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (r.subtitle.isNotBlank()) {
                        Text(r.subtitle, color = cw.text2, fontSize = 15.sp)
                    }
                }
                Text(clock(now), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }

            // Bottom scrubber + action pills
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 48.dp, vertical = 34.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Scrubber + timestamps
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(formatDuration(positionMs), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    ProgressLine(progress, Modifier.weight(1f).height(6.dp), color = cw.accent)
                    val remaining = (durationMs - positionMs).coerceAtLeast(0L)
                    Text(
                        if (durationMs > 0) "-${formatDuration(remaining)}" else "",
                        color = cw.text2, fontSize = 14.sp,
                    )
                }

                // Controls row
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Pill("↺ 10s") { seekBy(-10_000L) }
                    Pill(
                        label = if (isPlaying) "❚❚ Pause" else "▶ Play",
                        modifier = Modifier.focusRequester(playFocus),
                        primary = true,
                    ) { togglePlayPause() }
                    Pill("30s ↻") { seekBy(30_000L) }

                    Spacer(Modifier.width(12.dp))

                    Pill("Audio · $activeAudioLabel") {
                        refreshTracks()
                        openMenu = VodMenu.Audio
                    }
                    if (subtitleTracks.size > 1) {
                        Pill("Subtitles · $activeSubLabel") {
                            refreshTracks()
                            openMenu = VodMenu.Subtitles
                        }
                    }
                    Pill("⟳ Reload") {
                        reloadAtCurrentPos()
                        showControls = false
                    }
                    nextEpisode?.let { (series, ep) ->
                        Spacer(Modifier.weight(1f))
                        Pill("Next · S${ep.season} E${ep.episode} →", icon = Icons.Filled.PlayArrow) {
                            save()
                            nav.back()
                            nav.go(
                                Route.PlayVod(
                                    key = episodeKey(series.id, ep),
                                    title = series.title,
                                    subtitle = "S${ep.season} · E${ep.episode}",
                                    url = ep.url,
                                    art = ep.still ?: series.poster,
                                    seriesId = series.id,
                                )
                            )
                        }
                    }
                }

                Text(
                    "Press Back to hide controls · press Back again to exit",
                    color = cw.muted, fontSize = 13.sp,
                )
            }
        }

        // Sleek side drawer for Audio or Subtitles selection
        if (openMenu != VodMenu.None) {
            val isAudio = openMenu == VodMenu.Audio
            val options = if (isAudio) audioTracks else subtitleTracks
            TrackPickerDrawer(
                title = if (isAudio) "Audio track" else "Subtitles",
                subtitle = if (isAudio) "English is picked automatically by default" else "Press Back to close",
                options = options,
                modifier = Modifier.align(Alignment.CenterEnd),
                onPick = { opt ->
                    if (isAudio && opt.group != null) {
                        manualAudio = true
                        player.trackSelectionParameters = player.trackSelectionParameters
                            .buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .addOverride(TrackSelectionOverride(opt.group, opt.trackIndex))
                            .build()
                    } else if (!isAudio) {
                        if (opt.group == null) {
                            subsDisabled = true
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .build()
                        } else {
                            subsDisabled = false
                            player.trackSelectionParameters = player.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .addOverride(TrackSelectionOverride(opt.group, opt.trackIndex))
                                .build()
                        }
                    }
                    refreshTracks()
                    openMenu = VodMenu.None
                    bumpControls()
                },
            )
        }
    }
}

@Composable
private fun TrackPickerDrawer(
    title: String,
    subtitle: String,
    options: List<TrackOption>,
    modifier: Modifier = Modifier,
    onPick: (TrackOption) -> Unit,
) {
    val cw = LocalCw.current
    val selectedIdx = options.indexOfFirst { it.selected }.coerceAtLeast(0)
    val first = remember { FocusRequester() }
    AutoFocus(first)

    Column(
        modifier.padding(28.dp).width(400.dp).fillMaxHeight()
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xF00B0C12))
            .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(24.dp))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = cw.muted, fontSize = 13.sp)
        Spacer(Modifier.height(4.dp))
        if (options.isEmpty()) {
            Text("Only the default track is available for this video.", color = cw.text2, fontSize = 15.sp)
        } else {
            LazyColumn(contentPadding = PaddingValues(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(options) { i, opt ->
                    Row(
                        Modifier.fillMaxWidth().height(60.dp)
                            .then(if (i == selectedIdx) Modifier.focusRequester(first) else Modifier)
                            .tvFocusable(RoundedCornerShape(14.dp), scale = 1.02f) { onPick(opt) }
                            .background(if (opt.selected) cw.surface2 else cw.surface)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(10.dp).clip(CircleShape)
                                .background(if (opt.selected) cw.accent else Color(0x33FFFFFF))
                        )
                        Column(Modifier.weight(1f)) {
                            Text(opt.label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (opt.detail.isNotEmpty()) {
                                Text(opt.detail, color = cw.muted, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        if (opt.selected) {
                            Text("✓", color = cw.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
