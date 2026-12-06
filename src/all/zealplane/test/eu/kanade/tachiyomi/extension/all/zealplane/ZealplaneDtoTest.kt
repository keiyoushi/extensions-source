package eu.kanade.tachiyomi.extension.all.zealplane

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Fixture is a trimmed capture of GET https://www.zealplane.com/api/projects (2026-12-06).
class ZealplaneDtoTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun catalog(): List<ProjectDto> = json.decodeFromString<List<ProjectDto>>(
        ZealplaneDtoTest::class.java.classLoader!!.getResourceAsStream("sample-projects.json")!!
            .bufferedReader().readText(),
    )

    @Test
    fun parsesAllEntries() {
        assertEquals(3, catalog().size)
    }

    @Test
    fun prefersImagesOverComicPages() {
        val pagla = catalog().first { it.id == "684d4a3c88b4ebf3500120f6" }
        assertEquals(6, pagla.pageList.size)
        assertTrue(pagla.pageList.first().startsWith("https://res.cloudinary.com/"))
    }

    @Test
    fun fallsBackToComicPagesWhenImagesEmpty() {
        val horror = catalog().first { it.id == "67da8a367e52e30f27c313c0" }
        assertEquals(19, horror.pageList.size)
    }

    @Test
    fun emptyPageListWhenNoPages() {
        val chullu = catalog().first { it.id == "67b417e1b58fee068ef0be8d" }
        assertTrue(chullu.pageList.isEmpty())
    }

    @Test
    fun searchMatchesNameAndTags() {
        val entries = catalog()
        assertTrue(entries.any { it.matches("horror") })
        assertTrue(entries.any { it.matches("दादू") })
    }

    @Test
    fun parsesSynopsis() {
        val chullu = catalog().first { it.id == "67b417e1b58fee068ef0be8d" }
        assertTrue(chullu.description?.isNotBlank() == true)
        assertTrue(chullu.description!!.contains("Chullu"))
    }
}