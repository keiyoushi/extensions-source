package eu.kanade.tachiyomi.extension.zh.yemancomic

import eu.kanade.tachiyomi.source.model.SManga
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserTest {

    private fun resource(name: String): String = javaClass.classLoader.getResource(name)!!.readText()

    private fun doc(resource: String) = Jsoup.parse(resource(resource), BASE_URL)

    @Test
    fun `comiclists parses cards`() {
        val cards = doc("comiclists.html").parseMangaCards()
        assertTrue("expected cards", cards.size > 5)
        cards.forEach {
            assertTrue("title", it.title.isNotBlank())
            assertTrue("id", it.id.matches(Regex("\\d+")))
        }
    }

    @Test
    fun `update parses cards`() {
        val cards = doc("update.html").parseMangaCards()
        assertTrue("expected cards", cards.size > 5)
        cards.forEach {
            assertTrue(it.title.isNotBlank())
            assertTrue(it.id.matches(Regex("\\d+")))
        }
    }

    @Test
    fun `book parses details`() {
        val manga = doc("book.html").parseMangaDetails("11137")
        assertEquals("11137", manga.id)
        assertTrue(manga.title.isNotBlank())
        assertEquals("SSS级自杀猎人~", manga.title)
        assertNotNull(manga.thumbnailUrl)
        assertTrue(manga.thumbnailUrl!!.startsWith("https://"))
        assertTrue((manga.genre ?: "").contains("冒险"))
        assertEquals(SManga.ONGOING, manga.status)
        assertTrue((manga.description ?: "").isNotBlank())
    }

    @Test
    fun `book parses chapters descending`() {
        val chapters = doc("book.html").parseChapters()
        assertTrue("expected chapters", chapters.size > 5)
        chapters.forEach {
            assertTrue(it.name.isNotBlank())
            assertTrue(it.id.matches(Regex("\\d+")))
        }
    }

    @Test
    fun `chapter parses pages`() {
        val pages = doc("chapter.html").parsePages()
        assertTrue("expected pages", pages.size > 3)
        pages.forEachIndexed { i, p ->
            assertEquals(i, p.index)
            assertTrue(p.imageUrl!!.startsWith("https://"))
        }
    }

    @Test
    fun `status parsing`() {
        assertEquals(SManga.COMPLETED, parseStatus("完结"))
        assertEquals(SManga.COMPLETED, parseStatus("已完结"))
        assertEquals(SManga.ONGOING, parseStatus("连载"))
        assertEquals(SManga.UNKNOWN, parseStatus("休刊"))
    }

    @Test
    fun `manga id extraction`() {
        assertEquals("11137", mangaIdFromUrl("https://yemancomic.com/book/11137/"))
        assertEquals("11137", mangaIdFromUrl("https://yemancomic.com/book/11137"))
        assertEquals("11137", mangaIdFromUrl("https://yemancomic.com/books/11137/"))
        assertEquals("11137", mangaIdFromUrl("/book/11137/"))
    }

    @Test
    fun `background image url`() {
        assertEquals(
            "https://example.com/a.jpg",
            backgroundImageUrl("background: url('https://example.com/a.jpg') center center / cover no-repeat;"),
        )
        assertEquals("https://example.com/b.png", backgroundImageUrl("""url("https://example.com/b.png")"""))
    }

    companion object {
        private const val BASE_URL = "https://yemancomic.com"
    }
}
