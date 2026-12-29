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
    fun `comic types give their language`() {
        listOf("Manga", " MANGÁ ", "Манга", "مانجا", "مانغا", "มังงะ").forEach { assertEquals("ja", comicTypeLanguage(it)) }
        listOf("Manhwa", "manwha", "Манхва", "مانهوا", "มังฮวา").forEach { assertEquals("ko", comicTypeLanguage(it)) }
        listOf("MANHUA", "Маньхуа", "مانها", "มังฮัว").forEach { assertEquals("zh", comicTypeLanguage(it)) }
        assertEquals(null, comicTypeLanguage("Comic"))
        assertEquals(null, comicTypeLanguage(null))
    }

    @Test
    fun `countries give their language`() {
        assertEquals("ja", countryLanguage("JP"))
        assertEquals("ko", countryLanguage("kr"))
        assertEquals("zh", countryLanguage("CN"))
        assertEquals("zh-Hant", countryLanguage("TW"))
        assertEquals(null, countryLanguage("US"))
        assertEquals(null, countryLanguage(null))
    }

    @Test
    fun `several languages are mul`() {
        assertEquals(null, emptyList<String>().toMangaLanguage())
        assertEquals("ja", listOf("ja", "ja").toMangaLanguage())
        assertEquals("mul", listOf("ja", "en").toMangaLanguage())
    }
}
