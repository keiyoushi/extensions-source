package keiyoushi.source.model

import keiyoushi.source.internal.AppSupport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class LibConversionsTest {
    private val altTitles = AppSupport.altTitles

    @After
    fun restore() {
        AppSupport.altTitles = altTitles
    }

    @Test
    fun `apps with the members get the description as it is`() {
        AppSupport.altTitles = true
        val manga = SManga("/a", "Title", altTitles = listOf("Other"), description = "Story.")
        assertEquals("Story.", manga.libDescription())
    }

    @Test
    fun `older apps get alt titles in the description`() {
        AppSupport.altTitles = false
        val manga = SManga("/a", "Title", altTitles = listOf(" Other ", "title", "Other", ""), description = "Story.")
        assertEquals("Story.\n\n**Alternative Names:**\n- Other", manga.libDescription())
    }

    @Test
    fun `nothing to add keeps the description`() {
        AppSupport.altTitles = false
        assertEquals(" Story. ", SManga("/a", "Title", description = " Story. ").libDescription())
        assertEquals(null, SManga("/a", "Title").libDescription())
    }
}
