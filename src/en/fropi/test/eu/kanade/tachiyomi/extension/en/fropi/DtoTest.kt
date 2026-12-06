package eu.kanade.tachiyomi.extension.en.fropi

import keiyoushi.utils.parseAs
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Fixtures are trimmed from live api.fropi.net/v1 responses (fropi.net, 2026-12).
// Only the DTO decoding is exercised here: SManga/SChapter.create() are stubs in a plain JVM test.
class DtoTest {

    // The shared jsonInstance goes through Injekt, which isn't available in a plain JVM test.
    private val sharedJson = Json { ignoreUnknownKeys = true }

    @Test
    fun seriesDecodesFields() {
        val json = """
            {
              "id": "01a1e0aa-6a38-7929-be2e-42e2528f96f5",
              "slug": "aching",
              "title": "Aching",
              "altTitles": ["Heart Aching", "Lingering Pain"],
              "type": "manhwa",
              "status": "ongoing",
              "cover": {"url": "https://m1.relay-core.com/covers/aching.webp"},
              "genres": ["Drama", "Romance"],
              "rating": 10,
              "year": 2026,
              "description": "My first love, Joo Arin.",
              "authors": ["Hyung-ju"],
              "artists": ["Hyung-ju"],
              "chapterCount": 35
            }
        """.trimIndent()

        val dto = json.parseAs<SeriesDto>(sharedJson)
        assertEquals("aching", dto.slug)
        assertEquals("Aching", dto.title)
        assertEquals("manhwa", dto.type)
        assertEquals("ongoing", dto.status)
        assertEquals(listOf("Drama", "Romance"), dto.genres)
        assertEquals(listOf("Hyung-ju"), dto.authors)
        assertEquals(35, dto.chapterCount)
        assertEquals("https://m1.relay-core.com/covers/aching.webp", dto.cover?.url)
    }

    @Test
    fun seriesListDecodesCursorAndItems() {
        val json = """
            {"items":[{"id":"x","slug":"y","title":"t"}],"nextCursor":"eyJzIjoicG9wdWxhcml0eSJ9"}
        """.trimIndent()
        val dto = json.parseAs<SeriesListDto>(sharedJson)
        assertEquals(1, dto.items.size)
        assertEquals("y", dto.items[0].slug)
        assertEquals("eyJzIjoicG9wdWxhcml0eSJ9", dto.nextCursor)
    }

    @Test
    fun emptySeriesListHasNullCursor() {
        val dto = """{"items":[],"nextCursor":null}""".parseAs<SeriesListDto>(sharedJson)
        assertTrue(dto.items.isEmpty())
        assertNull(dto.nextCursor)
    }

    @Test
    fun chapterDecodesNumberSeasonAndDate() {
        val json = """
            {"id":"01a20059-6820-7b4c-94bf-08e23dfe8969","number":35,"season":1,"title":null,"publishedAt":"2026-11-21T23:03:24.049Z"}
        """.trimIndent()
        val dto = json.parseAs<ChapterDto>(sharedJson)
        assertEquals("01a20059-6820-7b4c-94bf-08e23dfe8969", dto.id)
        assertEquals(35f, dto.number)
        assertEquals(1, dto.season)
        assertNull(dto.title)
        assertEquals("2026-11-21T23:03:24.049Z", dto.publishedAt)
    }

    @Test
    fun chapterListDecodesItems() {
        val json = """
            {"items":[{"id":"a","number":2,"season":1,"publishedAt":null},{"id":"b","number":1,"season":1,"publishedAt":null}]}
        """.trimIndent()
        val items = json.parseAs<ChapterListDto>(sharedJson).items
        assertEquals(2, items.size)
        assertEquals("a", items[0].id)
        assertEquals("b", items[1].id)
    }

    @Test
    fun chapterDetailDecodesPages() {
        val json = """
            {
              "chapter": {"id":"01a20059","number":35,"season":1,"title":null,"publishedAt":null},
              "pages": [
                {"index":1,"url":"https://m1.relay-core.com/chapters/x-1.webp","width":800,"height":12461},
                {"index":2,"url":"https://m1.relay-core.com/chapters/x-2.webp","width":800,"height":11241}
              ]
            }
        """.trimIndent()
        val dto = json.parseAs<ChapterDetailDto>(sharedJson)
        assertEquals(2, dto.pages.size)
        assertEquals("https://m1.relay-core.com/chapters/x-1.webp", dto.pages[0].url)
        assertEquals("https://m1.relay-core.com/chapters/x-2.webp", dto.pages[1].url)
    }

    @Test
    fun genresDecode() {
        val json = """{"items":["Action","Drama","Romance"]}"""
        val items = json.parseAs<GenresDto>(sharedJson).items
        assertEquals(listOf("Action", "Drama", "Romance"), items)
    }
}