package eu.kanade.tachiyomi.extension.ru.rutoki

import org.junit.Assert.assertEquals
import org.junit.Test

class RutokiParsersTest {

    @Test
    fun removeChapterSuffixStripsRutokiChapterMarker() {
        assertEquals("hj3753565", "hj3753565c159".removeChapterSuffix())
        assertEquals("hj3753565", "hj3753565n125".removeChapterSuffix())
        assertEquals("kh4058554", "kh4058554n22".removeChapterSuffix())
        assertEquals("dx4307569", "dx4307569c167".removeChapterSuffix())
    }

    @Test
    fun removeChapterSuffixKeepsPlainMangaSlug() {
        assertEquals("hj3753565", "hj3753565".removeChapterSuffix())
        assertEquals("kh4058554n22x", "kh4058554n22x".removeChapterSuffix())
    }
}
