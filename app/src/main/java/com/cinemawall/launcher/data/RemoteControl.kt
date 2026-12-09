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
        .readTimeout(0, TimeUnit.SECONDS) // the relay holds the connection open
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

    val pageLink: String get() = "$PAGE#${code}"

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

    private fun listen() {
        val c = streamHttp.newCall(Request.Builder().url("$RELAY/$topic/json").build())
        call = c
        c.execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("relay replied ${resp.code}")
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
        val lower = cmd.lowercase()
        when {
            lower == "next" || lower == "prev" ->
                if (playerActive) playerCommands.tryEmit(lower) else step(if (lower == "next") 1 else -1)
            lower == "reload" ->
                if (playerActive) playerCommands.tryEmit("reload") else play(prefs.lastChannel)
            lower == "home" -> open(Intent().putExtra(MainActivity.EXTRA_GO_HOME, true))
            lower == "status" -> publishStatusNow()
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

    /** Brings Cinema Wall to the front (it may be behind another app) with an instruction. */
    private fun open(extras: Intent) {
        val i = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            .putExtras(extras)
        try { context.startActivity(i) } catch (_: Exception) {}
    }

    // ---------- status for the phone page ----------

    private var lastNow = ""
    private var lastState = ""
    private var lastProg = ""
    private var lastPost = 0L

    /**
     * Called by the live player. Channel changes are sent straight away;
     * state-only changes at most every 20 seconds, to stay within the relay's limits.
     */
    fun publishStatus(now: String, programme: String, state: String) {
        val changedChannel = now != lastNow
        if (!changedChannel && state == lastState && programme == lastProg) return
        val t = SystemClock.elapsedRealtime()
        if (!changedChannel && t - lastPost < 20_000) {
            lastState = state; lastProg = programme
            return
        }
        lastNow = now; lastState = state; lastProg = programme
        publishStatusNow()
    }

    fun publishStatusNow() {
        if (!prefs.remoteEnabled) return
        lastPost = SystemClock.elapsedRealtime()
        val s = iptv.state.value
        val favs = JSONArray()
        prefs.favourites.mapNotNull { s.channel(it) }.take(40).forEach { c ->
            favs.put(JSONArray().put(c.id).put("${c.number} · ${c.name}"))
        }
        val body = JSONObject()
            .put("now", if (playerActive) lastNow else "")
            .put("prog", if (playerActive) lastProg else "")
            .put("state", if (playerActive) lastState else "On the Cinema Wall home screen or another app")
            .put("favs", favs)
            .put("at", System.currentTimeMillis())
            .toString()
        scope.launch(Dispatchers.IO) {
            try {
                val req = Request.Builder().url("$RELAY/$topic-status")
                    .post(body.toRequestBody("text/plain".toMediaType())).build()
                postHttp.newCall(req).execute().close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        const val RELAY = "https://ntfy.sh"
        const val PAGE = "https://jblo-rs.github.io/CinemaWall/"
        private const val PREFIX = "cinemawall-"
    }
}
