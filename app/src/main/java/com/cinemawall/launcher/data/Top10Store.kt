package com.cinemawall.launcher.data

import android.content.Context
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class Top10FilmHit(val displayRank: Int, val entry: NetflixTop10Parser.Entry, val vod: Vod)
data class Top10SeriesHit(val displayRank: Int, val entry: NetflixTop10Parser.Entry, val series: Series)

data class MatchedHome(
    val source: String = "tmdb",
    val movies: List<Top10FilmHit> = emptyList(),
    val series: List<Top10SeriesHit> = emptyList(),
    val ready: Boolean = false,
)

/**
 * Fetches and caches TMDB's Trending Movies & Trending TV Shows of the Week
 * from the user's Vercel `/api/tmdb` endpoint, AND caches the matched IPTV
 * library hits both in memory (so pressing Back to Home is instantaneous) and
 * on disk (so even a cold app launch shows both TMDB rows immediately).
 */
class Top10Store(
    context: Context,
    private val prefs: Prefs,
    private val iptv: IptvRepository,
    private val scope: CoroutineScope,
) {
    private val cacheFile = File(context.filesDir, "home_charts_v3.json")
    private val matchedFile = File(context.filesDir, "home_matched_v2.json")
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _chart = MutableStateFlow(loadCache())
    val chart: StateFlow<NetflixTop10Parser.Chart> = _chart

    private val matchMutex = Mutex()
    @Volatile private var lastMatchedChartAt: Long = -1L
    @Volatile private var lastMatchedLibStamp: String = ""

    private val _matched = MutableStateFlow(loadMatchedCache())
    val matched: StateFlow<MatchedHome> = _matched

    private val detailCache = LruCache<String, NetflixTop10Parser.TmdbDetail>(48)

    private fun serverBase(): String =
        AiLogic.normalizeServerUrl(prefs.aiServerUrl).ifEmpty { RemoteControl.SITE }

    fun cachedDetail(type: String, title: String, year: String? = null, tmdbId: Int = 0): NetflixTop10Parser.TmdbDetail? =
        detailCache.get(detailKey(type, title, year, tmdbId))

    /** Fetches rich TMDB metadata (director, cast headshots, logo, rating, runtime, trailerKey) via Vercel `/api/tmdb-detail`. */
    suspend fun fetchDetail(
        type: String,
        title: String,
        year: String? = null,
        tmdbId: Int = 0,
    ): NetflixTop10Parser.TmdbDetail? {
        val key = detailKey(type, title, year, tmdbId)
        detailCache.get(key)?.let { return it }
        val base = serverBase()
        if (base.isEmpty()) return null
        val t = if (type == "tv") "tv" else "movie"
        return withContext(Dispatchers.IO) {
            try {
                val qs = buildString {
                    append("type=").append(t)
                    if (tmdbId > 0) append("&id=").append(tmdbId)
                    else {
                        append("&title=").append(URLEncoder.encode(title.trim(), "UTF-8"))
                        val y = year.orEmpty().filter { it.isDigit() }.take(4)
                        if (y.length == 4) append("&year=").append(y)
                    }
                }
                val req = Request.Builder().url("$base/api/tmdb-detail?$qs").get().build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val parsed = NetflixTop10Parser.parseDetailJson(resp.body?.string().orEmpty())
                    if (parsed != null) detailCache.put(key, parsed)
                    parsed
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    /** Finds a cached TMDB ID for a library movie/series if it appeared on Home charts. */
    fun knownTmdbIdForMovie(vodId: String): Int =
        _matched.value.movies.firstOrNull { it.vod.id == vodId }?.entry?.tmdbId ?: 0

    fun knownTmdbIdForSeries(seriesId: String): Int =
        _matched.value.series.firstOrNull { it.series.id == seriesId }?.entry?.tmdbId ?: 0

    private fun detailKey(type: String, title: String, year: String?, tmdbId: Int): String =
        if (tmdbId > 0) "$type:id:$tmdbId" else "$type:${title.trim().lowercase()}:${year.orEmpty().take(4)}"

    @Volatile private var loading = false

    init {
        scope.launch(Dispatchers.IO) {
            combine(
                _chart,
                iptv.state.map { it.library.version }.distinctUntilChanged(),
            ) { c, v -> c to v }.collect { (c, _) ->
                reconcileMatched(c)
            }
        }
    }

    fun refreshIfStale() {
        val current = _chart.value
        val hasServer = serverBase().isNotEmpty()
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

    /** Matches the current chart against the IPTV library in ONE batch scan per table, only when needed. */
    private suspend fun reconcileMatched(c: NetflixTop10Parser.Chart) = matchMutex.withLock {
        val lib = iptv.library
        val libInfo = lib.info
        if (c.movies.isEmpty() && c.series.isEmpty()) return
        if (libInfo.movies == 0 && libInfo.series == 0) return

        val stamp = "${lib.stamp().orEmpty()}:${libInfo.movies}:${libInfo.series}"
        val alreadyFresh = lastMatchedChartAt == c.fetchedAt &&
            lastMatchedLibStamp == stamp &&
            (_matched.value.movies.isNotEmpty() || _matched.value.series.isNotEmpty())
        if (alreadyFresh) return

        val movieEntries = c.movies.filter { NetflixTop10Parser.isHomeFriendly(it.searchTitle) }
        val seriesEntries = c.series.filter { NetflixTop10Parser.isHomeFriendly(it.searchTitle) }

        val (moviesOut, seriesOut) = coroutineScope {
            val moviesDeferred = async(Dispatchers.IO) {
                val batch = lib.searchMoviesBatch(movieEntries.map { it.searchTitle }, perQueryCap = 50)
                val out = ArrayList<Top10FilmHit>()
                val seenIds = HashSet<String>()
                for (e in movieEntries) {
                    if (out.size >= 10) break
                    val cands = batch[e.searchTitle.trim()].orEmpty()
                    val ranked = AiLogic.rankMovies(cands, e.searchTitle, e.year, allowForeign = false, strictTitle = true)
                    var picked: Vod? = null
                    for (cand in ranked.take(3)) {
                        if (cand.id in seenIds) continue
                        val meta = iptv.mediaMeta(cand.id)
                        val mins = NetflixTop10Parser.parseDurationMinutes(meta.duration)
                        if (mins != null && mins < MIN_MOVIE_MINUTES) continue
                        picked = cand
                        break
                    }
                    if (picked != null && seenIds.add(picked.id)) {
                        out.add(Top10FilmHit(out.size + 1, e, picked))
                    }
                }
                out
            }
            val seriesDeferred = async(Dispatchers.IO) {
                val batch = lib.searchSeriesBatch(seriesEntries.map { it.searchTitle }, perQueryCap = 50)
                val out = ArrayList<Top10SeriesHit>()
                val seenIds = HashSet<String>()
                for (e in seriesEntries) {
                    if (out.size >= 10) break
                    val cands = batch[e.searchTitle.trim()].orEmpty()
                    val best = AiLogic.pickBestSeries(cands, e.searchTitle, allowForeign = false)
                    if (best != null && seenIds.add(best.id)) {
                        out.add(Top10SeriesHit(out.size + 1, e, best))
                    }
                }
                out
            }
            moviesDeferred.await() to seriesDeferred.await()
        }

        // Never wipe a working Home screen if a transient glitch returns nothing.
        if (moviesOut.isNotEmpty() || seriesOut.isNotEmpty() || !_matched.value.ready) {
            val next = MatchedHome(
                source = c.source,
                movies = moviesOut,
                series = seriesOut,
                ready = true,
            )
            _matched.value = next
            lastMatchedChartAt = c.fetchedAt
            lastMatchedLibStamp = stamp
            saveMatchedCache(next, c.fetchedAt, stamp)
        }
    }

    private fun loadCache(): NetflixTop10Parser.Chart = try {
        if (cacheFile.exists()) NetflixTop10Parser.parseChartJson(cacheFile.readText())
        else NetflixTop10Parser.Chart()
    } catch (_: Exception) {
        NetflixTop10Parser.Chart()
    }

    /** Fast primary-key lookup of previously matched IDs (<2ms on cold start). */
    private fun loadMatchedCache(): MatchedHome {
        return try {
            if (!matchedFile.exists()) return MatchedHome()
            val o = JSONObject(matchedFile.readText())
            val lib = iptv.library
            val movies = ArrayList<Top10FilmHit>()
            val mArr = o.optJSONArray("movies")
            if (mArr != null) {
                for (i in 0 until mArr.length()) {
                    val it = mArr.optJSONObject(i) ?: continue
                    val vodId = it.optString("vodId")
                    val entry = readEntry(it.optJSONObject("entry") ?: continue) ?: continue
                    val vod = lib.movie(vodId) ?: continue
                    movies.add(Top10FilmHit(movies.size + 1, entry, vod))
                }
            }
            val series = ArrayList<Top10SeriesHit>()
            val sArr = o.optJSONArray("series")
            if (sArr != null) {
                for (i in 0 until sArr.length()) {
                    val it = sArr.optJSONObject(i) ?: continue
                    val seriesId = it.optString("seriesId")
                    val entry = readEntry(it.optJSONObject("entry") ?: continue) ?: continue
                    val show = lib.seriesById(seriesId) ?: continue
                    series.add(Top10SeriesHit(series.size + 1, entry, show))
                }
            }
            if (movies.isEmpty() && series.isEmpty()) return MatchedHome()
            lastMatchedChartAt = o.optLong("chartFetchedAt", -1L)
            lastMatchedLibStamp = o.optString("libStamp", "")
            MatchedHome(
                source = o.optString("source", "tmdb").ifBlank { "tmdb" },
                movies = movies,
                series = series,
                ready = true,
            )
        } catch (_: Exception) {
            MatchedHome()
        }
    }

    private fun saveMatchedCache(m: MatchedHome, chartFetchedAt: Long, libStamp: String) {
        try {
            val o = JSONObject()
                .put("source", m.source)
                .put("chartFetchedAt", chartFetchedAt)
                .put("libStamp", libStamp)
            val mArr = JSONArray()
            for (hit in m.movies) {
                mArr.put(JSONObject().put("vodId", hit.vod.id).put("entry", writeEntry(hit.entry)))
            }
            val sArr = JSONArray()
            for (hit in m.series) {
                sArr.put(JSONObject().put("seriesId", hit.series.id).put("entry", writeEntry(hit.entry)))
            }
            o.put("movies", mArr).put("series", sArr)
            matchedFile.writeText(o.toString())
        } catch (_: Exception) {
        }
    }

    private fun writeEntry(e: NetflixTop10Parser.Entry) = JSONObject()
        .put("rank", e.rank)
        .put("tmdbId", e.tmdbId)
        .put("title", e.title)
        .put("searchTitle", e.searchTitle)
        .put("synopsis", e.synopsis)
        .put("year", e.year)
        .put("releaseDate", e.releaseDate)
        .put("rating", e.rating)
        .put("poster", e.poster)
        .put("backdrop", e.backdrop)
        .put("logo", e.logo)

    private fun readEntry(it: JSONObject): NetflixTop10Parser.Entry? {
        val title = it.optString("title").trim()
        if (title.isEmpty()) return null
        return NetflixTop10Parser.Entry(
            rank = it.optInt("rank", 1),
            tmdbId = it.optInt("tmdbId", 0),
            title = title,
            searchTitle = it.optString("searchTitle").trim().ifEmpty { title },
            synopsis = it.optString("synopsis").trim(),
            year = it.optString("year").trim(),
            releaseDate = it.optString("releaseDate").trim(),
            rating = it.optString("rating").trim(),
            poster = it.optString("poster").trim(),
            backdrop = it.optString("backdrop").trim(),
            logo = it.optString("logo").trim(),
        )
    }

    private fun fetchFromServer(path: String): NetflixTop10Parser.Chart? {
        val base = serverBase()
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
        private const val MIN_MOVIE_MINUTES = 45
        private const val BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
