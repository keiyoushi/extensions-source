@file:Suppress("unused")

package ext

import eu.kanade.tachiyomi.AppInfo
import eu.kanade.tachiyomi.Decoder
import eu.kanade.tachiyomi.source.MetaListener
import eu.kanade.tachiyomi.source.ResolvableSource
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlin.coroutines.startCoroutine

/** A fake extension source using every preview shape (open: it has a generated `${'$'}Preview` subclass). */
open class TestSource(override val name: String) :
    HttpSource(),
    ResolvableSource {
    override val id = 42L

    override fun canResolve(url: String) = url.startsWith("x")

    override fun resolve(url: String): ResolvableSource.Resource? = when (url) {
        "xm" -> ResolvableSource.Resource.Manga(SManga.create().apply { title = "resolved" }, SManga.Rating(4.5, 5))
        "xn" -> ResolvableSource.Resource.Nothing
        "xl" -> ResolvableSource.Resource.Listing.Page(3)
        else -> null
    }

    private var pending: kotlin.coroutines.Continuation<ResolvableSource.Resource>? = null

    override suspend fun fetch(url: String): ResolvableSource.Resource = if (url == "now") {
        ResolvableSource.Resource.Nothing
    } else {
        kotlin.coroutines.suspendCoroutine { pending = it }
    }

    fun completePending() {
        pending!!.resumeWith(Result.success(ResolvableSource.Resource.Manga(SManga.create().apply { title = "later" }, null)))
    }

    override fun pageRating(page: Int): SManga.Rating? = SManga.Rating(page.toDouble(), 10, votes = 1)

    override fun hint(): String? = "ext+" + super.hint()

    override val cover: SManga.Rating? get() = SManga.Rating(1.0, 4)

    // A field of a service type old apps lack.
    private val decoder = Decoder

    private fun <T> runNow(block: suspend () -> T): T? {
        var result: T? = null
        block.startCoroutine(kotlin.coroutines.Continuation(kotlin.coroutines.EmptyCoroutineContext) { result = it.getOrThrow() })
        return result
    }

    fun exercise(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        val m = SManga.create()
        m.title = "t"
        m.altTitles = listOf("a", "b")
        m.contentRating = SManga.ContentRating.ADULT
        m.rating = SManga.Rating(9.3, 10, 5)
        m.links = listOf(SManga.Link("site", "https://x", mapOf("k" to SManga.ContentRating.SUGGESTIVE)))
        m.locked = true
        out["accessDefault"] = m.access
        m.access = SManga.Access.Scheduled(kotlin.time.Instant.fromEpochSeconds(5))
        out["access"] = m.access
        out["altTitles"] = m.altTitles
        out["contentRating"] = m.contentRating.name
        out["rating"] = m.rating?.let { "${it.value}/${it.max}/${it.votes}" }
        out["links"] = m.links.map { "${it.label}:${it.tags.values.map { v -> v.name }}" }
        out["language"] = m.language
        out["locked"] = m.locked
        out["tags"] = AppInfo.getTags()
        // Core's helpers ask whether the app has a member.
        out["present"] = "${keiyoushi.preview.PreviewApp.SManga.altTitles}/${keiyoushi.preview.PreviewApp.SMangaUpdate.related}"
        out["label"] = AppInfo.getLabel()
        out["metaVersion"] = AppInfo.getMetaVersion()
        out["version"] = AppInfo.getVersionCode()
        registerListener(
            object : MetaListener {
                override fun onMeta(rating: SManga.Rating?, all: List<SManga.Rating>) = "ext saw ${rating?.max} and ${all.size}"
            },
        )
        out["appListener"] = appListener()?.onMeta(SManga.Rating(1.0, 5), listOf(SManga.Rating(2.0, 5)))
        out["decode"] = try {
            decoder.decode("img")
        } catch (e: java.io.IOException) {
            "IOException"
        }
        out["related"] = SMangaUpdate(m, emptyList(), listOf(m)).related?.size
        out["thumb"] = thumbnail()?.let { "${it.url}@${it.ratio}" }
        out["hint"] = hint()
        val property = SManga::altTitles
        property.set(m, listOf("ref"))
        out["ref"] = m.altTitles
        // The extension's own calls reach its own implementations, with its own types, on every app.
        out["selfResolve"] = (resolve("xm") as ResolvableSource.Resource.Manga).rating?.max
        out["viaInterface"] = ((this as ResolvableSource).resolve("xm") as ResolvableSource.Resource.Manga).rating?.max
        out["selfFetch"] = runNow { fetch("now") }
        out["viaBase"] = (this as HttpSource).pageRating(2)?.max
        out["hintViaBase"] = (this as HttpSource).hint()
        out["coverViaBase"] = (this as HttpSource).cover?.max
        return out
    }
}

/** A source that implements no preview interface. */
class PlainSource : HttpSource() {
    override val id = 7L
    override val name = "plain"
}
