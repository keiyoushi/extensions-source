package keiyoushi.utils

import keiyoushi.source.model.SManga
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DescriptionTest {
    private val full: MangaDescription.() -> Unit = {
        rating(90, votes = 10)
        info("2021", "Manhwa")
        description("Synopsis")
        field("Publisher", "Pub")
        altTitles(listOf("A", " B ", "A", "", "Title"))
        links(listOf("Site" to "https://site.test/x", "MAL" to null))
    }

    private fun manga(block: MangaDescription.() -> Unit) = SManga.create().apply {
        title = "Title"
        describe("en", block)
    }

    private fun SManga.details() = listOf(rating, altTitles, trackers, externalLinks, originalLanguage)

    private fun SManga.Rating?.text() = this?.let { "${it.score} ${it.votes}" }

    private fun List<SManga.ExternalLink>.text() = map { "${it.label} ${it.url} ${it.language}" }

    @Test
    fun `describe prints the text and sets the details`() {
        val manga = manga(full)
        assertEquals("2021 · Manhwa\n\nSynopsis\n\n**Publisher:** Pub", manga.description)
        assertEquals("90 10", manga.rating.text())
        assertEquals(listOf("A", "B"), manga.altTitles)
        assertEquals(listOf("Site https://site.test/x null"), manga.externalLinks.text())
    }

    @Test
    fun `an app without the members gets them in the description`() {
        val manga = manga(full).apply {
            trackers = trackersOf(SManga.Tracker.AniList to 1)
            originalLanguage = "ko"
        }
        assertEquals(
            "★★★★✬ 9 (10)\n\n2021 · Manhwa\n\nSynopsis\n\n**Publisher:** Pub\n\n**Original Language:** Korean\n\n" +
                "**Alternative Names:**\n- A\n- B\n\n**Trackers:**\n- [AniList](https://anilist.co/manga/1)\n\n**Links:**\n- [Site](https://site.test/x)",
            manga.fallbackDescription { false },
        )
        assertEquals(manga.description, manga.fallbackDescription { true })
    }

    @Test
    fun `left out members stay out of the description`() {
        val manga = manga(full).apply { fallbackLeavesOut = setOf("altTitles", "rating") }
        assertEquals("2021 · Manhwa\n\nSynopsis\n\n**Publisher:** Pub\n\n**Links:**\n- [Site](https://site.test/x)", manga.fallbackDescription { false })
    }

    @Test
    fun `a rating is shown out of ten`() {
        val manga = SManga.create().apply { rating = SManga.Rating(87) }
        assertEquals("★★★★✬ 8.7", manga.fallbackDescription { false })
        assertNull(manga.fallbackDescription { true })
    }

    @Test
    fun `a left out rating shows no rating line`() {
        val manga = manga(full).apply { fallbackLeavesOut = setOf("rating") }
        assertEquals("2021 · Manhwa", manga.fallbackDescription { false }!!.substringBefore("\n\n"))
    }

    @Test
    fun `members printed in place are left out of the fallback`() {
        val manga = manga { altTitles(listOf("A"), inPlace = true) }
        assertEquals(setOf("altTitles"), manga.fallbackLeavesOut)
        assertEquals(listOf("A"), manga.altTitles)
    }

    @Test
    fun `tracker pages are read on every host`() {
        assertEquals(SManga.Tracker.Kitsu to "x", trackerOf("https://kitsu.app/manga/x"))
        assertEquals(SManga.Tracker.MangaBaka to "5", trackerOf("https://mangabaka.org/5"))
        assertEquals(SManga.Tracker.AnimePlanet to "berserk", trackerOf("https://www.anime-planet.com/manga/berserk"))
        assertEquals(SManga.Tracker.NovelUpdates to "x", trackerOf("https://www.novelupdates.com/series/x/"))
        assertEquals(SManga.Tracker.Comick to "yho6piZ9", trackerOf("https://comick.dev/comic/yho6piZ9"))
        assertEquals(SManga.Tracker.Bangumi to "1", trackerOf("https://bgm.tv/subject/1"))
        assertEquals(SManga.Tracker.Hikka to "x", trackerOf("https://hikka.io/manga/x"))
        assertNull(trackerOf("https://anilist.co/anime/1"))
    }

    @Test
    fun `trackers are set by key`() {
        val manga = manga {
            trackers(SManga.Tracker.AniList to 30002, SManga.Tracker.MangaUpdates to "12345", SManga.Tracker.Kitsu to " ")
            links(listOf("MAL" to "https://myanimelist.net/manga/2/Berserk", "MU" to "https://www.mangaupdates.com/series/abc"))
        }
        assertEquals(mapOf(SManga.Tracker.AniList to "30002", SManga.Tracker.MangaUpdates to "12345", SManga.Tracker.MyAnimeList to "2"), manga.trackers)
        assertNull(manga.description)
    }

    @Test
    fun `links are one flat list with their language`() {
        val manga = manga {
            links(listOf("Daum" to "https://webtoon.kakao.com/x"), language = "ko")
            links(listOf("English" to "https://tapas.io/x", "Daum again" to "https://webtoon.kakao.com/x"), language = "en")
        }
        assertEquals(listOf("Daum", "English"), manga.externalLinks.map { it.label })
        assertEquals(listOf("ko", "en"), manga.externalLinks.map { it.language })
    }

    @Test
    fun `nothing added leaves the details alone`() {
        val manga = SManga.create().apply {
            altTitles = listOf("Set before")
            describe("en") { description("Synopsis") }
        }
        assertEquals(listOf("Set before"), manga.altTitles)
        assertEquals("Synopsis", manga.description)
    }

    @Test
    fun `set without printing`() {
        val manga = SManga.create().apply {
            rating = SManga.Rating(80, 3)
            externalLinks = linksOf(listOf("Store" to "https://store.test/x", "Bad" to "ftp://x"), language = "not a tag")
            trackers = trackersOf(SManga.Tracker.AniList to 1, SManga.Tracker.AniList to 2, SManga.Tracker.Kitsu to "berserk")
        }
        assertEquals("80 3", manga.rating.text())
        assertEquals("★★★★☆ 8 (3)", manga.fallbackDescription { false }!!.substringBefore("\n"))
        assertEquals(listOf("Store https://store.test/x null"), manga.externalLinks.text())
        assertEquals(mapOf(SManga.Tracker.AniList to "1", SManga.Tracker.Kitsu to "berserk"), manga.trackers)
    }

    @Test
    fun `a rating outside its scale is not set`() {
        assertNull(manga { rating(120) }.rating)
        assertEquals(91, manga { rating(percentOf(9.1f, max = 10)) }.rating!!.score)
        assertNull(percentOf(12, max = 10))
    }

    @Test
    fun `separators are dropped at the ends and doubled`() {
        assertEquals(
            "A\n\n---\n\nB",
            manga {
                separator()
                description("A")
                separator()
                separator()
                description("B")
                separator()
            }.description,
        )
    }

    @Test
    fun `original language is set from a tag`() {
        assertEquals("ko", manga { originalLanguage("ko") }.originalLanguage)
        assertNull(manga { originalLanguage("not a tag") }.originalLanguage)
    }

    @Test
    fun `stored details are kept where the refresh has none`() {
        val stored = manga(full).apply {
            trackers = mapOf(SManga.Tracker.AniList to "1")
            sexualContent = SManga.SexualContent.Erotic
            originalLanguage = "ja"
        }
        val fresh = SManga.create().apply { externalLinks = listOf(SManga.ExternalLink("New", "https://new.test")) }
        fresh.keepDetailsOf(stored)
        assertEquals(stored.rating.text(), fresh.rating.text())
        assertEquals(stored.altTitles, fresh.altTitles)
        assertEquals(stored.trackers, fresh.trackers)
        assertEquals(listOf("New https://new.test null"), fresh.externalLinks.text())
        assertEquals(SManga.SexualContent.Erotic, fresh.sexualContent)
        assertEquals("ja", fresh.originalLanguage)
        assertEquals(manga(full).details().size, fresh.details().size)
    }

    @Test
    fun `helpers read site values`() {
        assertEquals(SManga.SexualContent.Erotic, sexualContentOf("erotica"))
        assertNull(sexualContentOf("adult"))
        assertEquals("pt-BR", languageTagOf("pt-br"))
        assertNull(languageTagOf("und"))
    }

    @Test
    fun `the fallback labels follow the source's language`() {
        val manga = SManga.create().apply {
            title = "T"
            describe("pt-BR") { altTitles(listOf("A")) }
        }
        assertEquals("**Nomes alternativos:**\n- A", manga.fallbackDescription { false })
    }

    @Test
    fun `tracker pages among the links are trackers`() {
        val manga = manga { links(listOf("MAL" to "https://myanimelist.net/manga/2/Berserk", "Site" to "https://site.test")) }
        assertEquals(mapOf(SManga.Tracker.MyAnimeList to "2"), manga.trackers)
        assertEquals(listOf("Site https://site.test/ null"), manga.externalLinks.text())
    }
}
