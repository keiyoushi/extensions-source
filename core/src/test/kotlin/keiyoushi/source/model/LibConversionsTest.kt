package keiyoushi.source.model

import eu.kanade.tachiyomi.source.model.UpdateStrategy
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import eu.kanade.tachiyomi.source.model.SChapter as LibSChapter
import eu.kanade.tachiyomi.source.model.SManga as LibSManga

// The stub is an app with every preview member, so these run as on a 1.7 app
@Suppress("DEPRECATION", "PropertyName")
class LibConversionsTest {
    @Suppress("ktlint:standard:property-naming")
    private class AppManga : LibSManga {
        override var url = "/m"
        override var title = "T"
        override var thumbnail_url: String? = null
        override var artist: String? = null
        override var author: String? = null
        override var status = 0
        override var description: String? = null
        override var genre: String? = null
        override var update_strategy = UpdateStrategy.ALWAYS_UPDATE
        override var memo = JsonObject(emptyMap())
        override var initialized = false
        override var altTitles = emptyList<String>()
        override var banner: String? = null
        override var language: String? = null
        override var originalLanguage: String? = null
        override var sexualContent = LibSManga.SexualContent.Safe

        @Deprecated("Provide SManga.rating instead")
        override var score: Int? = null
        override var genres = emptyList<String>()
        override var readingMode: LibSManga.ReadingMode? = null
        override var rating: LibSManga.Rating? = null
        override var trackers = emptyMap<LibSManga.Tracker, String>()
        override var externalLinks = emptyList<LibSManga.ExternalLink>()
    }

    @Suppress("ktlint:standard:property-naming")
    private class AppChapter : LibSChapter {
        override var url = "/c"
        override var name = "Ch"
        override var chapter_number = -1f
        override var scanlator: String? = null
        override var date_upload = 0L
        override var memo = JsonObject(emptyMap())
        override var number: String? = null
        override var volume: String? = null
        override var scanlators = emptyList<String>()
        override var language: String? = null
        override var contentAccess: LibSChapter.ContentAccess = LibSChapter.ContentAccess.Open
        override var note: String? = null
        override var thumbnail: LibSChapter.Thumbnail? = null
    }

    // toLib on an app object: the stub's create() can't run, so the generated part (the members these tests read) by hand
    private fun SChapter.toApp() = AppChapter().also {
        it.number = number
        it.scanlators = scanlators
        toLibByHand(it)
    }

    private fun SManga.toApp() = AppManga().also {
        it.status = status
        it.genres = genres
        toLibByHand(it)
    }

    @Test
    fun `a chapter handed back as it came keeps the app's legacy values`() {
        val app = AppChapter().apply {
            chapter_number = 12f // the app's own parse of the name
            scanlator = "A & B"
        }
        val core = app.toCore()
        assertEquals(null, core.number)
        assertEquals(12f, core.chapter_number) // the source reads what the app sent
        val back = core.toApp()
        assertEquals(12f, back.chapter_number)
        assertEquals("A & B", back.scanlator)
        assertEquals(null, back.number)
        assertEquals(emptyList<String>(), back.scanlators)
    }

    @Test
    fun `only what the source writes goes back`() {
        val core = AppChapter().apply { chapter_number = 12f }.toCore().apply { number = "3" }
        assertEquals(3f, core.toApp().chapter_number)
        val written = SChapter.create().apply {
            chapter_number = 20240102f
            scanlator = "A & B"
        }.toApp()
        assertEquals("20240102", written.number)
        assertEquals(listOf("A & B"), written.scanlators)
    }

    @Test
    fun `a genre written on a passed-in manga reaches both members`() {
        val app = AppManga().apply {
            genre = "Old"
            genres = listOf("Old")
        }
        val core = app.toCore().apply { genre = "Action, Drama" }
        val back = core.toApp()
        assertEquals("Action, Drama", back.genre)
        assertEquals(listOf("Action", "Drama"), back.genres)
        assertEquals("Old", app.toCore().toApp().genre)
    }

    @Test
    fun `statuses the app has stay`() {
        val back = SManga.create().apply { status = SManga.DROPPED }.toApp()
        assertEquals(SManga.DROPPED, back.status)
    }
}
