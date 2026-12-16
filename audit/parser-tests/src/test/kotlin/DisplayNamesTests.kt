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

    @Test fun `NetflixTop10Parser parses Tudum HTML and filters kids clutter`() {
        val sample = """
            <div data-uia="top10-card-logo"><img src="https://dnm.nflximg.net/logo.png" alt="Black Doves: Season 2"/></div>
            "storyArt":{"urls":[{"height":675,"url":"https://dnm.nflximg.net/bd.jpg","width":1200}]},
            "top10Video":{"__typename":"Top10PulseVideo","title":"Black Doves: Season 2","videoId":81775952,"shortSynopsis":"Spy thriller in London.","runtimeSeconds":null,"releaseYear":2026,"parentShow":{"__typename":"Top10PulseVideo","title":"Black Doves"},"number":2,"maturityRating":"15"}
        """.trimIndent()
        val parsed = NetflixTop10Parser.parseTudumHtml(sample)
        assertEquals(1, parsed.size)
        assertEquals("Black Doves", parsed[0].searchTitle)
        assertEquals("https://dnm.nflximg.net/bd.jpg", parsed[0].backdrop)
        assertEquals("https://dnm.nflximg.net/logo.png", parsed[0].logo)
        assertEquals("2026", parsed[0].year)
        assertEquals("15", parsed[0].rating)

        assertFalse(NetflixTop10Parser.isHomeFriendly("Cocomelon", "EN | Kids"))
        assertFalse(NetflixTop10Parser.isHomeFriendly("Danny Go!", "Series"))
        assertFalse(NetflixTop10Parser.isHomeFriendly("UFC 310", "Sports PPV"))
        assertTrue(NetflixTop10Parser.isHomeFriendly("Black Doves", "EN | Netflix Series"))
    }

    @Test fun `NetflixTop10Parser parses TMDB chart JSON with separate movies and series`() {
        val json = """
            {
              "ok": true,
              "source": "tmdb",
              "movies": [
                {
                  "rank": 1,
                  "title": "Dune: Part Two",
                  "searchTitle": "Dune: Part Two",
                  "synopsis": "Paul Atreides unites with the Fremen.",
                  "year": "2024",
                  "releaseDate": "March 2024",
                  "rating": "8.2",
                  "backdrop": "https://image.tmdb.org/t/p/w1280/dune.jpg",
                  "logo": "https://image.tmdb.org/t/p/w500/dune-logo.png"
                }
              ],
              "series": [
                {
                  "rank": 1,
                  "title": "The Acolyte",
                  "searchTitle": "The Acolyte",
                  "synopsis": "An investigation into a shocking crime spree.",
                  "year": "2024",
                  "releaseDate": "June 2024",
                  "rating": "6.0",
                  "backdrop": "https://image.tmdb.org/t/p/w1280/acolyte.jpg",
                  "logo": "https://image.tmdb.org/t/p/w500/acolyte-logo.png"
                }
              ]
            }
        """.trimIndent()
        val chart = NetflixTop10Parser.parseChartJson(json)
        assertEquals("tmdb", chart.source)
        assertEquals(1, chart.movies.size)
        assertEquals(1, chart.series.size)
        assertEquals("Dune: Part Two", chart.movies[0].title)
        assertEquals("March 2024", chart.movies[0].releaseDate)
        assertEquals("8.2", chart.movies[0].rating)
        assertEquals("https://image.tmdb.org/t/p/w500/dune-logo.png", chart.movies[0].logo)
        assertEquals("The Acolyte", chart.series[0].title)
        assertEquals("June 2024", chart.series[0].releaseDate)
        assertEquals("https://image.tmdb.org/t/p/w1280/acolyte.jpg", chart.series[0].backdrop)
    }

    @Test fun `NetflixTop10Parser parses rich TMDB detail JSON with cast and trailer`() {
        val json = """
            {
              "ok": true,
              "tmdbId": 1368337,
              "title": "The Odyssey",
              "synopsis": "After the Trojan War, Odysseus faces a dangerous voyage back to Ithaca.",
              "director": "Christopher Nolan",
              "genres": "Action • Adventure • Drama",
              "releaseDate": "17 July 2026",
              "rating": "8.4",
              "runtime": "2h 53m",
              "countries": "United Kingdom, United States",
              "backdrop": "https://image.tmdb.org/t/p/w1280/odyssey.jpg",
              "logo": "https://image.tmdb.org/t/p/w500/odyssey-logo.png",
              "trailerKey": "dQw4w9WgXcQ",
              "cast": [
                { "name": "Matt Damon", "character": "Odysseus", "photo": "https://image.tmdb.org/t/p/w185/matt.jpg" },
                { "name": "Tom Holland", "character": "Telemachus", "photo": "" }
              ]
            }
        """.trimIndent()
        val detail = NetflixTop10Parser.parseDetailJson(json)!!
        assertEquals(1368337, detail.tmdbId)
        assertEquals("Christopher Nolan", detail.director)
        assertEquals("17 July 2026", detail.releaseDate)
        assertEquals("8.4", detail.rating)
        assertEquals("2h 53m", detail.runtime)
        assertEquals("dQw4w9WgXcQ", detail.trailerKey)
        assertEquals(2, detail.cast.size)
        assertEquals("Matt Damon", detail.cast[0].name)
        assertEquals("Tom Holland", detail.cast[1].name)
    }
}
