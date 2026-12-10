package com.cinemawall.launcher.data

import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

// The changes in 0.4.0 that keep big libraries out of memory.

private fun s(t: String) = ByteArrayInputStream(t.toByteArray(Charsets.UTF_8))

class StreamUrlTests {
    @Test fun `Xtream channels and films keep a short reference that plays with the current login`() {
        val x = Xtream("http://host:8080/", "me", "p@ss", hls = false)
        x.useForPlayback()
        val c = x.parseLive(s("""[{"stream_id":7,"name":"BBC One","num":1}]"""), emptyMap()).single()
        assertEquals("xt:live:7", c.stream)
        assertEquals("http://host:8080/live/me/p%40ss/7.ts", c.url)
        val v = x.parseVod(s("""[{"stream_id":9,"name":"Heat","container_extension":"mkv"}]"""), emptyMap()).single()
        assertEquals("http://host:8080/movie/me/p%40ss/9.mkv", v.url)

        // A new password or HLS setting applies to every channel without re-reading the list.
        Xtream("http://host:8080", "me", "new", hls = true).useForPlayback()
        assertEquals("http://host:8080/live/me/new/7.m3u8", c.url)
    }

    @Test fun `M3U addresses are used as they are`() {
        val c = M3uParser.parse(s("#EXTM3U\n#EXTINF:-1,A\nhttp://x/live/1.ts\n")).channels.single()
        assertEquals("http://x/live/1.ts", c.url)
    }
}

class StreamingTests {
    private val films = """[{"stream_id":1,"name":"A"},{"stream_id":2,"name":"B"},{"stream_id":1,"name":"A"}]"""

    @Test fun `films can be handed over one at a time`() {
        val seen = ArrayList<String>()
        Xtream("http://h", "u", "p", false).forEachVod(s(films), emptyMap()) { seen += it.id }
        assertEquals(listOf("xm:1", "xm:2", "xm:1"), seen) // duplicates are left to the database
        assertEquals(2, Xtream("http://h", "u", "p", false).parseVod(s(films), emptyMap()).size)
    }

    @Test fun `M3U films and series can go to a sink, or be skipped`() {
        val pl = "#EXTM3U\n#EXTINF:-1,News\nhttp://x/live/1.ts\n" +
            "#EXTINF:-1 group-title=\"Films\",Heat (1995)\nhttp://x/movie/u/p/2.mkv\n" +
            "#EXTINF:-1 group-title=\"Series\",Show S01E02\nhttp://x/series/u/p/3.mkv\n"
        val movies = ArrayList<Vod>()
        val series = ArrayList<Series>()
        val r = M3uParser.parse(s(pl), object : M3uParser.Sink {
            override fun movie(v: Vod) { movies += v }
            override fun series(s: Series) { series += s }
        })
        assertEquals(1, r.channels.size)
        assertTrue(r.movies.isEmpty() && r.series.isEmpty())
        assertEquals(1, r.movieCount)
        assertEquals(1, r.seriesCount)
        assertEquals("Heat (1995)", movies.single().title)
        assertEquals(1, series.single().episodeCount)
        assertTrue(RefreshRules.isUsable(r))

        val skipped = M3uParser.parse(s(pl), skipVod = true)
        assertEquals(1, skipped.channels.size)
        assertEquals(0, skipped.movieCount)
    }
}

class GuideMemoryTests {
    private fun time(ms: Long) =
        java.text.SimpleDateFormat("yyyyMMddHHmmss Z").apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(ms))

    @Test fun `descriptions go to the sink, not into memory, and titles are shared`() {
        val now = 1_700_000_000_000L
        val a = time(now)
        val b = time(now + 3600_000L)
        val c = time(now + 7200_000L)
        val xml = """<tv><channel id="a.uk"><display-name>A</display-name></channel>
            <programme channel="a.uk" start="$a" stop="$b"><title>News</title><desc>The headlines</desc></programme>
            <programme channel="a.uk" start="$b" stop="$c"><title>News</title></programme></tv>"""
        val ch = listOf(Channel("c:a", "A", 1, null, "", "u", "a.uk", null))
        val descs = ArrayList<Triple<String, Long, String>>()
        val epg = XmltvParser.parse(s(xml), ch, now = now) { id, start, d -> descs += Triple(id, start, d) }
        val progs = epg.getValue("c:a")
        assertEquals(2, progs.size)
        assertNull(progs[0].desc)
        assertSame(progs[0].title, progs[1].title)
        assertEquals(listOf(Triple("c:a", progs[0].start, "The headlines")), descs)
    }
}
