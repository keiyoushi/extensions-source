package eu.kanade.tachiyomi.extension.all.cloudinsect

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode

@Source
abstract class CloudInsect : KeiSource() {

    private val siteLang: String
        get() = lang.replace("-", "")

    private val dataAttr: String
        get() = "data-${lang.lowercase()}"

    override val supportsLatest = false

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::compositeTextInterceptor)

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val doc = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        return MangasPage(listOf(parseManga(doc)), false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val popular = getPopularMangaList(page)
        return MangasPage(popular.mangas.filter { it.title.contains(query, ignoreCase = true) }, popular.hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host.removePrefix("www.")) return null
        return parseManga(client.get(baseUrl, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val doc = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseManga(doc), parseChapters(doc))
    }

    private fun parseManga(doc: Document): SManga {
        val cover = doc.selectFirst("a.chapter-row")?.attr("style")
            ?.substringAfter("url('", "")
            ?.substringBefore("')", "")
            ?.takeIf { it.isNotBlank() }
            ?.let { "$baseUrl/$it" }

        return SManga(
            url = "/",
            title = doc.selectFirst("#site-title")!!.attr(dataAttr),
            author = "WLOP",
            artist = "WLOP",
            description = doc.selectFirst("p.subtitle")?.attr(dataAttr),
            status = SManga.Status.ONGOING,
            thumbnailUrl = cover,
            initialized = true,
        )
    }

    private fun parseChapters(doc: Document): List<SChapter> = doc.select("nav.catalog a.chapter-row").map { row ->
        SChapter(
            url = row.absUrl("href").toHttpUrl().encodedPath,
            name = row.selectFirst(".chapter-name")!!.attr(dataAttr),
        )
    }.reversed()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val doc = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val container = doc.selectFirst("main.comic[data-lang-page=$siteLang]") ?: doc.selectFirst("main.comic")!!

        val pages = mutableListOf<Page>()
        var currentImageUrl: String? = null
        val pendingBlocks = mutableListOf<FragmentBlock>()

        fun flushCurrent() {
            val img = currentImageUrl
            if (img == null && pendingBlocks.isEmpty()) return
            val url = if (pendingBlocks.isEmpty()) {
                img
            } else {
                val encoded = pendingBlocks.toJsonString()
                if (img != null) {
                    img.toHttpUrl().newBuilder().fragment(encoded).build().toString()
                } else {
                    "$baseUrl/$TEXT_CARD_PATH#$encoded"
                }
            }
            pages += Page(pages.size, imageUrl = url)
            currentImageUrl = null
            pendingBlocks.clear()
        }

        for (child in container.children()) {
            when {
                child.tagName() == "figure" && child.hasClass("panel") -> {
                    flushCurrent()
                    // Motion-only panels hold a video, not an image
                    child.selectFirst("img")?.absUrl("src")?.takeIf(String::isNotBlank)?.let { currentImageUrl = it }
                }
                child.tagName() == "section" && child.hasClass("opening") -> {
                    child.select(".opening-brand, .opening-title, .opening-time, p").forEach { el ->
                        when {
                            el.hasClass("opening-time") -> el.localizedText()?.let {
                                pendingBlocks += FragmentBlock(it, TextStyle.OPENING_SUB)
                            }
                            el.tagName() == "p" -> pendingBlocks += el.extractBlocks()
                            else -> el.localizedText()?.let {
                                pendingBlocks += FragmentBlock(it, TextStyle.OPENING_TITLE)
                            }
                        }
                    }
                }
                child.tagName() == "p" && child.hasClass("text") -> {
                    pendingBlocks += child.extractBlocks()
                }
            }
        }
        flushCurrent()

        return pages
    }

    // Newer chapters split a paragraph's speech into one span per speaker;
    // older chapters duplicate the whole comic per language with inline text
    private fun Element.extractBlocks(): List<FragmentBlock> {
        val sources = select("*").filter { it.hasAttr(dataAttr) }.ifEmpty { listOf(this) }
        return sources.mapNotNull { source ->
            source.localizedText()?.let { FragmentBlock(it, source.textStyle(this)) }
        }
    }

    // The localized attribute carries the text with HTML entities; fragments
    // without text in this language are left blank; older chapters keep the
    // text inline in their per-language copy instead
    private fun Element.localizedText(): String? {
        if (!hasAttr(dataAttr)) {
            return textWithLineBreaks().normalized().takeIf { it.isNotBlank() }
        }
        return attr(dataAttr).takeIf { it.isNotBlank() }
            ?.let { Jsoup.parseBodyFragment(it).body().textWithLineBreaks().normalized() }
    }

    private fun String.normalized(): String = replace('\u00A0', ' ')
        .lines()
        .joinToString("\n") { it.trim() }
        .trim()

    private fun Element.textWithLineBreaks(): String = buildString {
        for (node in childNodes()) {
            when (node) {
                is TextNode -> append(node.wholeText)
                is Element -> if (node.tagName() == "br") append('\n') else append(node.textWithLineBreaks())
            }
        }
    }

    private fun Element.textStyle(parent: Element? = null): TextStyle = when {
        hasClass("moon") -> TextStyle.MOON
        hasClass("xiyang") -> TextStyle.XIYANG
        hasClass("other") -> TextStyle.OTHER
        hasClass("sound-effect") -> TextStyle.SOUND_EFFECT
        hasClass("quote") || hasClass("appendix") || hasClass("appendix-title") -> TextStyle.QUOTE
        hasClass("right") || parent?.hasClass("right") == true -> TextStyle.NARRATION_RIGHT
        hasClass("center") || parent?.hasClass("center") == true -> TextStyle.NARRATION_CENTERED
        else -> TextStyle.NARRATION
    }

    @Serializable
    private class FragmentBlock(
        val text: String,
        val style: TextStyle,
    )

    private fun compositeTextInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url

        if (url.fragment.isNullOrEmpty()) return chain.proceed(request)
        val blocks = url.fragment!!.parseAs<List<FragmentBlock>>()

        if (url.encodedPath == "/$TEXT_CARD_PATH") {
            val output = Buffer()
            renderBitmap(base = null, blocks = blocks, output = output)
            return Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(output.asResponseBody(JPEG_MEDIA_TYPE, output.size))
                .build()
        }

        val response = chain.proceed(request)
        if (!response.isSuccessful) return response

        val base = response.body.byteStream().use { BitmapFactory.decodeStream(it) }!!
        val output = Buffer()
        renderBitmap(base, blocks, output)
        base.recycle()
        return response.newBuilder()
            .body(output.asResponseBody(JPEG_MEDIA_TYPE, output.size))
            .build()
    }

    private fun renderBitmap(base: Bitmap?, blocks: List<FragmentBlock>, output: Buffer) {
        val width = base?.width ?: 1080
        val padX = (width * 0.065f).toInt()
        val textWidth = width - padX * 2
        val topPad = if (base != null) (width * 0.045f).toInt() else (width * 0.10f).toInt()
        val bottomPad = (width * 0.055f).toInt()
        val blockGap = (width * 0.030f).toInt()

        val layouts = blocks.map { block ->
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = block.style.color
                textSize = width * block.style.textSizeFraction
                typeface = block.style.typeface
            }
            StaticLayout.Builder.obtain(block.text, 0, block.text.length, paint, textWidth)
                .setAlignment(block.style.alignment)
                .setLineSpacing(0f, 1.38f)
                .setIncludePad(true)
                .build()
        }

        val textAreaHeight = topPad + bottomPad +
            layouts.sumOf { it.height } +
            (layouts.size - 1) * blockGap

        val totalHeight = (base?.height ?: 0) + textAreaHeight
        val out = Bitmap.createBitmap(width, totalHeight, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(out)
            canvas.drawColor(BG_COLOR)
            var y = 0f
            if (base != null) {
                val drawX = (width - base.width) / 2f
                canvas.drawBitmap(base, drawX, 0f, null)
                y = base.height.toFloat()
            }
            y += topPad
            for (layout in layouts) {
                canvas.save()
                canvas.translate(padX.toFloat(), y)
                layout.draw(canvas)
                canvas.restore()
                y += layout.height + blockGap
            }

            out.compress(Bitmap.CompressFormat.JPEG, 92, output.outputStream())
        } finally {
            out.recycle()
        }
    }

    private enum class TextStyle(
        val color: Int,
        val textSizeFraction: Float,
        val typeface: Typeface,
        val alignment: Layout.Alignment,
    ) {
        NARRATION(0xFFDDDDDD.toInt(), 0.032f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), Layout.Alignment.ALIGN_NORMAL),
        NARRATION_RIGHT(0xFFDDDDDD.toInt(), 0.032f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), Layout.Alignment.ALIGN_OPPOSITE),
        NARRATION_CENTERED(0xFFDDDDDD.toInt(), 0.032f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), Layout.Alignment.ALIGN_CENTER),
        MOON(0xFFFF2B91.toInt(), 0.032f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), Layout.Alignment.ALIGN_NORMAL),
        XIYANG(0xFF28B7FF.toInt(), 0.032f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), Layout.Alignment.ALIGN_OPPOSITE),
        OTHER(0xFFF5E9B8.toInt(), 0.032f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), Layout.Alignment.ALIGN_OPPOSITE),
        SOUND_EFFECT(0xFFE8E8E2.toInt(), 0.046f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC), Layout.Alignment.ALIGN_CENTER),
        QUOTE(0x88D9D9D9.toInt(), 0.024f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC), Layout.Alignment.ALIGN_NORMAL),
        OPENING_TITLE(0xFFEBEBE6.toInt(), 0.044f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), Layout.Alignment.ALIGN_CENTER),
        OPENING_SUB(0xBFD9D9D9.toInt(), 0.032f, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD), Layout.Alignment.ALIGN_CENTER),
    }

    companion object {
        private const val TEXT_CARD_PATH = "__ci_text__"
        private val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()
        private val BG_COLOR = 0xFF090A0B.toInt()
    }
}
