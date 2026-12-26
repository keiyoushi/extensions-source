package eu.kanade.tachiyomi.extension.en.hiveworks

import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

class HiveworksSearchTest {
    @Test
    fun searchAcrossLists() = runBlocking {
        val base = "https://hiveworkscomics.com"
        val hiatus = HiatusFilter()
        val originals = OriginalsFilter()
        val filters = FilterList(hiatus, originals, SortFilter())
        val targets = searchTargets(base, filters)
        assertEquals(listOf(base, "$base/completed", "$base/hiatus", "$base/kids", "$base/originals"), targets.map { it.first })
        assertEquals(targets, searchTargets(base, FilterList()))

        val pages = mapOf(
            "$base/hiatus" to """
                <div class="comicblock"><a class="comiclink" href="/halos"><h1>Goodbye to Halos</h1></a><div class="description">*Halos*</div></div>
                <div class="comicblock"><a class="comiclink" href="/hello"><h1>Hello</h1></a></div>
            """,
            "$base/originals" to """
                <div class="originalsblock"><a href="//hiveworkscomics.com/halos"><img><img></a><div class="header">Goodbye to Halos by A</div></div>
                <div class="originalsblock"><a href="$base/again"><img><img></a><div class="header">a goodbye by B</div></div>
            """,
        )
        suspend fun results(query: String) = searchResults(searchTargets(base, filters), query, filters) { url ->
            Jsoup.parse(pages[url].orEmpty(), url)
        }
        suspend fun titles(query: String) = results(query).map { it.title }

        val expected = listOf("a goodbye", "Goodbye to Halos")
        assertEquals(expected, titles("goodbye"))
        assertEquals("\\*Halos\\*", results("halos").single().description)
        assertEquals(expected + "Hello", titles(""))
        hiatus.state = true
        originals.state = true
        assertEquals(listOf("$base/hiatus" to false, "$base/originals" to true), searchTargets(base, filters))
        assertEquals(expected, titles("goodbye"))
        assertEquals(emptyList<String>(), titles("missing"))
    }

    @Test
    fun pagesAreFetchedInParallel() = runBlocking {
        val filters = FilterList()
        val targets = searchTargets("https://hiveworkscomics.com", filters)
        var started = 0
        val allStarted = CompletableDeferred<Unit>()
        withTimeout(5.seconds) {
            searchResults(targets, "", filters) {
                if (++started == targets.size) allStarted.complete(Unit)
                allStarted.await()
                Jsoup.parse("")
            }
        }
        assertEquals(targets.size, started)
    }

    @Test(expected = IOException::class)
    fun failedPageFailsSearch() = runBlocking<Unit> {
        val base = "https://hiveworkscomics.com"
        val filters = FilterList()
        withTimeout(5.seconds) {
            searchResults(searchTargets(base, filters), "", filters) { url ->
                if (url == "$base/hiatus") throw IOException("Unavailable")
                awaitCancellation()
            }
        }
    }

    @Test(expected = CancellationException::class)
    fun cancellationStopsSearch() = runBlocking<Unit> {
        val base = "https://hiveworkscomics.com"
        val filters = FilterList()
        searchResults(searchTargets(base, filters), "", filters) { url ->
            if (url == base) throw CancellationException()
            Jsoup.parse("")
        }
    }

    @Test
    fun originalsUseLocalSortAndOptionalBylines() = runBlocking {
        val sort = SortFilter().apply { state = 2 }
        val filters = FilterList(OriginalsFilter().apply { state = true }, sort)
        val targets = searchTargets("https://hiveworkscomics.com", filters)
        suspend fun results() = searchResults(targets, "", filters) { url ->
            Jsoup.parse(
                """
                <div class="originalsblock"><a href="/a"></a><div class="header">a goodbye by B</div></div>
                <div class="originalsblock"><a href="/z"></a><div class="header">Zero</div></div>
                """,
                url,
            )
        }
        val descending = results()
        assertEquals(listOf("Zero", "a goodbye"), descending.map { it.title })
        assertNull(descending.first().author)
        assertNull(descending.first().artist)
        assertEquals("B", descending.last().author)
        assertEquals("B", descending.last().artist)
        sort.state = 1
        assertEquals(listOf("a goodbye", "Zero"), results().map { it.title })
    }

    @Test
    fun explicitSortKeepsServerOrder() = runBlocking {
        val base = "https://hiveworkscomics.com"
        val filters = FilterList(GenreFilter().apply { state = 1 }, SortFilter().apply { state = 2 })
        val targets = searchTargets(base, filters)
        assertEquals(listOf("$base/home/genre/action/adventure/sortby/z-a" to false), targets)
        val results = searchResults(targets, "", filters) { url ->
            Jsoup.parse(
                """
                <div class="comicblock"><a class="comiclink" href="/z"><h1>Z</h1></a></div>
                <div class="comicblock"><a class="comiclink" href="/a"><h1>A</h1></a></div>
                """,
                url,
            )
        }
        assertEquals(listOf("Z", "A"), results.map { it.title })
    }
}
