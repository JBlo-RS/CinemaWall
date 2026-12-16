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
import android.util.LruCache
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlin.coroutines.coroutineContext

data class IptvState(
    val channels: List<Channel> = emptyList(),
    /** Films and series live in [IptvRepository.library]; this says how many and when they changed. */
    val library: LibraryInfo = LibraryInfo(),
    /** Guide titles and times for the channels that can be shown (descriptions are in the library). */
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
 * Films and series go into [library] (a database on the device), not memory;
 * live channels and guide titles stay in memory, and the guide is read only
 * for the channels the viewer's filters let through.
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

    /**
     * Changes each time new playlist files are saved. The library remembers
     * which one it was built from, so it is only rebuilt when they change.
     */
    private val catalogToken = File(dir, "catalog.token")

    val library = Library(context)

    private val _state = MutableStateFlow(IptvState(library = library.info))
    val state: StateFlow<IptvState> = _state

    /** Everything from the provider, before the viewer's channel filters. */
    @Volatile private var raw = IptvState(library = library.info)
    private val publishLock = Any()

    /** Ids of the channels the guide in memory was read for. */
    @Volatile private var guideFor: Set<String> = emptySet()

    private fun publish(s: IptvState) = synchronized(publishLock) {
        raw = s
        _state.value = ChannelFilter.apply(s, prefs)
    }

    /** Changes only the loading / status / error fields. */
    private fun update(block: (IptvState) -> IptvState) = synchronized(publishLock) {
        raw = block(raw)
        _state.value = block(_state.value)
    }

    /**
     * Re-runs the channel filters after a setting changes (no re-download).
     * If channels the guide wasn't read for can now be shown, the saved guide
     * is read again for them.
     */
    fun applyFilters() {
        scope.launch(Dispatchers.Default) {
            // Under the same lock as publish(), so a slow filter can't overwrite newer data.
            synchronized(publishLock) {
                val cur = _state.value
                _state.value = ChannelFilter.apply(raw, prefs)
                    .copy(loading = cur.loading, status = cur.status, error = cur.error)
            }
            val needed = ChannelFilter.visible(raw.channels, prefs)
            if (job?.isActive != true && needed.any { it.id !in guideFor }) {
                restart { load(downloadFirst = false) }
            }
        }
    }

    private val loadMutex = Mutex()
    private var job: Job? = null
    private var ticker: Job? = null
    @Volatile private var activeCall: Call? = null
    /** When the guide in memory was read (0 = no guide). */
    @Volatile private var guideReadAt = 0L
    /** True while full-screen Live TV or VOD playback is active; defers heavy background refreshes. */
    @Volatile var playbackActive = false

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
        episodeCache.evictAll()
        restart { load(downloadFirst = true) }
    }

    /**
     * Cheap check, called when Cinema Wall comes to the front and every 15
     * minutes: downloads again if the last refresh is over 12 hours old, or
     * reads the saved guide again so "on now" never runs off its end.
     */
    fun refreshIfStale() {
        if (playbackActive || job?.isActive == true || !prefs.hasSource) return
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

    private fun newToken() = UUID.randomUUID().toString()

    /** The library stamp for the saved files (made up once for files saved by older versions). */
    private fun savedCatalogStamp(): String {
        val token = try { catalogToken.readText().trim() } catch (_: Exception) { "" }
            .ifEmpty { newToken().also { t -> try { catalogToken.writeText(t) } catch (_: Exception) {} } }
        return sourceKey() + "|" + token
    }

    // ---------- loading ----------

    /** Live channels in memory; how many films and series went into the library. */
    private class Parsed(val channels: List<Channel>, val movies: Int, val series: Int, val headerEpgUrl: String?)

    private suspend fun load(downloadFirst: Boolean) = withContext<Unit>(Dispatchers.IO) {
        if (!prefs.hasSource) {
            guideReadAt = 0L
            guideFor = emptySet()
            if (!library.stamp().isNullOrEmpty()) library.clear()
            publish(IptvState(library = library.info, status = "No playlist added yet"))
            return@withContext
        }
        update { it.copy(loading = true, error = null, status = if (downloadFirst) "Updating channels…" else "Loading channels…") }
        try {
            val parsed = if (prefs.isXtream) loadXtream(downloadFirst) else loadM3u(downloadFirst)
            ensureActive()
            // Keep showing the previous guide while the new one loads.
            publish(raw.copy(
                channels = parsed.channels,
                library = library.info,
                loading = true,
                status = "Updating guide…",
                error = null,
            ))

            // Only the channels that can be shown need a guide.
            val guideChannels = ChannelFilter.visible(parsed.channels, prefs)
            val epgUrl = prefs.epgUrl.trim().ifBlank { parsed.headerEpgUrl.orEmpty() }
            val (epg, guideNote) = if (epgUrl.isEmpty()) emptyMap<String, List<Programme>>() to "no guide"
            else loadGuide(epgUrl, guideChannels, downloadFirst)
            ensureActive()
            guideReadAt = if (epg.isEmpty()) 0L else System.currentTimeMillis()
            guideFor = guideChannels.mapTo(HashSet()) { it.id }

            if (downloadFirst) prefs.lastRefresh = System.currentTimeMillis()
            val account = if (prefs.isXtream) accountNote?.let { "$it · " }.orEmpty() else ""
            publish(IptvState(
                channels = parsed.channels,
                library = library.info,
                epg = epg,
                loading = false,
                status = account + "${parsed.channels.size} channels · ${parsed.movies} films · " +
                    "${parsed.series} series · $guideNote",
            ))
        } catch (e: Exception) {
            ensureActive() // a cancelled load says nothing; the one replacing it reports
            update {
                it.copy(
                    loading = false,
                    library = library.info,
                    error = "Couldn't load your channels: ${e.message ?: e.javaClass.simpleName}" +
                        if (it.channels.isNotEmpty()) " (showing the last ones that worked)" else "",
                )
            }
        }
    }

    /**
     * Reads the guide for [channels]; on a failed or empty download, falls
     * back to the saved one for this address. Descriptions go to the library.
     */
    private suspend fun loadGuide(url: String, channels: List<Channel>, downloadFirst: Boolean): Pair<Map<String, List<Programme>>, String> {
        val key = Integer.toHexString(url.hashCode())
        val haveSaved = guideFile.exists() && stampMatches(guideFile, key)
        fun read(f: File): Map<String, List<Programme>> {
            // Same file, same channels, same 12-hour window: the saved descriptions still fit.
            val ids = channels.fold(17) { h, c -> 31 * h + c.id.hashCode() }
            val stamp = "${f.length()}:${f.lastModified()}:${channels.size}:$ids:" +
                (System.currentTimeMillis() / RefreshRules.GUIDE_REPARSE_MS)
            if (library.descriptionsStamp() == stamp) {
                return open(f).use { XmltvParser.parse(it, channels, onDesc = { _, _, _ -> }) }
            }
            return library.replaceDescriptions(stamp) { sink ->
                open(f).use { XmltvParser.parse(it, channels, onDesc = sink) }
            }
        }
        fun saved(): Map<String, List<Programme>> = try { read(guideFile) } catch (_: Exception) { emptyMap() }

        if (!downloadFirst && haveSaved) return saved().let { it to "guide for ${it.size} channels" }
        return try {
            val part = download(url, guideFile)
            val fresh = try { read(part) } catch (e: Exception) { part.delete(); throw e }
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

    private fun loadM3u(downloadFirst: Boolean): Parsed {
        if (downloadFirst || !hasCache()) {
            val key = sourceKey()
            val part = download(prefs.m3uUrl.trim(), playlistFile)
            try {
                val token = newToken()
                var result: M3uParser.Result? = null
                val kept = library.rebuild("$key|$token") { w ->
                    val r = open(part).use { M3uParser.parse(it, sink = w) }
                    result = r
                    RefreshRules.isUsable(r)
                }
                if (!kept) throw IllegalStateException("the playlist link sent back no channels, films or series")
                commit(part, playlistFile)
                writeStamp(playlistFile, key)
                catalogToken.writeText(token)
                val r = result!!
                return Parsed(r.channels, r.movieCount, r.seriesCount, r.headerEpgUrl)
            } finally {
                if (part.exists()) part.delete()
            }
        }
        val stamp = savedCatalogStamp()
        if (library.stamp() == stamp) {
            // The library already holds this playlist's films and series: read the channels only.
            val r = open(playlistFile).use { M3uParser.parse(it, skipVod = true) }
            return Parsed(r.channels, library.info.movies, library.info.series, r.headerEpgUrl)
        }
        var result: M3uParser.Result? = null
        library.rebuild(stamp) { w -> result = open(playlistFile).use { M3uParser.parse(it, sink = w) }; true }
        val r = result!!
        return Parsed(r.channels, r.movieCount, r.seriesCount, r.headerEpgUrl)
    }

    @Volatile private var accountNote: String? = null

    /** The current Xtream login; also makes channel and film references play with it. */
    private fun xtream() = Xtream(prefs.xtServer, prefs.xtUser.trim(), prefs.xtPass, prefs.xtHls).also { it.useForPlayback() }

    private fun loadXtream(downloadFirst: Boolean): Parsed {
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
                update { it.copy(status = "Reading your channels, films and series…") }
                val channels = parseLive(x, parts)
                val token = newToken()
                var counts = 0 to 0
                val kept = library.rebuild("$key|$token") { w ->
                    fillLibrary(x, parts, w)
                    counts = w.movies to w.series
                    RefreshRules.isUsable(channels.size, w.movies, w.series)
                }
                if (!kept) throw IllegalStateException("your provider sent back empty lists")
                xtActions.forEach { commit(parts.getValue(it), xtFiles.getValue(it)) }
                writeStamp(xtFiles.getValue("get_live_streams"), key)
                catalogToken.writeText(token)
                return Parsed(channels, counts.first, counts.second, x.epgUrl)
            } finally {
                parts.values.forEach { if (it.exists()) it.delete() }
            }
        }
        val channels = parseLive(x, xtFiles)
        val stamp = savedCatalogStamp()
        if (library.stamp() != stamp) {
            update { it.copy(status = "Setting up your film and series library…") }
            library.rebuild(stamp) { w -> fillLibrary(x, xtFiles, w); true }
        }
        return Parsed(channels, library.info.movies, library.info.series, x.epgUrl)
    }

    private fun cats(x: Xtream, files: Map<String, File>, action: String) =
        open(files.getValue(action)).use { x.parseCategories(it) }

    private fun parseLive(x: Xtream, files: Map<String, File>): List<Channel> =
        open(files.getValue("get_live_streams")).use { x.parseLive(it, cats(x, files, "get_live_categories")) }
            .sortedBy { it.number }

    /** Streams the film and series lists straight into the library. */
    private fun fillLibrary(x: Xtream, files: Map<String, File>, w: Library.Writer) {
        val vodCats = cats(x, files, "get_vod_categories")
        open(files.getValue("get_vod_streams")).use { input -> x.forEachVod(input, vodCats) { w.movie(it) } }
        val seriesCats = cats(x, files, "get_series_categories")
        open(files.getValue("get_series")).use { input -> x.forEachSeries(input, seriesCats) { w.series(it) } }
    }

    /** Episodes of the last few series opened (Xtream sends them only when asked). */
    private val episodeCache = LruCache<String, List<Episode>>(12)
    /** Rich metadata (widescreen backdrops, ratings, plots) cached for recently viewed titles. */
    private val metaCache = LruCache<String, MediaMeta>(60)
    private val metaHttp = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun fetchMetaString(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        metaHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("server replied ${resp.code}")
            return resp.body?.string() ?: ""
        }
    }

    /** Episodes for a series; Xtream providers send these only when a series is opened. */
    suspend fun episodes(series: Series): List<Episode> = withContext(Dispatchers.IO) {
        if (series.episodes.isNotEmpty() || !series.id.startsWith("xs:")) return@withContext series.episodes
        episodeCache.get(series.id)?.let { return@withContext it }
        val x = xtream()
        val raw = fetchMetaString(x.api("get_series_info", "&series_id=" + series.id.removePrefix("xs:")))
        val list = x.parseEpisodes(raw)
        episodeCache.put(series.id, list)
        metaCache.put(series.id, x.parseMediaMeta(raw))
        list
    }

    /** Returns cached metadata immediately if already fetched (zero network delay while scrolling). */
    fun cachedMeta(id: String): MediaMeta? = metaCache.get(id)

    /** Fetches widescreen backdrop, plot, rating and release date for a film or series. */
    suspend fun mediaMeta(id: String): MediaMeta = withContext(Dispatchers.IO) {
        metaCache.get(id)?.let { return@withContext it }
        if (!prefs.isXtream || !prefs.hasSource) return@withContext MediaMeta()
        val meta = try {
            val x = xtream()
            when {
                id.startsWith("xm:") -> {
                    val raw = fetchMetaString(x.api("get_vod_info", "&vod_id=" + id.removePrefix("xm:")))
                    x.parseMediaMeta(raw)
                }
                id.startsWith("xs:") -> {
                    val raw = fetchMetaString(x.api("get_series_info", "&series_id=" + id.removePrefix("xs:")))
                    val eps = x.parseEpisodes(raw)
                    if (eps.isNotEmpty()) episodeCache.put(id, eps)
                    x.parseMediaMeta(raw)
                }
                else -> MediaMeta()
            }
        } catch (_: Exception) {
            MediaMeta()
        }
        metaCache.put(id, meta)
        meta
    }

    /** The guide's description of [p] on [channel], read from the library. */
    fun description(channel: Channel, p: Programme): String? = p.desc ?: library.description(channel.id, p.start)

    /**
     * The address to play for a film or episode saved in Continue watching:
     * the library's current link if the film is still there, or the saved
     * Xtream link rebuilt with today's server and login.
     */
    fun currentVodUrl(key: String, savedUrl: String): String {
        library.movie(key)?.let { return it.url }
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
