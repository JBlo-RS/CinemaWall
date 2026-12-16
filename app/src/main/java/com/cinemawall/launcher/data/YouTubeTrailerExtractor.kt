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
    val expiresAt: Long = System.currentTimeMillis() + 45 * 60_000L,
)

/**
 * Lightweight zero-dependency YouTube trailer stream extractor (modeled on
 * NuvioTV's InnerTube approach) that turns a TMDB YouTube video ID into a
 * direct HLS or MP4 stream playable inside ExoPlayer on Firesticks.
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
        val id: String,
        val version: String,
        val userAgent: String,
        val clientJson: JSONObject,
    )

    // VISIONOS first: reliably returns a direct HLS master playlist (video + audio together).
    private val clients = listOf(
        ClientSpec(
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

    suspend fun resolve(videoId: String): TrailerStream? {
        val cleanId = videoId.trim()
        if (!videoIdRx.matches(cleanId)) return null
        val now = System.currentTimeMillis()
        cache.get(cleanId)?.takeIf { it.expiresAt > now }?.let { return it }

        return withContext(Dispatchers.IO) {
            val (apiKey, visitor) = ensureWatchConfig(cleanId)
            for (c in clients) {
                val stream = tryClient(cleanId, c, apiKey, visitor)
                if (stream != null) {
                    cache.put(cleanId, stream)
                    return@withContext stream
                }
            }
            null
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

    private fun tryClient(videoId: String, spec: ClientSpec, apiKey: String, visitorData: String): TrailerStream? {
        return try {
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
            val reqBuilder = Request.Builder()
                .url(endpoint)
                .post(payload.toRequestBody(jsonMedia))
                .header("User-Agent", spec.userAgent)
                .header("X-YouTube-Client-Name", spec.id)
                .header("X-YouTube-Client-Version", spec.version)
                .header("Origin", "https://www.youtube.com")
                .header("Accept-Language", "en-US,en;q=0.9")
            if (visitorData.isNotEmpty()) {
                reqBuilder.header("X-Goog-Visitor-Id", visitorData)
            }

            http.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string().orEmpty())
                val status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
                if (status != "OK") return null
                val sd = root.optJSONObject("streamingData") ?: return null

                // 1. Prefer adaptive H.264/AVC (<=720p on Fire OS 6, <=1080p on newer) + AAC audio.
                //    This avoids MediaTek Fire OS VP9 decoder crashes (err 0x80001005) on YouTube HLS manifests.
                val maxH = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) 720 else 1080
                val adaptive = sd.optJSONArray("adaptiveFormats")
                val vUrl = pickBestAdaptiveVideo(adaptive, maxH)
                val aUrl = pickBestAdaptiveAudio(adaptive)
                if (vUrl != null && aUrl != null) {
                    return TrailerStream(videoUrl = vUrl, audioUrl = aUrl, isHls = false, userAgent = spec.userAgent)
                }

                // 2. Fallback: progressive MP4 (H.264 video + audio muxed)
                val prog = pickBestProgressive(sd.optJSONArray("formats"))
                if (prog != null) {
                    return TrailerStream(videoUrl = prog, isHls = false, userAgent = spec.userAgent)
                }

                // 3. Final fallback: HLS manifest
                val hls = sd.optString("hlsManifestUrl").trim()
                if (hls.startsWith("http")) {
                    return TrailerStream(videoUrl = hls, isHls = true, userAgent = spec.userAgent)
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun pickBestProgressive(arr: JSONArray?): String? {
        if (arr == null) return null
        var bestUrl: String? = null
        var bestHeight = -1
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            val url = f.optString("url").trim()
            if (!url.startsWith("http")) continue
            val mime = f.optString("mimeType").lowercase()
            if (!mime.contains("video/mp4")) continue
            val h = f.optInt("height", 0)
            if (h in 240..1080 && h > bestHeight) {
                bestHeight = h
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun pickBestAdaptiveVideo(arr: JSONArray?, maxHeight: Int): String? {
        if (arr == null) return null
        var bestUrl: String? = null
        var bestScore = -1
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            val url = f.optString("url").trim()
            if (!url.startsWith("http")) continue
            val mime = f.optString("mimeType").lowercase()
            if (!mime.contains("video/mp4") || !mime.contains("avc1")) continue
            val h = f.optInt("height", 0)
            if (h !in 360..maxHeight) continue
            val score = h * 10 - (f.optInt("fps", 30) - 30).coerceAtLeast(0)
            if (score > bestScore) {
                bestScore = score
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun pickBestAdaptiveAudio(arr: JSONArray?): String? {
        if (arr == null) return null
        var bestUrl: String? = null
        var bestScore = -1
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            val url = f.optString("url").trim()
            if (!url.startsWith("http")) continue
            val mime = f.optString("mimeType").lowercase()
            if (!mime.contains("audio/mp4")) continue
            val isDefault = f.optJSONObject("audioTrack")?.optBoolean("audioIsDefault", true) ?: true
            val br = f.optInt("bitrate", 0)
            val score = (if (isDefault) 1_000_000 else 0) + br
            if (score > bestScore) {
                bestScore = score
                bestUrl = url
            }
        }
        return bestUrl
    }
}
