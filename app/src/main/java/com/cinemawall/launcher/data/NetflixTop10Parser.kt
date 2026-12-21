package com.cinemawall.launcher.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure-Kotlin parser and helpers for Netflix UK Top 10 (Movies & Series),
 * plus kids/sports filtering for the Home discovery rows.
 * Unit-tested in audit/parser-tests.
 */
object NetflixTop10Parser {

    const val MOVIES_URL = "https://www.netflix.com/tudum/top10/united-kingdom"
    const val TV_URL = "https://www.netflix.com/tudum/top10/united-kingdom/tv"

    data class Entry(
        val rank: Int,
        val title: String,
        val searchTitle: String,
        val synopsis: String = "",
        val year: String = "",
        val releaseDate: String = "",
        val rating: String = "",
        val poster: String = "",
        val backdrop: String = "",
        val logo: String = "",
        val tmdbId: Int = 0,
    )

    data class CastMember(
        val name: String,
        val character: String = "",
        val photo: String = "",
    )

    data class TmdbDetail(
        val tmdbId: Int = 0,
        val title: String = "",
        val synopsis: String = "",
        val director: String = "",
        val genres: String = "",
        val releaseDate: String = "",
        val rating: String = "",
        val runtime: String = "",
        val countries: String = "",
        val backdrop: String = "",
        val poster: String = "",
        val logo: String = "",
        val trailerKey: String = "",
        val cast: List<CastMember> = emptyList(),
    )

    data class Chart(
        val source: String = "tmdb",
        val movies: List<Entry> = emptyList(),
        val series: List<Entry> = emptyList(),
        val fetchedAt: Long = 0L,
    )

    private val seasonSuffix = Regex("""(?::\s*(?:Season|Series|Part|Volume|Book|Chapter)\s+\d+.*|:\s*Limited Series)$""", RegexOption.IGNORE_CASE)

    /** Obvious toddler / kids / sports replay titles & categories to keep off the adult Home discovery screen. */
    private val kidsOrSportsGroup = Regex(
        """\b(KIDS|KID|CHILDREN|CHILD|CARTOON|CARTOONS|TODDLER|PRESCHOOL|BABY|NURSERY|DISNEY\s*JUNIOR|NICK\s*JR|CBEEBIES|SPORT|SPORTS|UFC|WWE|BOXING|MMA|PPV|FOOTBALL|SOCCER|RUGBY|CRICKET|GOLF|TENNIS|MOTOGP|F1|FORMULA|RACING|REPLAY|HIGHLIGHTS|FITNESS|WORKOUT)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val kidsTitle = Regex(
        """\b(COCOMELON|PEPPA\s*PIG|PAW\s*PATROL|BLIPPI|DANNY\s*GO|MS\.?\s*RACHEL|BABY\s*SHARK|BLUEY|TELETUBBIES|PJ\s*MASKS|GABBY'?S\s*DOLLHOUSE|NUMBERBLOCKS|ALPHABLOCKS|THOMAS\s*(&|AND)\s*FRIENDS|HEY\s*DUGGEE|BING|OCTONAUTS|FIREMAN\s*SAM|BOB\s*THE\s*BUILDER|LITTLE\s*ANGEL|SUPER\s*SIMPLE\s*SONGS|HOT\s*WHEELS\s*LET'?S\s*RACE|BARBIE\s*MYSTERIES|UFC\s*\d+|WWE\s*(RAW|SMACKDOWN|NXT|WRESTLEMANIA|SUMMERSLAM|ROYAL\s*RUMBLE)|F1\s*GRAND\s*PRIX|PREMIER\s*LEAGUE\s*HIGHLIGHTS)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val promoTitle = Regex(
        """\b(WORLD\s+PREMIERE|RED\s+CARPET|PREMIERE|BEHIND\s+THE\s+SCENES|MAKING\s+OF|FEATURETTE|INTERVIEW|INTERVIEWS|FIRST\s+LOOK|SNEAK\s+PEEK|SPECIAL\s+LOOK|OFFICIAL\s+TRAILER|TRAILER|PROMO|RECAP|LIVESTREAM|LIVE\s+STREAM|Q\s*&\s*A|AFTER\s*SHOW|AFTERSHOW|CAST\s+SPECIAL|TV\s+SPECIAL)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** True if a title/group is suitable for the adult Home screen (not toddler/kids, sports replays, or premieres/promos). */
    fun isHomeFriendly(title: String, group: String = ""): Boolean {
        if (kidsTitle.containsMatchIn(title)) return false
        if (promoTitle.containsMatchIn(title)) return false
        if (group.isNotBlank() && kidsOrSportsGroup.containsMatchIn(group)) return false
        return true
    }

    /**
     * Parses an IPTV duration string (e.g. "00:10:23", "02:15:00", "1h 45m", "12m")
     * into whole minutes. Returns null if blank, unparseable, or a 0-minute placeholder
     * like "00:00:00".
     */
    fun parseDurationMinutes(raw: String?): Int? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val hms = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""").matchEntire(s)
        if (hms != null) {
            val a = hms.groupValues[1].toIntOrNull() ?: return null
            val b = hms.groupValues[2].toIntOrNull() ?: return null
            val mins = if (hms.groupValues[3].isNotEmpty()) a * 60 + b else a
            return mins.takeIf { it > 0 }
        }
        val hm = Regex("""(?:(\d+)\s*h)?\s*(?:(\d+)\s*(?:m|min|mins|minutes?))?""", RegexOption.IGNORE_CASE).matchEntire(s)
        if (hm != null && (hm.groupValues[1].isNotEmpty() || hm.groupValues[2].isNotEmpty())) {
            val h = hm.groupValues[1].toIntOrNull() ?: 0
            val m = hm.groupValues[2].toIntOrNull() ?: 0
            val total = h * 60 + m
            return total.takeIf { it > 0 }
        }
        return null
    }

    fun cleanSearchTitle(raw: String, parentShow: String? = null): String {
        val base = parentShow?.trim().takeIf { !it.isNullOrBlank() } ?: raw.trim()
        return seasonSuffix.replace(base, "").trim().ifEmpty { raw.trim() }
    }

    private fun decodeEscaped(str: String): String {
        var s = str
        s = Regex("""\\u([0-9a-fA-F]{4})""").replace(s) { m ->
            m.groupValues[1].toInt(16).toChar().toString()
        }
        return s.replace("\\'", "'")
            .replace("\\\"", "\"")
            .replace("\\/", "/")
            .replace("\\\\", "\\")
            .replace("&#x27;", "'")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .trim()
    }

    /** Parses the JSON returned by our Vercel `/api/top10` endpoint (or cached disk file). */
    fun parseChartJson(json: String): Chart = try {
        val o = JSONObject(json)
        fun readList(arr: JSONArray?): List<Entry> {
            if (arr == null) return emptyList()
            val out = ArrayList<Entry>(arr.length())
            for (i in 0 until arr.length()) {
                val it = arr.optJSONObject(i) ?: continue
                val title = it.optString("title").trim()
                if (title.isEmpty()) continue
                out.add(
                    Entry(
                        rank = it.optInt("rank", out.size + 1),
                        title = title,
                        searchTitle = it.optString("searchTitle").trim().ifEmpty { cleanSearchTitle(title) },
                        synopsis = it.optString("synopsis").trim(),
                        year = it.optString("year").trim(),
                        releaseDate = it.optString("releaseDate").trim(),
                        rating = it.optString("rating").trim(),
                        poster = it.optString("poster").trim(),
                        backdrop = it.optString("backdrop").trim(),
                        logo = it.optString("logo").trim(),
                        tmdbId = it.optInt("tmdbId", 0),
                    )
                )
            }
            return out
        }
        Chart(
            source = o.optString("source").trim().ifEmpty { "netflix" },
            movies = readList(o.optJSONArray("movies")),
            series = readList(o.optJSONArray("series")),
            fetchedAt = o.optLong("fetchedAt", System.currentTimeMillis()),
        )
    } catch (_: Exception) {
        Chart()
    }

    fun toChartJson(chart: Chart): String {
        fun encode(list: List<Entry>): JSONArray {
            val arr = JSONArray()
            for (e in list) {
                arr.put(
                    JSONObject()
                        .put("rank", e.rank)
                        .put("title", e.title)
                        .put("searchTitle", e.searchTitle)
                        .put("synopsis", e.synopsis)
                        .put("year", e.year)
                        .put("releaseDate", e.releaseDate)
                        .put("rating", e.rating)
                        .put("poster", e.poster)
                        .put("backdrop", e.backdrop)
                        .put("logo", e.logo)
                        .put("tmdbId", e.tmdbId)
                )
            }
            return arr
        }
        return JSONObject()
            .put("source", chart.source)
            .put("movies", encode(chart.movies))
            .put("series", encode(chart.series))
            .put("fetchedAt", chart.fetchedAt)
            .toString()
    }

    /** Parses the rich JSON returned by `/api/tmdb-detail`. */
    fun parseDetailJson(json: String): TmdbDetail? = try {
        val o = JSONObject(json)
        if (!o.optBoolean("ok", true)) null
        else {
            val castArr = o.optJSONArray("cast")
            val cast = ArrayList<CastMember>()
            if (castArr != null) {
                for (i in 0 until castArr.length()) {
                    val c = castArr.optJSONObject(i) ?: continue
                    val name = c.optString("name").trim()
                    if (name.isEmpty()) continue
                    cast.add(
                        CastMember(
                            name = name,
                            character = c.optString("character").trim(),
                            photo = c.optString("photo").trim(),
                        )
                    )
                }
            }
            TmdbDetail(
                tmdbId = o.optInt("tmdbId", 0),
                title = o.optString("title").trim(),
                synopsis = o.optString("synopsis").trim(),
                director = o.optString("director").trim(),
                genres = o.optString("genres").trim(),
                releaseDate = o.optString("releaseDate").trim(),
                rating = o.optString("rating").trim(),
                runtime = o.optString("runtime").trim(),
                countries = o.optString("countries").trim(),
                backdrop = o.optString("backdrop").trim(),
                poster = o.optString("poster").trim(),
                logo = o.optString("logo").trim(),
                trailerKey = o.optString("trailerKey").trim(),
                cast = cast,
            )
        }
    } catch (_: Exception) {
        null
    }

    /** Direct HTML fallback parser for Netflix Tudum UK pages (works even without a Vercel server). */
    fun parseTudumHtml(html: String): List<Entry> {
        val logosByAlt = HashMap<String, String>()
        val logoRe = Regex("""data-uia="top10-card-logo"[^>]*>\s*<img[^>]*src="([^"]+)"[^>]*alt="([^"]+)"""", RegexOption.IGNORE_CASE)
        for (m in logoRe.findAll(html)) {
            val url = decodeEscaped(m.groupValues[1])
            val alt = decodeEscaped(m.groupValues[2]).lowercase()
            if (url.startsWith("http") && alt.isNotEmpty()) logosByAlt[alt] = url
        }

        val items = ArrayList<Entry>(10)
        val seen = HashSet<String>()
        val blockRe = Regex(
            """"top10Video"\s*:\s*\{"__typename"\s*:\s*"Top10PulseVideo"\s*,\s*"title"\s*:\s*"((?:[^"\\]|\\.)*)"[^}]*?"shortSynopsis"\s*:\s*(?:"((?:[^"\\]|\\.)*)"|null)[^}]*?"releaseYear"\s*:\s*(\d{4}|null)[^}]*?"parentShow"\s*:\s*(?:\{"__typename"\s*:\s*"Top10PulseVideo"\s*,\s*"title"\s*:\s*"((?:[^"\\]|\\.)*)"\}|null)[^}]*?"maturityRating"\s*:\s*(?:"((?:[^"\\]|\\.)*)"|null)"""
        )
        val urlRe = Regex(""""url"\s*:\s*"(https?:[^"\\]+)"""")

        for (m in blockRe.findAll(html)) {
            if (items.size >= 10) break
            val rawTitle = decodeEscaped(m.groupValues[1])
            if (rawTitle.isEmpty()) continue
            val key = rawTitle.lowercase()
            if (!seen.add(key)) continue

            val synopsis = decodeEscaped(m.groupValues[2])
            val year = m.groupValues[3].takeIf { it != "null" }.orEmpty()
            val parentShow = decodeEscaped(m.groupValues[4])
            val rating = decodeEscaped(m.groupValues[5])

            val before = html.substring((m.range.first - 950).coerceAtLeast(0), m.range.first)
            val backdrop = urlRe.findAll(before).lastOrNull()?.groupValues?.get(1)?.let(::decodeEscaped).orEmpty()
            val searchTitle = cleanSearchTitle(rawTitle, parentShow)
            val logo = logosByAlt[key] ?: logosByAlt[searchTitle.lowercase()].orEmpty()

            items.add(
                Entry(
                    rank = items.size + 1,
                    title = rawTitle,
                    searchTitle = searchTitle,
                    synopsis = synopsis,
                    year = year,
                    rating = rating,
                    backdrop = backdrop,
                    logo = logo,
                )
            )
        }
        return items
    }
}
