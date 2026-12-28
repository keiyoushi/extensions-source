package eu.kanade.tachiyomi.extension.es.kumanga

import kotlinx.serialization.json.Json
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import kotlin.io.encoding.Base64

class ChapterParserTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun setUp() {
            Injekt.addSingleton(Json { ignoreUnknownKeys = true })
        }
    }

    private val baseUrl = "https://www.kumanga.com/manga/6800/real-man"

    @Test
    fun `parses current kx-chapter-link HTML and window JAJ JSON`() {
        val html = """
            <div class="media-section media-chs-list">
                <div class="media-chapter" data-sort="280">
                    <a href="/manga/6800/capitulo/280" class="link-default kx-chapter-link">
                        <div class="media-chapter__name"><font><span class="kx-chap-name">Capítulo 280</span></font></div>
                    </a>
                </div>
                <div class="media-chapter" data-sort="279">
                    <a href="/manga/6800/capitulo/279" class="link-default kx-chapter-link">
                        <div class="media-chapter__name">
                            <font>
                                <span class="kx-chap-name">Capítulo 279</span>
                                <span class="pl-4 no_mobil">El inicio</span>
                            </font>
                        </div>
                    </a>
                </div>
            </div>
            <script>
                window.JAJ = [{"kxN":"278.5","title":"Extra"},{"kxN":"278","title":null}];
                window.EXTRA_CHAPTERS = window.JAJ;
            </script>
        """.trimIndent()

        val chapters = ChapterParser.parseChapters(Jsoup.parse(html, baseUrl), 6800, expectedTotal = 4)
        assertEquals(4, chapters.size)
        assertEquals("/manga/6800/capitulo/280", chapters[0].url)
        assertEquals("Capítulo 280", chapters[0].name)
        assertEquals(280.0, chapters[0].number!!, 0.001)
        assertEquals("Capítulo 279: El inicio", chapters[1].name)
        assertEquals("/manga/6800/capitulo/278.5", chapters[2].url)
        assertEquals("Capítulo 278.5: Extra", chapters[2].name)
        assertEquals(278.5, chapters[2].number!!, 0.001)
        assertEquals("Capítulo 278", chapters[3].name)
    }

    @Test
    fun `survives completely renamed classes, tags, and split chapter label`() {
        val html = """
            <section class="totally-new-container">
                <article class="random-row">
                    <a href="/manga/6800/capitulo/10" class="brand-new-link">
                        <div><em class="x1">Capítulo</em><i class="x2">10</i><small class="x3">Final</small></div>
                    </a>
                </article>
            </section>
            <script>
                window.__secret = [{"z9Q":"9","t8W":"Penúltimo [parte 1}]"},{"z9Q":"8","t8W":null}];
            </script>
        """.trimIndent()

        val chapters = ChapterParser.parseChapters(Jsoup.parse(html, baseUrl), 6800, expectedTotal = 3)
        assertEquals(3, chapters.size)
        assertEquals("Capítulo 10: Final", chapters[0].name)
        assertEquals("Capítulo 9: Penúltimo [parte 1}]", chapters[1].name)
        assertEquals("Capítulo 8", chapters[2].name)
    }

    @Test
    fun `ignores hidden decoy links and hidden spans`() {
        val html = """
            <div hidden><a href="/manga/6800/capitulo/999"><span>Capítulo 999</span></a></div>
            <div class="d-none"><a href="/manga/6800/capitulo/998"><span>Capítulo 998</span></a></div>
            <div style="display: none"><a href="/manga/6800/capitulo/997"><span>Capítulo 997</span></a></div>
            <div style="visibility: hidden"><a href="/manga/6800/capitulo/996"><span>Capítulo 996</span></a></div>
            <div style="opacity: 0"><a href="/manga/6800/capitulo/995"><span>Capítulo 995</span></a></div>
            <div>
                <a href="/manga/6800/capitulo/1">
                    <span>Capítulo 1</span>
                    <span hidden>Trampa</span>
                    <span style="display:none">Trampa 2</span>
                    <span>Real</span>
                </a>
            </div>
        """.trimIndent()

        val chapters = ChapterParser.parseChapters(Jsoup.parse(html, baseUrl), 6800, expectedTotal = 1)
        assertEquals(1, chapters.size)
        assertEquals("/manga/6800/capitulo/1", chapters[0].url)
        assertEquals("Capítulo 1: Real", chapters[0].name)
    }

    @Test
    fun `picks true chapter number key over decoy DB IDs and manga IDs`() {
        val html = """
            <div>
                <a href="/manga/6800/capitulo/25"><span>Capítulo 25</span></a>
                <a href="/manga/6800/capitulo/24"><span>Capítulo 24</span></a>
            </div>
            <script>
                var fake = [{"width":768,"slides":3},{"width":1024,"slides":4}];
                var data = [
                    {"mangaId":6800,"dbId":789318,"order":1,"randNum":"23","label":"Vigesimotercero"},
                    {"mangaId":6800,"dbId":789317,"order":2,"randNum":"22","label":null},
                    {"mangaId":6800,"dbId":789316,"order":3,"randNum":"21","label":null}
                ];
            </script>
        """.trimIndent()

        val chapters = ChapterParser.parseChapters(Jsoup.parse(html, baseUrl), 6800, expectedTotal = 5)
        assertEquals(5, chapters.size)
        assertEquals(listOf(25.0, 24.0, 23.0, 22.0, 21.0), chapters.map { it.number })
        assertEquals("Capítulo 23: Vigesimotercero", chapters[2].name)
    }

    @Test
    fun `decodes base64 encoded chapter array`() {
        val rawJson = """[{"aB":"2","t":"Segundo"},{"aB":"1","t":null}]"""
        val encoded = Base64.encode(rawJson.encodeToByteArray())
        val html = """
            <div><a href="/manga/6800/capitulo/3"><span>Capítulo 3</span></a></div>
            <script>
                window.EXTRA_CHAPTERS = JSON.parse(decode_base64_kx("$encoded"));
            </script>
        """.trimIndent()

        val chapters = ChapterParser.parseChapters(Jsoup.parse(html, baseUrl), 6800, expectedTotal = 3)
        assertEquals(3, chapters.size)
        assertEquals("Capítulo 2: Segundo", chapters[1].name)
        assertEquals("Capítulo 1", chapters[2].name)
    }

    @Test
    fun `decodes JSON parse escaped string array`() {
        val html = """
            <div><a href="/manga/6800/capitulo/3"><span>Capítulo 3</span></a></div>
            <script>
                window.EXTRA_CHAPTERS = JSON.parse("[{\"k1\":\"2\",\"k2\":\"Dos\"},{\"k1\":\"1\",\"k2\":null}]");
            </script>
        """.trimIndent()

        val chapters = ChapterParser.parseChapters(Jsoup.parse(html, baseUrl), 6800, expectedTotal = 3)
        assertEquals(3, chapters.size)
        assertEquals("Capítulo 2: Dos", chapters[1].name)
        assertEquals("Capítulo 1", chapters[2].name)
    }

    @Test
    fun `handles single chapter manga without matching unrelated scripts`() {
        val html = """
            <script type="application/ld+json">{"@context":"https://schema.org","@type":"Book","name":"Animagami"}</script>
            <div><a href="/manga/15058/capitulo/1"><span>Capítulo 1</span></a></div>
            <script>var cfg = [{"width":768,"slides":3}];</script>
        """.trimIndent()

        val chapters = ChapterParser.parseChapters(
            Jsoup.parse(html, "https://www.kumanga.com/manga/15058/animagami"),
            15058,
            expectedTotal = 1,
        )
        assertEquals(1, chapters.size)
        assertEquals("Capítulo 1", chapters[0].name)
    }
}
