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
