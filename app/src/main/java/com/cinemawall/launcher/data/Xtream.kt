package com.cinemawall.launcher.data

import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Talks to an Xtream Codes provider (server address + username + password).
 * Big lists are read as a stream so tens of thousands of films don't run the
 * Firestick out of memory.
 */
class Xtream(server: String, private val user: String, private val pass: String, private val hls: Boolean) {

    val base: String = normalise(server)

    private val auth get() = "username=${Uri.encode(user)}&password=${Uri.encode(pass)}"
    private val pathAuth get() = "${Uri.encode(user)}/${Uri.encode(pass)}"

    fun api(action: String? = null, extra: String = ""): String =
        "$base/player_api.php?$auth" + (if (action != null) "&action=$action" else "") + extra

    val epgUrl: String get() = "$base/xmltv.php?$auth"

    /** Makes the short channel and film references ([StreamUrls]) play with this login. */
    fun useForPlayback() = StreamUrls.setXtream(base, pathAuth, hls)

    fun liveUrl(id: String) = "$base/live/$pathAuth/$id.${if (hls) "m3u8" else "ts"}"
    fun movieUrl(id: String, ext: String?) = "$base/movie/$pathAuth/$id.${ext?.ifBlank { null } ?: "mp4"}"
    fun episodeUrl(id: String, ext: String?) = "$base/series/$pathAuth/$id.${ext?.ifBlank { null } ?: "mp4"}"

    /**
     * A film or episode link saved earlier (e.g. in Continue watching), rebuilt
     * with the current server and login, so it still plays after the password
     * or server address changes. Returns null if it isn't an Xtream VOD link.
     */
    fun refreshVodUrl(saved: String): String? {
        val m = vodPath.find(saved) ?: return null
        val kind = m.groupValues[1]
        val file = m.groupValues[2]
        return "$base/$kind/$pathAuth/$file"
    }

    // ---------- account ----------

    data class Account(val ok: Boolean, val message: String)

    fun parseAccount(json: String): Account {
        return try {
            val info = JSONObject(json).optJSONObject("user_info") ?: return Account(false, "The server didn't send account details")
            if (info.optString("auth") != "1" && info.optInt("auth", 0) != 1) {
                return Account(false, "Username or password not accepted")
            }
            val status = info.optString("status").ifBlank { "Active" }
            if (!status.equals("Active", ignoreCase = true)) return Account(false, "Account status: $status")
            val exp = info.optString("exp_date").toLongOrNull()
            val until = if (exp != null && exp > 0) {
                " until " + SimpleDateFormat("d MMM yyyy", Locale.UK).format(Date(exp * 1000))
            } else ""
            val conns = info.optString("max_connections").ifBlank { null }?.let { " · $it connection(s)" } ?: ""
            Account(true, "Account active$until$conns")
        } catch (_: Exception) {
            Account(false, "That doesn't look like an Xtream Codes server")
        }
    }

    // ---------- lists ----------

    fun parseCategories(input: InputStream): Map<String, String> {
        val out = HashMap<String, String>()
        forEachObject(input) { o ->
            val id = o["category_id"] ?: return@forEachObject
            out[id] = o["category_name"].orEmpty()
        }
        return out
    }

    fun parseLive(input: InputStream, cats: Map<String, String>): List<Channel> {
        val out = ArrayList<Channel>()
        val seen = HashSet<String>()
        forEachObject(input) { o ->
            val id = o["stream_id"] ?: return@forEachObject
            // Some panels list the same stream twice; one copy is enough (and
            // duplicate ids would break the on-screen lists).
            if (!seen.add(id)) return@forEachObject
            val name = o["name"]?.trim().orEmpty().ifBlank { "Channel $id" }
            out.add(
                Channel(
                    id = "x:$id",
                    name = name,
                    number = o["num"]?.toDoubleOrNull()?.toInt() ?: (out.size + 1),
                    logo = o["stream_icon"]?.ifBlank { null },
                    group = o["category_id"]?.let { cats[it] }.orEmpty(),
                    stream = StreamUrls.live(id),
                    tvgId = o["epg_channel_id"]?.ifBlank { null },
                    tvgName = name,
                )
            )
        }
        return out
    }

    fun parseVod(input: InputStream, cats: Map<String, String>): List<Vod> {
        val out = ArrayList<Vod>()
        val seen = HashSet<String>()
        forEachVod(input, cats) { if (seen.add(it.id)) out.add(it) }
        return out
    }

    /**
     * Hands over the films one at a time, so the app can write them straight
     * to its library database without holding the whole list. Duplicates are
     * passed on too (the database ignores them).
     */
    fun forEachVod(input: InputStream, cats: Map<String, String>, block: (Vod) -> Unit) {
        val yearInName = Regex("""\((\d{4})\)""")
        var n = 0
        forEachObject(input) { o ->
            val id = o["stream_id"] ?: return@forEachObject
            val name = o["name"]?.trim().orEmpty().ifBlank { "Film $id" }
            val year = o["year"]?.ifBlank { null } ?: yearInName.find(name)?.groupValues?.get(1)
            block(
                Vod(
                    id = "xm:$id",
                    title = name,
                    poster = o["stream_icon"]?.ifBlank { null },
                    group = o["category_id"]?.let { cats[it] }.orEmpty(),
                    stream = StreamUrls.movie(id, o["container_extension"]),
                    year = year,
                    added = o["added"]?.toLongOrNull()?.let { (it / 60).toInt() } ?: n,
                )
            )
            n++
        }
    }

    fun parseSeries(input: InputStream, cats: Map<String, String>): List<Series> {
        val out = ArrayList<Series>()
        val seen = HashSet<String>()
        forEachSeries(input, cats) { if (seen.add(it.id)) out.add(it) }
        return out
    }

    /** Like [forEachVod], for series (episodes are fetched when a series is opened). */
    fun forEachSeries(input: InputStream, cats: Map<String, String>, block: (Series) -> Unit) {
        var n = 0
        forEachObject(input) { o ->
            val id = o["series_id"] ?: return@forEachObject
            block(
                Series(
                    id = "xs:$id",
                    title = o["name"]?.trim().orEmpty().ifBlank { "Series $id" },
                    poster = o["cover"]?.ifBlank { null },
                    group = o["category_id"]?.let { cats[it] }.orEmpty(),
                    episodes = emptyList(),
                    added = o["last_modified"]?.toLongOrNull()?.let { (it / 60).toInt() } ?: n,
                )
            )
            n++
        }
    }

    /** Episodes for one series (from `get_series_info`). */
    fun parseEpisodes(json: String): List<Episode> {
        val out = ArrayList<Episode>()
        val root = JSONObject(json)
        val eps = root.opt("episodes")
        fun addArray(arr: JSONArray, seasonKey: Int?) {
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                val id = e.optString("id")
                if (id.isBlank()) continue
                val season = e.optString("season").toIntOrNull() ?: seasonKey ?: 1
                val num = e.optString("episode_num").toIntOrNull() ?: (i + 1)
                val still = e.optJSONObject("info")?.optString("movie_image")?.ifBlank { null }
                out.add(
                    Episode(
                        title = e.optString("title").ifBlank { "Episode $num" },
                        season = season,
                        episode = num,
                        url = episodeUrl(id, e.optString("container_extension")),
                        still = still,
                    )
                )
            }
        }
        when (eps) {
            is JSONObject -> eps.keys().forEach { k -> eps.optJSONArray(k)?.let { addArray(it, k.toIntOrNull()) } }
            is JSONArray -> for (i in 0 until eps.length()) eps.optJSONArray(i)?.let { addArray(it, i + 1) }
        }
        return out.sortedWith(compareBy({ it.season }, { it.episode }))
    }

    /** Rich backdrop, synopsis, rating and release date from `get_vod_info` or `get_series_info`. */
    fun parseMediaMeta(json: String): MediaMeta {
        return try {
            val root = JSONObject(json)
            val info = root.optJSONObject("info") ?: return MediaMeta()
            val backdrop = firstBackdrop(info.opt("backdrop_path"))
                ?: info.optString("cover_big").ifBlank { null }
                ?: info.optString("movie_image").ifBlank { null }
            val plot = info.optString("plot").ifBlank { null }
                ?: info.optString("description").ifBlank { null }
            val ratingRaw = info.optString("rating").ifBlank { null }
                ?: info.optString("rating_5based").ifBlank { null }
            val rating = ratingRaw?.toDoubleOrNull()?.takeIf { it > 0.0 }?.let {
                if (it <= 5.0 && info.optString("rating").isBlank()) String.format(Locale.US, "%.1f", it * 2.0)
                else String.format(Locale.US, "%.1f", it)
            }
            val release = info.optString("releasedate").ifBlank { null }
                ?: info.optString("releaseDate").ifBlank { null }
                ?: info.optString("release_date").ifBlank { null }
            val genre = info.optString("genre").ifBlank { null }
            val cast = info.optString("cast").ifBlank { null }
            val durationSecs = info.optInt("duration_secs", 0)
            val duration = info.optString("duration").ifBlank { null }
                ?: durationSecs.takeIf { it > 0 }?.let { sec ->
                    String.format(Locale.US, "%02d:%02d:%02d", sec / 3600, (sec % 3600) / 60, sec % 60)
                }
                ?: info.optString("episode_run_time").ifBlank { null }?.let { if (it.all(Char::isDigit)) "${it}m" else it }
            MediaMeta(
                backdrop = backdrop,
                plot = plot,
                rating = rating,
                releaseDate = formatReleaseDate(release),
                genre = genre,
                cast = cast,
                duration = duration,
            )
        } catch (_: Exception) {
            MediaMeta()
        }
    }

    private fun firstBackdrop(v: Any?): String? = when (v) {
        is JSONArray -> (0 until v.length()).asSequence().map { v.optString(it).trim() }.firstOrNull { it.startsWith("http") }
        is String -> v.trim().takeIf { it.startsWith("http") }
        else -> null
    }

    private fun formatReleaseDate(raw: String?): String? {
        val s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null
        val m = Regex("""^(\d{4})-(\d{2})(?:-\d{2})?$""").find(s) ?: return s
        val months = arrayOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December",
        )
        val monthIdx = (m.groupValues[2].toIntOrNull() ?: 0) - 1
        return if (monthIdx in months.indices) "${months[monthIdx]} ${m.groupValues[1]}" else m.groupValues[1]
    }

    companion object {
        private val vodPath = Regex("""/(movie|series)/[^/]+/[^/]+/([^/?#]+)$""")

        fun normalise(server: String): String {
            var s = server.trim()
            if (s.isEmpty()) return s
            if (!s.contains("://")) s = "http://$s"
            s = s.substringBefore("/player_api.php").substringBefore("/get.php").substringBefore("/xmltv.php")
            return s.trimEnd('/')
        }

        /**
         * Reads a JSON array of objects one at a time, handing each over as
         * simple key → text values (nested values are skipped). Anything that
         * isn't an array, such as an error object, gives no items.
         */
        fun forEachObject(input: InputStream, block: (Map<String, String?>) -> Unit) {
            val r = JsonReader(InputStreamReader(input, Charsets.UTF_8))
            r.isLenient = true
            if (r.peek() != JsonToken.BEGIN_ARRAY) return
            r.beginArray()
            while (r.hasNext()) {
                if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
                val m = HashMap<String, String?>()
                r.beginObject()
                while (r.hasNext()) {
                    val key = r.nextName()
                    m[key] = when (r.peek()) {
                        JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
                        JsonToken.BOOLEAN -> r.nextBoolean().toString()
                        JsonToken.NULL -> { r.nextNull(); null }
                        else -> { r.skipValue(); null }
                    }
                }
                r.endObject()
                block(m)
            }
            r.endArray()
        }
    }
}
