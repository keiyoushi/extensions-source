package eu.kanade.tachiyomi.extension.en.ndli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NdliParsingTest {

    private val baseUrl = "https://ndl.iitkgp.ac.in"

    @Test
    fun `all 10 verified domains are present`() {
        assertEquals(10, Ndli.DOMAINS.size)
        val codes = Ndli.DOMAINS.map { it.second }.toSet()
        assertEquals(setOf("ch", "se", "he", "re", "nw", "cd", "lw", "pt", "pa", "sa"), codes)
    }

    @Test
    fun `parses valid search card with metadata and thumbnail`() {
        val html = """
            <div class="card"><div class="row g-0">
              <div class="col-md-1"><a href="http://ndl.iitkgp.ac.in/ch_document/dli/dli_ndli/49695?e=2|ramayana|||">
                <img src="/serveFile/source/abc123"></a></div>
              <div class="col-md-11"><div class="card-body">
                <a class="card-title h5 link-primary" href="http://ndl.iitkgp.ac.in/ch_document/dli/dli_ndli/49695?e=2|ramayana|||">Ramayana Epic</a>
                <div class="text-primary"><strong>Content Provider:</strong> <span>Digital Library of India</span></div>
                <small><img title="Open" class="icon-accessRights"> <img title="Book" class="icon-type"></small>
                <p class="card-text">Classic Indian epic.</p>
              </div></div>
            </div></div>
        """.trimIndent()

        val manga = Ndli.parseSearchCard(html, baseUrl)
        assertNotNull(manga)
        assertEquals("Ramayana Epic", manga!!.title)
        assertEquals("/ch_document/dli/dli_ndli/49695?e=2|ramayana|||", manga.url)
        assertEquals("https://ndl.iitkgp.ac.in/serveFile/source/abc123", manga.thumbnailUrl)
        assertEquals("Digital Library of India", manga.author)
        assertEquals(listOf("Book", "Open"), manga.genres)
    }

    @Test
    fun `returns null for empty card html`() {
        assertNull(Ndli.parseSearchCard("<div></div>", baseUrl))
    }

    @Test
    fun `classifies resource types accurately`() {
        assertEquals(
            NdliResourceType.ARCHIVE_ORG,
            Ndli.classifyResource("Internet Archive", "https://archive.org/details/sample"),
        )
        assertEquals(
            NdliResourceType.YOUTUBE,
            Ndli.classifyResource(null, "https://www.youtube.com/watch?v=abc"),
        )
        assertEquals(
            NdliResourceType.SWAYAM,
            Ndli.classifyResource("SWAYAM", "https://onlinecourses.swayam2.ac.in/test"),
        )
        assertEquals(
            NdliResourceType.SPRINGER,
            Ndli.classifyResource("Springer", "https://link.springer.com/book/10.1007/123"),
        )
        assertEquals(
            NdliResourceType.EXTERNAL_PDF,
            Ndli.classifyResource(null, "https://example.edu/book.pdf?dl=1"),
        )
        assertEquals(
            NdliResourceType.INSTITUTIONAL_REPOSITORY,
            Ndli.classifyResource(null, "https://repo.example.edu/jspui/bitstream/123"),
        )
        assertEquals(
            NdliResourceType.NDLI_HOSTED,
            Ndli.classifyResource(null, "/ch_document/dli/dli_ndli/49695"),
        )
    }
}
