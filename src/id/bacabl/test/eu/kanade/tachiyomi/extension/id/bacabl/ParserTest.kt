package eu.kanade.tachiyomi.extension.id.bacabl

import eu.kanade.tachiyomi.source.model.SManga
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ParserTest {

    private fun parse(html: String) = Jsoup.parse(html, "https://bacabl.net/")

    @Test
    fun mangaList() {
        val document = parse(
            """
            <html><body>
            <a href=https://bacabl.net/manga/projection-meongmeongi><span>1 Projection - Meongmeongi</span></a>
            <div>
              <a href=https://bacabl.net/manga/the-blood-moon-yuzuya-yujeuya><img alt="The Blood Moon (Yuzuya) - Yujeuya" data-original=https://manhwacap.net/covers/the-blood-moon-yuzuya-yujeuya.webp src=/public/assets/images/first.webp></a>
              <div>
                <a href=https://bacabl.net/manga/the-blood-moon-yuzuya-yujeuya><h3>The Blood Moon (Yuzuya) - Yujeuya</h3></a>
                <a href=https://bacabl.net/manga/the-blood-moon-yuzuya-yujeuya/chapter-60-end><span>Chapter 60 - End</span></a>
              </div>
            </div>
            <div>
              <a href=https://bacabl.net/manga/alpha-injection-hwagalma><img alt="Alpha Injection - Hwagalma" data-original=https://manhwacap.net/covers/alpha-injection-hwagalma.webp src=/public/assets/images/first.webp></a>
              <div><a href=https://bacabl.net/manga/alpha-injection-hwagalma><h3>Alpha Injection - Hwagalma</h3></a></div>
            </div>
            <div role=navigation><a href="/?page=2">2</a><a href="/?page=2">›</a></div>
            </body></html>
            """,
        )

        val (mangas, hasNextPage) = parseMangaList(document)
        assertEquals(2, mangas.size)
        assertTrue(hasNextPage)

        val first = mangas[0]
        assertEquals("the-blood-moon-yuzuya-yujeuya", first.slug)
        assertEquals("The Blood Moon (Yuzuya) - Yujeuya", first.title)
        assertEquals("https://manhwacap.net/covers/the-blood-moon-yuzuya-yujeuya.webp", first.thumbnailUrl)
        assertEquals("alpha-injection-hwagalma", mangas[1].slug)
    }

    @Test
    fun mangaListLastPage() {
        val document = parse(
            """
            <html><body>
            <a href=https://bacabl.net/manga/alpha-injection-hwagalma><img alt="Alpha Injection - Hwagalma" data-original=https://manhwacap.net/covers/alpha-injection-hwagalma.webp></a>
            <a href=https://bacabl.net/manga/alpha-injection-hwagalma><h3>Alpha Injection - Hwagalma</h3></a>
            <div role=navigation><a href="/?page=7">Sebelumnya</a><a href="/?page=8">8</a></div>
            </body></html>
            """,
        )

        val (mangas, hasNextPage) = parseMangaList(document)
        assertEquals(1, mangas.size)
        assertFalse(hasNextPage)
    }

    @Test
    fun mangaDetails() {
        val manga = parseMangaDetails(parse(DETAILS_HTML))
        assertEquals("Projection - Meongmeongi", manga.title)
        assertEquals("https://manhwacap.net/covers/projection-meongmeongi.webp", manga.thumbnailUrl)
        assertEquals("Projection baca manhwa, Projection komik bl", manga.description)
        assertEquals("Romance, Drama, BL, Rape, Gore", manga.genre)
        assertEquals(SManga.ONGOING, manga.status)
    }

    @Test
    fun chapterList() {
        val (chapters, lastUpdated) = parseChapterList(parse(DETAILS_HTML))
        assertEquals(3, chapters.size)
        assertEquals(Instant.parse("2026-11-25T07:46:32Z").toEpochMilli(), lastUpdated)

        assertEquals("CTeam Chapter 66", chapters[0].name)
        assertEquals("/manga/projection-meongmeongi/chapter-66-cteam", chapters[0].url)
        assertEquals(66f, chapters[0].number, 0.001f)

        assertEquals("Chapter 31.1", chapters[1].name)
        assertEquals(31.1f, chapters[1].number, 0.001f)

        assertEquals("CTeam Chapter 65", chapters[2].name)
        assertEquals("/manga/projection-meongmeongi/chapter-65-cteam", chapters[2].url)
    }

    @Test
    fun pageList() {
        val document = parse(
            """
            <html><body>
            <img src=/public/assets/images/logo-blkomik.svg>
            <img data-cdn=https://manhwacap.net/projection-meongmeongi/chapter-66-cteam/0.webp data-original=https://manhwacap.net/projection-meongmeongi/chapter-66-cteam/0.webp src=https://manhwacap.net/projection-meongmeongi/chapter-66-cteam/0.webp>
            <img data-cdn=https://manhwacap.net/projection-meongmeongi/chapter-66-cteam/1.webp data-original=https://manhwacap.net/projection-meongmeongi/chapter-66-cteam/1.webp src=https://manhwacap.net/projection-meongmeongi/chapter-66-cteam/1.webp>
            <img data-original=https://manhwacap.net/covers/projection-meongmeongi.webp src=https://manhwacap.net/covers/projection-meongmeongi.webp>
            </body></html>
            """,
        )

        val pages = parsePageList(document)
        assertEquals(2, pages.size)
        assertEquals("https://manhwacap.net/projection-meongmeongi/chapter-66-cteam/0.webp", pages[0].imageUrl)
        assertEquals("https://manhwacap.net/projection-meongmeongi/chapter-66-cteam/1.webp", pages[1].imageUrl)
    }

    @Test
    fun pageListFallsBackToDataOriginal() {
        val document = parse(
            """
            <html><body>
            <img data-original=https://manhwacap.net/a/chapter-1/0.webp src=/public/assets/images/first.webp>
            <img data-original=https://manhwacap.net/covers/a.webp src=/public/assets/images/first.webp>
            </body></html>
            """,
        )

        val pages = parsePageList(document)
        assertEquals(1, pages.size)
        assertEquals("https://manhwacap.net/a/chapter-1/0.webp", pages[0].imageUrl)
    }

    private companion object {
        val DETAILS_HTML = """
            <html><head>
            <meta content="https://manhwacap.net/covers/projection-meongmeongi.webp" property="og:image">
            </head><body>
            <h1>Projection - Meongmeongi</h1>
            <table>
              <tr><td>Terakhir Diperbarui<td><td>2026-11-25 14:46:32
              <tr><td>Genre<td><td>
                <a href="https://bacabl.net/search/manga?genre=Romance">Romance</a>
                <a href="https://bacabl.net/search/manga?genre=Drama">Drama</a>
                <a href="https://bacabl.net/search/manga?genre=BL">BL</a>
              <tr><td>Tags<td><td>
                <a href="https://bacabl.net/search/manga?tag=Rape">Rape</a>
                <a href="https://bacabl.net/search/manga?tag=Gore">Gore</a>
              <tr><td>Tahun<td><td>2022
              <tr><td>Status<td><td>Ongoing
            </table>
            <div><h2>Ringkasan</h2><div class="work-break">Projection baca manhwa, Projection komik bl</div></div>
            <div id=chapter>
              <a href=https://bacabl.net/manga/projection-meongmeongi/chapter-66-cteam><div><em class=chap-team>CTeam</em> <span>Chapter 66</span> <span> 1 wks </span></div></a>
              <a href=https://bacabl.net/manga/projection-meongmeongi/chapter-31-1><div><span>Chapter 31.1</span> <span> 1 wks </span></div></a>
              <a href=https://bacabl.net/manga/projection-meongmeongi/chapter-65-cteam><div><em class=chap-team>CTeam</em> <span>Chapter 65</span> <span> 1 wks </span></div></a>
            </div>
            </body></html>
        """
    }
}
