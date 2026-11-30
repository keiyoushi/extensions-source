package keiyoushi.utils

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.ThumbnailInfo
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Instant

class DescriptionTest {
    @Suppress("ktlint:standard:property-naming")
    private class TestManga : SManga {
        override var url = ""
        override var title = ""
        override var artist: String? = null
        override var author: String? = null
        override var description: String? = null
        override var genre: String? = null
        override var status = 0
        override var thumbnail_url: String? = null
        override var update_strategy = UpdateStrategy.ALWAYS_UPDATE
        override var initialized = false
        override var memo = JsonObject(emptyMap())
        override var altTitles = emptyList<String>()
        override var banner: String? = null
        override var language: String? = null
        override var originalLanguage: String? = null
        override var sexualContent = SManga.SexualContent.Safe
        override var score: Int? = null
        override var genres = emptyList<String>()
        override var readingMode: SManga.ReadingMode? = null
        override var rating: SManga.Rating? = null
        override var trackers = emptyMap<String, String>()
        override var links = emptyList<SManga.Link>()
    }

    @Suppress("ktlint:standard:property-naming")
    private class TestChapter : SChapter {
        override var url = ""
        override var name = ""
        override var date_upload = 0L
        override var chapter_number = -1f
        override var scanlator: String? = null
        override var memo = JsonObject(emptyMap())
        override var number: String? = null
        override var volume: String? = null
        override var scanlators = emptyList<String>()
        override var language: String? = null
        override var contentAccess: SChapter.ContentAccess = SChapter.ContentAccess.Open
        override var note: String? = null
        override var thumbnail: ThumbnailInfo? = null
    }

    private val full: MangaDescription.() -> Unit = {
        rating(4.5, max = 5, votes = 10)
        info("2021", "Manhwa")
        description("Synopsis")
        field("Publisher", "Pub")
        altTitles(listOf("A", " B ", "A", ""), "Other names:")
        links(listOf("AniList" to "https://anilist.co/manga/1", "MAL" to null))
    }

    private fun manga(shown: Set<String> = emptySet(), block: MangaDescription.() -> Unit) = TestManga().apply { describe(shown, block) }

    private fun SManga.details() = listOf(rating, score, altTitles, trackers, links)

    @Test
    fun `trackers are set by key and listed unless shown`() {
        val block: MangaDescription.() -> Unit = {
            trackers(Tracker.ANILIST to 30002, Tracker.MANGAUPDATES to "12345", Tracker.KITSU to " ")
            trackers(listOf("https://myanimelist.net/manga/2/Berserk", "https://www.mangaupdates.com/series/abc", "https://example.org/x", null))
        }
        val manga = manga(block = block)
        assertEquals(mapOf("anilist" to "30002", "mangaupdates" to "12345", "myanimelist" to "2"), manga.trackers)
        assertEquals(
            "**Trackers:**\n- [AniList](https://anilist.co/manga/30002)\n- [MangaUpdates](https://www.mangaupdates.com/series.html?id=12345)\n\n" +
                "**Trackers:**\n- [MyAnimeList](https://myanimelist.net/manga/2/Berserk)",
            manga.description,
        )
        assertNull(manga(setOf("trackers"), block).description)
    }

    @Test
    fun `description matches the deprecated builder`() {
        @Suppress("DEPRECATION")
        val old = MarkdownDescription.Builder()
            .rating(4.5, max = 5, votes = 10)
            .info("2021", "Manhwa")
            .description("Synopsis")
            .field("Publisher", "Pub")
            .altTitles(listOf("A", " B ", "A", ""), "Other names")
            .links(listOf("AniList" to "https://anilist.co/manga/1", "MAL" to null))
            .build()
        assertEquals(old, manga(block = full).description)
    }

    @Test
    fun `rating, alt titles and links are set`() {
        val manga = manga(block = full)
        assertEquals(SManga.Rating(4.5, 5, 10), manga.rating)
        assertEquals(90, manga.score)
        assertEquals(listOf("A", "B"), manga.altTitles)
        assertEquals(listOf(SManga.Link("AniList", "https://anilist.co/manga/1")), manga.links)
        assertEquals(emptyMap<String, String>(), manga.trackers)
    }

    @Test
    fun `keys the app shows leave the description`() {
        val shown = setOf("rating", "altTitles", "links")
        assertEquals("2021 · Manhwa\n\nSynopsis\n\n**Publisher:** Pub", manga(shown, full).description)
        assertEquals("2021 · Manhwa\n\nSynopsis\n\n**Publisher:** Pub\n\n**Other names:**\n- A\n- B\n\n**Links:**\n- [AniList](https://anilist.co/manga/1)", manga(setOf("rating"), full).description)
        assertEquals("★★★★✬ 4.5 (10)\n2021 · Manhwa\n\nSynopsis\n\n**Publisher:** Pub\n\n**Links:**\n- [AniList](https://anilist.co/manga/1)", manga(setOf("altTitles"), full).description)
        assertEquals(manga(block = full).details(), manga(shown, full).details())
    }

    @Test
    fun `a left out section still ends the line before it`() {
        val manga = manga(setOf("altTitles")) {
            info("2021")
            altTitles(listOf("A"))
            info("Manga")
        }
        assertEquals("2021\n\nManga", manga.description)
    }

    @Test
    fun `info after a left out rating starts its own line`() {
        val manga = manga(setOf("rating")) {
            info("Ongoing")
            rating(7.0)
            info("2021")
        }
        assertEquals("Ongoing\n\n2021", manga.description)
    }

    @Test
    fun `fields and info are printed, not set`() {
        val manga = manga {
            field("Type", "Manhwa")
            field("Year:", "2021")
            field("Publisher", listOf("P1", " ", "P2"))
            info("Ongoing")
        }
        assertEquals("**Type:** Manhwa · **Year:** 2021 · **Publisher:** P1, P2 · Ongoing", manga.description)
        assertEquals(TestManga().details(), manga.details())
    }

    @Test
    fun `links are one flat list with their language`() {
        val manga = manga {
            links(listOf("Daum" to "https://webtoon.kakao.com/x"), "Original Webtoon", language = "ko")
            links(listOf("English" to "https://tapas.io/x", "Daum again" to "https://webtoon.kakao.com/x"), "Official Translations", language = "en")
        }
        assertEquals(listOf("Daum", "English"), manga.links.map { it.label })
        assertEquals(listOf("ko", "en"), manga.links.map { it.language })
        assertEquals(
            "**Original Webtoon:**\n- [Daum](https://webtoon.kakao.com/x)\n\n" +
                "**Official Translations:**\n- [English](https://tapas.io/x)\n- [Daum again](https://webtoon.kakao.com/x)",
            manga.description,
        )
    }

    @Test
    fun `nothing added leaves the details and memo alone`() {
        val manga = TestManga().apply {
            memo = buildJsonObject { put("slug", "x") }
            altTitles = listOf("Set before")
            describe(emptySet()) { description("Synopsis") }
        }
        assertEquals(buildJsonObject { put("slug", "x") }, manga.memo)
        assertEquals(listOf("Set before"), manga.altTitles)
        assertEquals("Synopsis", manga.description)
    }

    @Test
    fun `set without printing`() {
        val manga = TestManga().apply {
            rate(8, votes = 3)
            links = linksOf(listOf("Store" to "https://store.test/x", "Bad" to "ftp://x"), language = "not a tag")
            trackers = trackersOf(Tracker.ANILIST to 1, Tracker.ANILIST to 2) + trackersOf(listOf("https://kitsu.app/manga/berserk"))
        }
        assertEquals(SManga.Rating(8.0, 10, 3), manga.rating)
        assertEquals(80, manga.score)
        assertEquals(listOf(SManga.Link("Store", "https://store.test/x")), manga.links)
        assertEquals(mapOf("anilist" to "1", "kitsu" to "berserk"), manga.trackers)
        assertNull(manga.description)
    }

    @Test
    fun `values outside the contract are left out`() {
        val manga = manga {
            rating(5.0, max = 0)
            links(listOf("A" to "ftp://x", "B" to "https://b.test/a b", " " to "https://c.test"))
        }
        assertNull(manga.rating)
        assertEquals(listOf(SManga.Link("B", "https://b.test/a%20b")), manga.links)

        val above = manga { rating(11, votes = 2) }
        assertNull(above.rating)
        assertNull(above.score)
        assertEquals("★★★★★ 11 (2)", above.description)
    }

    @Test
    fun `alt titles leave out the title`() {
        val manga = TestManga().apply {
            title = "Main"
            describe(emptySet()) { altTitles(listOf(" Main ", "Other")) }
        }
        assertEquals(listOf("Other"), manga.altTitles)
        assertEquals("**Alternative Names:**\n- Other", manga.description)
    }

    @Test
    fun `the first of repeated trackers wins and is listed`() {
        val manga = manga { trackers(Tracker.ANILIST to 1, Tracker.ANILIST to 2) }
        assertEquals(mapOf("anilist" to "1"), manga.trackers)
        assertEquals("**Trackers:**\n- [AniList](https://anilist.co/manga/1)", manga.description)
    }

    @Test
    fun `tracker pages give the tracker's id`() {
        assertEquals(Tracker.SHIKIMORI to "116778", Tracker.fromUrl("https://shikimori.one/mangas/z116778-chainsaw-man"))
        assertEquals(Tracker.SHIKIMORI to "2", Tracker.fromUrl("https://shikimori.io/mangas/2-berserk"))
        assertEquals(Tracker.SHIKIMORI to "2", Tracker.fromUrl("https://shikimori.io/mangas/2"))
        assertNull(Tracker.fromUrl("https://shikimori.io/mangas/berserk"))
    }

    @Test
    fun `float rating keeps its decimal value`() {
        val manga = manga { rating(9.1f) }
        assertEquals(9.1, manga.rating!!.value, 0.0)
        assertEquals(91, manga.score)
    }

    @Test
    fun `locked chapter gets the lock unless the app shows it`() {
        val chapter = TestChapter().apply {
            name = "Chapter 1"
            markAccess(SChapter.ContentAccess.Locked, appShowsAccess = false)
        }
        assertEquals("🔒 Chapter 1", chapter.name)
        assertEquals(SChapter.ContentAccess.Locked, chapter.contentAccess)

        val shown = TestChapter().apply {
            name = "Chapter 1"
            markAccess(SChapter.ContentAccess.Locked, appShowsAccess = true)
        }
        assertEquals("Chapter 1", shown.name)
        assertEquals(SChapter.ContentAccess.Locked, shown.contentAccess)

        val free = TestChapter().apply {
            name = "Chapter 2"
            markAccess(SChapter.ContentAccess.Open, appShowsAccess = false)
        }
        assertEquals("Chapter 2", free.name)
        assertEquals(SChapter.ContentAccess.Open, free.contentAccess)
        val owned = TestChapter().apply {
            name = "Chapter 3"
            markAccess(SChapter.ContentAccess.Unlocked, appShowsAccess = false)
        }
        assertEquals("Chapter 3", owned.name)

        val unlockAt = Instant.fromEpochSeconds(1_800_000_000)
        val timed = TestChapter().apply {
            name = "Chapter 4"
            markAccess(SChapter.ContentAccess.Scheduled(unlockAt), appShowsAccess = false)
        }
        assertEquals("🔒 Chapter 4", timed.name)
        assertEquals(SChapter.ContentAccess.Scheduled(unlockAt), timed.contentAccess)
    }

    @Test
    fun `a chapters-only result keeps the stored details`() {
        val stored = manga {
            rating(8.0)
            altTitles(listOf("A"))
            trackers(Tracker.ANILIST to 1)
        }.apply {
            sexualContent = SManga.SexualContent.Erotic
            originalLanguage = "ja"
        }
        val fresh = TestManga().apply { links = listOf(SManga.Link("New", "https://new.test")) }
        fresh.keepDetailsOf(stored)
        assertEquals(SManga.Rating(8.0, 10), fresh.rating)
        assertEquals(80, fresh.score)
        assertEquals(listOf("A"), fresh.altTitles)
        assertEquals(mapOf("anilist" to "1"), fresh.trackers)
        assertEquals(listOf(SManga.Link("New", "https://new.test")), fresh.links)
        assertEquals(SManga.SexualContent.Erotic, fresh.sexualContent)
        assertEquals("ja", fresh.originalLanguage)
    }

    @Test
    fun `original language is set and printed unless shown`() {
        val block: MangaDescription.() -> Unit = {
            field("Year", "2020")
            originalLanguage("Korean", "ko")
        }
        val manga = manga(block = block)
        assertEquals("ko", manga.originalLanguage)
        assertEquals("**Year:** 2020 · **Original Language:** Korean", manga.description)
        val shown = manga(setOf("originalLanguage"), block)
        assertEquals("ko", shown.originalLanguage)
        assertEquals("**Year:** 2020", shown.description)
        assertNull(manga { originalLanguage("Elvish", "not a tag") }.originalLanguage)
    }

    @Test
    fun `tracker pages split from other links`() {
        val (trackers, others) = listOf("https://mangabaka.org/46292", "https://mangadex.org/title/x", "https://www.mangaupdates.com/series/189")
            .partitionTrackers { it }
        assertEquals(listOf("https://mangabaka.org/46292", "https://www.mangaupdates.com/series/189"), trackers)
        assertEquals(listOf("https://mangadex.org/title/x"), others)
        assertEquals("**Trackers:**\n- [MangaUpdates](https://www.mangaupdates.com/series/189)", manga { trackers(listOf("https://www.mangaupdates.com/series/189")) }.description)
    }

    @Test
    fun `content ratings on MangaDex's scale`() {
        assertEquals(SManga.SexualContent.Suggestive, sexualContentOf("Suggestive"))
        assertEquals(SManga.SexualContent.Pornographic, sexualContentOf("pornographic"))
        assertEquals(SManga.SexualContent.Erotic, sexualContentOf("erotica"))
        assertNull(sexualContentOf("mature"))
    }

    @Test
    fun `language tags are normalised or dropped`() {
        assertEquals("pt-BR", languageTagOf(" pt-br "))
        assertEquals("ja", languageTagOf("ja"))
        assertEquals("zh-HK", languageTagOf("zh-hk"))
        assertEquals("zh-Hant", languageTagOf("zh-Hant"))
        assertEquals("fil", languageTagOf("fil"))
        assertNull(languageTagOf("Japanese x"))
        assertNull(languageTagOf(""))
    }

    @Test
    fun `putMemo keeps the other keys`() {
        val manga = TestManga().apply {
            memo = buildJsonObject { put("id", 1) }
            putMemo { put("slug", "x") }
            putMemo(buildJsonObject { put("slug", "y") })
        }
        assertEquals(JsonPrimitive("y"), manga.memo["slug"])
        assertEquals(JsonPrimitive(1), manga.memo["id"])
    }
}
