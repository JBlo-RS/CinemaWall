package com.cinemawall.launcher.data

import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun s(t: String) = ByteArrayInputStream(t.toByteArray(Charsets.UTF_8))

private fun xmltvTime(ms: Long): String =
    java.text.SimpleDateFormat("yyyyMMddHHmmss Z").apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

class M3uTests {
    @Test fun `CW-016 UTF-8 BOM before the header keeps the guide address`() {
        val pl = "﻿#EXTM3U url-tvg=\"http://guide.example/epg.xml\"\n#EXTINF:-1 tvg-id=\"a\",A\nhttp://x/live/1.ts\n"
        assertEquals("http://guide.example/epg.xml", M3uParser.parse(s(pl)).headerEpgUrl)
    }

    @Test fun `CW-017 unquoted attributes are read`() {
        val c = M3uParser.parse(s("#EXTM3U\n#EXTINF:-1 tvg-id=bbc1.uk group-title=News,BBC One\nhttp://x/1.ts\n")).channels.single()
        assertEquals("BBC One", c.name)
        assertEquals("bbc1.uk", c.tvgId)
        assertEquals("News", c.group)
    }

    @Test fun `commas inside quoted attributes don't cut the name`() {
        val c = M3uParser.parse(s("#EXTM3U\n#EXTINF:-1 group-title=\"News, UK\" tvg-id=\"a\",Sky News, Live\nhttp://x/1.ts\n")).channels.single()
        assertEquals("Sky News, Live", c.name)
        assertEquals("News, UK", c.group)
    }

    @Test fun `a name containing key=value is not taken for an attribute`() {
        val c = M3uParser.parse(s("#EXTM3U\n#EXTINF:-1 tvg-id=\"a\",Q=A Live\nhttp://x/1.ts\n")).channels.single()
        assertEquals("Q=A Live", c.name)
        assertEquals("a", c.tvgId)
    }

    @Test fun `CRLF line endings parse`() {
        val r = M3uParser.parse(s("#EXTM3U\r\n#EXTINF:-1 tvg-id=\"a\" group-title=\"News\",A, the channel\r\nhttp://x/1.ts\r\n"))
        assertEquals("A, the channel", r.channels.single().name)
        assertEquals("News", r.channels.single().group)
    }

    @Test fun `CW-005 an HTML error page is not a usable playlist`() {
        val r = M3uParser.parse(s("<html><body>Account expired</body></html>"))
        assertEquals(false, RefreshRules.isUsable(r))
    }

    @Test fun `duplicate names get unique ids`() {
        val pl = "#EXTM3U\n#EXTINF:-1,Sky News\nhttp://a/1.ts\n#EXTINF:-1,Sky News\nhttp://b/2.ts\n"
        assertEquals(listOf("c:Sky News", "c:Sky News#2"), M3uParser.parse(s(pl)).channels.map { it.id })
    }

    @Test fun `CW-018 a live group named Movies stays live when the address looks live`() {
        val pl = "#EXTM3U\n#EXTINF:-1 group-title=\"UK | Sky Movies\",Sky Cinema Premiere\nhttp://host:8080/user/pass/1234\n" +
            "#EXTINF:-1 group-title=\"Movies\",Film (2020)\nhttp://host:8080/movie/user/pass/99.mkv\n"
        val r = M3uParser.parse(s(pl))
        assertEquals(listOf("Sky Cinema Premiere"), r.channels.map { it.name })
        assertEquals(listOf("Film (2020)"), r.movies.map { it.title })
    }

    @Test fun `CW-019 film ids don't depend on the address`() {
        fun id(url: String) = M3uParser.parse(s("#EXTM3U\n#EXTINF:-1 group-title=\"Films\",Heat (1995)\n$url\n")).movies.single().id
        assertEquals(id("http://p/movie/u/tokenA/1.mp4"), id("http://p/movie/u/tokenB/1.mp4"))
    }
}

class XmltvTests {
    private val ch = listOf(Channel("c:a", "A", 1, null, "", "u", "a.uk", null))

    @Test fun `offset with a space is honoured`() {
        assertEquals(1704106800000L, XmltvParser.parseTime("20240101120000 +0100")) // 11:00Z
    }

    @Test fun `CW-015 offset without a space or with a colon is honoured`() {
        assertEquals(1704106800000L, XmltvParser.parseTime("20240101120000+0100"))
        assertEquals(1704106800000L, XmltvParser.parseTime("20240101120000 +01:00"))
        assertEquals(1704117600000L, XmltvParser.parseTime("20240101120000 -0200")) // 14:00Z
    }

    @Test fun `missing offset or Z means UTC`() {
        assertEquals(1704110400000L, XmltvParser.parseTime("20240101120000"))
        assertEquals(1704110400000L, XmltvParser.parseTime("20240101120000 Z"))
        assertEquals(1704110400000L, XmltvParser.parseTime("202401011200 +0000")) // minutes only
    }

    @Test fun `garbage times are 0`() {
        assertEquals(0L, XmltvParser.parseTime("soon"))
        assertEquals(0L, XmltvParser.parseTime(null))
    }

    @Test fun `truncated guide keeps what was read`() {
        val now = System.currentTimeMillis()
        val xml = """<?xml version="1.0"?><tv><channel id="a.uk"><display-name>A</display-name></channel>
<programme start="${xmltvTime(now - 600_000)}" stop="${xmltvTime(now + 600_000)}" channel="a.uk"><title>Now</title></programme>
<programme start="${xmltvTime(now + 600_000)}" stop="${xmltvTime(now + 1_200_000)}" channel="a.uk"><title>Next</ti"""
        assertEquals(listOf("Now"), XmltvParser.parse(s(xml), ch)["c:a"]?.map { it.title })
    }

    @Test fun `duplicate programmes with the same start are dropped`() {
        val now = System.currentTimeMillis()
        val p = """<programme start="${xmltvTime(now)}" stop="${xmltvTime(now + 3_600_000)}" channel="a.uk"><title>X</title></programme>"""
        assertEquals(1, XmltvParser.parse(s("<tv>$p$p</tv>"), ch)["c:a"]?.size)
    }

    @Test fun `CW-008 non-Latin names match only their own channel`() {
        val chans = listOf(
            Channel("c:1", "Κανάλι Ένα", 1, null, "", "u1", null, null),
            Channel("c:2", "Κανάλι Δύο", 2, null, "", "u2", null, null),
            Channel("c:3", "قناة", 3, null, "", "u3", null, null),
            Channel("c:4", "★★★★", 4, null, "", "u4", null, null),
        )
        val now = System.currentTimeMillis()
        val xml = """<tv><channel id="one.gr"><display-name>Κανάλι ΈΝΑ</display-name></channel>
<channel id="sym"><display-name>----</display-name></channel>
<programme start="${xmltvTime(now - 60_000)}" stop="${xmltvTime(now + 3_600_000)}" channel="one.gr"><title>News</title></programme>
<programme start="${xmltvTime(now - 60_000)}" stop="${xmltvTime(now + 3_600_000)}" channel="sym"><title>Nope</title></programme></tv>"""
        assertEquals(setOf("c:1"), XmltvParser.parse(s(xml), chans).keys)
    }

    @Test fun `a tvg-id match wins over a name match`() {
        val chans = listOf(
            Channel("c:bbc", "BBC One", 1, null, "", "u1", "bbcone.uk", null),
            Channel("c:other", "BBC One HD", 2, null, "", "u2", "bbconehd.uk", null),
        )
        val now = System.currentTimeMillis()
        val xml = """<tv><channel id="bbcone.uk"><display-name>BBC One HD</display-name></channel>
<programme start="${xmltvTime(now - 60_000)}" stop="${xmltvTime(now + 3_600_000)}" channel="bbcone.uk"><title>News</title></programme></tv>"""
        assertEquals(setOf("c:bbc"), XmltvParser.parse(s(xml), chans).keys)
    }

    @Test fun `norm keeps letters of every script and drops accents and symbols`() {
        assertEquals("bbconehd", XmltvParser.norm("BBC One HD"))
        assertEquals("καναλιενα", XmltvParser.norm("Κανάλι Ένα"))
        assertEquals("", XmltvParser.norm("★ — ★"))
    }
}

class XtreamTests {
    private val x = Xtream("example.com:8080/player_api.php", "us er", "p&ss/#", hls = false)

    @Test fun `server and credentials are normalised and encoded`() {
        assertEquals("http://example.com:8080", x.base)
        assertTrue(x.api().contains("username=us%20er&password=p%26ss%2F%23"))
        assertEquals("http://example.com:8080/live/us%20er/p%26ss%2F%23/7.ts", x.liveUrl("7"))
    }

    @Test fun `CW-010 duplicate stream ids are dropped`() {
        val json = """[{"stream_id":5,"name":"A","category_id":"1"},{"stream_id":5,"name":"A","category_id":"2"},{"stream_id":6,"name":"B"}]"""
        assertEquals(listOf("x:5", "x:6"), x.parseLive(s(json), mapOf("1" to "UK", "2" to "Sports")).map { it.id })
        assertEquals(1, x.parseVod(s("""[{"stream_id":9,"name":"F"},{"stream_id":9,"name":"F"}]"""), emptyMap()).size)
        assertEquals(1, x.parseSeries(s("""[{"series_id":3,"name":"S"},{"series_id":3,"name":"S"}]"""), emptyMap()).size)
    }

    @Test fun `CW-005 an error object instead of a list gives nothing, and is not usable`() {
        val live = x.parseLive(s("""{"user_info":{"auth":0}}"""), emptyMap())
        assertEquals(false, RefreshRules.isUsable(M3uParser.Result(live, emptyList(), emptyList(), null)))
    }

    @Test fun `expired account is rejected`() {
        assertEquals(false, x.parseAccount("""{"user_info":{"auth":1,"status":"Expired","exp_date":"1600000000"}}""").ok)
    }

    @Test fun `episodes keyed by season object parse`() {
        val eps = x.parseEpisodes("""{"episodes":{"2":[{"id":"9","episode_num":"1","container_extension":"mkv"}],"1":[{"id":"8","episode_num":2}]}}""")
        assertEquals(listOf(1 to 2, 2 to 1), eps.map { it.season to it.episode })
        assertTrue(eps[1].url.endsWith("/9.mkv"))
    }

    @Test fun `CW-019 saved film and episode links are rebuilt with the current login`() {
        val now = Xtream("new.example.com", "me", "newpass", hls = false)
        assertEquals("http://new.example.com/movie/me/newpass/42.mkv", now.refreshVodUrl("http://old.example.com:80/movie/me/oldpass/42.mkv"))
        assertEquals("http://new.example.com/series/me/newpass/7.mp4", now.refreshVodUrl("http://old/series/me/oldpass/7.mp4"))
        assertNull(now.refreshVodUrl("http://cdn.example.com/films/heat.mp4"))
    }
}
