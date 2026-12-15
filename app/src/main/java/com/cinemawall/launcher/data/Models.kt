package com.cinemawall.launcher.data

import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap

/**
 * A live channel. [stream] is an M3U address or a short Xtream reference
 * (see [StreamUrls]); [url] is the address to play.
 */
data class Channel(
    val id: String,
    val name: String,
    val number: Int,
    val logo: String?,
    val group: String,
    val stream: String,
    val tvgId: String?,
    val tvgName: String?,
) {
    val url: String get() = StreamUrls.resolve(stream)
}

/** A film. [stream] works like [Channel.stream]. */
data class Vod(
    val id: String,
    val title: String,
    val poster: String?,
    val group: String,
    val stream: String,
    val year: String?,
    val added: Int,
) {
    val url: String get() = StreamUrls.resolve(stream)
}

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
    /** Known before the episodes are loaded (lists show the count without them). */
    val episodeCount: Int = episodes.size,
) {
    val seasons: List<Int> get() = episodes.map { it.season }.distinct().sorted()
}

/**
 * One guide entry. The app keeps [desc] out of memory (it is read from the
 * library database when shown), so it is null there; the parser fills it in
 * when asked to.
 */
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

/** Rich film or series details fetched on demand from Xtream (backdrop, synopsis, rating). */
data class MediaMeta(
    val backdrop: String? = null,
    val plot: String? = null,
    val rating: String? = null,
    val releaseDate: String? = null,
    val genre: String? = null,
    val cast: String? = null,
    val duration: String? = null,
)

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val banner: ImageBitmap?,
    val launchIntent: Intent,
)
