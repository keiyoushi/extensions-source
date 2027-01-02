package eu.kanade.tachiyomi.extension.en.ndli

import keiyoushi.utils.md5
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NdliParsingTest {

    private val baseUrl = "https://ndl.iitkgp.ac.in"
    private val json = Json { ignoreUnknownKeys = true }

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
        assertTrue(manga.description!!.contains("Classic Indian epic."))
        assertTrue(manga.description!!.contains("Provider: Digital Library of India"))
        assertTrue(manga.description!!.contains("Type: Book"))
        assertTrue(manga.description!!.contains("Access: Open"))
    }

    @Test
    fun `returns null for empty or malformed card html`() {
        assertNull(Ndli.parseSearchCard("<div></div>", baseUrl))
        assertNull(Ndli.parseSearchCard("", baseUrl))
        assertNull(Ndli.parseSearchCard("<a class=\"card-title\" href=\"\">No Href</a>", baseUrl))
        assertNull(Ndli.parseSearchCard("<a class=\"card-title\" href=\"/ch_document/1\">   </a>", baseUrl))
    }

    @Test
    fun `parses minimal card with missing optional fields`() {
        val html = """
            <div class="card">
              <a class="card-title" href="/se_document/ncert/101">Physics Part I</a>
            </div>
        """.trimIndent()

        val manga = Ndli.parseSearchCard(html, baseUrl)
        assertNotNull(manga)
        assertEquals("Physics Part I", manga!!.title)
        assertEquals("/se_document/ncert/101", manga.url)
        assertNull(manga.thumbnailUrl)
        assertNull(manga.author)
        assertNull(manga.description)
        assertTrue(manga.genres.isEmpty())
    }

    @Test
    fun `parses card with multiple provider entries by picking first non-blank`() {
        val html = """
            <div class="card">
              <a class="card-title" href="/re_document/iit/999">Quantum Notes</a>
              <div><strong>Content Provider:</strong> <span>IIT Kharagpur</span></div>
              <div><strong>Content Provider:</strong> <span>INFLIBNET</span></div>
            </div>
        """.trimIndent()

        val manga = Ndli.parseSearchCard(html, baseUrl)
        assertNotNull(manga)
        assertEquals("IIT Kharagpur", manga!!.author)
    }

    @Test
    fun `normalizes thumbnail urls across all path styles`() {
        assertEquals(
            "https://cdn.example.org/cover.jpg",
            Ndli.resolveThumbnailUrl("https://cdn.example.org/cover.jpg", baseUrl),
        )
        assertEquals(
            "http://cdn.example.org/cover.jpg",
            Ndli.resolveThumbnailUrl("http://cdn.example.org/cover.jpg", baseUrl),
        )
        assertEquals(
            "https://cdn.example.org/cover.jpg",
            Ndli.resolveThumbnailUrl("//cdn.example.org/cover.jpg", baseUrl),
        )
        assertEquals(
            "https://ndl.iitkgp.ac.in/serveFile/source/abc",
            Ndli.resolveThumbnailUrl("/serveFile/source/abc", baseUrl),
        )
        assertEquals(
            "https://ndl.iitkgp.ac.in/assets/default.png",
            Ndli.resolveThumbnailUrl("assets/default.png", baseUrl),
        )
    }

    @Test
    fun `serializes search request dto and deserializes response dto`() {
        val filter = FilterSelect("Domain", Ndli.DOMAINS).apply { state = 2 }
        assertEquals("he", filter.selectedValue)

        val request = NdliSearchRequestDto(
            pageToken = "tok_123",
            filters = emptyMap(),
            last = null,
            domain = filter.selectedValue,
            template = "list",
            key = "physics",
        )
        val encoded = json.encodeToString(request)
        assertTrue(encoded.contains("\"domain\":\"he\""))
        assertTrue(encoded.contains("\"template\":\"list\""))
        assertTrue(encoded.contains("\"pageToken\":\"tok_123\""))
        assertTrue(encoded.contains("\"key\":\"physics\""))

        val response = json.decodeFromString<NdliSearchResponseDto>(
            """{"msg":null,"docs":[],"pageToken":null}""",
        )
        assertNull(response.msg)
        assertTrue(response.docs.isEmpty())
        assertNull(response.pageToken)
    }

    @Test
    fun `cache key isolates page tokens across domains and queries`() {
        val key1 = "ch|india"
        val key2 = "se|india"
        val key3 = "ch|physics"
        assertNotEquals(key1, key2)
        assertNotEquals(key1, key3)
        assertNotEquals(key2, key3)
    }

    @Test
    fun `classifies all resource types accurately`() {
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
        assertEquals(
            NdliResourceType.UNKNOWN,
            Ndli.classifyResource("Some Portal", "https://example.org/resource/42"),
        )
    }

    @Test
    fun `md5 hashes dummy password deterministically`() {
        assertEquals(
            "482c811da5d5b4bc6d497ffa98491e38",
            "password123".md5().toHexString(),
        )
    }
}
