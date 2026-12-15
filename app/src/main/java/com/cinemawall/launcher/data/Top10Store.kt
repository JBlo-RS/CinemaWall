package com.cinemawall.launcher.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Fetches and caches TMDB's Trending Movies & Trending TV Shows of the Week
 * from the user's Vercel `/api/tmdb` endpoint (cached 6h on disk so Home opens
 * immediately). Falls back cleanly to `/api/top10` or Netflix UK Tudum if no
 * TMDB endpoint is configured.
 */
class Top10Store(
    context: Context,
    private val prefs: Prefs,
    private val scope: CoroutineScope,
) {
    private val cacheFile = File(context.filesDir, "home_charts_v2.json")
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _chart = MutableStateFlow(loadCache())
    val chart: StateFlow<NetflixTop10Parser.Chart> = _chart

    @Volatile private var loading = false

    fun refreshIfStale() {
        val current = _chart.value
        val hasServer = AiLogic.normalizeServerUrl(prefs.aiServerUrl).isNotEmpty()
        val stale = current.movies.isEmpty() || current.series.isEmpty() ||
            (hasServer && current.source != "tmdb") ||
            (System.currentTimeMillis() - current.fetchedAt) > STALE_MS
        if (!stale || loading) return
        loading = true
        scope.launch(Dispatchers.IO) {
            try {
                val fresh = fetchFromServer("/api/tmdb")
                    ?: fetchFromServer("/api/top10")
                    ?: fetchDirectNetflix()
                if (fresh != null && (fresh.movies.isNotEmpty() || fresh.series.isNotEmpty())) {
                    val stamped = fresh.copy(fetchedAt = System.currentTimeMillis())
                    _chart.value = stamped
                    try { cacheFile.writeText(NetflixTop10Parser.toChartJson(stamped)) } catch (_: Exception) {}
                }
            } catch (_: Exception) {
            } finally {
                loading = false
            }
        }
    }

    private fun loadCache(): NetflixTop10Parser.Chart = try {
        if (cacheFile.exists()) NetflixTop10Parser.parseChartJson(cacheFile.readText())
        else NetflixTop10Parser.Chart()
    } catch (_: Exception) {
        NetflixTop10Parser.Chart()
    }

    private fun fetchFromServer(path: String): NetflixTop10Parser.Chart? {
        val base = AiLogic.normalizeServerUrl(prefs.aiServerUrl)
        if (base.isEmpty()) return null
        return try {
            val req = Request.Builder().url("$base$path").get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val parsed = NetflixTop10Parser.parseChartJson(resp.body?.string().orEmpty())
                parsed.takeIf { it.movies.isNotEmpty() || it.series.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchDirectNetflix(): NetflixTop10Parser.Chart? {
        return try {
            val moviesHtml = getText(NetflixTop10Parser.MOVIES_URL)
            val tvHtml = getText(NetflixTop10Parser.TV_URL)
            val movies = NetflixTop10Parser.parseTudumHtml(moviesHtml)
            val series = NetflixTop10Parser.parseTudumHtml(tvHtml)
            if (movies.isEmpty() && series.isEmpty()) null
            else NetflixTop10Parser.Chart(source = "netflix", movies = movies, series = series, fetchedAt = System.currentTimeMillis())
        } catch (_: Exception) {
            null
        }
    }

    private fun getText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .header("Accept-Language", "en-GB,en;q=0.9")
            .build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }

    companion object {
        private const val STALE_MS = 6 * 3600_000L
        private const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
