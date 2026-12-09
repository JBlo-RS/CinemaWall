package com.cinemawall.launcher.data

import android.content.Context
import com.cinemawall.launcher.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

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
    // Built once per state, so screens can look channels up without scanning the list.
    private val byId: Map<String, Channel> by lazy { channels.associateBy { it.id } }

    fun nowOn(c: Channel, now: Long = System.currentTimeMillis()): Programme? =
        epg[c.id]?.firstOrNull { it.isOn(now) }

    fun nextAfter(c: Channel, now: Long = System.currentTimeMillis()): Programme? =
        epg[c.id]?.firstOrNull { it.start >= now }

    fun channel(id: String): Channel? = byId[id]

    val channelGroups: List<String> by lazy {
        channels.map { it.group }.filter { it.isNotBlank() }.distinct()
    }
}

/**
 * Downloads the playlist and guide, keeps a copy on the device so the launcher
 * opens instantly, and refreshes in the background when it gets stale.
 *
 * A download only replaces the saved copy once it has been read and found to
 * contain something, so a provider hiccup never wipes a working playlist or
 * guide. Only one load runs at a time.
 */
class IptvRepository(context: Context, private val prefs: Prefs, private val scope: CoroutineScope) {

    private val dir = File(context.filesDir, "iptv").apply { mkdirs() }
    private val playlistFile = File(dir, "playlist.m3u")
    private val guideFile = File(dir, "guide.xml")

    private val xtActions = listOf(
        "get_live_categories", "get_live_streams",
        "get_vod_categories", "get_vod_streams",
        "get_series_categories", "get_series",
    )
    private val xtFiles = xtActions.associateWith { File(dir, "xt_$it.json") }

    private val _state = MutableStateFlow(IptvState())
    val state: StateFlow<IptvState> = _state

    /** Everything from the provider, before the viewer's channel filters. */
    @Volatile private var raw = IptvState()
    private val publishLock = Any()

    private fun publish(s: IptvState) = synchronized(publishLock) {
        raw = s
        _state.value = ChannelFilter.apply(s, prefs)
    }

    /** Changes only the loading / status / error fields. */
    private fun update(block: (IptvState) -> IptvState) = synchronized(publishLock) {
        raw = block(raw)
        _state.value = block(_state.value)
    }

    /** Re-runs the channel filters after a setting changes (no re-download). */
    fun applyFilters() {
        scope.launch(Dispatchers.Default) {
            // Under the same lock as publish(), so a slow filter can't overwrite newer data.
            synchronized(publishLock) {
                val cur = _state.value
                _state.value = ChannelFilter.apply(raw, prefs)
                    .copy(loading = cur.loading, status = cur.status, error = cur.error)
            }
        }
    }

    private val loadMutex = Mutex()
    private var job: Job? = null
    private var ticker: Job? = null
    @Volatile private var activeCall: Call? = null
    /** When the guide in memory was read (0 = no guide). */
    @Volatile private var guideReadAt = 0L

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * Loads the copy saved on the device, then downloads again if it is over
     * 12 hours old. While the app runs, keeps checking every 15 minutes.
     */
    fun start() {
        dir.listFiles { f -> f.name.endsWith(".part") }?.forEach { it.delete() }
        restart {
            if (hasCache()) load(downloadFirst = false)
            if (!hasCache() || RefreshRules.isStale(System.currentTimeMillis(), prefs.lastRefresh)) {
                load(downloadFirst = true)
            }
        }
        if (ticker == null) {
            ticker = scope.launch {
                while (isActive) {
                    delay(RefreshRules.CHECK_EVERY_MS)
                    refreshIfStale()
                }
            }
        }
    }

    /** Download everything again now (Settings › Refresh, or after a setting changes). */
    fun refresh() {
        episodeCache.clear()
        restart { load(downloadFirst = true) }
    }

    /**
     * Cheap check, called when Cinema Wall comes to the front and every 15
     * minutes: downloads again if the last refresh is over 12 hours old, or
     * reads the saved guide again so "on now" never runs off its end.
     */
    fun refreshIfStale() {
        if (job?.isActive == true || !prefs.hasSource) return
        val now = System.currentTimeMillis()
        when {
            RefreshRules.isStale(now, prefs.lastRefresh) -> restart { load(downloadFirst = true) }
            RefreshRules.guideNeedsReparse(now, guideReadAt) -> restart { load(downloadFirst = false) }
        }
    }

    /** Stops any load in progress (including its download) and starts [block] after it. */
    private fun restart(block: suspend () -> Unit) {
        job?.cancel()
        activeCall?.cancel()
        job = scope.launch { loadMutex.withLock { block() } }
    }

    // ---------- what's saved on the device ----------

    /** Identifies the account the saved files came from (not the login itself). */
    private fun sourceKey(): String {
        val s = if (prefs.isXtream) "x|" + Xtream.normalise(prefs.xtServer) + "|" + prefs.xtUser.trim()
        else "m|" + prefs.m3uUrl.trim()
        return Integer.toHexString(s.hashCode())
    }

    private fun stamp(f: File) = File(f.parentFile, f.name + ".src")
    private fun stampMatches(f: File, key: String): Boolean = try {
        val s = stamp(f)
        if (!s.exists() && f.exists()) {
            // Saved by a version before these stamps existed: it is the current source's.
            s.writeText(key)
            true
        } else s.readText() == key
    } catch (_: Exception) {
        false
    }
    private fun writeStamp(f: File, key: String) = try { stamp(f).writeText(key) } catch (_: Exception) {}

    /** The files saved for the current source (Xtream and M3U keep different ones). */
    private fun hasCache(): Boolean {
        val key = sourceKey()
        return if (prefs.isXtream) xtFiles.values.all { it.exists() } && stampMatches(xtFiles.getValue("get_live_streams"), key)
        else playlistFile.exists() && stampMatches(playlistFile, key)
    }

    // ---------- loading ----------

    private suspend fun load(downloadFirst: Boolean) = withContext<Unit>(Dispatchers.IO) {
        if (!prefs.hasSource) {
            guideReadAt = 0L
            publish(IptvState(status = "No playlist added yet"))
            return@withContext
        }
        update { it.copy(loading = true, error = null, status = if (downloadFirst) "Updating channels…" else "Loading channels…") }
        try {
            val parsed = if (prefs.isXtream) loadXtream(downloadFirst) else loadM3u(downloadFirst)
            ensureActive()
            // Keep showing the previous guide while the new one loads.
            publish(raw.copy(
                channels = parsed.channels,
                movies = parsed.movies,
                series = parsed.series,
                loading = true,
                status = "Updating guide…",
                error = null,
            ))

            val epgUrl = prefs.epgUrl.trim().ifBlank { parsed.headerEpgUrl.orEmpty() }
            val (epg, guideNote) = if (epgUrl.isEmpty()) emptyMap<String, List<Programme>>() to "no guide"
            else loadGuide(epgUrl, parsed.channels, downloadFirst)
            ensureActive()
            guideReadAt = if (epg.isEmpty()) 0L else System.currentTimeMillis()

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
            ensureActive() // a cancelled load says nothing; the one replacing it reports
            update {
                it.copy(
                    loading = false,
                    error = "Couldn't load your channels: ${e.message ?: e.javaClass.simpleName}" +
                        if (it.channels.isNotEmpty()) " (showing the last ones that worked)" else "",
                )
            }
        }
    }

    /** Reads the guide; on a failed or empty download, falls back to the saved one for this address. */
    private suspend fun loadGuide(url: String, channels: List<Channel>, downloadFirst: Boolean): Pair<Map<String, List<Programme>>, String> {
        val key = Integer.toHexString(url.hashCode())
        val haveSaved = guideFile.exists() && stampMatches(guideFile, key)
        fun saved(): Map<String, List<Programme>> =
            try { open(guideFile).use { XmltvParser.parse(it, channels) } } catch (_: Exception) { emptyMap() }

        if (!downloadFirst && haveSaved) return saved().let { it to "guide for ${it.size} channels" }
        return try {
            val part = download(url, guideFile)
            val fresh = try { open(part).use { XmltvParser.parse(it, channels) } } catch (e: Exception) { part.delete(); throw e }
            if (fresh.isEmpty() && haveSaved) {
                part.delete()
                saved().let { it to "guide not updated (no programmes for your channels in the download) · showing the saved one" }
            } else {
                commit(part, guideFile)
                writeStamp(guideFile, key)
                fresh to "guide for ${fresh.size} channels"
            }
        } catch (e: Exception) {
            coroutineContext.ensureActive()
            val why = e.message ?: e.javaClass.simpleName
            if (haveSaved) saved().let { it to "guide not updated ($why) · showing the saved one" }
            else emptyMap<String, List<Programme>>() to "guide failed: $why"
        }
    }

    private fun loadM3u(downloadFirst: Boolean): M3uParser.Result {
        if (downloadFirst || !hasCache()) {
            val key = sourceKey()
            val part = download(prefs.m3uUrl.trim(), playlistFile)
            val result = try { open(part).use { M3uParser.parse(it) } } catch (e: Exception) { part.delete(); throw e }
            if (!RefreshRules.isUsable(result)) {
                part.delete()
                throw IllegalStateException("the playlist link sent back no channels, films or series")
            }
            commit(part, playlistFile)
            writeStamp(playlistFile, key)
            return result
        }
        return open(playlistFile).use { M3uParser.parse(it) }
    }

    @Volatile private var accountNote: String? = null

    private fun xtream() = Xtream(prefs.xtServer, prefs.xtUser.trim(), prefs.xtPass, prefs.xtHls)

    private fun loadXtream(downloadFirst: Boolean): M3uParser.Result {
        val x = xtream()
        if (downloadFirst || !hasCache()) {
            val key = sourceKey()
            val account = x.parseAccount(fetchString(x.api()))
            if (!account.ok) throw IllegalStateException(account.message)
            accountNote = account.message
            // Download all six lists first; only replace the saved ones if every
            // download worked and the lists aren't empty.
            val parts = LinkedHashMap<String, File>()
            try {
                xtActions.forEachIndexed { i, action ->
                    update { it.copy(status = "Downloading from your provider (${i + 1}/${xtActions.size})…") }
                    parts[action] = download(x.api(action), xtFiles.getValue(action))
                }
                val result = parseXtream(x, parts)
                if (!RefreshRules.isUsable(result)) {
                    throw IllegalStateException("your provider sent back empty lists")
                }
                xtActions.forEach { commit(parts.getValue(it), xtFiles.getValue(it)) }
                writeStamp(xtFiles.getValue("get_live_streams"), key)
                return result
            } finally {
                parts.values.forEach { if (it.exists()) it.delete() }
            }
        }
        return parseXtream(x, xtFiles)
    }

    private fun parseXtream(x: Xtream, files: Map<String, File>): M3uParser.Result {
        fun cats(action: String) = open(files.getValue(action)).use { x.parseCategories(it) }
        val channels = open(files.getValue("get_live_streams")).use { x.parseLive(it, cats("get_live_categories")) }
            .sortedBy { it.number }
        val movies = open(files.getValue("get_vod_streams")).use { x.parseVod(it, cats("get_vod_categories")) }
        val series = open(files.getValue("get_series")).use { x.parseSeries(it, cats("get_series_categories")) }
        return M3uParser.Result(channels, movies, series, x.epgUrl)
    }

    private val episodeCache = ConcurrentHashMap<String, List<Episode>>()

    /** Episodes for a series; Xtream providers send these only when a series is opened. */
    suspend fun episodes(series: Series): List<Episode> = withContext(Dispatchers.IO) {
        if (series.episodes.isNotEmpty() || !series.id.startsWith("xs:")) return@withContext series.episodes
        episodeCache[series.id]?.let { return@withContext it }
        val x = xtream()
        val list = x.parseEpisodes(fetchString(x.api("get_series_info", "&series_id=" + series.id.removePrefix("xs:"))))
        episodeCache[series.id] = list
        list
    }

    /**
     * The address to play for a film or episode saved in Continue watching:
     * the library's current link if the film is still there, or the saved
     * Xtream link rebuilt with today's server and login.
     */
    fun currentVodUrl(key: String, savedUrl: String): String {
        state.value.movies.firstOrNull { it.id == key }?.let { return it.url }
        if (prefs.isXtream && prefs.hasSource) xtream().refreshVodUrl(savedUrl)?.let { return it }
        return savedUrl
    }

    // ---------- network ----------

    private fun call(url: String): Call =
        http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).also { activeCall = it }

    private fun fetchString(url: String): String {
        call(url).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("server replied ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    /** Downloads to a new temporary file next to [target] and returns it; [commit] puts it in place. */
    private fun download(url: String, target: File): File {
        val part = File(target.parentFile, "${target.name}.${UUID.randomUUID()}.part")
        try {
            call(url).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("server replied ${resp.code}")
                val body = resp.body ?: throw IllegalStateException("empty reply")
                body.byteStream().use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > RefreshRules.MAX_DOWNLOAD_BYTES) throw IllegalStateException("download too large")
                            out.write(buf, 0, n)
                        }
                    }
                }
            }
            return part
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }

    private fun commit(part: File, target: File) {
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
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
        val USER_AGENT = "CinemaWall/${BuildConfig.VERSION_NAME} (Android TV)"
    }
}
