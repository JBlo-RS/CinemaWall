package com.cinemawall.launcher.data

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RefreshRulesTests {
    private val h = 3600_000L

    @Test fun `CW-003 a refresh is due after 12 hours, never before`() {
        val t = 1_000_000_000_000L
        assertFalse(RefreshRules.isStale(t + 11 * h, t))
        assertTrue(RefreshRules.isStale(t + 13 * h, t))
        assertTrue(RefreshRules.isStale(t, 0L)) // never refreshed
        assertTrue(RefreshRules.isStale(t - h, t)) // clock went backwards
    }

    @Test fun `CW-003 the saved guide is read again before its 36 hour window runs out`() {
        val t = 1_000_000_000_000L
        assertFalse(RefreshRules.guideNeedsReparse(t + 6 * h, t))
        assertTrue(RefreshRules.guideNeedsReparse(t + 13 * h, t))
        assertFalse(RefreshRules.guideNeedsReparse(t + 40 * h, 0L)) // no guide at all
    }

    @Test fun `CW-005 any channels, films or series make a list usable`() {
        val c = Channel("c:a", "A", 1, null, "", "u", null, null)
        assertTrue(RefreshRules.isUsable(M3uParser.Result(listOf(c), emptyList(), emptyList(), null)))
        assertFalse(RefreshRules.isUsable(M3uParser.Result(emptyList(), emptyList(), emptyList(), "http://g")))
    }
}

class SetupFormTests {
    private fun check(body: String, savedM3u: Boolean = false, savedXt: Boolean = false) =
        SetupForm.check(SetupForm.decode(body)!!, "123456", savedM3u, savedXt)

    @Test fun `CW-009 the code from the TV is required`() {
        assertIs<SetupForm.Check.Bad>(check("pin=&src=m3u&m3u=http%3A%2F%2Fp%2Fget.php"))
        assertIs<SetupForm.Check.Bad>(check("pin=654321&src=m3u&m3u=http%3A%2F%2Fp%2Fget.php"))
        assertIs<SetupForm.Check.Ok>(check("pin=123456&src=m3u&m3u=http%3A%2F%2Fp%2Fget.php"))
    }

    @Test fun `CW-024 a malformed body is rejected rather than crashing`() {
        assertNull(SetupForm.decode("pin=12%zz"))
    }

    @Test fun `CW-024 addresses are checked before saving`() {
        assertIs<SetupForm.Check.Bad>(check("pin=123456&src=m3u&m3u=example.com%2Fget.php"))
        assertIs<SetupForm.Check.Bad>(check("pin=123456&src=m3u&m3u=http%3A%2F%2Fp&epg=guide.xml"))
        assertIs<SetupForm.Check.Bad>(check("pin=123456&src=xtream&server=&user=a&pass=b"))
    }

    @Test fun `blank boxes keep what is saved`() {
        val ok = check("pin=123456&src=xtream&server=&user=&pass=&epg=", savedXt = true)
        assertIs<SetupForm.Check.Ok>(ok)
        with(ok.form) {
            assertNull(server); assertNull(user); assertNull(pass); assertNull(epg)
            assertFalse(clearEpg)
        }
    }

    @Test fun `special characters in a password survive`() {
        val ok = check("pin=123456&src=xtream&server=http%3A%2F%2Fs%3A8080&user=me&pass=%20p%26%3D%23%C3%A9%20")
        assertIs<SetupForm.Check.Ok>(ok)
        assertEquals(" p&=#é ", ok.form.pass)
    }
}

class CrashGuardTests {
    @Test fun `CW-025 three crashes in two minutes is a crash loop`() {
        val t = 10_000_000L
        assertFalse(CrashGuard.isLooping(listOf(t - 1_000, t - 2_000), t))
        assertTrue(CrashGuard.isLooping(listOf(t - 1_000, t - 2_000, t - 3_000), t))
        assertFalse(CrashGuard.isLooping(listOf(t - 300_000, t - 400_000, t - 500_000), t))
    }

    @Test fun `logins are taken out of crash reports`() {
        val r = CrashGuard.redact("Failed http://h/get.php?username=bob&password=s3cret and http://h/live/bob/s3cret/1.ts")
        assertFalse(r.contains("s3cret"))
        assertFalse(r.contains("bob"))
    }
}

class EpisodeKeyTests {
    private val e = Episode("Pilot", 1, 2, "http://h/series/u/p/77.mkv", null)

    @Test fun `CW-019 episodes are keyed by series and number, and old keys still match`() {
        assertEquals("e:xs:9:1:2", episodeKey("xs:9", e))
        assertTrue(e.matches("xs:9", "e:xs:9:1:2"))
        assertTrue(e.matches("xs:9", "http://h/series/u/p/77.mkv")) // saved by older versions
        assertTrue(e.matches("xs:9", "e:http://h/series/u/p/77.mkv"))
        assertFalse(e.matches("xs:9", null))
        assertFalse(e.matches("xs:10", "e:xs:9:1:2"))
    }
}
