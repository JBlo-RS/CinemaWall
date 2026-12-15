package com.cinemawall.launcher.data

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DisplayNamesTests {

    @Test fun `cleanChannel strips UK prefixes and trailing quality tags`() {
        assertEquals("Sky Sports Main Event", DisplayNames.cleanChannel("UK: Sky Sports Main Event UHD 4K"))
        assertEquals("ITV 1", DisplayNames.cleanChannel("UK | ITV 1 ᴴᴱⱽᶜ"))
        assertEquals("BBC One", DisplayNames.cleanChannel("[UK] BBC One FHD 50FPS"))
        assertEquals("TNT Sports 1", DisplayNames.cleanChannel("UK TNT Sports 1 RAW BACKUP"))
        assertEquals("Channel 4", DisplayNames.cleanChannel("Channel 4 HD"))
    }

    @Test fun `cleanTitle strips EN and UK prefixes, years and quality tags`() {
        assertEquals("South Park", DisplayNames.cleanTitle("EN - South Park"))
        assertEquals("The Dark Knight", DisplayNames.cleanTitle("UK | The Dark Knight (2008) [4K]"))
        assertEquals("Heat", DisplayNames.cleanTitle("4K - Heat (1995) FHD"))
        assertEquals("Stranger Things", DisplayNames.cleanTitle("NF - Stranger Things"))
    }

    @Test fun `cleanGroup removes UK tags and formats ALL-CAPS nicely`() {
        assertEquals("Sports", DisplayNames.cleanGroup("UK | SPORTS"))
        assertEquals("Entertainment", DisplayNames.cleanGroup("UK: ENTERTAINMENT"))
        assertEquals("4K Movies", DisplayNames.cleanGroup("EN - 4K MOVIES"))
        assertEquals("Favourites", DisplayNames.cleanGroup("Favourites"))
        assertEquals("All", DisplayNames.cleanGroup("All"))
    }

    @Test fun `isEnglishAudio detects ISO codes and English labels`() {
        assertTrue(DisplayNames.isEnglishAudio("en", null))
        assertTrue(DisplayNames.isEnglishAudio("eng", null))
        assertTrue(DisplayNames.isEnglishAudio("en-GB", null))
        assertTrue(DisplayNames.isEnglishAudio("und", "English 5.1"))
        assertTrue(DisplayNames.isEnglishAudio(null, "Original Audio"))
        assertFalse(DisplayNames.isEnglishAudio("ru", "Russian"))
        assertFalse(DisplayNames.isEnglishAudio("und", "Track 1"))
    }

    @Test fun `Xtream parseMediaMeta extracts backdrop, rating, date and plot`() {
        val x = Xtream("http://example.com", "u", "p", false)
        val json = """
            {
              "info": {
                "backdrop_path": ["https://image.tmdb.org/t/p/w1280/abc.jpg"],
                "plot": "The Targaryen dynasty is at the absolute apex of its power.",
                "rating": "8.4",
                "releasedate": "2022-08-21",
                "genre": "Drama, Fantasy",
                "duration": "1h 02m"
              }
            }
        """.trimIndent()
        val m = x.parseMediaMeta(json)
        assertEquals("https://image.tmdb.org/t/p/w1280/abc.jpg", m.backdrop)
        assertEquals("8.4", m.rating)
        assertEquals("August 2022", m.releaseDate)
        assertEquals("Drama, Fantasy", m.genre)
        assertEquals("1h 02m", m.duration)
        assertTrue(m.plot!!.contains("Targaryen"))
    }

    @Test fun `isEnglishMedia keeps English titles and filters foreign tags and scripts`() {
        assertTrue(DisplayNames.isEnglishMedia("EN - South Park", "EN | Netflix Series"))
        assertTrue(DisplayNames.isEnglishMedia("UK | Heat (1995)", "UK Movies 4K"))
        assertTrue(DisplayNames.isEnglishMedia("Breaking Bad", "Netflix"))
        assertTrue(DisplayNames.hasExplicitEnglishTag("EN - South Park", "Series"))
        assertFalse(DisplayNames.isEnglishMedia("FR - Lupin", "FR | Series"))
        assertFalse(DisplayNames.isEnglishMedia("DE | Dark", "GERMAN SERIES"))
        assertFalse(DisplayNames.isEnglishMedia("TR - Kurulus Osman", "TURKISH"))
        assertFalse(DisplayNames.isEnglishMedia("AR - المسلسل", "ARABIC SERIES"))
        assertFalse(DisplayNames.isEnglishGroup("ES | PELICULAS 4K"))
        assertTrue(DisplayNames.isEnglishGroup("UK | NETFLIX SERIES"))
    }
}
