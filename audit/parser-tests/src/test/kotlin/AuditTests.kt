package com.cinemawall.launcher.data

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.io.ByteArrayInputStream
import java.util.TimeZone

private fun s(t: String) = ByteArrayInputStream(t.toByteArray(Charsets.UTF_8))

class M3uTests {
    @Test fun `CW-016 UTF-8 BOM hides the header guide url`() {
        val pl = "﻿#EXTM3U url-tvg=\"http://guide.example/epg.xml\"\n#EXTINF:-1 tvg-id=\"a\",A\nhttp://x/live/1.ts\n"
        val r = M3uParser.parse(s(pl))
        println("BOM: headerEpgUrl=${r.headerEpgUrl} channels=${r.channels.size}")
        assertNull(r.headerEpgUrl, "observed: header guide url is lost when the file starts with a BOM")
        val r2 = M3uParser.parse(s(pl.removePrefix("﻿")))
        assertEquals("http://guide.example/epg.xml", r2.headerEpgUrl)
    }

    @Test fun `CW-017 unquoted attributes are ignored`() {
        val r = M3uParser.parse(s("#EXTM3U\n#EXTINF:-1 tvg-id=bbc1.uk group-title=News,BBC One\nhttp://x/1.ts\n"))
        val c = r.channels.single()
        println("unquoted: name='${c.name}' tvgId=${c.tvgId} group='${c.group}'")
        assertNull(c.tvgId)
    }

    @Test fun `CRLF line endings parse`() {
        val r = M3uParser.parse(s("#EXTM3U\r\n#EXTINF:-1 tvg-id=\"a\" group-title=\"News\",A, the channel\r\nhttp://x/1.ts\r\n"))
        assertEquals("A, the channel", r.channels.single().name)
        assertEquals("News", r.channels.single().group)
    }

    @Test fun `CW-005 HTML error page parses as an empty playlist (no validation)`() {
        val r = M3uParser.parse(s("<html><body>Account expired</body></html>"))
        assertEquals(0, r.channels.size + r.movies.size + r.series.size)
    }

    @Test fun `duplicate names get unique ids that depend on order`() {
        val pl = "#EXTM3U\n#EXTINF:-1,Sky News\nhttp://a/1.ts\n#EXTINF:-1,Sky News\nhttp://b/2.ts\n"
        val ids = M3uParser.parse(s(pl)).channels.map { it.id }
        println("dup ids: $ids")
        assertEquals(listOf("c:Sky News", "c:Sky News#2"), ids)
    }

    @Test fun `CW-018 live group containing 'Movies' is classified as films`() {
        val pl = "#EXTM3U\n#EXTINF:-1 group-title=\"UK | Sky Movies\",Sky Cinema Premiere\nhttp://host:8080/user/pass/1234\n"
        val r = M3uParser.parse(s(pl))
        println("classification: channels=${r.channels.size} movies=${r.movies.size}")
        assertEquals(1, r.movies.size)
    }
}

class XmltvTests {
    private val ch = listOf(Channel("c:a", "A", 1, null, "", "u", "a.uk", null))

    @Test fun `offset with a space is honoured`() {
        assertEquals(1704106800000L, XmltvParser.parseTime("20240101120000 +0100")) // 11:00Z
    }

    @Test fun `CW-015 offset without a space is ignored and treated as UTC`() {
        val t = XmltvParser.parseTime("20240101120000+0100")
        println("no-space offset -> $t (expected 1704106800000)")
        assertEquals(1704110400000L, t, "observed: parsed as 12:00Z, one hour late")
    }

    @Test fun `missing offset uses UTC`() {
        assertEquals(1704110400000L, XmltvParser.parseTime("20240101120000"))
    }

    @Test fun `truncated guide keeps what was read`() {
        val now = System.currentTimeMillis()
        fun f(ms: Long) = java.text.SimpleDateFormat("yyyyMMddHHmmss Z").apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))
        val xml = """<?xml version="1.0"?><tv><channel id="a.uk"><display-name>A</display-name></channel>
<programme start="${f(now - 600_000)}" stop="${f(now + 600_000)}" channel="a.uk"><title>Now</title></programme>
<programme start="${f(now + 600_000)}" stop="${f(now + 1_200_000)}" channel="a.uk"><title>Next</ti"""
        val epg = XmltvParser.parse(s(xml), ch)
        println("truncated: ${epg["c:a"]?.map { it.title }}")
        assertEquals(listOf("Now"), epg["c:a"]?.map { it.title })
    }

    @Test fun `overlapping duplicates with same start are deduped`() {
        val now = System.currentTimeMillis()
        fun f(ms: Long) = java.text.SimpleDateFormat("yyyyMMddHHmmss Z").apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))
        val p = """<programme start="${f(now)}" stop="${f(now + 3_600_000)}" channel="a.uk"><title>X</title></programme>"""
        val epg = XmltvParser.parse(s("<tv>$p$p</tv>"), ch)
        assertEquals(1, epg["c:a"]?.size)
    }
}

class XtreamTests {
    private val x = Xtream("example.com:8080/player_api.php", "us er", "p&ss/#", hls = false)

    @Test fun `server and credentials are normalised and encoded`() {
        assertEquals("http://example.com:8080", x.base)
        println("api=${x.api("get_live_streams").replace(Regex("password=[^&]+"), "password=<redacted>")}")
        assertTrue(x.api().contains("username=us%20er&password=p%26ss%2F%23"))
        assertEquals("http://example.com:8080/live/us%20er/p%26ss%2F%23/7.ts", x.liveUrl("7"))
    }

    @Test fun `CW-010 duplicate stream ids produce duplicate channel ids`() {
        val json = """[{"stream_id":5,"name":"A","category_id":"1"},{"stream_id":5,"name":"A","category_id":"2"}]"""
        val ids = x.parseLive(s(json), mapOf("1" to "UK", "2" to "Sports")).map { it.id }
        println("xtream ids: $ids")
        assertEquals(2, ids.size); assertEquals(1, ids.distinct().size)
    }

    @Test fun `CW-005 error object instead of array yields an empty list silently`() {
        assertEquals(0, x.parseLive(s("""{"user_info":{"auth":0}}"""), emptyMap()).size)
    }

    @Test fun `expired account is rejected`() {
        val a = x.parseAccount("""{"user_info":{"auth":1,"status":"Expired","exp_date":"1600000000"}}""")
        assertEquals(false, a.ok)
    }

    @Test fun `episodes keyed by season object parse`() {
        val eps = x.parseEpisodes("""{"episodes":{"2":[{"id":"9","episode_num":"1","container_extension":"mkv"}],"1":[{"id":"8","episode_num":2}]}}""")
        assertEquals(listOf(1 to 2, 2 to 1), eps.map { it.season to it.episode })
        assertTrue(eps[1].url.endsWith("/9.mkv"))
    }
}
