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

    fun parse(
        input: InputStream,
        channels: List<Channel>,
        hoursAhead: Int = 36,
    ): Map<String, List<Programme>> {
        val now = System.currentTimeMillis()
        val from = now - 3 * 3600_000L
        val to = now + hoursAhead * 3600_000L

        // Ways a guide entry can point at one of our channels.
        val byTvgId = HashMap<String, MutableList<Channel>>()
        val byName = HashMap<String, MutableList<Channel>>()
        for (c in channels) {
            c.tvgId?.let { byTvgId.getOrPut(it.lowercase()) { ArrayList() }.add(c) }
            byName.getOrPut(norm(c.name)) { ArrayList() }.add(c)
            c.tvgName?.let { byName.getOrPut(norm(it)) { ArrayList() }.add(c) }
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
                        val match = LinkedHashSet<Channel>()
                        byTvgId[id.lowercase()]?.let { match.addAll(it) }
                        names.forEach { n -> byName[norm(n)]?.let { match.addAll(it) } }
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
                            val targets = resolved[chId] ?: byTvgId[chId.lowercase()]
                            if (targets != null) {
                                val p = Programme(start, stop, title?.trim().orEmpty().ifBlank { "Untitled" }, desc?.trim())
                                for (c in targets) out.getOrPut(c.id) { ArrayList() }.add(p)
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

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")

    private val formatWithZone = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
    }
    private val formatUtc = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() =
            SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    }

    fun parseTime(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        val v = value.trim()
        return try {
            val digits = v.takeWhile { it.isDigit() }.take(14).padEnd(14, '0')
            val zone = v.substringAfter(' ', "").trim()
            if (zone.isNotEmpty()) formatWithZone.get()!!.parse("$digits $zone")?.time ?: 0L
            else formatUtc.get()!!.parse(digits)?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }
}
