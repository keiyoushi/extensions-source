@file:Suppress("PrivatePropertyName", "PropertyName")

package eu.kanade.tachiyomi.multisrc.hentaihand

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.languageTag
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

/**
 * Created by ipcjs on 2025/9/23.
 */
@Serializable
class ResponseDto<T>(
    val data: T,
    val next_page_url: String?,
)

@Serializable
class LoginRequestDto(
    private val username: String,
    private val password: String,
    @SerialName("remember_me") private val rememberMe: Boolean,
)

@Serializable
class LoginResponseDto(val auth: AuthDto) {
    @Serializable
    class AuthDto(val access_token: String)
}

@Serializable
class PageListResponseDto(val images: List<PageDto>) {
    fun toPageList() = images.map { Page(it.page, "", it.source_url) }

    @Serializable
    class PageDto(
        val page: Int,
        val source_url: String,
    )
}

typealias ChapterListResponseDto = List<ChapterDto>
typealias ChapterResponseDto = ChapterDto

@Serializable
class ChapterDto(
    private val slug: String,
    private val name: String?,
    private val added_at: String?,
    private val updated_at: String?,
) {
    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    }

    private fun parseDate(date: String?): Long = if (date == null) {
        0
    } else if (date.contains("day")) {
        Calendar.getInstance().apply {
            add(Calendar.DATE, -date.filter { it.isDigit() }.toInt())
        }.timeInMillis
    } else {
        DATE_FORMAT.tryParseDate(date)
    }

    fun toSChapter(slug: String) = SChapter.create().also { chapter ->
        chapter.url = "$slug/${this.slug}"
        chapter.name = name ?: "Chapter"
        chapter.dateUpload = parseDate(added_at)
    }

    fun toSChapter() = SChapter.create().also { chapter ->
        chapter.url = slug
        chapter.name = "Chapter"
        chapter.dateUpload = parseDate(updated_at)
        chapter.chapterNumber = 1f
    }
}

typealias MangaDetailsResponseDto = MangaDto

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    private val image_url: String?,
    private val artists: List<NameDto>?,
    private val authors: List<NameDto>?,
    private val tags: List<NameDto>?,
    private val relationships: List<NameDto>?,
    private val status: String?,
    private val alternative_title: String?,
    private val groups: List<NameDto>?,
    private val description: String?,
    private val pages: Int?,
    private val category: NameDto?,
    private val language: NameDto?,
    private val parodies: List<NameDto>?,
    private val characters: List<NameDto>?,
) {
    fun toSManga() = SManga.create().also { manga ->
        manga.url = slug.prependIndent("/en/comic/")
        manga.title = title
        manga.thumbnailUrl = image_url
    }

    fun toSMangaDetails(lang: String) = toSManga().also { manga ->
        manga.artist = artists?.toNames()
        manga.author = authors?.toNames() ?: manga.artist
        manga.genres = listOfNotNull(tags, relationships).flatten().map { it.name }
        manga.status = when (status) {
            "complete" -> SManga.Status.COMPLETED
            "ongoing" -> SManga.Status.ONGOING
            "onhold" -> SManga.Status.ONGOING
            "canceled" -> SManga.Status.COMPLETED
            else -> SManga.Status.COMPLETED
        }
        manga.altTitles = listOfNotNull(alternative_title)
        manga.description = listOfNotNull(
            description?.takeIf { it.isNotBlank() },
            category?.name?.let { "Category: $it" },
            language?.name?.let { "Language: $it" },
        ).joinToString("\n\n").ifEmpty { null }
        manga.extraInfo = listOf(
            SManga.ExtraInfo("Groups", groups?.toNames()),
            SManga.ExtraInfo("Pages", pages?.toString()),
            SManga.ExtraInfo("Parodies", parodies?.toNames()),
            SManga.ExtraInfo("Characters", characters?.toNames()),
        )
        if (lang == "all") manga.language = language?.name?.lowercase()?.let { languageTag(it) }
    }
}

@Serializable
class NameDto(val name: String)

fun List<NameDto>.toNames() = if (this.isEmpty()) null else this.joinToString { it.name }

@Serializable
class IdDto(
    val id: Int,
    val name: String,
)
