package com.cinemawall.launcher.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * All saved settings. Every value is backed by Compose state, so screens
 * update straight away when something changes (for example from the phone
 * setup page).
 */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.getSharedPreferences("cinemawall", Context.MODE_PRIVATE)

    /** "m3u" for a playlist link, "xtream" for a server + username + password. */
    var sourceType by stringPref("source_type", "m3u")
    var m3uUrl by stringPref("m3u_url", "")
    var xtServer by stringPref("xt_server", "")
    var xtUser by stringPref("xt_user", "")
    var xtPass by stringPref("xt_pass", "")
    var xtHls by boolPref("xt_hls", false)
    var epgUrl by stringPref("epg_url", "")
    var theme by stringPref("theme", "Cinema")
    var lastChannel by stringPref("last_channel", "")
    var showLiveOnHome by boolPref("show_live_home", true)
    var englishVodOnly by boolPref("english_vod_only", true)
    var startOnLastChannel by boolPref("start_last_channel", false)
    var hideNoGuide by boolPref("hide_no_guide", false)
    var homeOverride by boolPref("home_override", true)
    /** Phone remote through the ntfy.sh relay (off until switched on). */
    var remoteEnabled by boolPref("remote_enabled", false)
    var remoteTopic by stringPref("remote_topic", "")
    /** What this TV is called on the phone page, e.g. "Living room" (several TVs, one phone). */
    var tvName by stringPref("tv_name", "")
    /** Optional Vercel AI Remote server URL (keeps the Gemini API key off the TV). */
    var aiServerUrl by stringPref("ai_server_url", "")
    /** Optional direct Google Gemini API key if not using the Vercel server. */
    var aiApiKey by stringPref("ai_api_key", "")
    var lastRefresh by longPref("last_refresh", 0L)

    /** Only show live channels whose group or name contains one of these words (e.g. "UK"). */
    var liveKeywords by stringPref("live_keywords", "")
    /** "all", "best" or "hevc" – see ChannelFilter. */
    var dupMode by stringPref("dup_mode", "all")
    /** Small muted live picture on Home. */
    var homePreview by boolPref("home_preview", true)
    /** Sound on the small previews (Home and TV guide). */
    var previewSound by boolPref("preview_sound", true)
    /** What the Home "On now" row shows: "" automatic, "*fav" favourites, otherwise a channel group. */
    var homeRow by stringPref("home_row", "")
    private var hiddenGroupsRaw by stringPref("hidden_groups", "")

    val hiddenGroups: Set<String>
        get() = hiddenGroupsRaw.split('\n').filter { it.isNotEmpty() }.toSet()

    fun setGroupHidden(group: String, hide: Boolean) {
        val s = hiddenGroups.toMutableSet()
        if (hide) s.add(group) else s.remove(group)
        hiddenGroupsRaw = s.joinToString("\n")
    }

    fun setHiddenGroups(groups: Collection<String>) {
        hiddenGroupsRaw = groups.joinToString("\n")
    }

    private var pinnedRaw by stringPref("pinned", "")
    private var pinnedSet by boolPref("pinned_set", false)
    private var hiddenRaw by stringPref("hidden", "")
    private var favouritesRaw by stringPref("favourites", "")
    private var watchlistRaw by stringPref("watchlist", "")
    private var watchedRaw by stringPref("watched", "")
    private var resumeRaw by stringPref("resume", "[]")
    private var lastEpisodeRaw by stringPref("last_episode", "{}")

    val isXtream: Boolean get() = sourceType == "xtream"

    val hasSource: Boolean
        get() = if (isXtream) xtServer.isNotBlank() && xtUser.isNotBlank() && xtPass.isNotBlank()
        else m3uUrl.isNotBlank()

    // ---------- pinned apps (the dock on Home) ----------

    /** null until the user has changed the dock; Home then picks sensible defaults. */
    val pinned: List<String>?
        get() = if (!pinnedSet) null else pinnedRaw.split('\n').filter { it.isNotBlank() }

    fun setPinned(list: List<String>) {
        pinnedRaw = list.joinToString("\n")
        pinnedSet = true
    }

    fun resetPinned() {
        pinnedRaw = ""
        pinnedSet = false
    }

    // ---------- hidden apps ----------

    val hidden: Set<String>
        get() = hiddenRaw.split('\n').filter { it.isNotBlank() }.toSet()

    fun setHidden(pkg: String, hide: Boolean) {
        val s = hidden.toMutableSet()
        if (hide) s.add(pkg) else s.remove(pkg)
        hiddenRaw = s.joinToString("\n")
    }

    /** Replace the whole hidden-apps set (used by Show all / Hide all). */
    fun setHiddenApps(pkgs: Collection<String>) {
        hiddenRaw = pkgs.distinct().joinToString("\n")
    }

    // ---------- favourite channels ----------

    val favourites: List<String>
        get() = favouritesRaw.split('\n').filter { it.isNotBlank() }

    fun isFavourite(channelId: String) = favourites.contains(channelId)

    fun toggleFavourite(channelId: String) {
        val l = favourites.toMutableList()
        if (!l.remove(channelId)) l.add(channelId)
        favouritesRaw = l.joinToString("\n")
    }

    // ---------- watchlist (saved films and series) ----------

    val watchlist: List<String>
        get() = watchlistRaw.split('\n').filter { it.isNotBlank() }

    fun isInWatchlist(id: String): Boolean = watchlist.contains(id)

    fun toggleWatchlist(id: String) {
        val l = watchlist.toMutableList()
        if (!l.remove(id)) l.add(0, id)
        watchlistRaw = l.take(40).joinToString("\n")
    }

    // ---------- watched markers ----------

    val watched: Set<String>
        get() = watchedRaw.split('\n').filter { it.isNotBlank() }.toSet()

    fun isWatched(id: String): Boolean = watched.contains(id)

    fun toggleWatched(id: String) {
        val l = watchedRaw.split('\n').filter { it.isNotBlank() }.toMutableList()
        if (!l.remove(id)) {
            l.add(0, id)
            clearResume(id)
        }
        watchedRaw = l.take(200).joinToString("\n")
    }

    fun clearResume(key: String) {
        val list = resumeList().filter { it.key != key && it.seriesId != key }
        val arr = JSONArray()
        list.take(20).forEach {
            arr.put(
                JSONObject()
                    .put("key", it.key).put("title", it.title).put("subtitle", it.subtitle)
                    .put("art", it.art ?: "").put("url", it.url).put("pos", it.position)
                    .put("dur", it.duration).put("series", it.seriesId ?: "").put("updated", it.updated)
            )
        }
        resumeRaw = arr.toString()
    }

    // ---------- continue watching (films and episodes) ----------

    data class Resume(
        val key: String,
        val title: String,
        val subtitle: String,
        val art: String?,
        val url: String,
        val position: Long,
        val duration: Long,
        val seriesId: String?,
        val updated: Long,
    ) {
        val progress: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    }

    // Parsed once per change: Home and the series page read this on every redraw.
    private var resumeCacheRaw: String? = null
    private var resumeCache: List<Resume> = emptyList()

    fun resumeList(): List<Resume> {
        val raw = resumeRaw
        if (raw == resumeCacheRaw) return resumeCache
        val out = ArrayList<Resume>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    Resume(
                        key = o.optString("key"),
                        title = o.optString("title"),
                        subtitle = o.optString("subtitle"),
                        art = o.optString("art").ifBlank { null },
                        url = o.optString("url"),
                        position = o.optLong("pos"),
                        duration = o.optLong("dur"),
                        seriesId = o.optString("series").ifBlank { null },
                        updated = o.optLong("updated"),
                    )
                )
            }
        } catch (_: Exception) {
        }
        val sorted = out.sortedByDescending { it.updated }
        resumeCache = sorted
        resumeCacheRaw = raw
        return sorted
    }

    fun resumePosition(key: String): Long = resumeList().firstOrNull { it.key == key }?.position ?: 0L

    fun saveResume(r: Resume) {
        // Also replaces an entry an older version saved for the same episode under its address.
        val list = resumeList().filter { it.key != r.key && it.key != "e:${r.url}" }.toMutableList()
        // Finished (or barely started) items drop off the row.
        val finished = r.duration > 0 && r.position > r.duration * 0.95
        if (!finished && r.position > 30_000) list.add(0, r)
        val arr = JSONArray()
        list.take(20).forEach {
            arr.put(
                JSONObject()
                    .put("key", it.key).put("title", it.title).put("subtitle", it.subtitle)
                    .put("art", it.art ?: "").put("url", it.url).put("pos", it.position)
                    .put("dur", it.duration).put("series", it.seriesId ?: "").put("updated", it.updated)
            )
        }
        resumeRaw = arr.toString()
    }

    /** The episode last played in a series: an [episodeKey] (or, from older versions, its address). */
    fun lastEpisode(seriesId: String): String? = try {
        JSONObject(lastEpisodeRaw).optString(seriesId).ifBlank { null }
    } catch (_: Exception) {
        null
    }

    fun setLastEpisode(seriesId: String, episodeKey: String) {
        val o = try { JSONObject(lastEpisodeRaw) } catch (_: Exception) { JSONObject() }
        o.put(seriesId, episodeKey)
        lastEpisodeRaw = o.toString()
    }

    // ---------- delegates ----------

    private fun stringPref(key: String, def: String) = object : ReadWriteProperty<Any?, String> {
        private val state = mutableStateOf(sp.getString(key, def) ?: def)
        override fun getValue(thisRef: Any?, property: KProperty<*>): String = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) {
            state.value = value
            sp.edit().putString(key, value).apply()
        }
    }

    private fun boolPref(key: String, def: Boolean) = object : ReadWriteProperty<Any?, Boolean> {
        private val state = mutableStateOf(sp.getBoolean(key, def))
        override fun getValue(thisRef: Any?, property: KProperty<*>): Boolean = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            state.value = value
            sp.edit().putBoolean(key, value).apply()
        }
    }

    private fun longPref(key: String, def: Long) = object : ReadWriteProperty<Any?, Long> {
        private val state = mutableStateOf(sp.getLong(key, def))
        override fun getValue(thisRef: Any?, property: KProperty<*>): Long = state.value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Long) {
            state.value = value
            sp.edit().putLong(key, value).apply()
        }
    }
}
