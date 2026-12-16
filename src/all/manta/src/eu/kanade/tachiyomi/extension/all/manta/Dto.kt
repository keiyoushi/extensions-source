package eu.kanade.tachiyomi.extension.all.manta

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class MantaResponse<T>(val data: T)

@Serializable
class SeriesEntry(
    private val id: Int,
    private val data: TitleData,
    private val image: Cover,
) {
    fun toSManga(lang: String) = SManga(
        url = id.toString(),
        title = data.title[lang]!!,
        thumbnailUrl = image.url,
    )
}

@Serializable
class SeriesDetails(
    private val id: Int,
    private val data: DetailsData,
    private val image: Cover,
    val episodes: List<Episode> = emptyList(),
) {
    fun toSManga(lang: String): SManga {
        val (artists, writers) = data.creators
            .filterNot { it.role in NON_AUTHOR_ROLES }
            .partition { it.role in ARTIST_ROLES }
        return SManga(
            url = id.toString(),
            title = data.title[lang]!!,
            thumbnailUrl = image.url,
            artist = artists.ifEmpty { null }?.joinToString { it.name },
            author = writers.ifEmpty { null }?.joinToString { it.name },
            description = MarkdownDescription.Builder()
                .description(data.description.short)
                .description(data.description.long)
                .build(),
            genres = data.tags.mapNotNull { it.name[lang] },
            status = if (data.isCompleted) SManga.Status.COMPLETED else SManga.Status.ONGOING,
            readingMode = SManga.ReadingMode.LongStrip,
            initialized = true,
        )
    }

    companion object {
        private val ARTIST_ROLES = setOf("Illustration", "Ilustración")
        private val NON_AUTHOR_ROLES = setOf("Localization", "Localización", "Publisher")
    }
}

@Serializable
class TitleData(val title: Name)

@Serializable
class DetailsData(
    val title: Name,
    val tags: List<Tag>,
    val isCompleted: Boolean = false,
    val description: Description,
    val creators: List<Creator>,
)

@Serializable
class RelatedSeries(private val data: RelatedData) {
    val relatedSeriesList get() = data.relatedSeriesList

    @Serializable
    class RelatedData(val relatedSeriesList: List<SeriesEntry> = emptyList())
}

@Serializable
class Episode(
    private val id: Int,
    private val ord: Int,
    private val data: EpisodeData?,
    private val lockData: LockData?,
    private val openAt: String?,
    private val createdAt: String?,
) {
    val isLocked get() = lockData?.isLocked == true

    fun toSChapter(episodeLabel: String) = SChapter(
        url = id.toString(),
        name = buildString {
            append(data?.title ?: "$episodeLabel $ord")
            if (isLocked) append(" 🔒")
        },
        chapterNumber = ord.toFloat(),
        dateUpload = Instant.tryParse(openAt).takeIf { it != 0L } ?: Instant.tryParse(createdAt),
    )
}

@Serializable
class EpisodeData(val title: String?)

@Serializable
class LockData(private val state: Int?) {
    val isLocked get() = state != null && state !in UNLOCKED_STATES

    companion object {
        // Open, free, rented and bought, as the site's reader checks them
        private val UNLOCKED_STATES = setOf(100, 110, 130, 140)
    }
}

@Serializable
class EpisodeImages(val cutImages: List<Image> = emptyList())

@Serializable
class Creator(val name: String, val role: String)

@Serializable
class Description(val long: String, val short: String?)

@Serializable
class Cover(
    @SerialName("1280x1840_480") private val portrait480: Image?,
    @SerialName("1280x1840_720") private val portrait720: Image?,
    @SerialName("1440x3072") private val tall: Image?,
    @SerialName("1440x1440_480") private val square480: Image?,
) {
    val url get() = (portrait480 ?: portrait720 ?: tall ?: square480)?.downloadUrl
}

@Serializable
class Image(val downloadUrl: String)

@Serializable
class Tag(val name: Name)

@Serializable
class Name(
    private val en: String?,
    private val es: String?,
) {
    operator fun get(lang: String): String? {
        val english = en?.ifEmpty { null }
        val spanish = es?.ifEmpty { null }
        return if (lang == "es") spanish ?: english else english ?: spanish
    }
}

@Serializable
class Token(val token: String)

@Serializable
class TokenClaims(val exp: Long)
