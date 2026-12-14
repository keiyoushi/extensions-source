package eu.kanade.tachiyomi.extension.es.echomanga

import android.util.Base64
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.time.Duration.Companion.minutes

@Source
abstract class EchoManga : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(::base64ImageInterceptor)
    }

    override suspend fun getPopularMangaList(page: Int) = parseLibrary("$baseUrl/api/manga/latest?sort=views&per_page=$PER_PAGE&page=$page")

    override suspend fun getLatestMangaList(page: Int) = parseLibrary("$baseUrl/api/manga/latest?sort=recent&per_page=$PER_PAGE&page=$page")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/api/manga/latest".toHttpUrl().newBuilder()

        url.addQueryParameter("per_page", PER_PAGE.toString())
        url.addQueryParameter("page", page.toString())

        if (query.isNotBlank()) {
            url.addQueryParameter("search", query)
        }

        filters.forEach { filter ->
            when (filter) {
                is GenreFilter -> if (filter.toUriPart().isNotBlank()) url.addQueryParameter("genre", filter.toUriPart())
                is TypeFilter -> if (filter.toUriPart().isNotBlank()) url.addQueryParameter("type", filter.toUriPart())
                is StatusFilter -> if (filter.toUriPart().isNotBlank()) url.addQueryParameter("status", filter.toUriPart())
                is SortByFilter -> if (filter.toUriPart().isNotBlank()) url.addQueryParameter("sort", filter.toUriPart())
                else -> {}
            }
        }

        return parseLibrary(url.build().toString())
    }

    override fun getFilterList(data: JsonElement?) = getFilters()

    private suspend fun parseLibrary(url: String): MangasPage {
        val result = client.get(url, fetch = Fetch.XHR).parseAs<LibraryDto>()
        return MangasPage(result.items.map { it.toSManga(baseUrl) }, result.hasNextPage())
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val result = client.get("$baseUrl/api/manga-detail?slug=${manga.url}", fetch = Fetch.XHR).parseAs<MangaDto>()
        return SMangaUpdate(
            manga = result.toSManga(baseUrl),
            chapters = result.chapters.map { it.toSChapter(manga.url) },
        )
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/leer/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pages = sortedMapOf<Int, String>()
        val pool = ('a'..'z') + ('A'..'Z')
        val interfaceName = (1..(10..20).random())
            .map { pool.random() }
            .joinToString("")

        val chapterUrl = getChapterUrl(chapter)

        return runWebView(timeout = 2.minutes) {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgent = headers["User-Agent"] ?: ""

            webMessageBridge(interfaceName) { message ->
                when {
                    message == "DONE" -> {
                        if (pages.isEmpty()) {
                            reject(Exception("No pages found in chapter"))
                        } else {
                            pages.map { (number, image) ->
                                Page(number - 1, imageUrl = LOCAL_URL + image)
                            }.let(::resolve)
                        }
                    }

                    message.startsWith("PAGE:") -> {
                        val parts = message.split(":", limit = 3)

                        if (parts.size == 3) {
                            val page = parts[1].toIntOrNull()
                            val image = parts[2]

                            if (
                                page != null &&
                                image.startsWith("data:image/png;base64,")
                            ) {
                                pages[page] = image
                            }
                        }
                    }

                    message == "CLOUDFLARE" -> {
                        reject(Exception("Abra el sitio en WebView para superar la verificación de Cloudflare"))
                    }

                    message == "AD_REQUIRED" -> {
                        reject(Exception("Es necesario desbloquear el capítulo en WebView"))
                    }

                    message == "VIP_REQUIRED" -> {
                        reject(Exception("El capítulo requiere acceso VIP"))
                    }

                    message.startsWith("ERROR:") -> {
                        reject(Exception(message.removePrefix("ERROR:")))
                    }
                }
            }

            onPageStarted { url ->
                if (url == chapterUrl) {
                    evaluateJs(getInterceptorScript(interfaceName))
                }
            }

            onPageFinished { url ->
                if (url != chapterUrl) return@onPageFinished

                evaluateJs(getInterceptorScript(interfaceName))
                evaluateJs(getExtractionScript(interfaceName))
            }

            loadUrl(chapterUrl)
        }
    }

    private fun getInterceptorScript(interfaceName: String) = """
        (() => {
            if (window.__pageExtractorInstalled) return;

            const proto = CanvasRenderingContext2D.prototype;
            const original = proto.drawImage;
            const processed = new WeakSet();
            const pending = new Set();

            const send = message =>
                window.$interfaceName.postMessage(message);

            proto.drawImage = function (source, ...args) {
                const canvas = this.canvas;
                const label = canvas.getAttribute('aria-label');

                if (
                    source instanceof ImageBitmap &&
                    label?.startsWith('Capítulo') &&
                    !processed.has(canvas)
                ) {
                    const match = label.match(/pagina\s+(\d+)/i);

                    if (match) {
                        processed.add(canvas);

                        const page = Number(match[1]);

                        const task = (async () => {
                            const output = new OffscreenCanvas(
                                source.width,
                                source.height
                            );

                            output.getContext('2d').drawImage(source, 0, 0);

                            const blob = await output.convertToBlob({
                                type: 'image/png'
                            });

                            const base64 = await new Promise((resolve, reject) => {
                                const reader = new FileReader();
                                reader.onload = () => resolve(reader.result);
                                reader.onerror = reject;
                                reader.readAsDataURL(blob);
                            });

                            send('PAGE:' + page + ':' + base64);
                        })().catch(error => {
                            send('ERROR:' + error.message);
                        });

                        pending.add(task);
                        task.finally(() => pending.delete(task));
                    }
                }

                return original.call(this, source, ...args);
            };

            window.__pageExtractorInstalled = true;
            window.__pageExtractorPending = pending;
        })();
    """.trimIndent()

    private fun getExtractionScript(interfaceName: String) = """
        (async () => {
            const delay = ms =>
                new Promise(resolve => setTimeout(resolve, ms));

            const send = message =>
                window.$interfaceName.postMessage(message);

            const getBlockReason = () => {

                if (document.querySelector(
                    '[role="dialog"][aria-labelledby="gate-modal-title"]'
                )) {
                    return 'AD_REQUIRED';
                }

                const isVip = [...document.querySelectorAll('main')]
                    .some(main => {
                        const text = main.innerText || '';

                        return (
                            text.toLowerCase().includes('acceso anticipado vip') &&
                            text.toLowerCase().includes('reservado para miembros vip')
                        );
                    });

                return isVip ? 'VIP_REQUIRED' : null;
            };

            try {
                await delay(1000);

                const initialBlock = getBlockReason();

                if (initialBlock) {
                    send(initialBlock);
                    return;
                }

                let stableRounds = 0;
                let previousHeight = 0;
                let previousCanvasCount = 0;

                for (let step = 0; step < 200; step++) {
                    const canvases = document.querySelectorAll(
                        'canvas[aria-label^="Capítulo"]'
                    );

                    const currentHeight = document.documentElement.scrollHeight;

                    if (
                        currentHeight === previousHeight &&
                        canvases.length === previousCanvasCount
                    ) {
                        stableRounds++;
                    } else {
                        stableRounds = 0;
                    }

                    previousHeight = currentHeight;
                    previousCanvasCount = canvases.length;

                    const atBottom =
                        window.scrollY + window.innerHeight >=
                        document.documentElement.scrollHeight - 10;

                    if (atBottom && stableRounds >= 4) break;

                    window.scrollBy({
                        top: Math.max(300, window.innerHeight * 0.8),
                        behavior: 'instant'
                    });

                    await delay(600);
                }

                const pending = window.__pageExtractorPending;

                while (pending && pending.size > 0) {
                    await Promise.all([...pending]);
                }

                send('DONE');
            } catch (error) {
                send('ERROR:' + error.message);
            }
        })();
    """.trimIndent()

    private fun base64ImageInterceptor(
        chain: Interceptor.Chain,
    ): Response {
        val request = chain.request()
        val url = request.url.toString()

        if (!url.startsWith("${LOCAL_URL}data:image/")) {
            return chain.proceed(request)
        }

        val headerEnd = url.indexOf(',')
        val metadata = url.substring(0, headerEnd).removePrefix(LOCAL_URL)
        val base64 = url.substring(headerEnd + 1)

        val mimeType = metadata.substringBefore(';').removePrefix("data:")

        val bytes = Base64.decode(base64, Base64.DEFAULT)

        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", mimeType)
            .header("Content-Length", bytes.size.toString())
            .body(bytes.toResponseBody(mimeType.toMediaType()))
            .build()
    }

    companion object {
        const val PER_PAGE = 60
        const val LOCAL_URL = "http://127.0.0.1/"
    }
}
