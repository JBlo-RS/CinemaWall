package com.cinemawall.launcher.data

/**
 * Turns messy IPTV provider names ("UK: Sky Sports 1 ᴴᴱⱽᶜ", "EN - South Park (1997) [4K]")
 * into clean, user-friendly labels for the TV and phone UI while keeping the raw names
 * untouched underneath for stream playback and guide matching.
 *
 * Pure Kotlin (no Android UI classes) so it is unit tested in audit/parser-tests.
 */
object DisplayNames {

    private val leadingBracketCountry = Regex(
        """^\s*[\[(|]\s*(?:UK|GB|US|USA|EN|ENG|IE|IRL|CA|AU|EU|INT|VIP|TOP|RAW|VOD|4K|UHD|FHD|HD|HEVC|SD|NF|NFLX|AMZ|DSNP|HBO|SKY|UK/IE)\s*[\])|]\s*[-:|/]*\s*""",
        RegexOption.IGNORE_CASE,
    )

    private val leadingPrefix = Regex(
        """^\s*(?:UK/IE|UK|GB|US|USA|EN|ENG|ENGLISH|IE|IRL|CA|AU|EU|INT|VIP|TOP|RAW|VOD|4K|UHD|FHD|HD|HEVC|SD|NF|NFLX|NETFLIX|AMZ|PRIME|DSNP|DISNEY|APPLE|HBO|MOV|SER)\s*(?:[:|\-–—/]+|\s+\|\s*)\s*""",
        RegexOption.IGNORE_CASE,
    )

    private val leadingUkSpace = Regex(
        """^\s*(?:UK|EN|ENG)\s+(?=[A-Z0-9])""",
        RegexOption.IGNORE_CASE,
    )

    private val trailingQualityChannel = Regex(
        """(?:\s*[\[(|•·\-]\s*|\s+)(?:4K|UHD|8K|FHD|HD|SD|HQ|LQ|HEVC|H\.?265|X265|H\.?264|1080[PI]?|720P?|2160P?|50FPS|60FPS|FPS|RAW|VIP|BACKUP|BKP|ALT|MULTI[\s\-]?AUDIO|MULTI[\s\-]?SUB|DUAL[\s\-]?AUDIO|DOLBY|ATMOS|5\.1)\s*[\])|]?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    private val inlineBracketNoise = Regex(
        """\s*[\[(]\s*(?:4K|UHD|FHD|HD|SD|HEVC|H\.?265|1080[PI]?|720P?|2160P?|50FPS|60FPS|CAM|HDCAM|TS|HDTS|EN|ENG|UK|US|MULTI|MULTI[\s\-]?SUB|SUB|DUB|RAW|VIP)\s*[\])]""",
        RegexOption.IGNORE_CASE,
    )

    private val trailingYearParen = Regex("""\s*\(\s*(?:19|20)\d\d\s*\)\s*$""")
    private val leadingPipeDecor = Regex("""^[\s|•·★☆►▶\-–—:]+""")
    private val trailingPipeDecor = Regex("""[\s|•·★☆\-–—:]+$""")
    private val multiSpace = Regex("""\s{2,}""")

    private val acronyms = setOf(
        "UK", "US", "USA", "TV", "BBC", "ITV", "UFC", "WWE", "NBA", "NFL", "NHL", "MLB",
        "EPL", "F1", "PPV", "VOD", "HD", "FHD", "UHD", "4K", "8K", "HEVC", "VIP", "TNT",
        "BT", "ESPN", "HBO", "FX", "AMC", "CBS", "NBC", "ABC", "FOX", "CNN", "CNBC",
        "MTV", "VH1", "SYFY", "E4", "ITV1", "ITV2", "ITV3", "ITV4", "ITVBE", "CBBC",
        "S4C", "RT", "DIY", "NFLX", "II", "III", "IV",
    )

    /** Converts superscript quality letters ("ᴴᴰ", "ᴴᴱⱽᶜ") back to normal ASCII before stripping. */
    private fun asciiSuperscripts(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(
                when (ch) {
                    'ᴬ', 'ᵃ' -> 'A'; 'ᴮ', 'ᵇ' -> 'B'; 'ᶜ' -> 'C'; 'ᴰ', 'ᵈ' -> 'D'
                    'ᴱ', 'ᵉ' -> 'E'; 'ᶠ' -> 'F'; 'ᴳ', 'ᵍ' -> 'G'; 'ᴴ', 'ʰ' -> 'H'
                    'ᴵ', 'ⁱ' -> 'I'; 'ᴶ', 'ʲ' -> 'J'; 'ᴷ', 'ᵏ' -> 'K'; 'ᴸ', 'ˡ' -> 'L'
                    'ᴹ', 'ᵐ' -> 'M'; 'ᴺ', 'ⁿ' -> 'N'; 'ᴼ', 'ᵒ' -> 'O'; 'ᴾ', 'ᵖ' -> 'P'
                    'ᴿ', 'ʳ' -> 'R'; 'ˢ' -> 'S'; 'ᵀ', 'ᵗ' -> 'T'; 'ᵁ', 'ᵘ' -> 'U'
                    'ⱽ', 'ᵛ' -> 'V'; 'ᵂ', 'ʷ' -> 'W'; 'ˣ' -> 'X'; 'ʸ' -> 'Y'; 'ᶻ' -> 'Z'
                    '⁰' -> '0'; '¹' -> '1'; '²' -> '2'; '³' -> '3'; '⁴' -> '4'
                    '⁵' -> '5'; '⁶' -> '6'; '⁷' -> '7'; '⁸' -> '8'; '⁹' -> '9'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    /** Extracts a short quality badge ("4K", "HEVC", "FHD", "HD") for pills/tags. */
    fun qualityTag(raw: String): String = AiLogic.qualityBadge(raw).takeIf { it != "SD" }.orEmpty()

    /**
     * Cleans a live channel name: removes leading "UK:", "UK |", "EN -", "[UK]"
     * and trailing quality tags like "FHD", "HEVC", "50FPS", "RAW", "BACKUP".
     */
    fun cleanChannel(raw: String): String {
        var s = asciiSuperscripts(raw).trim()
        // Strip stacked leading country/provider prefixes (e.g. "UK | VIP - Sky Sports")
        repeat(3) {
            val next = s
                .let { leadingBracketCountry.replace(it, "") }
                .let { leadingPrefix.replace(it, "") }
                .let { leadingPipeDecor.replace(it, "") }
                .trim()
            if (next == s) return@repeat
            s = next
        }
        if (leadingUkSpace.containsMatchIn(s)) {
            val stripped = leadingUkSpace.replace(s, "").trim()
            if (stripped.length >= 2) s = stripped
        }
        s = inlineBracketNoise.replace(s, " ")
        repeat(4) {
            val next = trailingQualityChannel.replace(s, "").let { trailingPipeDecor.replace(it, "") }.trim()
            if (next == s || next.length < 2) return@repeat
            s = next
        }
        s = multiSpace.replace(s, " ").trim()
        return s.ifEmpty { raw.trim() }
    }

    /**
     * Cleans a film or series title: removes "EN - ", "UK | ", "4K - ", "[4K]", "(2023)", etc.
     */
    fun cleanTitle(raw: String): String {
        var s = asciiSuperscripts(raw).trim()
        repeat(3) {
            val next = s
                .let { leadingBracketCountry.replace(it, "") }
                .let { leadingPrefix.replace(it, "") }
                .let { leadingPipeDecor.replace(it, "") }
                .trim()
            if (next == s) return@repeat
            s = next
        }
        s = inlineBracketNoise.replace(s, " ")
        repeat(3) {
            val next = s
                .let { trailingQualityChannel.replace(it, "") }
                .let { trailingYearParen.replace(it, "") }
                .let { trailingPipeDecor.replace(it, "") }
                .trim()
            if (next == s || next.length < 2) return@repeat
            s = next
        }
        s = multiSpace.replace(s, " ").trim()
        return s.ifEmpty { raw.trim() }
    }

    /**
     * Cleans a category/group label: removes "UK | ", "EN - ", neatens ALL-CAPS groups.
     */
    fun cleanGroup(raw: String): String {
        if (raw == "All" || raw == "Favourites") return raw
        var s = asciiSuperscripts(raw).trim()
        repeat(3) {
            val next = s
                .let { leadingBracketCountry.replace(it, "") }
                .let { leadingPrefix.replace(it, "") }
                .let { leadingPipeDecor.replace(it, "") }
                .trim()
            if (next == s) return@repeat
            s = next
        }
        if (leadingUkSpace.containsMatchIn(s)) {
            val stripped = leadingUkSpace.replace(s, "").trim()
            if (stripped.length >= 2) s = stripped
        }
        s = trailingPipeDecor.replace(multiSpace.replace(s, " ").trim(), "").trim()
        if (s.isEmpty()) return raw.trim()

        // If the provider shouted the group in ALL CAPS, make it nice Title Case
        val letters = s.filter { it.isLetter() }
        if (letters.length >= 4 && letters.all { it.isUpperCase() }) {
            s = s.split(' ').joinToString(" ") { w ->
                val upper = w.uppercase()
                when {
                    upper in acronyms -> upper
                    w.length <= 2 && w.all { it.isLetterOrDigit() } -> upper
                    else -> w.lowercase().replaceFirstChar { it.uppercase() }
                }
            }
        }
        return s
    }

    /** Returns true if an audio track's language code or label looks like English. */
    fun isEnglishAudio(language: String?, label: String?): Boolean {
        val lang = language.orEmpty().trim().lowercase()
        if (lang == "en" || lang == "eng" || lang.startsWith("en-") || lang.startsWith("en_")) return true
        val lbl = label.orEmpty().trim().lowercase()
        if (lbl.isEmpty()) return false
        return Regex("""\b(english|eng|en|uk|us|usa|original)\b""").containsMatchIn(lbl)
    }

    private val englishMarker = Regex(
        """(^|[\s|:\-/\[\(])(EN|ENG|ENGLISH|UK|GB|US|USA|UK/US|EN/UK)([\s|:\-/\]\)]|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val foreignMarker = Regex(
        """(^|[\s|:\-/\[\(])(FR|FRE|FRENCH|VF|VOSTFR|DE|GER|GERMAN|DEUTSCH|ES|SPA|SPANISH|ESP|ESPANA|LAT|LATAM|CASTELLANO|IT|ITA|ITALIAN|ITALIA|PT|POR|PORTUGUESE|PORTUGAL|BR|BRAZIL|NL|DUT|DUTCH|NEDERLAND|BE|BELGIUM|PL|POL|POLISH|POLSKA|TR|TUR|TURKISH|TURK|AR|ARA|ARABIC|RU|RUS|RUSSIAN|RO|ROM|ROMANIAN|GR|GRE|GREEK|AL|ALB|ALBANIAN|BG|BUL|BULGARIAN|CZ|CZE|CZECH|SK|SLOVAK|HU|HUN|HUNGARIAN|SE|SWE|SWEDISH|SVERIGE|NO|NOR|NORWEGIAN|DK|DAN|DANISH|FI|FIN|FINNISH|NORDIC|SCANDI|EX-?YU|YUGO|BALKAN|HR|CRO|SR|SERB|BS|BOSNIAN|SI|SLOVENIAN|MK|MACEDONIAN|IN|IND|HINDI|PUNJABI|TAMIL|TELUGU|MALAYALAM|URDU|BENGALI|BOLLYWOOD|PAK|PAKISTAN|PK|IR|IRAN|PERSIAN|FARSI|IL|ISRAEL|HEBREW|KR|KOR|KOREAN|JP|JPN|JAPANESE|CN|CHI|CHINESE|TH|THAI|VN|VIETNAMESE|ID|INDONESIA|MY|MALAY|PH|FILIPINO|TAGALOG|AFRICA|NOLLYWOOD|AF|KU|KURDISH|SWISS|CH|AT|AUSTRIA|QC|QUEBEC|MX|MEXICO|ARAB|MULTI-?SUB|SUB-?[A-Z]{2})([\s|:\-/\]\)]|$)""",
        RegexOption.IGNORE_CASE,
    )

    /** True when [text] contains mostly non-Latin scripts (Arabic, Cyrillic, CJK, Hindi, Greek, etc.). */
    private fun hasNonLatinScript(text: String): Boolean {
        var nonLatin = 0
        var letters = 0
        for (ch in text) {
            if (ch.isLetter()) {
                letters++
                if (ch.code > 0x024F) nonLatin++
            }
        }
        return letters > 0 && nonLatin >= 2
    }

    /**
     * True if a film/series group or title looks English (not tagged as another
     * language and not written in a non-Latin script).
     */
    fun isEnglishGroup(group: String): Boolean {
        val g = asciiSuperscripts(group).trim()
        if (g.isEmpty() || g == "All" || g == "Favourites") return true
        if (hasNonLatinScript(g)) return false
        if (foreignMarker.containsMatchIn(g)) return false
        return true
    }

    fun isEnglishMedia(title: String, group: String): Boolean {
        val t = asciiSuperscripts(title).trim()
        val g = asciiSuperscripts(group).trim()
        if (hasNonLatinScript(t) || hasNonLatinScript(g)) return false
        if (foreignMarker.containsMatchIn(g) || foreignMarker.containsMatchIn(t)) return false
        return true
    }

    /** True when the title or group is explicitly tagged EN/UK/US (preferred for Home Top Picks). */
    fun hasExplicitEnglishTag(title: String, group: String): Boolean =
        englishMarker.containsMatchIn(asciiSuperscripts(group)) || englishMarker.containsMatchIn(asciiSuperscripts(title))
}
