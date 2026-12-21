package com.cinemawall.launcher.data

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.cinemawall.launcher.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Lets a phone change the channel from anywhere, through the free ntfy.sh
 * message relay. The TV listens on a private, randomly named topic (that name
 * is the pairing code) and posts what it's playing to a second topic the
 * phone page reads. Only commands and channel names pass through the relay.
 */
class RemoteControl(
    private val context: Context,
    private val prefs: Prefs,
    private val iptv: IptvRepository,
    private val scope: CoroutineScope,
) {
    /** Commands for the live player while it's open: "next", "prev", "reload". */
    val playerCommands = MutableSharedFlow<String>(extraBufferCapacity = 16)

    /** Set by the live player while it's on screen. */
    @Volatile var playerActive = false

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    private var job: Job? = null
    @Volatile private var call: Call? = null

    private val streamHttp = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        // The relay holds the connection open and sends a keepalive about every
        // 45 s. If nothing at all arrives for 90 s the connection is dead (Wi-Fi
        // roam, router timeout) and listen() fails, so the loop reconnects.
        .readTimeout(90, TimeUnit.SECONDS)
        .build()
    private val postHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    // ---------- pairing code ----------

    val topic: String
        get() {
            if (prefs.remoteTopic.isBlank()) prefs.remoteTopic = newTopic()
            return prefs.remoteTopic
        }

    /** The code typed into the phone page, e.g. "K7QM-2XPA-9RTD-B4WN". */
    val code: String get() = topic.removePrefix(PREFIX).uppercase().chunked(4).joinToString("-")

    /** What the phone page calls this TV (Settings › Phone remote). */
    val tvName: String get() = prefs.tvName.ifBlank { "TV" }

    /** Scanning this adds the TV to the phone page, already named and connected. */
    val pageLink: String
        get() = "$PAGE#" + code.replace("-", "") + "&n=" + java.net.URLEncoder.encode(tvName, "UTF-8").replace("+", "%20")

    fun newCode() {
        prefs.remoteTopic = newTopic()
        restart()
    }

    private fun newTopic(): String {
        val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        return PREFIX + (1..16).map { alphabet[r.nextInt(alphabet.length)] }.joinToString("")
    }

    // ---------- listening ----------

    fun start() {
        if (!prefs.remoteEnabled) { stop(); return }
        if (prefs.remoteTopic.isBlank()) prefs.remoteTopic = newTopic() // make the pairing code up front
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                try { listen() } catch (_: Exception) {}
                _connected.value = false
                delay(10_000) // network down or relay busy: try again shortly
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        call?.cancel()
        call = null
        _connected.value = false
    }

    fun restart() {
        stop()
        start()
    }

    // ---------- what this TV has sent (shown in Settings › Phone remote) ----------
    private val sentLog = ArrayDeque<Pair<Long, Char>>() // time, 's'tatus / 'r'eply
    @Volatile private var reconnects = 0
    private val since = System.currentTimeMillis()

    private fun logSent(kind: Char) = synchronized(sentLog) {
        val now = System.currentTimeMillis()
        sentLog.addLast(now to kind)
        while (sentLog.isNotEmpty() && now - sentLog.first().first > 12 * 3600_000L) sentLog.removeFirst()
    }

    /** e.g. "In the last 12 hours this TV sent 12 messages (9 status updates, 3 replies) · reconnected 4 times". */
    fun sentSummary(): String = synchronized(sentLog) {
        val now = System.currentTimeMillis()
        val recent = sentLog.filter { now - it.first <= 12 * 3600_000L }
        val st = recent.count { it.second == 's' }
        val window = if (now - since < 12 * 3600_000L) {
            val mins = (now - since) / 60_000
            if (mins < 60) "Since this TV started Cinema Wall ($mins min ago)" else "Since this TV started Cinema Wall (${mins / 60} h ago)"
        } else "In the last 12 hours"
        "$window it has sent ${recent.size} relay messages (${st} status updates, ${recent.size - st} replies to your phone) " +
            "· relay connection re-made $reconnects times. Your home's free allowance is 250 per 12 hours."
    }

    private fun listen() {
        val c = streamHttp.newCall(Request.Builder().url("$RELAY/$topic/json").build())
        call = c
        c.execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("relay replied ${resp.code}")
            if (_connected.value.not()) reconnects++
            _connected.value = true
            publishStatusNow()
            val source = resp.body?.source() ?: return
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                val o = try { JSONObject(line) } catch (_: Exception) { continue }
                if (o.optString("event") != "message") continue
                val msg = o.optString("message").trim()
                if (msg.isNotEmpty()) scope.launch(Dispatchers.Main) { handle(msg) }
            }
        }
    }

    private fun handle(cmd: String) {
        if (cmd.startsWith("{")) {
            try { handleRequest(JSONObject(cmd)) } catch (_: Exception) {}
            return
        }
        val lower = cmd.lowercase()
        when {
            lower == "next" || lower == "prev" ->
                if (playerActive) playerCommands.tryEmit(lower) else step(if (lower == "next") 1 else -1)
            lower == "reload" ->
                if (playerActive) playerCommands.tryEmit("reload") else play(prefs.lastChannel)
            lower == "home" -> open(Intent().putExtra(MainActivity.EXTRA_GO_HOME, true))
            lower == "status" -> publishStatusNow(force = true)
            cmd.startsWith("id:") -> play(cmd.removePrefix("id:"))
            lower.startsWith("play:") -> find(cmd.substringAfter(':').trim())?.let { play(it.id) }
        }
    }

    private fun find(q: String): Channel? {
        if (q.isEmpty()) return null
        val list = iptv.state.value.channels
        q.toIntOrNull()?.let { n -> list.firstOrNull { it.number == n }?.let { return it } }
        val target = ChannelFilter.baseName(q)
        return list.firstOrNull { it.name.equals(q, ignoreCase = true) }
            ?: list.firstOrNull { ChannelFilter.baseName(it.name) == target }
            ?: list.firstOrNull { ChannelFilter.baseName(it.name).contains(target) }
            ?: list.firstOrNull { it.name.contains(q, ignoreCase = true) }
    }

    private fun step(d: Int) {
        val s = iptv.state.value
        val favs = prefs.favourites.mapNotNull { s.channel(it) }
        val list = if (favs.any { it.id == prefs.lastChannel }) favs else s.channels
        if (list.isEmpty()) return
        val i = list.indexOfFirst { it.id == prefs.lastChannel }.coerceAtLeast(0)
        play(list[(i + d + list.size) % list.size].id)
    }

    private fun play(channelId: String) {
        if (channelId.isBlank()) return
        open(Intent().putExtra(MainActivity.EXTRA_PLAY_CHANNEL, channelId))
    }

    // ---------- browsing from the phone (guide, films, series) ----------

    /**
     * A request from the phone page: {"rq": id, "cmd": …}. The answer goes to the
     * "-reply" topic as one small message (the relay allows 4 KB), so long lists
     * come a page at a time with a "next" position.
     */
    private fun handleRequest(o: JSONObject) {
        val rq = o.optString("rq")
        val s = iptv.state.value
        val from = o.optInt("from", 0).coerceAtLeast(0)
        val q = o.optString("q").trim()
        val cat = o.optString("cat").trim()
        when (o.optString("cmd")) {
            "groups" -> {
                val arr = JSONArray()
                var bytes = 300
                val list = listOf("Favourites", "All") + s.channelGroups
                for (g in list) {
                    val obj = JSONObject().put("id", g).put("label", DisplayNames.cleanGroup(g))
                    val sz = obj.toString().toByteArray().size + 1
                    if (bytes + sz > MAX_REPLY) break
                    bytes += sz
                    arr.put(obj)
                }
                reply(rq, "groups", arr)
            }
            "guide" -> {
                val favs = prefs.favourites.mapNotNull { s.channel(it) }
                val list = when (val g = o.optString("group").ifBlank { if (favs.isNotEmpty()) "Favourites" else "All" }) {
                    "Favourites" -> favs
                    "All" -> s.channels
                    else -> s.channels.filter { it.group == g }
                }
                val now = System.currentTimeMillis()
                val (items, next) = page(list, from) { c ->
                    val p = s.nowOn(c, now)
                    val n = s.nextAfter(c, now)
                    val obj = JSONObject()
                        .put("id", c.id)
                        .put("name", DisplayNames.cleanChannel(c.name))
                        .put("q", DisplayNames.qualityTag(c.name))
                        .put("now", p?.title.orEmpty())
                        .put("t", if (p != null) "${clock(p.start)}–${clock(p.stop)}" else "")
                        .put("pc", if (p != null) (p.progress(now) * 100).toInt() else -1)
                        .put("next", if (n != null) "${clock(n.start)} ${n.title}" else "")
                    if (!c.logo.isNullOrBlank() && c.logo.length < 180) obj.put("logo", c.logo)
                    obj
                }
                reply(rq, "guide", items, next)
            }
            "play" -> play(o.optString("id"))
            "moviecats" -> {
                val arr = JSONArray()
                var bytes = 300
                val cats = if (prefs.englishVodOnly) s.library.movieGroups.filter { DisplayNames.isEnglishGroup(it) } else s.library.movieGroups
                for (g in cats) {
                    val obj = JSONObject().put("id", g).put("label", DisplayNames.cleanGroup(g))
                    val sz = obj.toString().toByteArray().size + 1
                    if (bytes + sz > MAX_REPLY) break
                    bytes += sz
                    arr.put(obj)
                }
                reply(rq, "moviecats", arr)
            }
            "movies" -> {
                val englishOnly = prefs.englishVodOnly
                val allowed = if (cat.isEmpty() && englishOnly) s.library.movieGroups.filter { DisplayNames.isEnglishGroup(it) } else null
                val list = iptv.library.findMovies(cat, q, allowed)
                val (items, next) = page(list, from) { m ->
                    if (englishOnly && !DisplayNames.isEnglishMedia(m.title, m.group)) return@page null
                    val sub = listOfNotNull(m.year, DisplayNames.cleanGroup(m.group).ifBlank { null }).joinToString(" · ")
                    val obj = JSONObject()
                        .put("id", m.id)
                        .put("title", DisplayNames.cleanTitle(m.title))
                        .put("sub", sub)
                        .put("q", DisplayNames.qualityTag("${m.title} ${m.group}"))
                    if (!m.poster.isNullOrBlank() && m.poster.length < 180) obj.put("poster", m.poster)
                    obj
                }
                reply(rq, "movies", items, next)
            }
            "playmovie" -> iptv.library.movie(o.optString("id"))?.let { m ->
                playVod(m.id, m.title, m.year ?: "Film", m.url, m.poster, null)
            }
            "seriescats" -> {
                val arr = JSONArray()
                var bytes = 300
                val cats = if (prefs.englishVodOnly) s.library.seriesGroups.filter { DisplayNames.isEnglishGroup(it) } else s.library.seriesGroups
                for (g in cats) {
                    val obj = JSONObject().put("id", g).put("label", DisplayNames.cleanGroup(g))
                    val sz = obj.toString().toByteArray().size + 1
                    if (bytes + sz > MAX_REPLY) break
                    bytes += sz
                    arr.put(obj)
                }
                reply(rq, "seriescats", arr)
            }
            "series" -> {
                val englishOnly = prefs.englishVodOnly
                val allowed = if (cat.isEmpty() && englishOnly) s.library.seriesGroups.filter { DisplayNames.isEnglishGroup(it) } else null
                val list = iptv.library.findSeries(cat, q, allowed)
                val (items, next) = page(list, from) { x ->
                    if (englishOnly && !DisplayNames.isEnglishMedia(x.title, x.group)) return@page null
                    val obj = JSONObject()
                        .put("id", x.id)
                        .put("title", DisplayNames.cleanTitle(x.title))
                        .put("sub", DisplayNames.cleanGroup(x.group))
                        .put("q", DisplayNames.qualityTag("${x.title} ${x.group}"))
                    if (!x.poster.isNullOrBlank() && x.poster.length < 180) obj.put("poster", x.poster)
                    obj
                }
                reply(rq, "series", items, next)
            }
            "episodes", "playep" -> {
                val series = iptv.library.seriesById(o.optString("id")) ?: return
                scope.launch {
                    val eps = try { iptv.episodes(series) } catch (_: Exception) { emptyList() }
                    if (o.optString("cmd") == "playep") {
                        eps.getOrNull(o.optInt("i", -1))?.let { e ->
                            val key = episodeKey(series.id, e)
                            prefs.setLastEpisode(series.id, key)
                            playVod(key, series.title, "S${e.season} · E${e.episode}", e.url, e.still ?: series.poster, series.id)
                        }
                        return@launch
                    }
                    val seasons = eps.map { it.season }.distinct().sorted()
                    val season = o.optInt("season", -1).takeIf { it in seasons } ?: seasons.firstOrNull() ?: 1
                    val inSeason = eps.withIndex().filter { it.value.season == season }
                    val (items, next) = page(inSeason, from) { (i, e) ->
                        JSONObject().put("i", i).put("t", "E${e.episode} · ${DisplayNames.cleanTitle(e.title)}")
                    }
                    val extra = JSONObject().put("title", DisplayNames.cleanTitle(series.title)).put("season", season)
                        .put("seasons", JSONArray(seasons))
                    reply(rq, "episodes", items, next, extra)
                }
            }
            "aisearch" -> handleAiSearch(rq, o)
        }
    }

    /**
     * Single-hop AI search for the upgraded Vercel Phone Remote: checks a batch
     * of AI-recommended film/series titles and live TV keywords against the TV's
     * library & guide on an IO thread, fitting the answer inside ntfy.sh's 4 KB cap.
     */
    private fun handleAiSearch(rq: String, o: JSONObject) {
        scope.launch(Dispatchers.IO) {
            val s = iptv.state.value
            val now = System.currentTimeMillis()
            val favs = prefs.favourites.toSet()
            val allowForeign = o.optBoolean("foreign", false)
            val browseLive = o.optBoolean("browseLive", false)

            val moviesOut = JSONArray()
            val seriesOut = JSONArray()
            val liveOut = JSONArray()
            var budget = MAX_REPLY - 160

            fun tryAdd(arr: JSONArray, item: JSONObject): Boolean {
                val sz = item.toString().toByteArray().size + 1
                if (sz > budget) return false
                arr.put(item)
                budget -= sz
                return true
            }

            // 1. Live TV (either keyword matches or snapshot for AI browse ranking)
            val liveKeys = ArrayList<String>()
            o.optJSONArray("live")?.let { a ->
                for (i in 0 until a.length()) {
                    val k = a.optString(i).trim()
                    if (k.isNotEmpty()) liveKeys.add(k)
                }
            }
            if ((browseLive || liveKeys.isNotEmpty()) && s.channels.isNotEmpty()) {
                val nowById = HashMap<String, Programme?>(s.channels.size)
                val nextById = HashMap<String, Programme?>(s.channels.size)
                for (c in s.channels) {
                    nowById[c.id] = s.nowOn(c, now)
                    nextById[c.id] = s.nextAfter(c, now)
                }
                val picks = if (browseLive) {
                    AiLogic.selectLiveSnapshot(s.channels, nowById, favs, maxItems = 24)
                } else {
                    AiLogic.matchLiveChannels(s.channels, nowById, nextById, liveKeys, favs, limit = 8)
                }
                for (c in picks) {
                    val p = nowById[c.id]
                    val n = nextById[c.id]
                    val item = JSONObject()
                        .put("id", c.id)
                        .put("name", DisplayNames.cleanChannel(c.name))
                        .put("q", DisplayNames.qualityTag(c.name))
                        .put("group", DisplayNames.cleanGroup(c.group))
                        .put("now", p?.title.orEmpty())
                        .put("t", if (p != null) "${clock(p.start)}–${clock(p.stop)}" else "")
                        .put("pc", if (p != null) (p.progress(now) * 100).toInt() else -1)
                        .put("next", if (n != null) "${clock(n.start)} ${n.title}" else "")
                    if (!c.logo.isNullOrBlank() && c.logo.length < 180) item.put("logo", c.logo)
                    if (!tryAdd(liveOut, item)) {
                        item.remove("logo")
                        if (!tryAdd(liveOut, item)) break
                    }
                }
            }

            // 2. Films matched from SQLite
            val movieTitles = o.optJSONArray("movies")
            val movieYears = o.optJSONArray("years")
            if (movieTitles != null && movieTitles.length() > 0) {
                val seen = HashSet<String>()
                for (i in 0 until minOf(movieTitles.length(), 18)) {
                    val title = movieTitles.optString(i).trim()
                    if (title.isEmpty()) continue
                    val year = movieYears?.optString(i)?.trim().orEmpty()
                    val best = AiLogic.pickBestMovie(iptv.library.searchMovies(title, 20), title, year, allowForeign)
                    if (best != null && seen.add(best.id)) {
                        val sub = listOfNotNull(best.year, DisplayNames.cleanGroup(best.group).ifBlank { null }).joinToString(" · ")
                        val item = JSONObject()
                            .put("id", best.id)
                            .put("title", DisplayNames.cleanTitle(best.title))
                            .put("sub", sub)
                            .put("q", DisplayNames.qualityTag("${best.title} ${best.group}"))
                            .put("pi", i)
                        if (!best.poster.isNullOrBlank() && best.poster.length < 180) item.put("poster", best.poster)
                        if (!tryAdd(moviesOut, item)) {
                            item.remove("poster")
                            if (!tryAdd(moviesOut, item)) break
                        }
                    }
                }
            }

            // 3. Series matched from SQLite
            val seriesTitles = o.optJSONArray("series")
            if (seriesTitles != null && seriesTitles.length() > 0) {
                val seen = HashSet<String>()
                for (i in 0 until minOf(seriesTitles.length(), 14)) {
                    val title = seriesTitles.optString(i).trim()
                    if (title.isEmpty()) continue
                    val best = AiLogic.pickBestSeries(iptv.library.searchSeries(title, 15), title, allowForeign)
                    if (best != null && seen.add(best.id)) {
                        val item = JSONObject()
                            .put("id", best.id)
                            .put("title", DisplayNames.cleanTitle(best.title))
                            .put("sub", DisplayNames.cleanGroup(best.group))
                            .put("q", DisplayNames.qualityTag("${best.title} ${best.group}"))
                            .put("pi", i)
                        if (!best.poster.isNullOrBlank() && best.poster.length < 180) item.put("poster", best.poster)
                        if (!tryAdd(seriesOut, item)) {
                            item.remove("poster")
                            if (!tryAdd(seriesOut, item)) break
                        }
                    }
                }
            }

            val out = JSONObject()
                .put("rq", rq)
                .put("type", "aisearch")
                .put("live", liveOut)
                .put("movies", moviesOut)
                .put("series", seriesOut)
            post("$topic-reply", out.toString())
        }
    }

    /** Fits as many items as the relay's 4 KB message allows; returns them and where to continue. */
    /** [page] for a list read from the library a page at a time. */
    private fun <T> page(list: Paged<T>, from: Int, toJson: (T) -> JSONObject?): Pair<JSONArray, Int> {
        val arr = JSONArray()
        var bytes = 300
        var i = from
        var scanned = 0
        while (i < list.size && scanned < 250) {
            scanned++
            val raw = list[i] ?: break
            val item = toJson(raw)
            if (item == null) {
                i++
                continue
            }
            val size = item.toString().toByteArray().size + 1
            if (bytes + size > MAX_REPLY && arr.length() > 0) break
            arr.put(item)
            bytes += size
            i++
        }
        return arr to (if (i < list.size) i else -1)
    }

    private fun <T> page(list: List<T>, from: Int, toJson: (T) -> JSONObject): Pair<JSONArray, Int> {
        val arr = JSONArray()
        var bytes = 300
        var i = from
        while (i < list.size) {
            val item = toJson(list[i])
            val size = item.toString().toByteArray().size + 1
            if (bytes + size > MAX_REPLY && arr.length() > 0) break
            arr.put(item)
            bytes += size
            i++
        }
        return arr to (if (i < list.size) i else -1)
    }

    private fun strings(list: List<String>): JSONArray {
        val arr = JSONArray()
        var bytes = 300
        for (s in list) {
            bytes += s.toByteArray().size + 3
            if (bytes > MAX_REPLY) break
            arr.put(s)
        }
        return arr
    }

    private fun reply(rq: String, type: String, items: JSONArray, next: Int = -1, extra: JSONObject? = null) {
        val o = extra ?: JSONObject()
        o.put("rq", rq).put("type", type).put("items", items).put("next", next)
        post("$topic-reply", o.toString())
    }

    private fun clock(ms: Long): String =
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK).format(java.util.Date(ms))

    private fun playVod(key: String, title: String, subtitle: String, url: String, art: String?, seriesId: String?) {
        open(
            Intent()
                .putExtra(MainActivity.EXTRA_VOD_KEY, key)
                .putExtra(MainActivity.EXTRA_VOD_TITLE, title)
                .putExtra(MainActivity.EXTRA_VOD_SUBTITLE, subtitle)
                .putExtra(MainActivity.EXTRA_VOD_URL, url)
                .putExtra(MainActivity.EXTRA_VOD_ART, art)
                .putExtra(MainActivity.EXTRA_VOD_SERIES, seriesId)
        )
    }

    /**
     * ntfy.sh lets one home internet connection send only 250 messages per 12 hours
     * (both Firesticks and a phone on the Wi-Fi share that). Once it says "too many"
     * (429), messages go through Cinema Wall's own site instead for a while, which
     * sends them on from a different address.
     */
    @Volatile private var viaSiteUntil = 0L

    private fun post(topicName: String, body: String) {
        logSent(if (topicName.endsWith("-status")) 's' else 'r')
        scope.launch(Dispatchers.IO) {
            if (SystemClock.elapsedRealtime() >= viaSiteUntil) {
                val code = try {
                    val req = Request.Builder().url("$RELAY/$topicName")
                        .post(body.toRequestBody("text/plain".toMediaType())).build()
                    postHttp.newCall(req).execute().use { it.code }
                } catch (_: Exception) { -1 }
                if (code in 200..299) return@launch
                if (code == 429) viaSiteUntil = SystemClock.elapsedRealtime() + 30 * 60_000L
            }
            try {
                val req = Request.Builder().url("$SITE/api/relay?topic=$topicName")
                    .post(body.toRequestBody("text/plain; charset=utf-8".toMediaType())).build()
                postHttp.newCall(req).execute().close()
            } catch (_: Exception) {
            }
        }
    }

    /** Brings Cinema Wall to the front (it may be behind another app) with an instruction. */
    private fun open(extras: Intent) {
        val i = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            .putExtras(extras)
            .putExtra(MainActivity.EXTRA_TOKEN, MainActivity.INTERNAL_TOKEN)
        try { context.startActivity(i) } catch (_: Exception) {}
    }

    // ---------- status for the phone page ----------

    private var lastNow = ""
    private var lastState = ""
    private var lastProg = ""
    private var lastPost = 0L
    private var lastBody = ""

    /**
     * Called by the live player. Channel changes are sent straight away;
     * state-only changes (e.g. a shaky stream flipping between "Playing" and
     * "reconnecting" all night) at most every 5 minutes, to stay within the relay's limits.
     */
    fun publishStatus(now: String, programme: String, state: String) {
        val changedChannel = now != lastNow
        if (!changedChannel && state == lastState && programme == lastProg) return
        val t = SystemClock.elapsedRealtime()
        if (!changedChannel && t - lastPost < 5 * 60_000L) {
            lastState = state; lastProg = programme
            return
        }
        lastNow = now; lastState = state; lastProg = programme
        publishStatusNow()
    }

    /** [force]: the phone asked, so answer even if nothing changed. */
    fun publishStatusNow(force: Boolean = false) {
        if (!prefs.remoteEnabled) return
        val s = iptv.state.value
        val favs = JSONArray()
        prefs.favourites.mapNotNull { s.channel(it) }.take(40).forEach { c ->
            favs.put(JSONArray().put(c.id).put(DisplayNames.cleanChannel(c.name)))
        }
        val body = JSONObject()
            .put("now", if (playerActive) lastNow else "")
            .put("prog", if (playerActive) lastProg else "")
            .put("state", if (playerActive) lastState else "On the Cinema Wall home screen or another app")
            .put("favs", favs)
            .put("ai", true)
            .put("name", tvName)
        // Never repeat an unchanged status (it used to be re-sent every time the relay
        // connection was re-made, day and night) unless the phone asks for it.
        val same = body.toString()
        val now = SystemClock.elapsedRealtime()
        if (!force && same == lastBody) return
        lastBody = same
        lastPost = now
        post("$topic-status", body.put("at", System.currentTimeMillis()).toString())
    }

    companion object {
        const val RELAY = "https://ntfy.sh"
        /** The phone remote + AI Concierge site (Vercel). The TV's AI uses it too. */
        const val SITE = "https://cinemawall-vercel-remote.vercel.app"
        const val PAGE = "$SITE/"
        private const val PREFIX = "cinemawall-"
        private const val MAX_REPLY = 3800
    }
}
