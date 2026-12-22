package keiyoushi.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageTest {
    @Test
    fun `english names give their tag`() {
        assertEquals("ja", languageTag("Japanese"))
        assertEquals("zh", languageTag(" chinese "))
        assertEquals("en", languageTag("ENGLISH"))
        assertEquals(null, languageTag("translated"))
    }

    @Test
    fun `several languages are mul`() {
        assertEquals(null, emptyList<String>().toMangaLanguage())
        assertEquals("ja", listOf("ja", "ja").toMangaLanguage())
        assertEquals("mul", listOf("ja", "en").toMangaLanguage())
    }
}
