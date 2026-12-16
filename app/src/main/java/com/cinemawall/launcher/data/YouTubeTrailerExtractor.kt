package com.cinemawall.launcher.data

import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class TrailerStream(
    val videoUrl: String,
    val audioUrl: String? = null,
    val isHls: Boolean = false,
    val userAgent: String = "",
    /** An HLS stream for the same trailer, tried if the separate files don't play. */
    val hlsFallback: String? = null,
    val expiresAt: Long = System.currentTimeMillis() + 45 * 60_000L,
)

/**
 * Turns a TMDB YouTube video ID into a stream ExoPlayer can play on a Firestick.
 *
 * It asks YouTube's player API as three different apps, collects every
 * H.264/AAC file and HLS stream they offer, then checks links actually
 * download before using them (trying YouTube's backup servers too). Order:
 * HLS, then separate video + audio files, then a single combined file.
 * Each attempt is written to [lastReport] (shown in Settings › About).
 */
object YouTubeTrailerExtractor {

    private const val INNERTUBE_BASE = "https://www.youtube.com/youtubei/v1/player"
    private const val FALLBACK_API_KEY = "AIzaSyAO_FJ2SlqU8Q4STEHLGCilw_Y9_11qcW8"
    private val apiKeyRx = Regex(""""INNERTUBE_API_KEY":"([^"]+)"""")
    private val visitorDataRx = Regex(""""VISITOR_DATA":"([^"]+)"""")
    private val videoIdRx = Regex("^[a-zA-Z0-9_-]{11}$")
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val cache = LruCache<String, TrailerStream>(24)
    @Volatile private var cachedApiKey: String = FALLBACK_API_KEY
    @Volatile private var cachedVisitorData: String = ""
    @Volatile private var configFetchedAt: Long = 0L

    private data class ClientSpec(
        val name: String,
        val id: String,
        val version: String,
        val userAgent: String,
        val clientJson: JSONObject,
    )

    // Asked in this order; when several offer the same quality, the earlier one wins.
    private val clients = listOf(
        ClientSpec(
            name = "visionOS",
            id = "101",
            version = "1.02",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
            clientJson = JSONObject()
                .put("clientName", "VISIONOS")
                .put("clientVersion", "1.02")
                .put("deviceMake", "Apple")
                .put("deviceModel", "RealityDevice17,1")
                .put("osName", "visionOS")
                .put("osVersion", "26.5.23O471")
                .put("hl", "en")
                .put("gl", "US"),
        ),
        ClientSpec(
            name = "iPhone",
            id = "5",
            version = "20.10.1",
            userAgent = "com.google.ios.youtube/20.10.1 (iPhone16,2; U; CPU iOS 17_4 like Mac OS X)",
            clientJson = JSONObject()
                .put("clientName", "IOS")
                .put("clientVersion", "20.10.1")
                .put("deviceMake", "Apple")
                .put("deviceModel", "iPhone16,2")
                .put("osName", "iPhone")
                .put("osVersion", "17.4.0.21E219")
                .put("platform", "MOBILE")
                .put("hl", "en")
                .put("gl", "US"),
        ),
        ClientSpec(
            name = "Android",
            id = "3",
            version = "20.10.35",
            userAgent = "com.google.android.youtube/20.10.35 (Linux; U; Android 14; en_US) gzip",
            clientJson = JSONObject()
                .put("clientName", "ANDROID")
                .put("clientVersion", "20.10.35")
                .put("osName", "Android")
                .put("osVersion", "14")
                .put("platform", "MOBILE")
                .put("androidSdkVersion", 34)
                .put("hl", "en")
                .put("gl", "US"),
        ),
    )

    /** What happened on the last trailer attempt, step by step (Settings › About). */
    @Volatile var lastReport: String = "No trailer has been tried yet."
        private set

    private val timeFormat = java.text.SimpleDateFormat("d MMM HH:mm:ss", java.util.Locale.UK)

    /** Adds a line to the last report, e.g. when the player fails after a link was chosen. */
    fun note(line: String) {
        lastReport = lastReport + "\n" + line
    }

    private data class Fmt(
        val client: ClientSpec,
        val url: String,
        val height: Int = 0,
        val bitrate: Int = 0,
        val fps: Int = 30,
        val defaultAudio: Boolean = true,
    )

    private class Found {
        val video = ArrayList<Fmt>()
        val audio = ArrayList<Fmt>()
        val combined = ArrayList<Fmt>()
        val hls = ArrayList<Fmt>()
    }

    suspend fun resolve(videoId: String): TrailerStream? {
        val cleanId = videoId.trim()
        if (!videoIdRx.matches(cleanId)) {
            lastReport = "Trailer ID \"$videoId\" isn't a YouTube video ID."
            return null
        }
        val now = System.currentTimeMillis()
        cache.get(cleanId)?.takeIf { it.expiresAt > now }?.let { return it }

        return withContext(Dispatchers.IO) {
            val log = ArrayList<String>()
            log += "Trailer $cleanId · ${timeFormat.format(java.util.Date())}"
            val (apiKey, visitor) = ensureWatchConfig(cleanId)
            if (visitor.isEmpty()) log += "Couldn't read YouTube's watch page (carrying on without it)."
            val found = Found()
            for (c in clients) collect(cleanId, c, apiKey, visitor, found, log)
            val stream = try { choose(found, log) } catch (e: Exception) {
                log += "Choosing a stream failed: ${e.message ?: e.javaClass.simpleName}"
                null
            }
            if (stream == null) log += "Result: no playable trailer."
            lastReport = log.joinToString("\n")
            if (stream != null) cache.put(cleanId, stream)
            stream
        }
    }

    private fun ensureWatchConfig(sampleVideoId: String): Pair<String, String> {
        val now = System.currentTimeMillis()
        if (cachedVisitorData.isNotEmpty() && now - configFetchedAt < 3 * 3600_000L) {
            return cachedApiKey to cachedVisitorData
        }
        try {
            val req = Request.Builder()
                .url("https://www.youtube.com/watch?v=$sampleVideoId&hl=en")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/133.0.0.0 Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.9")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    apiKeyRx.find(body)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
                        cachedApiKey = it
                    }
                    visitorDataRx.find(body)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
                        cachedVisitorData = it
                    }
                    configFetchedAt = now
                }
            }
        } catch (_: Exception) {
        }
        return cachedApiKey to cachedVisitorData
    }

    /** Asks YouTube for the video as one app and files away every usable stream it offers. */
    private fun collect(
        videoId: String,
        spec: ClientSpec,
        apiKey: String,
        visitorData: String,
        found: Found,
        log: MutableList<String>,
    ) {
        try {
            val clientObj = JSONObject(spec.clientJson.toString())
            if (visitorData.isNotEmpty()) clientObj.put("visitorData", visitorData)
            val payload = JSONObject()
                .put("videoId", videoId)
                .put("contentCheckOk", true)
                .put("racyCheckOk", true)
                .put("context", JSONObject().put("client", clientObj))
                .put(
                    "playbackContext",
                    JSONObject().put("contentPlaybackContext", JSONObject().put("html5Preference", "HTML5_PREF_WANTS"))
                )
                .toString()

            val endpoint = "$INNERTUBE_BASE?key=${URLEncoder.encode(apiKey, "UTF-8")}&prettyPrint=false"
            val req = Request.Builder()
                .url(endpoint)
                .post(payload.toRequestBody(jsonMedia))
                .header("User-Agent", spec.userAgent)
                .header("X-YouTube-Client-Name", spec.id)
                .header("X-YouTube-Client-Version", spec.version)
                .header("Origin", "https://www.youtube.com")
                .header("Accept-Language", "en-US,en;q=0.9")
                .apply { if (visitorData.isNotEmpty()) header("X-Goog-Visitor-Id", visitorData) }
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    log += "${spec.name}: YouTube replied HTTP ${resp.code}"
                    return
                }
                val root = JSONObject(resp.body?.string().orEmpty())
                val ps = root.optJSONObject("playabilityStatus")
                val status = ps?.optString("status").orEmpty()
                if (status != "OK") {
                    log += "${spec.name}: $status ${ps?.optString("reason").orEmpty()}".trim()
                    return
                }
                val sd = root.optJSONObject("streamingData")
                if (sd == null) {
                    log += "${spec.name}: OK but no streams"
                    return
                }
                var v = 0; var a = 0; var c = 0; var locked = 0
                sd.optJSONArray("adaptiveFormats")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val f = arr.optJSONObject(i) ?: continue
                        val url = f.optString("url").trim()
                        if (!url.startsWith("http")) { locked++; continue }
                        val mime = f.optString("mimeType").lowercase()
                        if (mime.startsWith("video/mp4") && mime.contains("avc1")) {
                            found.video += Fmt(spec, url, height = f.optInt("height", 0), bitrate = f.optInt("bitrate", 0), fps = f.optInt("fps", 30)); v++
                        } else if (mime.startsWith("audio/mp4")) {
                            val def = f.optJSONObject("audioTrack")?.optBoolean("audioIsDefault", true) ?: true
                            found.audio += Fmt(spec, url, bitrate = f.optInt("bitrate", 0), defaultAudio = def); a++
                        }
                    }
                }
                sd.optJSONArray("formats")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val f = arr.optJSONObject(i) ?: continue
                        val url = f.optString("url").trim()
                        if (!url.startsWith("http")) { locked++; continue }
                        if (f.optString("mimeType").lowercase().startsWith("video/mp4")) {
                            found.combined += Fmt(spec, url, height = f.optInt("height", 0)); c++
                        }
                    }
                }
                val hls = sd.optString("hlsManifestUrl").trim()
                if (hls.startsWith("http")) found.hls += Fmt(spec, hls)
                log += "${spec.name}: OK · $v H.264 video, $a audio, $c combined, HLS ${if (hls.startsWith("http")) "yes" else "no"}" +
                    if (locked > 0) " · $locked locked (signature needed)" else ""
            }
        } catch (e: Exception) {
            log += "${spec.name}: failed (${e.message ?: e.javaClass.simpleName})"
        }
    }

    private fun clientRank(f: Fmt) = clients.indexOf(f.client)

    /** Picks the first stream that really downloads: separate files, then HLS, then combined. */
    private fun choose(found: Found, log: MutableList<String>): TrailerStream? {
        // At most 720p: trailers are decoded in software, which handles 720p comfortably.
        val maxH = 720

        // 1. HLS first: one playlist with picture and sound (the player picks H.264 from
        //    it). It started in ~5 s, while the separate files were refused (403) or throttled.
        for (h in found.hls.sortedBy { clientRank(it) }) {
            if (manifestOk(h.url, h.client.userAgent, log, h.client.name)) {
                log += "Using HLS (${h.client.name})."
                return TrailerStream(videoUrl = h.url, isHls = true, userAgent = h.client.userAgent)
            }
        }

        // 2. Separate H.264 video + AAC audio: best picture first, then the earlier app.
        val videos = found.video.filter { it.height in 360..maxH }
            // 30 fps before 60 fps at the same size: lighter for Firestick decoders.
            .sortedWith(
                compareByDescending<Fmt> { it.height }
                    .thenBy { if (it.fps > 30) 1 else 0 }
                    .thenBy { clientRank(it) }
                    .thenByDescending { it.bitrate }
            )
            .distinctBy { it.height to it.client.name }
            .take(3)
        for (v in videos) {
            val videoUrl = reachable(v.url, v.client.userAgent, log, "${v.height}p video (${v.client.name})") ?: continue
            // Audio from the same app first (same session), default language first.
            val audios = found.audio
                .sortedWith(
                    compareBy<Fmt> { if (it.client == v.client) 0 else 1 }
                        .thenBy { if (it.defaultAudio) 0 else 1 }
                        .thenByDescending { it.bitrate }
                )
                .take(3)
            for (a in audios) {
                val audioUrl = reachable(a.url, a.client.userAgent, log, "audio (${a.client.name})") ?: continue
                val hlsBackup = found.hls.sortedBy { clientRank(it) }.firstOrNull()?.url
                log += "Using separate ${v.height}p video + audio" + if (hlsBackup != null) " (HLS as backup)." else "."
                return TrailerStream(
                    videoUrl = videoUrl, audioUrl = audioUrl, isHls = false,
                    userAgent = v.client.userAgent, hlsFallback = hlsBackup,
                )
            }
        }

        // 3. A single combined file (usually 360p).
        for (p in found.combined.filter { it.height in 240..maxH }.sortedByDescending { it.height }.take(2)) {
            val url = reachable(p.url, p.client.userAgent, log, "${p.height}p combined (${p.client.name})") ?: continue
            log += "Using combined ${p.height}p file."
            return TrailerStream(videoUrl = url, isHls = false, userAgent = p.client.userAgent)
        }
        return null
    }

    /**
     * Downloads the first kilobyte to prove a googlevideo link works. If it
     * doesn't, tries the same file on YouTube's backup servers (listed in the
     * link's "mn" setting). Returns the working link, or null.
     */
    private fun reachable(url: String, userAgent: String, log: MutableList<String>, label: String): String? {
        val tried = ArrayList<String>()
        for (candidate in withBackupServers(url)) {
            val result = probe(candidate, userAgent)
            if (result == null) return candidate
            tried += result
        }
        log += "$label: doesn't download (${tried.joinToString(", ")})"
        return null
    }

    /** null when the link works, otherwise a short reason. */
    private fun probe(url: String, userAgent: String): String? = try {
        val sep = if (url.contains('?')) '&' else '?'
        // Same plain identity the player downloads with (no browser/app user agent).
        val req = Request.Builder().url("$url${sep}range=0-1023").get().build()
        probeHttp.newCall(req).execute().use { resp ->
            val type = resp.header("Content-Type").orEmpty()
            val bytes = resp.body?.bytes()?.size ?: 0
            when {
                !resp.isSuccessful -> "HTTP ${resp.code}"
                type.startsWith("text/") -> "got a web page"
                bytes == 0 -> "empty"
                else -> null
            }
        }
    } catch (e: Exception) {
        e.javaClass.simpleName
    }

    private fun withBackupServers(url: String): List<String> {
        val uri = try { android.net.Uri.parse(url) } catch (_: Exception) { return listOf(url) }
        val host = uri.host ?: return listOf(url)
        if (!host.endsWith("googlevideo.com")) return listOf(url)
        val servers = uri.getQueryParameter("mn")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val out = LinkedHashSet<String>()
        out += url
        servers.forEachIndexed { i, server ->
            val alt = host
                .replaceFirst(Regex("""^rr\d+---"""), "rr${i + 1}---")
                .replaceFirst(Regex("""sn-[a-z0-9-]+"""), server)
            if (alt != host) out += url.replaceFirst(host, alt)
        }
        return out.toList().take(4)
    }

    private fun manifestOk(url: String, userAgent: String, log: MutableList<String>, client: String): Boolean = try {
        val req = Request.Builder().url(url).get().build()
        probeHttp.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val ok = resp.isSuccessful && text.trimStart().startsWith("#EXTM3U")
            if (!ok) log += "HLS ($client): HTTP ${resp.code}${if (resp.isSuccessful) ", not a playlist" else ""}"
            ok
        }
    } catch (e: Exception) {
        log += "HLS ($client): ${e.javaClass.simpleName}"
        false
    }

    private val probeHttp = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
}
