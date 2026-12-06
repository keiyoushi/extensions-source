package eu.kanade.tachiyomi.extension.en.likemangas

import eu.kanade.tachiyomi.source.model.SManga
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test

class LikeMangasTest {

    private val baseUrl = "https://likemangas.org"

    @Test
    fun `parseStatus maps site statuses`() {
        assertEquals(SManga.COMPLETED, parseStatus("Complete"))
        assertEquals(SManga.COMPLETED, parseStatus("Completed"))
        assertEquals(SManga.ONGOING, parseStatus("In process"))
        assertEquals(SManga.ONGOING, parseStatus("Ongoing"))
        assertEquals(SManga.ON_HIATUS, parseStatus("Pause"))
        assertEquals(SManga.UNKNOWN, parseStatus("Something else"))
        assertEquals(SManga.UNKNOWN, parseStatus(null))
    }

    @Test
    fun `urlWithoutDomain strips source origin and preserves relative paths`() {
        assertEquals("/comic/urahara-dreaming-online", urlWithoutDomain("$baseUrl/comic/urahara-dreaming-online", baseUrl))
        assertEquals("/comic/urahara-dreaming-online", urlWithoutDomain("/comic/urahara-dreaming-online", baseUrl))
        assertEquals("/comic/urahara-dreaming-online/ch-6", urlWithoutDomain("$baseUrl/comic/urahara-dreaming-online/ch-6", baseUrl))
    }

    @Test
    fun `parseFilteredManga stores relative comic URLs when document base URI is full request URL`() {
        val document = Jsoup.parse(
            """
            <div class="card-body"><div class="row">
              <div class="card">
                <a href="$baseUrl/comic/urahara-dreaming-online"><img class="card-img-top" src="/cover.jpg"></a>
                <p class="card-text title-manga"><a href="$baseUrl/comic/urahara-dreaming-online">Urahara Dreaming</a></p>
              </div>
            </div></div>
            """.trimIndent(),
            "$baseUrl/hot?page=1",
        )
        val anchor = document.selectFirst(".title-manga a")!!
        assertEquals("$baseUrl/comic/urahara-dreaming-online", anchor.absUrl("href"))
        assertEquals("$baseUrl/hot?page=1", document.baseUri())

        val manga = mockk<SManga>(relaxed = true)
        val urlSlot = slot<String>()
        every { manga.url = capture(urlSlot) } just Runs
        every { manga.url } answers { urlSlot.captured }
        mockkObject(SManga.Companion)
        every { SManga.create() } returns manga

        val page = parseFilteredManga(document)

        assertEquals(1, page.mangas.size)
        assertEquals("/comic/urahara-dreaming-online", page.mangas[0].url)
        assertEquals("/comic/urahara-dreaming-online", urlSlot.captured)
    }

    @Test
    fun `parsePageList returns ordered page images`() {
        val document = Jsoup.parse(
            """
            <div class="reading-detail box_doc">
              <div id="page_1" class="page-chapter p1 active"><img src="/1.jpg" data-index="1"></div>
              <div id="page_2" class="page-chapter p2"><img src="/2.jpg" data-index="2"></div>
              <div id="page_3" class="page-chapter p3"><img data-src="/3.jpg" data-index="3"></div>
            </div>
            """.trimIndent(),
            baseUrl,
        )

        val pages = parsePageList(document)

        assertEquals(3, pages.size)
        assertEquals("$baseUrl/1.jpg", pages[0].imageUrl)
        assertEquals("$baseUrl/2.jpg", pages[1].imageUrl)
        assertEquals("$baseUrl/3.jpg", pages[2].imageUrl)
    }

    @Test
    fun `ChapterListDto lastPage reads highest chapter pagination target`() {
        val json = """
            {
              "list_chap": "<li class=\"wp-manga-chapter\"><a href=\"/comic/urahara-dreaming-online/ch-6\">Chapter 6</a></li>",
              "nav": "<li class=\"active\"><span class=\"current\">1</span></li><li><a href=\"javascript:void(0);\" class=\"page-link\" onclick=\"load_list_chapter(2,'')\">2</a></li><li><a href=\"javascript:void(0);\" class=\"page-link\" onclick=\"load_list_chapter(3,'')\">3</a></li>"
            }
        """.trimIndent()

        val dto = Json.Default.decodeFromString<ChapterListDto>(json)

        assertEquals(3, dto.lastPage())
    }
}
