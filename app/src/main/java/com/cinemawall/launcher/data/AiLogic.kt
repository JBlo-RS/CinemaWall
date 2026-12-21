package com.cinemawall.launcher.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure-Kotlin logic for the AI Concierge: title matching, quality scoring,
 * live TV channel selection, and Gemini / Vercel JSON request & response
 * handling. Kept free of Android UI / OkHttp classes so it can be unit tested
 * on the JVM in audit/parser-tests.
 */
object AiLogic {

    const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"

    data class MoviePick(val title: String, val year: String = "", val reason: String = "")
    data class SeriesPick(val title: String, val reason: String = "")

    data class Plan(
        val summary: String,
        val wants: Set<String>,
        val liveMode: String,
        val liveKeywords: List<String>,
        val moviePicks: List<MoviePick>,
        val seriesPicks: List<SeriesPick>,
        val preferQuality: String = "best",
        val allowForeign: Boolean = false,
    )

    data class LiveRank(
        val summary: String,
        val picks: List<Pair<String, String>>, // channelId -> reason
    )

    private val prefixRegex = Regex(
        """^\s*(?:uk|us|en|eng|4k|uhd|fhd|hd|hevc|top|vip|vod|nflx|amz|dsnp)\s*[:|\-–—/]\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val bracketRegex = Regex("""\[[^\]]*]""")
    private val parenTagRegex = Regex(
        """\((?:19\d\d|20\d\d|4k|uhd|fhd|hd|sd|hevc|cam|ts|en|uk|us)\)""",
        RegexOption.IGNORE_CASE,
    )
    private val trailingYearRegex = Regex("""\b(?:19|20)\d\d\s*$""")
    private val noiseWordsRegex = Regex(
        """\b(4k|uhd|fhd|hd|sd|hevc|h\.?265|x265|h\.?264|x264|1080[pi]?|720p?|2160p?|cam|hdcam|camrip|ts|hdts|telesync|tc|workprint|screener|hdrip|webrip|web[\s\-]?dl|bluray|blu[\s\-]?ray|remux|hdr10?|dolby|atmos|multi|sub|dub|extended|unrated|directors cut|eng|english)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val nonAlnumRegex = Regex("""[^a-z0-9]+""")

    private val foreignRegex = Regex(
        """\b(FR|DE|ES|IT|PT|NL|PL|TR|AR|RU|IN|HI|RO|GR|AL|BG|CZ|HU|SE|NO|DK|FI|BR|MX|LATAM|FRENCH|GERMAN|SPANISH|ITALIAN|ARABIC|TURKISH|HINDI|PORTUGUESE|RUSSIAN|POLISH|DUTCH|SWEDISH)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val englishRegex = Regex("""\b(UK|EN|ENG|ENGLISH)\b""", RegexOption.IGNORE_CASE)
    private val camRegex = Regex("""\b(CAM|HDCAM|CAMRIP|TS|HDTS|TELESYNC|TC|WORKPRINT|SCREENER)\b""", RegexOption.IGNORE_CASE)
    private val extraOrPromoRegex = Regex(
        """\b(world\s+premiere|red\s+carpet|premiere|interview|interviews|behind\s+the\s+scenes|making\s+of|featurette|first\s+look|sneak\s+peek|special\s+look|official\s+trailer|trailer|promo|recap|bonus\s+features?|deleted\s+scenes?|press\s+conference|q\s*&\s*a|after\s*show|aftershow|livestream|live\s+stream)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val yearRegex = Regex("""\b((?:19|20)\d{2})\b""")
    private val bracketYearRegex = Regex("""[\[(]\s*((?:19|20)\d{2})\s*[\])]""")

    private val superscripts = mapOf(
        'ᴬ' to 'A', 'ᴮ' to 'B', 'ᴰ' to 'D', 'ᴱ' to 'E', 'ᴳ' to 'G', 'ᴴ' to 'H', 'ᴵ' to 'I', 'ᴶ' to 'J',
        'ᴷ' to 'K', 'ᴸ' to 'L', 'ᴹ' to 'M', 'ᴺ' to 'N', 'ᴼ' to 'O', 'ᴾ' to 'P', 'ᴿ' to 'R', 'ᵀ' to 'T',
        'ᵁ' to 'U', 'ⱽ' to 'V', 'ᵂ' to 'W', 'ᵃ' to 'A', 'ᵇ' to 'B', 'ᶜ' to 'C', 'ᵈ' to 'D', 'ᵉ' to 'E',
        'ᶠ' to 'F', 'ᵍ' to 'G', 'ʰ' to 'H', 'ⁱ' to 'I', 'ʲ' to 'J', 'ᵏ' to 'K', 'ˡ' to 'L', 'ᵐ' to 'M',
        'ⁿ' to 'N', 'ᵒ' to 'O', 'ᵖ' to 'P', 'ʳ' to 'R', 'ˢ' to 'S', 'ᵗ' to 'T', 'ᵘ' to 'U', 'ᵛ' to 'V',
        'ʷ' to 'W', 'ˣ' to 'X', 'ʸ' to 'Y', 'ᶻ' to 'Z', '⁰' to '0', '¹' to '1', '²' to '2', '³' to '3',
        '⁴' to '4', '⁵' to '5', '⁶' to '6', '⁷' to '7', '⁸' to '8', '⁹' to '9', '⁺' to '+',
    )

    fun plainUpper(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) sb.append(superscripts[ch] ?: ch)
        return sb.toString().uppercase()
    }

    /** Returns a clean stream quality badge ("4K", "HEVC", "FHD", "HD", "SD" or ""). */
    fun qualityBadge(text: String): String {
        val s = plainUpper(text)
        return when {
            Regex("""\b(4K|UHD|2160P?)\b""").containsMatchIn(s) -> "4K"
            Regex("""\b(HEVC|H\.?265|X265)\b""").containsMatchIn(s) -> "HEVC"
            Regex("""\b(FHD|1080[PI]?)\b""").containsMatchIn(s) -> "FHD"
            Regex("""\b(HD|720P?)\b""").containsMatchIn(s) -> "HD"
            Regex("""\bSD\b""").containsMatchIn(s) -> "SD"
            else -> ""
        }
    }

    /** Strips IPTV provider prefixes, years and quality tags so titles compare reliably. */
    fun normalizeTitle(raw: String): String {
        var s = plainUpper(raw).lowercase()
        repeat(3) {
            val next = prefixRegex.replace(s, "")
            if (next == s) return@repeat
            s = next
        }
        s = bracketRegex.replace(s, " ")
        s = parenTagRegex.replace(s, " ")
        s = noiseWordsRegex.replace(s, " ")
        s = trailingYearRegex.replace(s.trim(), "")
        return nonAlnumRegex.replace(s, " ").trim()
    }

    /** Extracts a 4-digit release year from a year field or parenthesised/bracketed title year like "(2026)". */
    private fun extractYear(title: String, year: String?, wantTitle: String = ""): Int? {
        val fromField = year?.trim()?.let { yearRegex.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        if (fromField != null) return fromField
        val fromParens = bracketYearRegex.findAll(title).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
        if (fromParens != null) return fromParens
        // Only treat a bare trailing year as a release year if it isn't part of the movie's own title (e.g. Blade Runner 2049)
        val trailing = trailingYearRegex.find(title.trim())?.value?.trim()?.toIntOrNull()
        if (trailing != null && !wantTitle.contains(trailing.toString())) return trailing
        return null
    }

    /** True if the candidate looks like an interview, premiere, trailer or bonus extra rather than the film itself. */
    fun isPromoOrExtra(title: String, group: String = "", wantTitle: String = ""): Boolean {
        if (wantTitle.isNotBlank() && extraOrPromoRegex.containsMatchIn(wantTitle)) return false
        return extraOrPromoRegex.containsMatchIn(title) || (group.isNotBlank() && extraOrPromoRegex.containsMatchIn(group))
    }

    /** Normalizes a user-entered Vercel AI Remote URL. */
    fun normalizeServerUrl(raw: String): String {
        val t = raw.trim().trimEnd('/')
        if (t.isEmpty()) return ""
        return if (t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true)) {
            t
        } else {
            "https://$t"
        }
    }

    /** Scores how well a VOD movie or series matches an AI-recommended title. */
    fun scoreCandidate(
        title: String,
        group: String,
        year: String?,
        wantTitle: String,
        wantYear: String?,
        allowForeign: Boolean = false,
        preferQuality: String = "best",
        strictTitle: Boolean = false,
    ): Int {
        if (isPromoOrExtra(title, group, wantTitle)) return -1

        val normItem = normalizeTitle(title)
        val normWant = normalizeTitle(wantTitle)
        if (normItem.isEmpty() || normWant.isEmpty()) return -1

        var score = when {
            normItem == normWant -> 100
            strictTitle -> return -1
            normItem.startsWith("$normWant ") || normItem.endsWith(" $normWant") -> 75
            normItem.contains(normWant) -> 55
            else -> {
                val wantTokens = normWant.split(' ').filter { it.length > 1 }
                if (wantTokens.isEmpty()) return -1
                val itemTokens = normItem.split(' ').toSet()
                val hits = wantTokens.count { it in itemTokens }
                val ratio = hits.toFloat() / wantTokens.size
                if (ratio < 0.75f) return -1
                (ratio * 50f).toInt()
            }
        }

        val combined = "$title $group ${year.orEmpty()}"
        val wantY = wantYear?.trim()?.let { yearRegex.find(it)?.groupValues?.get(1)?.toIntOrNull() }
        val candY = extractYear(title, year, wantTitle)
        if (wantY != null && candY != null) {
            if (strictTitle && kotlin.math.abs(candY - wantY) > 1) return -1
            if (candY == wantY) score += 20
        } else if (!wantYear.isNullOrBlank() && (year == wantYear || combined.contains(wantYear))) {
            score += 20
        }

        val badge = qualityBadge(combined)
        score += when (badge) {
            "4K" -> if (preferQuality == "4k") 26 else 16
            "HEVC" -> if (preferQuality == "hevc") 24 else 14
            "FHD" -> 12
            "HD" -> 8
            "SD" -> -4
            else -> 0
        }

        if (englishRegex.containsMatchIn(combined)) score += 6
        if (camRegex.containsMatchIn(combined)) score -= 40
        if (!allowForeign && foreignRegex.containsMatchIn(combined) && !englishRegex.containsMatchIn(combined)) {
            score -= 45
        }
        return score
    }

    /** Returns all valid matching movies sorted best-first (score >= 40). */
    fun rankMovies(
        candidates: List<Vod>,
        wantTitle: String,
        wantYear: String? = null,
        allowForeign: Boolean = false,
        preferQuality: String = "best",
        strictTitle: Boolean = false,
    ): List<Vod> = candidates
        .mapNotNull { m ->
            val s = scoreCandidate(m.title, m.group, m.year, wantTitle, wantYear, allowForeign, preferQuality, strictTitle)
            if (s >= 40) m to s else null
        }
        .sortedByDescending { it.second }
        .map { it.first }

    fun pickBestMovie(
        candidates: List<Vod>,
        wantTitle: String,
        wantYear: String? = null,
        allowForeign: Boolean = false,
        preferQuality: String = "best",
        strictTitle: Boolean = false,
    ): Vod? = rankMovies(candidates, wantTitle, wantYear, allowForeign, preferQuality, strictTitle).firstOrNull()

    fun pickBestSeries(
        candidates: List<Series>,
        wantTitle: String,
        allowForeign: Boolean = false,
        preferQuality: String = "best",
    ): Series? {
        var best: Series? = null
        var bestScore = -1
        for (x in candidates) {
            val s = scoreCandidate(x.title, x.group, null, wantTitle, null, allowForeign, preferQuality)
            if (s > bestScore) {
                bestScore = s
                best = x
            }
        }
        return if (bestScore >= 40) best else null
    }

    private fun qualityRank(name: String, preferQuality: String): Int {
        val b = qualityBadge(name)
        val n = plainUpper(name)
        val backupPenalty = if (Regex("""\b(BACKUP|BKP|ALT)\b""").containsMatchIn(n)) -6 else 0
        val base = when (b) {
            "4K" -> if (preferQuality == "4k") 28 else 18
            "HEVC" -> if (preferQuality == "hevc") 26 else 16
            "FHD" -> 14
            "HD" -> 10
            "SD" -> 0
            else -> 4
        }
        return base + backupPenalty
    }

    /**
     * Scores live channels against AI keywords (checking channel name, group,
     * current programme title and next programme title), deduplicating by base
     * name so the user gets the cleanest quality version of each match.
     */
    fun matchLiveChannels(
        channels: List<Channel>,
        nowByChannel: Map<String, Programme?>,
        nextByChannel: Map<String, Programme?>,
        keywords: List<String>,
        favIds: Set<String>,
        preferQuality: String = "best",
        limit: Int = 10,
    ): List<Channel> {
        val cleanKeys = keywords.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (cleanKeys.isEmpty()) return emptyList()

        data class Scored(val c: Channel, val score: Int, val base: String)

        val hits = ArrayList<Scored>()
        for (c in channels) {
            val nameLow = plainUpper(c.name).lowercase()
            val groupLow = plainUpper(c.group).lowercase()
            val nowLow = nowByChannel[c.id]?.title?.lowercase().orEmpty()
            val nextLow = nextByChannel[c.id]?.title?.lowercase().orEmpty()

            var score = 0
            for (k in cleanKeys) {
                if (nowLow.contains(k)) score += 35
                if (nameLow.contains(k)) score += 28
                if (groupLow.contains(k)) score += 14
                if (nextLow.contains(k)) score += 10
            }
            if (score == 0) continue
            if (c.id in favIds) score += 12
            if (englishRegex.containsMatchIn("${c.name} ${c.group}")) score += 5
            score += qualityRank(c.name, preferQuality)
            hits.add(Scored(c, score, normalizeTitle(c.name).ifEmpty { nameLow }))
        }

        val sorted = hits.sortedByDescending { it.score }
        val out = ArrayList<Channel>(limit)
        val seenBases = HashSet<String>()
        for (h in sorted) {
            if (out.size >= limit) break
            if (seenBases.add(h.base)) out.add(h.c)
        }
        return out
    }

    /**
     * Selects a small, varied snapshot of currently airing channels (favourites
     * first, then channels with live EPG programmes across groups) to send to
     * Gemini for open-ended "What's good on live TV right now?" questions.
     */
    fun selectLiveSnapshot(
        channels: List<Channel>,
        nowByChannel: Map<String, Programme?>,
        favIds: Set<String>,
        maxItems: Int = 36,
    ): List<Channel> {
        val withNow = channels.filter { nowByChannel[it.id] != null }
        val pool = if (withNow.isNotEmpty()) withNow else channels
        val seenBases = HashSet<String>()
        val out = ArrayList<Channel>(maxItems)

        fun tryAdd(c: Channel): Boolean {
            if (out.size >= maxItems) return false
            val base = normalizeTitle(c.name).ifEmpty { c.id }
            if (!seenBases.add(base)) return false
            out.add(c)
            return true
        }

        // 1. Favourites with programmes first
        pool.filter { it.id in favIds }
            .sortedByDescending { qualityRank(it.name, "best") }
            .forEach { tryAdd(it) }

        // 2. Round-robin across channel groups so sports, movies, documentaries & entertainment are all represented
        val byGroup = pool.groupBy { it.group }.values
            .map { list -> list.sortedByDescending { qualityRank(it.name, "best") } }
        var idx = 0
        while (out.size < maxItems) {
            var addedAny = false
            for (gList in byGroup) {
                if (idx < gList.size) {
                    if (tryAdd(gList[idx])) addedAny = true
                    if (out.size >= maxItems) break
                }
            }
            if (!addedAny) break
            idx++
        }
        return out
    }

    /** Parses a plan JSON object returned by either our Vercel API or direct Gemini. */
    fun parsePlanJson(o: JSONObject): Plan {
        val wantsArr = o.optJSONArray("wants")
        val wants = LinkedHashSet<String>()
        if (wantsArr != null) {
            for (i in 0 until wantsArr.length()) {
                val w = wantsArr.optString(i).lowercase()
                if (w == "live" || w == "movies" || w == "series") wants.add(w)
            }
        }
        if (wants.isEmpty()) {
            wants.add("movies")
            wants.add("live")
        }

        val liveModeRaw = o.optString("liveMode").lowercase()
        val liveMode = when (liveModeRaw) {
            "search", "browse", "none" -> liveModeRaw
            else -> if ("live" in wants) "search" else "none"
        }

        val kwArr = o.optJSONArray("liveKeywords")
        val keywords = ArrayList<String>()
        if (kwArr != null) {
            for (i in 0 until minOf(kwArr.length(), 10)) {
                val k = kwArr.optString(i).trim()
                if (k.isNotEmpty()) keywords.add(k)
            }
        }

        val mArr = o.optJSONArray("moviePicks")
        val movies = ArrayList<MoviePick>()
        if (mArr != null) {
            for (i in 0 until minOf(mArr.length(), 18)) {
                val m = mArr.optJSONObject(i) ?: continue
                val title = m.optString("title").trim()
                if (title.isNotEmpty()) {
                    movies.add(MoviePick(title, m.optString("year").trim(), m.optString("reason").trim()))
                }
            }
        }

        val sArr = o.optJSONArray("seriesPicks")
        val series = ArrayList<SeriesPick>()
        if (sArr != null) {
            for (i in 0 until minOf(sArr.length(), 14)) {
                val s = sArr.optJSONObject(i) ?: continue
                val title = s.optString("title").trim()
                if (title.isNotEmpty()) {
                    series.add(SeriesPick(title, s.optString("reason").trim()))
                }
            }
        }

        val preferRaw = o.optString("preferQuality").lowercase()
        val prefer = if (preferRaw == "4k" || preferRaw == "hevc") preferRaw else "best"

        return Plan(
            summary = o.optString("summary").trim().ifEmpty { "Here is what I found for you." },
            wants = wants,
            liveMode = liveMode,
            liveKeywords = keywords,
            moviePicks = movies,
            seriesPicks = series,
            preferQuality = prefer,
            allowForeign = o.optBoolean("allowForeign", false),
        )
    }

    /** Parses a rankLive JSON object and keeps only valid channel IDs. */
    fun parseLiveRankJson(o: JSONObject, validIds: Set<String>): LiveRank {
        val arr = o.optJSONArray("picks")
        val seen = HashSet<String>()
        val picks = ArrayList<Pair<String, String>>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val id = p.optString("id").trim()
                if (id in validIds && seen.add(id)) {
                    picks.add(id to p.optString("reason").trim())
                }
            }
        }
        return LiveRank(
            summary = o.optString("summary").trim().ifEmpty { "Top picks on live TV right now." },
            picks = picks,
        )
    }

    /** Extracts the JSON object from a raw Gemini generateContent HTTP response body. */
    fun parseGeminiEnvelope(responseText: String): JSONObject {
        val root = JSONObject(responseText)
        val candidates = root.optJSONArray("candidates")
            ?: throw IllegalStateException("Gemini returned no candidates.")
        val first = candidates.optJSONObject(0)
            ?: throw IllegalStateException("Gemini returned an empty answer.")
        val parts = first.optJSONObject("content")?.optJSONArray("parts")
            ?: throw IllegalStateException("Gemini reply had no text.")
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            sb.append(parts.optJSONObject(i)?.optString("text").orEmpty())
        }
        val cleaned = sb.toString().trim()
            .replace(Regex("""^```(?:json)?\s*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*```$"""), "")
            .trim()
        if (cleaned.isEmpty()) throw IllegalStateException("Gemini returned blank text.")
        return JSONObject(cleaned)
    }

    /** Builds a direct Gemini REST request body for planning (used when user enters a direct Gemini key). */
    fun buildDirectGeminiPlanBody(query: String, nowIso: String): String {
        val system = """
            You are CinemaWall AI Concierge — a friendly British TV & film curator for a Fire TV IPTV launcher.
            Return ONLY valid JSON with keys:
            summary (1 punchy UK-English sentence),
            wants (array of "live", "movies", "series"),
            liveMode ("none", "search", or "browse" for open-ended live TV questions),
            liveKeywords (3-8 short lowercase terms for live TV/sports/channels),
            moviePicks (14-18 objects with title, year, reason <=14 words),
            seriesPicks (10-12 objects with title, reason <=14 words),
            preferQuality ("best", "4k", or "hevc"),
            allowForeign (boolean, false unless asked).
        """.trimIndent()

        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "Current time: $nowIso\nViewer request: \"${query.trim().take(350)}\"")),
                    )
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.6)
                    .put("responseMimeType", "application/json")
            )
            .toString()
    }

    /** Builds a direct Gemini REST request body for ranking currently airing live TV channels. */
    fun buildDirectGeminiRankLiveBody(query: String, channelsJson: JSONArray, nowIso: String): String {
        val system = """
            You are CinemaWall AI Concierge picking the best things currently airing on the viewer's live TV.
            Return ONLY valid JSON: {"summary":"1 short sentence","picks":[{"id":"...","reason":"<=14 words"}]}.
            Only pick IDs present in the provided list. Pick up to 8 standout, varied channels. Prefer UK/HD/FHD/4K/HEVC.
        """.trimIndent()

        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put(
                                "text",
                                "Current time: $nowIso\nViewer request: \"${query.trim().take(250)}\"\nChannels:\n$channelsJson"
                            )
                        ),
                    )
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.4)
                    .put("responseMimeType", "application/json")
            )
            .toString()
    }
}
