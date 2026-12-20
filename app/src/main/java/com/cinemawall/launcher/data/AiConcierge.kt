package com.cinemawall.launcher.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class AiLiveHit(
    val channel: Channel,
    val now: Programme?,
    val next: Programme?,
    val reason: String,
)

data class AiMovieHit(
    val vod: Vod,
    val reason: String,
)

data class AiSeriesHit(
    val series: Series,
    val reason: String,
)

data class AiResults(
    val query: String,
    val summary: String,
    val live: List<AiLiveHit>,
    val movies: List<AiMovieHit>,
    val series: List<AiSeriesHit>,
)

/**
 * Coordinates the TV's "Ask AI" screen.
 *
 * Talks either to the user's Vercel AI Remote server (recommended — keeps the
 * Gemini API key off the Firestick) or directly to Google Gemini if a key is
 * entered in Settings › AI Concierge. All film/series lookups run against the
 * local SQLite library so the Firestick's memory stays flat.
 */
class AiConcierge(
    private val prefs: Prefs,
    private val iptv: IptvRepository,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /**
     * The AI server: the one typed in Settings, otherwise Cinema Wall's own
     * Vercel site (the phone remote's), unless only a Gemini key was given.
     */
    private val serverUrl: String
        get() = AiLogic.normalizeServerUrl(prefs.aiServerUrl).ifEmpty {
            if (prefs.aiApiKey.isBlank()) RemoteControl.SITE else ""
        }

    val isConfigured: Boolean
        get() = serverUrl.isNotEmpty() || prefs.aiApiKey.isNotBlank()

    val usingServer: Boolean
        get() = serverUrl.isNotEmpty()

    suspend fun ask(query: String): Result<AiResults> = withContext(Dispatchers.IO) {
        try {
            val clean = query.trim()
            if (clean.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Ask a question first."))
            if (!isConfigured) {
                return@withContext Result.failure(
                    IllegalStateException("Set up your AI Remote address or Gemini key in Settings › AI Concierge first.")
                )
            }

            val nowMs = System.currentTimeMillis()
            val nowIso = isoUtc(nowMs)
            val plan = fetchPlan(clean, nowIso)

            val state = iptv.state.value
            val favs = prefs.favourites.toSet()

            // 1. Live TV matching (local keyword scoring or AI ranking of live snapshot)
            val nowById = HashMap<String, Programme?>(state.channels.size)
            val nextById = HashMap<String, Programme?>(state.channels.size)
            if ("live" in plan.wants && state.channels.isNotEmpty()) {
                for (c in state.channels) {
                    nowById[c.id] = state.nowOn(c, nowMs)
                    nextById[c.id] = state.nextAfter(c, nowMs)
                }
            }

            var finalSummary = plan.summary
            val liveHits = ArrayList<AiLiveHit>()
            if ("live" in plan.wants && state.channels.isNotEmpty()) {
                if (plan.liveMode == "browse" || plan.liveKeywords.isEmpty()) {
                    val snapshot = AiLogic.selectLiveSnapshot(state.channels, nowById, favs, maxItems = 36)
                    if (snapshot.isNotEmpty()) {
                        val ranked = try {
                            fetchLiveRank(clean, snapshot, nowById, nextById, nowIso)
                        } catch (_: Exception) {
                            null
                        }
                        if (ranked != null && ranked.picks.isNotEmpty()) {
                            finalSummary = ranked.summary
                            val byId = snapshot.associateBy { it.id }
                            for ((id, reason) in ranked.picks) {
                                val ch = byId[id] ?: continue
                                liveHits.add(AiLiveHit(ch, nowById[ch.id], nextById[ch.id], reason))
                            }
                        } else {
                            snapshot.take(8).forEach { ch ->
                                liveHits.add(AiLiveHit(ch, nowById[ch.id], nextById[ch.id], ch.group))
                            }
                        }
                    }
                } else {
                    val matched = AiLogic.matchLiveChannels(
                        channels = state.channels,
                        nowByChannel = nowById,
                        nextByChannel = nextById,
                        keywords = plan.liveKeywords,
                        favIds = favs,
                        preferQuality = plan.preferQuality,
                        limit = 10,
                    )
                    matched.forEach { ch ->
                        val p = nowById[ch.id]
                        liveHits.add(AiLiveHit(ch, p, nextById[ch.id], p?.title ?: ch.group))
                    }
                }
            }

            // 2. Films matched against SQLite library (no huge RAM allocations)
            val movieHits = ArrayList<AiMovieHit>()
            if ("movies" in plan.wants && plan.moviePicks.isNotEmpty()) {
                val seenIds = HashSet<String>()
                for (pick in plan.moviePicks) {
                    val cands = iptv.library.searchMovies(pick.title, 25)
                    val best = AiLogic.pickBestMovie(cands, pick.title, pick.year, plan.allowForeign, plan.preferQuality)
                    if (best != null && seenIds.add(best.id)) {
                        movieHits.add(AiMovieHit(best, pick.reason))
                    }
                }
            }

            // 3. Series matched against SQLite library
            val seriesHits = ArrayList<AiSeriesHit>()
            if ("series" in plan.wants && plan.seriesPicks.isNotEmpty()) {
                val seenIds = HashSet<String>()
                for (pick in plan.seriesPicks) {
                    val cands = iptv.library.searchSeries(pick.title, 20)
                    val best = AiLogic.pickBestSeries(cands, pick.title, plan.allowForeign, plan.preferQuality)
                    if (best != null && seenIds.add(best.id)) {
                        seriesHits.add(AiSeriesHit(best, pick.reason))
                    }
                }
            }

            Result.success(AiResults(clean, finalSummary, liveHits, movieHits, seriesHits))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val server = serverUrl
            if (server.isNotEmpty()) {
                val req = Request.Builder().url("$server/api/health").get().build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IllegalStateException("Server replied ${resp.code}"))
                    }
                    val o = JSONObject(body)
                    if (!o.optBoolean("aiConfigured", false)) {
                        return@withContext Result.failure(
                            IllegalStateException("Server reached, but GEMINI_API_KEY is not added in Vercel yet.")
                        )
                    }
                    return@withContext Result.success("Connected to your Vercel AI server (${o.optString("model", AiLogic.DEFAULT_GEMINI_MODEL)})")
                }
            }
            val key = prefs.aiApiKey.trim()
            if (key.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Enter your Vercel AI Remote address or a Gemini API key first."))
            }
            val plan = fetchPlanDirect("Suggest one classic thriller film", isoUtc(System.currentTimeMillis()), key)
            Result.success("Connected directly to Google Gemini (${plan.moviePicks.size} picks tested)")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchPlan(query: String, nowIso: String): AiLogic.Plan {
        val server = serverUrl
        if (server.isNotEmpty()) {
            val reqBody = JSONObject()
                .put("action", "plan")
                .put("query", query)
                .put("nowIso", nowIso)
                .put("timeZone", TimeZone.getDefault().id)
                .toString()
            val o = postJson("$server/api/concierge", reqBody)
            return AiLogic.parsePlanJson(o)
        }
        return fetchPlanDirect(query, nowIso, prefs.aiApiKey.trim())
    }

    private fun fetchPlanDirect(query: String, nowIso: String, apiKey: String): AiLogic.Plan {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${AiLogic.DEFAULT_GEMINI_MODEL}:generateContent?key=$apiKey"
        val raw = postRaw(url, AiLogic.buildDirectGeminiPlanBody(query, nowIso))
        return AiLogic.parsePlanJson(AiLogic.parseGeminiEnvelope(raw))
    }

    private fun fetchLiveRank(
        query: String,
        snapshot: List<Channel>,
        nowById: Map<String, Programme?>,
        nextById: Map<String, Programme?>,
        nowIso: String,
    ): AiLogic.LiveRank {
        val arr = JSONArray()
        for (c in snapshot) {
            val p = nowById[c.id]
            val n = nextById[c.id]
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("group", c.group)
                    .put("now", p?.title.orEmpty())
                    .put("next", n?.title.orEmpty())
                    .put("t", if (p != null) "${clock(p.start)}-${clock(p.stop)}" else "")
            )
        }
        val validIds = snapshot.map { it.id }.toSet()
        val server = serverUrl
        if (server.isNotEmpty()) {
            val reqBody = JSONObject()
                .put("action", "rankLive")
                .put("query", query)
                .put("channels", arr)
                .put("nowIso", nowIso)
                .toString()
            val o = postJson("$server/api/concierge", reqBody)
            return AiLogic.parseLiveRankJson(o, validIds)
        }
        val key = prefs.aiApiKey.trim()
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${AiLogic.DEFAULT_GEMINI_MODEL}:generateContent?key=$key"
        val raw = postRaw(url, AiLogic.buildDirectGeminiRankLiveBody(query, arr, nowIso))
        return AiLogic.parseLiveRankJson(AiLogic.parseGeminiEnvelope(raw), validIds)
    }

    private fun postJson(url: String, body: String): JSONObject {
        val raw = postRaw(url, body)
        return JSONObject(raw)
    }

    private fun postRaw(url: String, body: String): String {
        val req = Request.Builder()
            .url(url)
            .post(body.toRequestBody(jsonMedia))
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = try {
                    val o = JSONObject(text)
                    o.optString("error").ifBlank { o.optJSONObject("error")?.optString("message").orEmpty() }
                } catch (_: Exception) {
                    ""
                }
                throw IllegalStateException(msg.ifBlank { "AI request failed (${resp.code})" })
            }
            return text
        }
    }

    private fun isoUtc(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(ms))

    private fun clock(ms: Long): String =
        SimpleDateFormat("HH:mm", Locale.UK).format(Date(ms))
}
