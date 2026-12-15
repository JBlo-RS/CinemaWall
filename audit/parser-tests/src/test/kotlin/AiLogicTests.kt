package com.cinemawall.launcher.data

import org.json.JSONObject
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiLogicTests {

    @Test fun `qualityBadge detects 4K, HEVC, FHD, HD and superscript tags`() {
        assertEquals("4K", AiLogic.qualityBadge("UK: Sky Sports Main Event 4K"))
        assertEquals("HEVC", AiLogic.qualityBadge("UK: ITV 1 ᴴᴱⱽᶜ"))
        assertEquals("FHD", AiLogic.qualityBadge("BBC One FHD"))
        assertEquals("HD", AiLogic.qualityBadge("Channel 4 ᴴᴰ"))
        assertEquals("", AiLogic.qualityBadge("Dave"))
    }

    @Test fun `normalizeTitle removes provider prefixes, years and quality tags`() {
        assertEquals("reservoir dogs", AiLogic.normalizeTitle("UK - Reservoir Dogs (1992) [4K]"))
        assertEquals("heat", AiLogic.normalizeTitle("EN | Heat 1995 FHD"))
        assertEquals("the usual suspects", AiLogic.normalizeTitle("4K: The Usual Suspects (1995)"))
    }

    @Test fun `pickBestMovie prefers clean UK FHD over foreign dubs and camrips`() {
        val candidates = listOf(
            Vod("1", "FR - Heat (1995) 4K", null, "French Movies", "s1", "1995", 1),
            Vod("2", "Heat (1995) HDCAM", null, "New Releases", "s2", "1995", 2),
            Vod("3", "UK - Heat (1995) FHD", null, "UK Movies", "s3", "1995", 3),
            Vod("4", "Heatwave (2022)", null, "Thriller", "s4", "2022", 4),
        )
        val best = AiLogic.pickBestMovie(candidates, "Heat", "1995", allowForeign = false)
        assertNotNull(best)
        assertEquals("3", best.id)

        // When unrelated titles are returned, returns null instead of a bad match
        val none = AiLogic.pickBestMovie(listOf(candidates[3]), "The Godfather", "1972")
        assertNull(none)
    }

    @Test fun `pickBestSeries matches clean English series`() {
        val list = listOf(
            Series("s1", "DE - Ozark", null, "German Series", emptyList(), 1, 10),
            Series("s2", "UK | Ozark 4K", null, "UK Series", emptyList(), 2, 44),
        )
        val best = AiLogic.pickBestSeries(list, "Ozark", allowForeign = false)
        assertEquals("s2", best?.id)
    }

    @Test fun `matchLiveChannels scores live EPG hits and deduplicates quality versions`() {
        val channels = listOf(
            Channel("c1", "UK: Sky Sports Main Event SD", 1, null, "UK Sport", "u1", null, null),
            Channel("c2", "UK: Sky Sports Main Event 4K", 2, null, "UK Sport", "u2", null, null),
            Channel("c3", "UK: BBC One HD", 3, null, "UK General", "u3", null, null),
        )
        val nowMap = mapOf(
            "c1" to Programme(0, 100, "Live Premier League: Liverpool v Arsenal", null),
            "c2" to Programme(0, 100, "Live Premier League: Liverpool v Arsenal", null),
            "c3" to Programme(0, 100, "BBC News at Six", null),
        )
        val hits = AiLogic.matchLiveChannels(
            channels = channels,
            nowByChannel = nowMap,
            nextByChannel = emptyMap(),
            keywords = listOf("liverpool", "premier league"),
            favIds = emptySet(),
            preferQuality = "4k",
        )
        assertEquals(1, hits.size)
        assertEquals("c2", hits.first().id)
    }

    @Test fun `selectLiveSnapshot puts favourites first and mixes groups`() {
        val channels = listOf(
            Channel("c1", "UK: Sky Sports 1 HD", 1, null, "Sport", "u1", null, null),
            Channel("c2", "UK: Sky Sports 2 HD", 2, null, "Sport", "u2", null, null),
            Channel("c3", "UK: Sky Cinema Action HD", 3, null, "Movies", "u3", null, null),
            Channel("c4", "UK: ITV 1 HEVC", 4, null, "General", "u4", null, null),
        )
        val nowMap = channels.associate { it.id to Programme(0, 100, "Show on ${it.name}", null) }
        val snap = AiLogic.selectLiveSnapshot(channels, nowMap, favIds = setOf("c4"), maxItems = 3)
        assertEquals("c4", snap.first().id)
        assertEquals(3, snap.size)
        assertTrue(snap.any { it.group == "Movies" })
    }

    @Test fun `parseGeminiEnvelope strips markdown fences and parses plan`() {
        val envelope = """
            {
              "candidates": [{
                "content": {
                  "parts": [{
                    "text": "```json\n{\"summary\":\"Sharp heist picks\",\"wants\":[\"movies\"],\"liveMode\":\"none\",\"liveKeywords\":[],\"moviePicks\":[{\"title\":\"Heat\",\"year\":\"1995\",\"reason\":\"Classic LA heist\"}],\"seriesPicks\":[]}\n```"
                  }]
                }
              }]
            }
        """.trimIndent()
        val obj = AiLogic.parseGeminiEnvelope(envelope)
        val plan = AiLogic.parsePlanJson(obj)
        assertEquals("Sharp heist picks", plan.summary)
        assertEquals(setOf("movies"), plan.wants)
        assertEquals("none", plan.liveMode)
        assertEquals(1, plan.moviePicks.size)
        assertEquals("Heat", plan.moviePicks.first().title)
    }

    @Test fun `parseLiveRankJson drops hallucinated IDs`() {
        val o = JSONObject(
            """{"summary":"Top live picks","picks":[{"id":"c1","reason":"Great match"},{"id":"fake","reason":"Nope"}]}"""
        )
        val ranked = AiLogic.parseLiveRankJson(o, setOf("c1"))
        assertEquals(1, ranked.picks.size)
        assertEquals("c1", ranked.picks.first().first)
    }

    @Test fun `normalizeServerUrl adds https and trims trailing slash`() {
        assertEquals("https://my-remote.vercel.app", AiLogic.normalizeServerUrl("my-remote.vercel.app/"))
        assertEquals("http://192.168.1.10:3000", AiLogic.normalizeServerUrl("http://192.168.1.10:3000/"))
        assertEquals("", AiLogic.normalizeServerUrl("   "))
    }

    @Test fun `SetupForm supports AI-only phone paste without touching IPTV fields`() {
        val fields = SetupForm.decode("pin=123456&ai_only=1&ai_url=https%3A%2F%2Fmy.vercel.app&ai_key=AIzaTestKey123456789012345")!!
        val res = SetupForm.check(fields, "123456", hasSavedM3u = false, hasSavedXtream = true)
        assertIs<SetupForm.Check.Ok>(res)
        assertEquals("https://my.vercel.app", res.form.aiUrl)
        assertEquals("AIzaTestKey123456789012345", res.form.aiKey)
        assertNull(res.form.server)
    }

    @Test fun `CrashGuard redacts Gemini API keys`() {
        val redacted = CrashGuard.redact("Error calling https://api.google.com/?key=AIzaSyAbCdEfGhIjKlMnOpQrStUvWxYz12345")
        assertFalse(redacted.contains("AbCdEfGhIj"))
    }
}
