package com.cinemawall.launcher.data

import java.io.InputStream

/**
 * Reads an M3U / M3U8 IPTV playlist and sorts every entry into live
 * channels, films or series.
 */
object M3uParser {

    data class Result(
        val channels: List<Channel>,
        val movies: List<Vod>,
        val series: List<Series>,
        /** Guide address advertised in the playlist header (url-tvg / x-tvg-url). */
        val headerEpgUrl: String?,
    )

    private val attrRegex = Regex("""([A-Za-z0-9_-]+)="([^"]*)"""")
    private val episodeRegex = Regex("""^(.*?)[\s._-]*[Ss](\d{1,2})[\s._-]*[Ee](\d{1,3})""")
    private val yearRegex = Regex("""\((\d{4})\)|\b(19\d{2}|20\d{2})\b""")
    private val videoExtensions = listOf(".mp4", ".mkv", ".avi", ".mov", ".m4v", ".wmv")

    private class SeriesBuilder(val title: String, val group: String, val added: Int) {
        var poster: String? = null
        val episodes = ArrayList<Episode>()
    }

    fun parse(input: InputStream): Result {
        val channels = ArrayList<Channel>()
        val movies = ArrayList<Vod>()
        val seriesMap = LinkedHashMap<String, SeriesBuilder>()
        var headerEpg: String? = null
        var pending: String? = null
        var pendingGroup: String? = null
        var index = 0
        val usedIds = HashSet<String>()
        fun unique(id: String): String {
            var candidate = id
            var n = 2
            while (!usedIds.add(candidate)) candidate = "$id#${n++}"
            return candidate
        }

        input.bufferedReader(Charsets.UTF_8).useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                when {
                    line.startsWith("#EXTM3U", ignoreCase = true) -> {
                        val attrs = attributes(line)
                        headerEpg = (attrs["url-tvg"] ?: attrs["x-tvg-url"])
                            ?.split(',')?.firstOrNull()?.trim()?.ifBlank { null }
                    }
                    line.startsWith("#EXTINF", ignoreCase = true) -> {
                        pending = line
                        pendingGroup = null
                    }
                    line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                        pendingGroup = line.substringAfter(':').trim()
                    }
                    line.startsWith("#") -> Unit
                    else -> {
                        val info = pending
                        if (info != null) {
                            addEntry(info, pendingGroup, line, index, channels, movies, seriesMap, ::unique)
                            index++
                        }
                        pending = null
                        pendingGroup = null
                    }
                }
            }
        }

        val series = seriesMap.values.map { b ->
            Series(
                id = "s:" + b.title.lowercase(),
                title = b.title,
                poster = b.poster,
                group = b.group,
                episodes = b.episodes.sortedWith(compareBy({ it.season }, { it.episode })),
                added = b.added,
            )
        }
        return Result(channels, movies, series, headerEpg)
    }

    private fun attributes(line: String): Map<String, String> =
        attrRegex.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

    private fun displayName(info: String): String {
        // The name follows the comma that comes after the last attribute.
        val lastAttrEnd = attrRegex.findAll(info).lastOrNull()?.range?.last ?: -1
        val comma = info.indexOf(',', lastAttrEnd + 1)
        return if (comma >= 0) info.substring(comma + 1).trim() else info.substringAfter(',').trim()
    }

    private fun addEntry(
        info: String,
        extGroup: String?,
        url: String,
        index: Int,
        channels: MutableList<Channel>,
        movies: MutableList<Vod>,
        seriesMap: MutableMap<String, SeriesBuilder>,
        unique: (String) -> String,
    ) {
        val attrs = attributes(info)
        val name = displayName(info).ifBlank { attrs["tvg-name"] ?: "Channel ${index + 1}" }
        val group = (attrs["group-title"] ?: extGroup ?: "").trim()
        val logo = attrs["tvg-logo"]?.trim()?.ifBlank { null }
        val u = url.lowercase()
        val g = group.lowercase()
        val episodeMatch = episodeRegex.find(name)
        val isVideoFile = videoExtensions.any { u.substringBefore('?').endsWith(it) }

        val kind = when {
            "/series/" in u -> 2
            "/movie/" in u || "/movies/" in u -> 1
            isVideoFile && episodeMatch != null -> 2
            isVideoFile -> 1
            (g.contains("series") || g.contains("tv show") || g.contains("box set")) && episodeMatch != null -> 2
            g.contains("movie") || g.contains("film") || g.startsWith("vod") -> 1
            else -> 0
        }

        when (kind) {
            0 -> channels.add(
                Channel(
                    id = unique(attrs["tvg-id"]?.ifBlank { null }?.let { "c:$it:$name" } ?: "c:$name"),
                    name = name,
                    number = attrs["tvg-chno"]?.toIntOrNull() ?: (channels.size + 1),
                    logo = logo,
                    group = group,
                    url = url,
                    tvgId = attrs["tvg-id"]?.ifBlank { null },
                    tvgName = attrs["tvg-name"]?.ifBlank { null },
                )
            )
            1 -> {
                val year = yearRegex.find(name)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }
                movies.add(
                    Vod(
                        id = unique("m:$url"),
                        title = name,
                        poster = logo,
                        group = group,
                        url = url,
                        year = year,
                        added = index,
                    )
                )
            }
            else -> {
                val show = episodeMatch?.groupValues?.get(1)?.trim(' ', '-', '.', '_', ':')?.ifBlank { null } ?: name
                val season = episodeMatch?.groupValues?.get(2)?.toIntOrNull() ?: 1
                val builder = seriesMap.getOrPut(show.lowercase()) { SeriesBuilder(show, group, index) }
                val epNum = episodeMatch?.groupValues?.get(3)?.toIntOrNull() ?: (builder.episodes.size + 1)
                if (builder.poster == null) builder.poster = logo
                builder.episodes.add(Episode(name, season, epNum, url, logo))
            }
        }
    }
}
