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
        job?.cancel()
        job = scope.launch { load(downloadFirst = true) }
    }

    private suspend fun load(downloadFirst: Boolean) = withContext<Unit>(Dispatchers.IO) {
        val m3u = prefs.m3uUrl.trim()
        if (m3u.isEmpty()) {
            _state.value = IptvState(status = "No playlist added yet")
            return@withContext
        }
        _state.value = _state.value.copy(loading = true, error = null, status = "Updating channels…")
        try {
            if (downloadFirst || !playlistFile.exists()) download(m3u, playlistFile)
            val parsed = open(playlistFile).use { M3uParser.parse(it) }
            _state.value = _state.value.copy(
                channels = parsed.channels,
                movies = parsed.movies,
                series = parsed.series,
                status = "Updating guide…",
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
            _state.value = IptvState(
                channels = parsed.channels,
                movies = parsed.movies,
                series = parsed.series,
                epg = epg,
                loading = false,
                status = "${parsed.channels.size} channels · ${parsed.movies.size} films · " +
                    "${parsed.series.size} series · $guideNote",
            )
        } catch (e: Exception) {
            _state.value = _state.value.copy(
                loading = false,
                error = "Couldn't load the playlist: ${e.message ?: e.javaClass.simpleName}",
            )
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
