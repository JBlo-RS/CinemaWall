package com.cinemawall.launcher.data

/**
 * Builds play addresses when they are needed instead of keeping one per item.
 *
 * Xtream addresses all share the same "server/kind/user/pass/" start, and a
 * big library has tens of thousands of them, so each channel and film keeps
 * only a short reference ("xt:live:123", "xt:movie:456.mkv") and the full
 * address is put together here from the current login. Anything that isn't a
 * reference (an M3U link) is used as it is.
 *
 * Plain Kotlin, so it runs in the parser tests too.
 */
object StreamUrls {
    private const val PREFIX = "xt:"

    /** "server/live/user/pass/" etc., set from the current Xtream login. */
    @Volatile private var bases: Map<String, String> = emptyMap()
    @Volatile private var liveExt: String = "ts"

    /** [pathBase] is "http://server:port", [pathAuth] the encoded "user/pass". */
    fun setXtream(pathBase: String, pathAuth: String, hls: Boolean) {
        bases = mapOf(
            "live" to "$pathBase/live/$pathAuth/",
            "movie" to "$pathBase/movie/$pathAuth/",
            "series" to "$pathBase/series/$pathAuth/",
        )
        liveExt = if (hls) "m3u8" else "ts"
    }

    fun live(id: String) = "${PREFIX}live:$id"

    fun movie(id: String, ext: String?) = "${PREFIX}movie:$id.${ext?.ifBlank { null } ?: "mp4"}"

    /** The address to play for [ref]. */
    fun resolve(ref: String): String {
        if (!ref.startsWith(PREFIX)) return ref
        val kind = ref.substring(PREFIX.length).substringBefore(':')
        val rest = ref.substringAfter("$PREFIX$kind:")
        val base = bases[kind] ?: return ref
        return if (kind == "live") "$base$rest.$liveExt" else "$base$rest"
    }
}
