package com.cinemawall.launcher.data

/**
 * Narrows the live channel list to what the viewer wants to see:
 * a country / keyword filter, hidden groups, and one version per channel
 * when providers list the same channel in several qualities.
 */
object ChannelFilter {

    const val ALL = "all"
    const val BEST = "best"
    const val HEVC = "hevc"

    /** Channels passing the country / keyword filter, and the groups among them. */
    private fun byKeywords(channels: List<Channel>, prefs: Prefs): List<Channel> {
        val tokens = prefs.liveKeywords.split(',', ' ', ';', '/')
            .map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return channels
        val patterns = tokens.map { Regex("(^|[^A-Z0-9])" + Regex.escape(it) + "([^A-Z0-9]|$)") }
        fun matches(text: String): Boolean {
            val t = plain(text)
            return patterns.any { it.containsMatchIn(t) }
        }
        return channels.filter { matches(it.group) || matches(it.name) }
    }

    /**
     * Every channel that can be shown (keyword filter and hidden groups
     * applied, all quality versions kept). The guide is read for these only,
     * which keeps it small when the provider lists thousands of channels.
     */
    fun visible(channels: List<Channel>, prefs: Prefs): List<Channel> {
        val list = byKeywords(channels, prefs)
        val hidden = prefs.hiddenGroups
        return if (hidden.isEmpty()) list else list.filter { it.group !in hidden }
    }

    fun apply(s: IptvState, prefs: Prefs): IptvState {
        var list = byKeywords(s.channels, prefs)
        val groups = list.map { it.group }.filter { it.isNotBlank() }.distinct()
        val hidden = prefs.hiddenGroups
        if (hidden.isNotEmpty()) list = list.filter { it.group !in hidden }

        var epg = s.epg
        val mode = prefs.dupMode
        if (mode == BEST || mode == HEVC) {
            val favourites = prefs.favourites.toSet()
            val buckets = LinkedHashMap<String, MutableList<Channel>>()
            for (c in list) buckets.getOrPut(baseName(c.name)) { ArrayList() }.add(c)
            val borrowed = HashMap<String, List<Programme>>()
            list = buckets.values.map { versions ->
                val pick = versions.maxWithOrNull(
                    compareBy<Channel>({ it.id in favourites }, { score(it.name, mode) }, { -versions.indexOf(it) })
                ) ?: versions.first()
                // If the version we keep has no guide but another one does, use that guide.
                if (!s.epg.containsKey(pick.id)) {
                    versions.firstOrNull { s.epg.containsKey(it.id) }?.let { borrowed[pick.id] = s.epg.getValue(it.id) }
                }
                pick
            }
            if (borrowed.isNotEmpty()) epg = s.epg + borrowed
        }
        return s.copy(channels = list, epg = epg, allGroups = groups, totalChannels = s.channels.size)
    }

    private val superscripts = mapOf(
        'ᴬ' to 'A', 'ᴮ' to 'B', 'ᴰ' to 'D', 'ᴱ' to 'E', 'ᴳ' to 'G', 'ᴴ' to 'H', 'ᴵ' to 'I', 'ᴶ' to 'J',
        'ᴷ' to 'K', 'ᴸ' to 'L', 'ᴹ' to 'M', 'ᴺ' to 'N', 'ᴼ' to 'O', 'ᴾ' to 'P', 'ᴿ' to 'R', 'ᵀ' to 'T',
        'ᵁ' to 'U', 'ⱽ' to 'V', 'ᵂ' to 'W', 'ᵃ' to 'A', 'ᵇ' to 'B', 'ᶜ' to 'C', 'ᵈ' to 'D', 'ᵉ' to 'E',
        'ᶠ' to 'F', 'ᵍ' to 'G', 'ʰ' to 'H', 'ⁱ' to 'I', 'ʲ' to 'J', 'ᵏ' to 'K', 'ˡ' to 'L', 'ᵐ' to 'M',
        'ⁿ' to 'N', 'ᵒ' to 'O', 'ᵖ' to 'P', 'ʳ' to 'R', 'ˢ' to 'S', 'ᵗ' to 'T', 'ᵘ' to 'U', 'ᵛ' to 'V',
        'ʷ' to 'W', 'ˣ' to 'X', 'ʸ' to 'Y', 'ᶻ' to 'Z', '⁰' to '0', '¹' to '1', '²' to '2', '³' to '3',
        '⁴' to '4', '⁵' to '5', '⁶' to '6', '⁷' to '7', '⁸' to '8', '⁹' to '9', '⁺' to '+',
    )

    /** Upper-case ASCII version of a name, with "ᴴᴰ"-style letters turned into normal ones. */
    fun plain(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) sb.append(superscripts[ch] ?: ch)
        return sb.toString().uppercase()
    }

    private val countryPrefix = Regex("""^\s*[A-Z]{2,3}\s*[:|\-]\s*""")
    private val qualityWords = Regex(
        """\b(HEVC|H\.?265|X265|H\.?264|FHD|UHD|4K|8K|HD|SD|HQ|LQ|1080[PI]?|720P?|2160P?|50FPS|60FPS|FPS|RAW|VIP|BACKUP|BKP|ALT|MULTI|AUDIO)\b"""
    )

    /** The channel's name without country prefix, quality tags and symbols ("UK: BBC One FHD ᴴᴱⱽᶜ" → "BBC ONE"). */
    fun baseName(name: String): String {
        var s = plain(name)
        s = countryPrefix.replace(s, "")
        s = s.replace(Regex("""[\[\](){}|]"""), " ")
        s = qualityWords.replace(s, " ")
        s = s.replace(Regex("""[^A-Z0-9+&' ]"""), " ")
        return s.replace(Regex("""\s+"""), " ").trim().ifEmpty { plain(name) }
    }

    private fun score(name: String, mode: String): Int {
        val n = plain(name)
        val hevc = Regex("""HEVC|H\.?265|X265""").containsMatchIn(n)
        val res = when {
            Regex("""\b(UHD|4K|2160P?)\b""").containsMatchIn(n) -> 4
            Regex("""\b(FHD|1080[PI]?)\b""").containsMatchIn(n) -> 3
            Regex("""\b(HD|720P?)\b""").containsMatchIn(n) -> 2
            Regex("""\bSD\b""").containsMatchIn(n) -> 0
            else -> 1
        }
        val backup = Regex("""\b(BACKUP|BKP|ALT)\b""").containsMatchIn(n)
        var score = res * 10
        if (mode == HEVC && hevc) score += 100
        if (backup) score -= 5
        return score
    }
}
