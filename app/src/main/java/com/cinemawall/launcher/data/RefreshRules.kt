package com.cinemawall.launcher.data

/**
 * Plain rules for when to refresh and whether a download is worth keeping.
 * Kept free of Android classes so they can be unit tested.
 */
object RefreshRules {
    /** Download the playlist and guide again after this long. */
    const val STALE_MS = 12 * 3600_000L

    /** How often the app checks whether a refresh is due while it runs. */
    const val CHECK_EVERY_MS = 15 * 60_000L

    /**
     * The guide keeps programmes from 3 h before to 36 h after the moment it
     * is read. Read the saved guide again well before that window runs out,
     * even if nothing new could be downloaded.
     */
    const val GUIDE_REPARSE_MS = 12 * 3600_000L

    /** Largest single download accepted (a runaway reply can't fill the stick). */
    const val MAX_DOWNLOAD_BYTES = 1L shl 30

    fun isStale(now: Long, lastRefresh: Long): Boolean =
        lastRefresh <= 0L || now - lastRefresh > STALE_MS || now < lastRefresh

    fun guideNeedsReparse(now: Long, parsedAt: Long): Boolean =
        parsedAt > 0L && (now - parsedAt > GUIDE_REPARSE_MS || now < parsedAt)

    /**
     * A freshly downloaded list only replaces the saved one if it has
     * something in it. An error page, an empty reply or an Xtream error
     * object all parse to nothing, and must not wipe a working playlist.
     */
    fun isUsable(r: M3uParser.Result): Boolean = isUsable(r.channels.size, r.movieCount, r.seriesCount)

    fun isUsable(channels: Int, movies: Int, series: Int): Boolean = channels > 0 || movies > 0 || series > 0
}
