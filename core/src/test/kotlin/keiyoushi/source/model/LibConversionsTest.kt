package keiyoushi.source.model

import keiyoushi.source.internal.AppSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class LibConversionsTest {
    private val headings = DescriptionHeadings("Alternative Names", "Links")
    private val altTitles = AppSupport.altTitles
    private val rating = AppSupport.rating
    private val stats = AppSupport.stats
    private val externalLinks = AppSupport.externalLinks
    private val extraInfo = AppSupport.extraInfo

    @After
    fun restore() {
        AppSupport.altTitles = altTitles
        AppSupport.rating = rating
        AppSupport.stats = stats
        AppSupport.externalLinks = externalLinks
        AppSupport.extraInfo = extraInfo
    }

    @Test
    fun `apps with the members get the description as it is`() {
        AppSupport.altTitles = true
        AppSupport.rating = true
        AppSupport.stats = true
        AppSupport.externalLinks = true
        AppSupport.extraInfo = true
        val manga = SManga("/a", "Title", altTitles = listOf("Other"), rating = SManga.Rating(80), description = "Story.")
        assertEquals("Story.", manga.libDescription(headings))
    }

    @Test
    fun `older apps get alt titles in the description`() {
        AppSupport.altTitles = false
        val manga = SManga("/a", "Title", altTitles = listOf(" Other ", "title", "Other", ""), description = "Story.")
        assertEquals("Story.\n\n**Alternative Names:**\n- Other", manga.libDescription(headings))
    }

    @Test
    fun `older apps get the rating in the description`() {
        AppSupport.rating = false
        val manga = SManga("/a", "Title", rating = SManga.Rating.of(4.3, max = 5, votes = 12), description = "Story.")
        assertEquals("★★★★✬ 8.6 (12)\n\nStory.", manga.libDescription(headings))
    }

    @Test
    fun `older apps get stats in the description, after the rating`() {
        AppSupport.rating = false
        AppSupport.stats = false
        val manga = SManga("/a", "Title", rating = SManga.Rating(86), stats = SManga.Stats(views = 120, followers = 7), description = "Story.")
        assertEquals("★★★★✬ 8.6\n👁 120 · 🔖 7\n\nStory.", manga.libDescription(headings))
    }

    @Test
    fun `older apps get links in the description, after alt titles`() {
        AppSupport.altTitles = false
        AppSupport.externalLinks = false
        val links = listOf(SManga.ExternalLink("Official", "https://example.com/a b"), SManga.ExternalLink("Store", " "))
        val manga = SManga("/a", "Title", altTitles = listOf("Other"), externalLinks = links)
        assertEquals("**Alternative Names:**\n- Other\n\n**Links:**\n- [Official](https://example.com/a%20b)", manga.libDescription(headings))
    }

    @Test
    fun `older apps get extra info in the description, after the story`() {
        AppSupport.altTitles = false
        AppSupport.extraInfo = false
        val info = listOf(
            SManga.ExtraInfo("Publisher", "Shueisha"),
            SManga.ExtraInfo("Year", null),
            SManga.ExtraInfo("Characters", listOf("A", " ", "B")),
        )
        val manga = SManga("/a", "Title", altTitles = listOf("Other"), extraInfo = info, description = "Story.")
        assertEquals(
            "Story.\n\n**Publisher:** Shueisha · **Characters:** A, B\n\n**Alternative Names:**\n- Other",
            manga.libDescription(headings),
        )
    }

    @Test
    fun `older apps get the source's headings`() {
        AppSupport.altTitles = false
        AppSupport.externalLinks = false
        val manga = SManga("/a", "Title", altTitles = listOf("Other"), externalLinks = listOf(SManga.ExternalLink("Raw", "https://example.com")))
        assertEquals(
            "**Nomes alternativos:**\n- Other\n\n**Ligações:**\n- [Raw](https://example.com)",
            manga.libDescription(DescriptionHeadings("Nomes alternativos", "Ligações")),
        )
    }

    @Test
    fun `ratings scale to 0 to 100`() {
        assertEquals(86, SManga.Rating.of(4.3, max = 5)!!.score)
        assertEquals(100, SManga.Rating.of(11, max = 10)!!.score)
        assertEquals(null, SManga.Rating.of(Double.NaN, max = 10))
        assertEquals(null, SManga.Rating.of(null, max = 10))
    }

    @Test
    fun `nothing to add keeps the description`() {
        AppSupport.altTitles = false
        AppSupport.rating = false
        AppSupport.stats = false
        AppSupport.externalLinks = false
        AppSupport.extraInfo = false
        assertEquals(" Story. ", SManga("/a", "Title", description = " Story. ").libDescription(headings))
        assertEquals(null, SManga("/a", "Title").libDescription(headings))
    }
}
