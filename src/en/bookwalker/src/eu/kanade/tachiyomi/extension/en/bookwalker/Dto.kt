package eu.kanade.tachiyomi.extension.en.bookwalker

import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import org.jsoup.Jsoup

@Serializable
class SearchRequestDto(
    @ProtoNumber(1) val limitOffset: LimitOffsetDto,
    @ProtoNumber(2) val query: String? = null,
    @ProtoNumber(3) val sort: SortDto,
    @ProtoNumber(4) val formats: List<Int>,
    @ProtoNumber(5) val filters: List<FilterDto>,
    @ProtoNumber(6) val searchDomain: SearchDomainDto,
)

@Serializable
class LimitOffsetDto(
    @ProtoNumber(1) val limit: Int,
    @ProtoNumber(2) val offset: Int = 0,
)

@Serializable
class SortDto(
    @ProtoNumber(1) val mode: Int,
    @ProtoNumber(2) val reverse: Boolean = false,
)

@Serializable
class FilterDto(
    @ProtoNumber(1) val type: String,
    @ProtoNumber(3) val tags: List<TagFilterDto>,
)

@Serializable
class TagFilterDto(
    @ProtoNumber(1) val id: String,
    @ProtoNumber(3) val mode: Int,
)

@Serializable
class SearchDomainDto(
    @ProtoNumber(1) @EncodeDefault val browse: Int = 1,
)

@Serializable
class SearchResponseDto(
    @ProtoNumber(1) val countInfo: CountInfoDto,
    @ProtoNumber(3) val results: SearchResultsDto,
)

@Serializable
class CountInfoDto(
    @ProtoNumber(1) val limit: Int,
    @ProtoNumber(2) val offset: Int = 0,
    @ProtoNumber(3) val totalCount: Int,
)

@Serializable
class SearchResultsDto(
    @ProtoNumber(1) val items: List<SearchResultDto>,
)

@Serializable
class SearchResultDto(
    @ProtoNumber(1) val series: SeriesDto,
)

@Serializable
class SeriesDto(
    @ProtoNumber(1) private val id: String,
    @ProtoNumber(2) private val slug: String,
    @ProtoNumber(4) private val title: String,
    @ProtoNumber(8) private val thumbnail: ThumbnailDto?,
    @ProtoNumber(10) private val tags: List<TagDto>,
) {
    fun toSManga(thumbnailSize: Int) = SManga.create().apply {
        url = "/series/${id.removePrefix("CNT_")}/$slug"
        title = this@SeriesDto.title
        thumbnailUrl = thumbnail?.imageUrl(thumbnailSize)
        genre = tags.joinToString { it.name }
    }
}

@Serializable
class TagDto(
    @ProtoNumber(3) val name: String,
)

@Serializable
class ThumbnailDto(
    // https://img.sos-dan.net/{size}/<path>.{format}
    @ProtoNumber(1) private val urlTemplate: String,
) {
    // Height in pixels: a multiple of 120, at most 1200
    fun imageUrl(size: Int) = urlTemplate
        .replace("{size}", size.toString())
        .replace("{format}", "webp")
}

@Serializable
class SearchHeaderResponseDto(
    @ProtoNumber(2) val genres: FilterOptionsDto,
)

@Serializable
class FilterOptionsDto(
    @ProtoNumber(1) val filterType: String,
    @ProtoNumber(3) val options: List<FilterOptionDto>,
)

@Serializable
class FilterOptionDto(
    @ProtoNumber(1) val id: String,
    @ProtoNumber(2) val name: String,
)

@Serializable
class IdRequestDto(
    @ProtoNumber(1) val id: String,
)

@Serializable
class DetailsResponseDto(
    @ProtoNumber(1) private val series: SeriesDto,
    @ProtoNumber(6) private val status: Int = 0,
    @ProtoNumber(7) private val tagline: String = "",
    @ProtoNumber(8) private val description: String = "",
    @ProtoNumber(9) private val metadata: List<MetadataSectionDto>,
) {
    fun toSManga(thumbnailSize: Int, baseUrl: String) = series.toSManga(thumbnailSize).apply {
        author = names("AUTHOR")
        artist = names("ARTIST")
        status = when (this@DetailsResponseDto.status) {
            2 -> SManga.Status.COMPLETED
            else -> SManga.Status.ONGOING
        }
        description = MarkdownDescription.Builder()
            .description(tagline)
            .description(Jsoup.parseBodyFragment(this@DetailsResponseDto.description, baseUrl).body(), keepNewlines = true)
            .separator()
            .altTitles(metadata.find { it.name == "ALT TITLE(S)" }?.contents?.map { it.name }.orEmpty())
            .apply {
                metadata.filter { it.name !in NON_FIELD_SECTIONS }.forEach { section ->
                    field(section.name.lowercase().replaceFirstChar { it.titlecase() }, section.contents.map { it.name })
                }
            }
            .build()
    }

    private fun names(section: String) = metadata.find { it.name == section }?.contents?.joinToString { it.name }

    companion object {
        private val NON_FIELD_SECTIONS = setOf("AUTHOR", "ARTIST", "ALT TITLE(S)")
    }
}

@Serializable
class MetadataSectionDto(
    @ProtoNumber(1) val name: String,
    @ProtoNumber(2) val contents: List<MetadataEntryDto>,
)

@Serializable
class MetadataEntryDto(
    @ProtoNumber(1) val name: String,
)

@Serializable
class ChildrenRequestDto(
    @ProtoNumber(1) val id: String,
    @ProtoNumber(2) val type: Int,
)

@Serializable
class ChildrenResponseDto(
    @ProtoNumber(2) val items: List<ChildDto>,
)

@Serializable
class ChildDto(
    @ProtoNumber(2) val readId: String,
    @ProtoNumber(3) val slug: String,
    @ProtoNumber(4) val thumbnail: ThumbnailDto?,
    @ProtoNumber(5) val number: ChildNumberDto,
    @ProtoNumber(6) val title: String,
    @ProtoNumber(7) val release: ReleaseDto,
    @ProtoNumber(8) val price: Int = 0,
    @ProtoNumber(10) val isOwned: Boolean = false,
)

@Serializable
class ChildNumberDto(
    @ProtoNumber(2) val number: String,
)

@Serializable
class ReleaseDto(
    @ProtoNumber(1) val date: TimestampDto,
    @ProtoNumber(2) val isAvailable: Boolean = false,
    @ProtoNumber(3) val isReleased: Boolean = false,
)

@Serializable
class TimestampDto(
    @ProtoNumber(1) val seconds: Long,
)

@Serializable
class OpenRequestDto(
    @ProtoNumber(1) val productId: String,
)

@Serializable
class OpenResponseDto(
    @ProtoNumber(2) val details: OpenDetailsDto,
)

@Serializable
class OpenDetailsDto(
    @ProtoNumber(1) val manifestUrl: String,
    @ProtoNumber(6) val mimeType: String,
)
