package com.cinemawall.launcher.data

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Streams an XMLTV programme guide. Only programmes for channels in the
 * playlist, and only from a couple of hours ago to [hoursAhead] ahead, are
 * kept, so even very large guide files stay light on memory.
 */
object XmltvParser {

    /**
     * With [onDesc], descriptions are handed to it (channel id, start, text)
     * and left out of the returned programmes, which keeps them out of memory.
     */
    fun parse(
        input: InputStream,
        channels: List<Channel>,
        hoursAhead: Int = 36,
        now: Long = System.currentTimeMillis(),
        onDesc: ((channelId: String, start: Long, desc: String) -> Unit)? = null,
    ): Map<String, List<Programme>> {
        // The same titles ("News", "Live: …") repeat thousands of times; keep one copy of each.
        val titles = HashMap<String, String>()
        val from = now - 3 * 3600_000L
        val to = now + hoursAhead * 3600_000L

        // Ways a guide entry can point at one of our channels.
        val byTvgId = HashMap<String, MutableList<Channel>>()
        val byName = HashMap<String, MutableList<Channel>>()
        for (c in channels) {
            c.tvgId?.trim()?.ifEmpty { null }?.let { byTvgId.getOrPut(it.lowercase()) { ArrayList() }.add(c) }
            // A name that normalises to nothing (symbols only) must never match anything.
            norm(c.name).takeIf { it.isNotEmpty() }?.let { byName.getOrPut(it) { ArrayList() }.add(c) }
            c.tvgName?.let(::norm)?.takeIf { it.isNotEmpty() }?.let { byName.getOrPut(it) { ArrayList() }.add(c) }
        }
        // guide channel id -> our channels
        val resolved = HashMap<String, List<Channel>>()

        val out = HashMap<String, MutableList<Programme>>()
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        try {
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "channel" -> {
                        val id = parser.getAttributeValue(null, "id") ?: ""
                        val names = ArrayList<String>()
                        while (!(parser.next() == XmlPullParser.END_TAG && parser.name == "channel")) {
                            if (parser.eventType == XmlPullParser.END_DOCUMENT) break
                            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "display-name") {
                                names.add(parser.nextText())
                            }
                        }
                        // An exact tvg-id match wins; the display name is only a fallback.
                        val match = LinkedHashSet<Channel>()
                        byTvgId[id.trim().lowercase()]?.let { match.addAll(it) }
                        if (match.isEmpty()) {
                            names.forEach { n -> norm(n).takeIf { it.isNotEmpty() }?.let { k -> byName[k]?.let { match.addAll(it) } } }
                        }
                        if (match.isNotEmpty()) resolved[id] = match.toList()
                    }
                    "programme" -> {
                        val chId = parser.getAttributeValue(null, "channel") ?: ""
                        val start = parseTime(parser.getAttributeValue(null, "start"))
                        val stop = parseTime(parser.getAttributeValue(null, "stop"))
                        var title: String? = null
                        var desc: String? = null
                        while (!(parser.next() == XmlPullParser.END_TAG && parser.name == "programme")) {
                            if (parser.eventType == XmlPullParser.END_DOCUMENT) break
                            if (parser.eventType == XmlPullParser.START_TAG) {
                                when (parser.name) {
                                    "title" -> if (title == null) title = parser.nextText()
                                    "desc" -> if (desc == null) desc = parser.nextText()
                                }
                            }
                        }
                        if (stop > from && start < to && stop > start) {
                            val targets = resolved[chId] ?: byTvgId[chId.trim().lowercase()]
                            if (targets != null) {
                                val t = title?.trim().orEmpty().ifBlank { "Untitled" }.let { titles.getOrPut(it) { it } }
                                val d = desc?.trim()
                                val p = Programme(start, stop, t, if (onDesc == null) d else null)
                                for (c in targets) {
                                    out.getOrPut(c.id) { ArrayList() }.add(p)
                                    if (onDesc != null && !d.isNullOrEmpty()) onDesc(c.id, start, d)
                                }
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        } catch (_: Exception) {
            // A cut-off or malformed guide still gives us everything read so far.
        }
        return out.mapValues { (_, v) -> v.sortedBy { it.start }.distinctBy { it.start } }
    }

    private val nonAlnum = Regex("[^\\p{L}\\p{N}]")
    private val marks = Regex("\\p{M}+")

    /**
     * Name used to match guide channels to playlist channels: lower case,
     * accents removed, letters and digits of any script kept ("BBC One HD" →
     * "bbconehd", "Κανάλι Ένα" → "καναλιενα").
     */
    fun norm(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFKD)
            .replace(marks, "").replace(nonAlnum, "")

    private val formatUtc = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() =
            SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    }
    private val offsetRegex = Regex("""^([+-])(\d{2}):?(\d{2})$""")

    /**
     * XMLTV time, e.g. "20240101120000 +0100". The offset may also come
     * without the space ("…120000+0100"), with a colon ("+01:00"), as "Z",
     * or be missing (then UTC).
     */
    fun parseTime(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        val v = value.trim()
        return try {
            val raw = v.takeWhile { it.isDigit() }
            if (raw.length < 8) return 0L
            val digits = raw.take(14).padEnd(14, '0')
            val zone = v.substring(raw.length).trim()
            val utc = formatUtc.get()!!.parse(digits)?.time ?: return 0L
            val m = offsetRegex.find(zone) ?: return utc // "", "Z", "UTC", "GMT" or unknown
            val sign = if (m.groupValues[1] == "-") -1 else 1
            val minutes = m.groupValues[2].toInt() * 60 + m.groupValues[3].toInt()
            utc - sign * minutes * 60_000L
        } catch (_: Exception) {
            0L
        }
    }
}
