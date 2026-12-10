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
        /** Films and series read, including any handed to a [Sink] instead of the lists. */
        val movieCount: Int = movies.size,
        val seriesCount: Int = series.size,
    )

    /** Receives films and series as they are read, instead of collecting them in [Result]. */
    interface Sink {
        fun movie(v: Vod)
        fun series(s: Series)
    }

    /** key="value" or, as some playlists write it, key=value. */
    private val attrRegex = Regex("""([A-Za-z0-9_-]+)=(?:"([^"]*)"|([^\s"]+))""")
    private val liveExtensions = listOf(".ts", ".m3u8", ".m3u")
    private val numericTail = Regex("""/\d+$""")
    private val episodeRegex = Regex("""^(.*?)[\s._-]*[Ss](\d{1,2})[\s._-]*[Ee](\d{1,3})""")
    private val yearRegex = Regex("""\((\d{4})\)|\b(19\d{2}|20\d{2})\b""")
    private val videoExtensions = listOf(".mp4", ".mkv", ".avi", ".mov", ".m4v", ".wmv")

    private class SeriesBuilder(val title: String, val group: String, val added: Int) {
        var poster: String? = null
        val episodes = ArrayList<Episode>()
    }

    /**
     * With a [sink], films and series go to it rather than into the result.
     * With [skipVod], films and series are not read at all (the app already
     * has them in its library database); only live channels are returned.
     */
    fun parse(input: InputStream, sink: Sink? = null, skipVod: Boolean = false): Result {
        val channels = ArrayList<Channel>()
        val movies = ArrayList<Vod>()
        var movieCount = 0
        val addMovie: (Vod) -> Unit = { v -> movieCount++; if (sink != null) sink.movie(v) else movies.add(v) }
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
            var first = true
            for (raw in lines) {
                // A UTF-8 byte-order mark can sit in front of "#EXTM3U".
                val line = (if (first) raw.removePrefix("\uFEFF") else raw).trim()
                first = false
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
                            addEntry(info, pendingGroup, line, index, channels, addMovie, seriesMap, ::unique, skipVod)
                            index++
                        }
                        pending = null
                        pendingGroup = null
                    }
                }
            }
        }

        val series = ArrayList<Series>()
        for (b in seriesMap.values) {
            val s = Series(
                id = "s:" + b.title.lowercase(),
                title = b.title,
                poster = b.poster,
                group = b.group,
                episodes = b.episodes.sortedWith(compareBy({ it.season }, { it.episode })),
                added = b.added,
            )
            if (sink != null) sink.series(s) else series.add(s)
        }
        return Result(channels, movies, series, headerEpg, movieCount, seriesMap.size)
    }

    private fun attributes(line: String): Map<String, String> =
        attrRegex.findAll(line).associate {
            it.groupValues[1].lowercase() to it.groupValues[2].ifEmpty { it.groupValues[3] }
        }

    /**
     * Splits "#EXTINF:-1 tvg-id="a" group-title="News, UK",BBC One" into the
     * attribute part and the name: the name follows the first comma that is
     * not inside quotes.
     */
    private fun splitInfo(info: String): Pair<String, String> {
        var quoted = false
        for (i in info.indices) {
            when (info[i]) {
                '"' -> quoted = !quoted
                ',' -> if (!quoted) return info.substring(0, i) to info.substring(i + 1).trim()
            }
        }
        return info to ""
    }

    private fun addEntry(
        info: String,
        extGroup: String?,
        url: String,
        index: Int,
        channels: MutableList<Channel>,
        addMovie: (Vod) -> Unit,
        seriesMap: MutableMap<String, SeriesBuilder>,
        unique: (String) -> String,
        skipVod: Boolean,
    ) {
        val (attrPart, rawName) = splitInfo(info)
        val attrs = attributes(attrPart)
        val name = rawName.ifBlank { attrs["tvg-name"]?.ifBlank { null } ?: "Channel ${index + 1}" }
        val group = (attrs["group-title"] ?: extGroup ?: "").trim()
        val logo = attrs["tvg-logo"]?.trim()?.ifBlank { null }
        val u = url.lowercase()
        val g = group.lowercase()
        val episodeMatch = episodeRegex.find(name)
        val path = u.substringBefore('?')
        val isVideoFile = videoExtensions.any { path.endsWith(it) }
        // Shapes that are almost always live streams, whatever the group is called
        // (e.g. a live "UK | Sky Movies" group): /live/ paths, .ts / .m3u8, or an
        // Xtream-style address ending in a bare stream number.
        val looksLive = "/live/" in path || liveExtensions.any { path.endsWith(it) } || numericTail.containsMatchIn(path)

        val kind = when {
            "/series/" in u -> 2
            "/movie/" in u || "/movies/" in u -> 1
            isVideoFile && episodeMatch != null -> 2
            isVideoFile -> 1
            looksLive -> 0
            (g.contains("series") || g.contains("tv show") || g.contains("box set")) && episodeMatch != null -> 2
            g.contains("movie") || g.contains("film") || g.startsWith("vod") -> 1
            else -> 0
        }

        if (kind != 0 && skipVod) return
        when (kind) {
            0 -> channels.add(
                Channel(
                    id = unique(attrs["tvg-id"]?.ifBlank { null }?.let { "c:$it:$name" } ?: "c:$name"),
                    name = name,
                    number = attrs["tvg-chno"]?.toIntOrNull() ?: (channels.size + 1),
                    logo = logo,
                    group = group,
                    stream = url,
                    tvgId = attrs["tvg-id"]?.ifBlank { null },
                    tvgName = attrs["tvg-name"]?.ifBlank { null },
                )
            )
            1 -> {
                val year = yearRegex.find(name)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }
                addMovie(
                    Vod(
                        // Keyed by title and group, not by address, so resume points and
                        // favourites survive providers that rotate tokens in their links.
                        id = unique("m:" + name.lowercase() + "|" + group.lowercase()),
                        title = name,
                        poster = logo,
                        group = group,
                        stream = url,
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
