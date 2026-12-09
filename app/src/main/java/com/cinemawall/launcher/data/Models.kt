package com.cinemawall.launcher.data

import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap

data class Channel(
    val id: String,
    val name: String,
    val number: Int,
    val logo: String?,
    val group: String,
    val url: String,
    val tvgId: String?,
    val tvgName: String?,
)

data class Vod(
    val id: String,
    val title: String,
    val poster: String?,
    val group: String,
    val url: String,
    val year: String?,
    val added: Int,
)

data class Episode(
    val title: String,
    val season: Int,
    val episode: Int,
    val url: String,
    val still: String?,
)

/**
 * Stable name for an episode in Continue watching and "resume": the series and
 * the season/episode numbers, not the stream address (which carries the login
 * and can change).
 */
fun episodeKey(seriesId: String, e: Episode) = "e:$seriesId:${e.season}:${e.episode}"

/** Whether a saved key or address (older versions saved "e:<address>" / the address) means this episode. */
fun Episode.matches(seriesId: String, saved: String?): Boolean =
    saved != null && (saved == episodeKey(seriesId, this) || saved == url || saved == "e:$url")

data class Series(
    val id: String,
    val title: String,
    val poster: String?,
    val group: String,
    val episodes: List<Episode>,
    val added: Int,
) {
    val seasons: List<Int> get() = episodes.map { it.season }.distinct().sorted()
}

data class Programme(
    val start: Long,
    val stop: Long,
    val title: String,
    val desc: String?,
) {
    fun isOn(now: Long) = start <= now && stop > now
    fun progress(now: Long): Float =
        if (stop <= start) 0f else ((now - start).toFloat() / (stop - start)).coerceIn(0f, 1f)
}

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val banner: ImageBitmap?,
    val launchIntent: Intent,
)
