package com.cinemawall.launcher.data

import org.junit.Test
import kotlin.test.assertEquals
import java.io.ByteArrayInputStream
import java.util.TimeZone

class NonLatinTest {
    @Test fun `CW-008 non-Latin names all normalise to the same key and share one guide`() {
        val chans = listOf(
            Channel("c:1", "Κανάλι Ένα", 1, null, "", "u1", null, null),
            Channel("c:2", "Κανάλι Δύο", 2, null, "", "u2", null, null),
            Channel("c:3", "قناة", 3, null, "", "u3", null, null),
        )
        val now = System.currentTimeMillis()
        fun f(ms: Long) = java.text.SimpleDateFormat("yyyyMMddHHmmss Z").apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))
        val xml = """<tv><channel id="one.gr"><display-name>Κανάλι Ένα</display-name></channel>
<programme start="${f(now - 60_000)}" stop="${f(now + 3_600_000)}" channel="one.gr"><title>News</title></programme></tv>"""
        val epg = XmltvParser.parse(ByteArrayInputStream(xml.toByteArray()), chans)
        println("non-Latin: channels with guide = ${epg.keys.sorted()}")
        assertEquals(setOf("c:1", "c:2", "c:3"), epg.keys, "observed: one guide channel attached to every non-Latin channel")
    }
}
