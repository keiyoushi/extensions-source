package eu.kanade.tachiyomi.extension.ja.pdftoshokan

import keiyoushi.utils.asJsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ListingTest {

    @Test
    fun rankingRequestsMatchTheSitesFormAndPagination() {
        assertEquals("https://pdftoshokan.com/popular?text1=&text2=", listingUrl("https://pdftoshokan.com", listOf("popular"), 1).toString())
        assertEquals("https://pdftoshokan.com/popular?text1=&text2=&paged=2", listingUrl("https://pdftoshokan.com", listOf("popular"), 2).toString())
    }

    @Test
    fun recognizesTheSitesRankingPagination() {
        val document = "<a href='/popular?text1&amp;text2&amp;paged=2'>2</a>".asJsoup("https://pdftoshokan.com")
        assertTrue(document.hasPageAfter(1))
        assertFalse(document.hasPageAfter(2))
    }

    @Test
    fun reportsAnAccessBlockInsteadOfAParserChange() {
        val document = "<h1>Access Restricted</h1><p>Access from unauthorized external applications has been detected.</p>".asJsoup("https://pdftoshokan.com")
        val error = assertThrows(IOException::class.java) { document.parseListing() }
        assertTrue(error.message!!.contains("ブロック"))
    }

    @Test
    fun readsCssCoversAndSkipsDynamicallyHiddenTraps() {
        val document = """
            <script>window.HES_CONFIG={randAttr:"j6014",key:"i729744"};</script>
            <style>
                .category-1289{display:none;}
                y65u28{background-image:url("https://cmoa.akamaized.net/cover.jpg");}
            </style>
            <article>
                <h3 class="entry-title"><a j6014="01434649440e1b4647565f435b4701585958591a57065a1d54565a530818060d040706">作品</a></h3>
                <div class="entry-content"><p><y65u28></y65u28></p></div>
            </article>
            <article class="category-1289">
                <h3 class="entry-title"><a j6014="01434649440e1b4647565f435b4701585958591a57065a1d54565a530818060d040706">trap</a></h3>
            </article>
        """.asJsoup("https://pdftoshokan.com")
        val manga = document.parseListing().single()
        assertEquals("44332", manga.url)
        assertEquals("https://cmoa.akamaized.net/cover.jpg", manga.thumbnailUrl)
    }

    @Test
    fun refusesTrapUrlsFromDeepLinks() {
        assertEquals(null, mangaIdOf("/manga/4973674"))
    }

    @Test
    fun doesNotTreatPageTwentyAsPageTwo() {
        val document = "<a href='/page/20'>20</a>".asJsoup("https://pdftoshokan.com")
        assertFalse(document.hasPageAfter(1))
    }
}
