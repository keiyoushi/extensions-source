package eu.kanade.tachiyomi.extension.all.comicklive

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlin.time.Instant

@Serializable
class Data<T>(
    val data: T,
)

@Serializable
class SearchResponse(
    val data: List<BrowseComic>,
    @SerialName("next_cursor")
    val cursor: String? = null,
)

@Serializable
class BrowseComic(
    @SerialName("default_thumbnail")
    private val thumbnail: String,
    private val slug: String,
    private val title: String,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@BrowseComic.title
        thumbnailUrl = thumbnail
    }
}

@Serializable
class Metadata(
    val genres: List<Name>,
    val tags: List<Name>,
) {
    @Serializable
    class Name(
        val name: String,
        val slug: String,
    )
}

@Serializable
class ComicData(
    val title: String,
    val slug: String,
    @SerialName("default_thumbnail")
    val thumbnail: String,
    val status: Int,
    @SerialName("translation_completed")
    val translationCompleted: Boolean,
    val artists: List<Name>,
    val authors: List<Name>,
    val desc: String,
    @SerialName("content_rating")
    val contentRating: String,
    val country: String,
    @SerialName("md_comic_md_genres")
    val genres: List<Genres>,
    @SerialName("md_titles")
    @Serializable(with = TitleTransform::class)
    val titles: List<Title>,
) {
    @Serializable
    class Name(
        val name: String,
    )

    @Serializable
    class Title(
        val title: String,
    )

    @Serializable
    class Genres(
        @SerialName("md_genres")
        val genres: Name,
    )
}

object TitleTransform : JsonTransformingSerializer<List<ComicData.Title>>(
    ListSerializer(ComicData.Title.serializer()),
) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        if (element !is JsonObject) return element
        return JsonArray(element.values.toList())
    }
}

@Serializable
class ChapterList(
    val data: List<Chapter>,
    val pagination: Pagination,
) {
    @Serializable
    class Chapter(
        private val hid: String,
        private val chap: String,
        private val vol: String?,
        val lang: String,
        private val title: String?,
        @SerialName("created_at")
        private val createdAt: String,
        @SerialName("group_name")
        private val groups: List<String>,
        @SerialName("up_count")
        private val upvotes: Long,
    ) {
        val number get() = chap.toDoubleOrNull() ?: Double.NaN

        fun toSChapter(slug: String) = SChapter(
            url = "/comic/$slug/$hid-chapter-$chap-$lang",
            name = buildString {
                if (!vol.isNullOrBlank()) append("Vol. ", vol, " ")
                append("Ch. ", chap)
                if (!title.isNullOrBlank()) append(": ", title)
            },
            volume = vol?.toIntOrNull(),
            number = number,
            scanlators = groups,
            dateUpload = Instant.tryParse(createdAt),
            language = lang,
            stats = SChapter.Stats(likes = upvotes),
        )
    }

    @Serializable
    class Pagination(
        @SerialName("last_page")
        val lastPage: Int,
    )
}

@Serializable
class PageListData(
    val chapter: ChapterData,
) {
    @Serializable
    class ChapterData(
        val images: List<Image>,
    ) {
        @Serializable
        class Image(
            val url: String,
        )
    }
}
