package com.cinemawall.launcher.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

data class IptvState(
    val channels: List<Channel> = emptyList(),
    val movies: List<Vod> = emptyList(),
    val series: List<Series> = emptyList(),
    val epg: Map<String, List<Programme>> = emptyMap(),
    /** Groups left after the country / keyword filter, for the group picker. */
    val allGroups: List<String> = emptyList(),
    /** Channels in the playlist before any filtering. */
    val totalChannels: Int = 0,
    val loading: Boolean = false,
    val status: String = "",
    val error: String? = null,
) {
    fun nowOn(c: Channel, now: Long = System.currentTimeMillis()): Programme? =
        epg[c.id]?.firstOrNull { it.isOn(now) }

    fun nextAfter(c: Channel, now: Long = System.currentTimeMillis()): Programme? =
        epg[c.id]?.firstOrNull { it.start >= now }

    fun channel(id: String): Channel? = channels.firstOrNull { it.id == id }

    val channelGroups: List<String>
        get() = channels.map { it.group }.filter { it.isNotBlank() }.distinct()
}

/**
 * Downloads the playlist and guide, keeps a copy on the device so the launcher
 * opens instantly, and refreshes in the background when it gets stale.
 */
class IptvRepository(context: Context, private val prefs: Prefs, private val scope: CoroutineScope) {

    private val dir = File(context.filesDir, "iptv").apply { mkdirs() }
    private val playlistFile = File(dir, "playlist.m3u")
    private val guideFile = File(dir, "guide.xml")

    private val _state = MutableStateFlow(IptvState())
    val state: StateFlow<IptvState> = _state

    /** Everything from the provider, before the viewer's channel filters. */
    private var raw = IptvState()

    private fun publish(s: IptvState) {
        raw = s
        _state.value = ChannelFilter.apply(s, prefs)
    }

    /** Re-runs the channel filters after a setting changes (no re-download). */
    fun applyFilters() {
        scope.launch(Dispatchers.Default) {
            val cur = _state.value
            _state.value = ChannelFilter.apply(raw, prefs)
                .copy(loading = cur.loading, status = cur.status, error = cur.error)
        }
    }

    private var job: Job? = null

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** Loads the copy saved on the device, then refreshes if it is over 12 hours old. */
    fun start() {
        job?.cancel()
        job = scope.launch {
            if (playlistFile.exists()) load(downloadFirst = false)
            val stale = System.currentTimeMillis() - prefs.lastRefresh > 12 * 3600_000L
            if (!playlistFile.exists() || stale) load(downloadFirst = true)
        }
    }

    fun refresh() {
        episodeCache.clear()
        job?.cancel()
        job = scope.launch { load(downloadFirst = true) }
    }

    private suspend fun load(downloadFirst: Boolean) = withContext<Unit>(Dispatchers.IO) {
        if (!prefs.hasSource) {
            raw = IptvState()
            _state.value = IptvState(status = "No playlist added yet")
            return@withContext
        }
        _state.value = _state.value.copy(loading = true, error = null, status = "Updating channels…")
        try {
            val parsed = if (prefs.isXtream) loadXtream(downloadFirst) else loadM3u(downloadFirst)
            publish(
                _state.value.copy(
                    channels = parsed.channels,
                    movies = parsed.movies,
                    series = parsed.series,
                    epg = emptyMap(),
                    status = "Updating guide…",
                )
            )

            val epgUrl = prefs.epgUrl.trim().ifBlank { parsed.headerEpgUrl.orEmpty() }
            var epg: Map<String, List<Programme>> = emptyMap()
            var guideNote = "no guide"
            if (epgUrl.isNotEmpty()) {
                try {
                    if (downloadFirst || !guideFile.exists()) download(epgUrl, guideFile)
                    epg = open(guideFile).use { XmltvParser.parse(it, parsed.channels) }
                    guideNote = "guide for ${epg.size} channels"
                } catch (e: Exception) {
                    guideNote = "guide failed: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            if (downloadFirst) prefs.lastRefresh = System.currentTimeMillis()
            val account = if (prefs.isXtream) accountNote?.let { "$it · " }.orEmpty() else ""
            publish(IptvState(
                channels = parsed.channels,
                movies = parsed.movies,
                series = parsed.series,
                epg = epg,
                loading = false,
                status = account + "${parsed.channels.size} channels · ${parsed.movies.size} films · " +
                    "${parsed.series.size} series · $guideNote",
            ))
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                loading = false,
                error = "Couldn't load your channels: ${e.message ?: e.javaClass.simpleName}",
            )
        }
    }

    private fun loadM3u(downloadFirst: Boolean): M3uParser.Result {
        if (downloadFirst || !playlistFile.exists()) download(prefs.m3uUrl.trim(), playlistFile)
        return open(playlistFile).use { M3uParser.parse(it) }
    }

    private var accountNote: String? = null

    private fun xtream() = Xtream(prefs.xtServer, prefs.xtUser.trim(), prefs.xtPass, prefs.xtHls)

    private fun loadXtream(downloadFirst: Boolean): M3uParser.Result {
        val x = xtream()
        val names = listOf(
            "get_live_categories", "get_live_streams",
            "get_vod_categories", "get_vod_streams",
            "get_series_categories", "get_series",
        )
        val files = names.associateWith { File(dir, "xt_$it.json") }
        if (downloadFirst || files.values.any { !it.exists() }) {
            val account = x.parseAccount(fetchString(x.api()))
            if (!account.ok) throw IllegalStateException(account.message)
            accountNote = account.message
            names.forEachIndexed { i, action ->
                _state.value = _state.value.copy(status = "Downloading from your provider (${i + 1}/${names.size})…")
                download(x.api(action), files.getValue(action))
            }
        }
        fun cats(action: String) = open(files.getValue(action)).use { x.parseCategories(it) }
        val channels = open(files.getValue("get_live_streams")).use { x.parseLive(it, cats("get_live_categories")) }
            .sortedBy { it.number }
        val movies = open(files.getValue("get_vod_streams")).use { x.parseVod(it, cats("get_vod_categories")) }
        val series = open(files.getValue("get_series")).use { x.parseSeries(it, cats("get_series_categories")) }
        return M3uParser.Result(channels, movies, series, x.epgUrl)
    }

    private val episodeCache = HashMap<String, List<Episode>>()

    /** Episodes for a series; Xtream providers send these only when a series is opened. */
    suspend fun episodes(series: Series): List<Episode> = withContext(Dispatchers.IO) {
        if (series.episodes.isNotEmpty() || !series.id.startsWith("xs:")) return@withContext series.episodes
        episodeCache[series.id]?.let { return@withContext it }
        val x = xtream()
        val list = x.parseEpisodes(fetchString(x.api("get_series_info", "&series_id=" + series.id.removePrefix("xs:"))))
        episodeCache[series.id] = list
        list
    }

    private fun fetchString(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("server replied ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    private fun download(url: String, target: File) {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("server replied ${resp.code}")
            val body = resp.body ?: throw IllegalStateException("empty reply")
            val tmp = File(target.parentFile, target.name + ".part")
            tmp.outputStream().use { out -> body.byteStream().copyTo(out) }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    /** Opens a saved file, unzipping it on the fly if it is gzip-compressed. */
    private fun open(file: File): InputStream {
        val input = BufferedInputStream(file.inputStream(), 64 * 1024)
        input.mark(2)
        val b1 = input.read()
        val b2 = input.read()
        input.reset()
        return if (b1 == 0x1f && b2 == 0x8b) BufferedInputStream(GZIPInputStream(input), 64 * 1024) else input
    }

    companion object {
        const val USER_AGENT = "CinemaWall/0.1 (Android TV)"
    }
}
