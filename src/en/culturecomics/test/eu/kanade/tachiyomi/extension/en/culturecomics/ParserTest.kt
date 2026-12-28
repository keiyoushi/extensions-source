package eu.kanade.tachiyomi.extension.en.culturecomics

import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import kotlin.time.Instant

class ParserTest {
    private val baseUrl = "https://comics.mw"

    private val parser = CultureComicsParser(OkHttpClient(), baseUrl)

    private val popular = parser.parseList(load("popular.html", "/app/popular/"))

    private fun load(file: String, path: String) = javaClass.getResource("/$file")!!.readText().asJsoup(baseUrl + path)

    @Test
    fun parsesPopularTitles() {
        assertEquals(
            listOf(
                "Mafumu Athu",
                "Eyes",
                "The Insignificants",
                "Ophanim",
                "Servants Divine",
                "Ascension: Blood Coin",
                "The Adventures of M'jomba",
                "BLOODHOUND",
                "Shadows",
                "Cipher 26-Five",
            ),
            popular.mangas.map { it.title },
        )
    }

    @Test
    fun parsesPopularIds() {
        assertEquals(listOf("37", "9", "20", "19", "51", "26", "42", "46", "22", "45"), popular.mangas.map { it.url })
    }

    @Test
    fun parsesPopularCovers() {
        assertEquals(
            listOf(
                "$baseUrl/media/series/Cul-CoArt_Mafumu_Athu_Cover__1.jpg",
                "$baseUrl/media/series/Arc2Cover.png",
                "$baseUrl/media/series/IMG_2776.jpeg",
                "$baseUrl/media/series/Hannah.png",
                "$baseUrl/media/series/Screenshot_20261209_154158.jpg",
                "$baseUrl/media/series/COVER_3tU8Q7a.jpg",
                "$baseUrl/media/series/cover_kwJYRww.png",
                "$baseUrl/media/series/Blood_Hound_000_1-1-14_page-0001.jpg",
                "$baseUrl/media/series/Untitled_rGsFmXX.jpg",
                "$baseUrl/media/series/e555ecd56fa3d6d551a8d0c00a21b017.jpeg",
            ),
            popular.mangas.map { it.thumbnailUrl },
        )
    }

    @Test
    fun parsesSearchResults() {
        val results = parser.parseSearch(load("search.html", "/search/?q=action")).mangas

        // The page also lists the matching genres, which must not become results
        assertEquals(setOf("26", "37", "45", "46", "51"), results.map { it.url }.toSet())
        assertEquals(5, results.size)
        val mafumu = results.single { it.url == "37" }
        assertEquals("Mafumu Athu", mafumu.title)
        assertEquals("$baseUrl/media/series/Cul-CoArt_Mafumu_Athu_Cover__1.jpg", mafumu.thumbnailUrl)
    }

    @Test
    fun parsesDetails() {
        val manga = parser.parseDetails(load("comic.html", "/app/comic/9/"), "9")

        assertEquals("9", manga.url)
        assertEquals("Eyes", manga.title)
        assertEquals("$baseUrl/media/series/Arc2Cover.png", manga.thumbnailUrl)
        assertEquals("mckenzie masaiti", manga.author)
        assertEquals(SManga.Status.ONGOING, manga.status)
        assertEquals(listOf("Crime & Mystery"), manga.genres)
        assertEquals(92, manga.rating?.score)
        assertEquals(3700L, manga.stats.views)
        assertEquals("CulturalComicsMalawi", manga.extraInfo.single().value)
        assertTrue(manga.description!!.startsWith("In a world where breaking the laws of magic"))
    }

    @Test
    fun parsesChaptersNewestFirst() {
        val chapters = parser.parseChapters(load("comic.html", "/app/comic/9/"))

        assertEquals((12 downTo 1).map { "Chapter $it" }, chapters.map { it.name })
        assertEquals("158", chapters.first().url)
        assertEquals(744L, chapters.first().stats.views)
        assertEquals(Instant.parse("2026-12-15T22:00:00Z").toEpochMilliseconds(), chapters.first().dateUpload)
        assertTrue(chapters.none { it.dateUpload == 0L })
    }

    @Test
    fun parsesPagesWithEscapedPaths() {
        val pages = parser.parsePages(load("viewer.html", "/app/chapter/154/viewer"))

        assertEquals("$baseUrl/media/chapter_images/1_oRZOKEh.jpg", pages[0].imageUrl)
        assertEquals(
            "$baseUrl/media/chapter_images/READ_THE_PANNELS_FROM_RIGHT_TO_LEFT_page-0001.jpg",
            pages[1].imageUrl,
        )
        assertTrue(pages.all { it.imageUrl!!.startsWith("$baseUrl/media/chapter_images/") })
    }

    @Test
    fun findsComicOfSharedChapter() {
        assertEquals("51", parser.parseViewerMangaId(load("viewer.html", "/app/chapter/154/viewer")))
    }

    companion object {
        @JvmStatic
        @BeforeClass
        fun setUp() {
            // parseAs gets its Json from the app, which isn't running here
            Injekt.addSingleton(Json { ignoreUnknownKeys = true })
        }
    }
}
