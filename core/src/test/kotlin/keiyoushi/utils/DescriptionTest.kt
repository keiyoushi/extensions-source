package keiyoushi.utils

import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DescriptionTest {
    @Suppress("ktlint:standard:property-naming", "PropertyName")
    private class Manga : SManga {
        override var url = "/m"
        override var title = "Title"
        override var artist: String? = null
        override var author: String? = null
        override var description: String? = null
        override var genre: String? = null
        override var status = 0
        override var thumbnail_url: String? = null
        override var update_strategy = UpdateStrategy.ALWAYS_UPDATE
        override var initialized = false
        override var memo = JsonObject(emptyMap())
    }

    private fun describe(lang: String = "en", block: MangaDescription.() -> Unit) = Manga().apply { describe(lang, block) }.description

    @Test
    fun `sections follow the fixed layout whatever the call order`() {
        assertEquals(
            "★★★★✬ 9 (10)\n2021 · Manhwa\n\nSynopsis\n\n**Publisher:** Pub\n\n**Original Language:** Korean\n\n" +
                "**Alternative Names:**\n- A\n- B\n\n**Trackers:**\n- [AniList](https://anilist.co/manga/1)\n\n" +
                "**Links:**\n- [Store](https://store.test/x)",
            describe {
                links(listOf("Store" to "https://store.test/x", "Bad" to "ftp://x", "Again" to "https://store.test/x"))
                altTitles(listOf("A", " B ", "A", "", "Title"))
                trackers(Tracker.ANILIST to 1, Tracker.ANILIST to 2)
                originalLanguage("ko")
                rating(90, votes = 10)
                info("2021", "Manhwa")
                description("Synopsis")
                field("Publisher", "Pub")
            },
        )
    }

    @Test
    fun `labels follow the source's language, English where there is none`() {
        assertEquals(
            "**Nomes alternativos:**\n- A\n\n**Links:**\n- [S](https://s.test/)",
            describe("pt-BR") {
                altTitles(listOf("A"))
                links(listOf("S" to "https://s.test"))
            },
        )
        assertEquals("**Noms alternatifs:**\n- A", describe("fr-CA") { altTitles(listOf("A")) })
    }

    @Test
    fun `nothing added gives no description`() {
        assertNull(describe { originalLanguage("not a tag") })
    }

    @Test
    fun `tracker pages among the links go under the trackers`() {
        assertEquals(
            "**Trackers:**\n- [MyAnimeList](https://myanimelist.net/manga/2)\n- [Kitsu](https://kitsu.app/manga/x)\n\n" +
                "**Links:**\n- [Site](https://site.test/)\n- [Not a series](https://anilist.co/anime/1)",
            describe {
                links(listOf("MAL" to "https://myanimelist.net/manga/2/Berserk", "Site" to "https://site.test", "Kitsu" to "https://kitsu.app/manga/x"))
                links(listOf("Not a series" to "https://anilist.co/anime/1"))
            },
        )
        assertEquals("https://www.mangaupdates.com/series.html?id=12", Tracker.MANGAUPDATES.url("12"))
    }

    @Test
    fun `a site rating becomes a percentile`() {
        assertEquals(92, percentOf(9.22, max = 10))
        assertEquals(87, percentOf(87.2, max = 100))
        assertNull(percentOf(12, max = 10))
        assertEquals("★★★★✬ 9.2 (30154)", describe { rating(92, votes = 30154) })
    }
}
