package eu.kanade.tachiyomi.extension.all.zealplane

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class ProjectDto(
    val projectId: String,
    val name: String,
    private val chapterNumber: Double?,
    private val chapterTitle: String?,
    private val description: String?,
    private val thumbnailImage: String?,
    private val thumbnailImages: List<String>,
    private val comicPages: List<String>,
    private val allImages: List<String> = emptyList(),
    private val author: String?,
    private val publisher: String?,
    private val tags: List<String>,
    private val subtags: List<String>,
    private val license: String?,
    private val licenseUrl: String?,
    private val originalSource: String?,
    val views: Int,
    val createdAt: Instant,
) {
    val seriesTitle get() = name.substringBefore(SERIES_SEPARATOR).trim()

    // The site reader's page list
    val pages get() = allImages.ifEmpty { thumbnailImages + comicPages }

    fun toSManga(url: String, baseUrl: String): SManga = SManga(
        url = url,
        title = seriesTitle,
        thumbnailUrl = thumbnailImage,
        author = author,
        genres = (tags + subtags.filterNot { CHAPTER_NUMBER.matches(it) })
            .distinctBy { it.lowercase() },
        description = MarkdownDescription.Builder()
            .description(description?.let { Jsoup.parseBodyFragment(it, baseUrl).body() })
            .build(),
        extraInfo = listOf(SManga.ExtraInfo("Publisher", publisher)),
        externalLinks = listOf(
            SManga.ExternalLink(license ?: "License", licenseUrl),
            SManga.ExternalLink("Original source", originalSource),
        ),
        initialized = true,
    )

    fun toSChapter(single: Boolean): SChapter {
        val part = name.substringAfter(SERIES_SEPARATOR, "").trim()
        return SChapter(
            url = "/viewer/$projectId",
            name = listOfNotNull(part.ifEmpty { null }, chapterTitle).joinToString(": ").ifEmpty { "Chapter" },
            number = chapterNumber ?: CHAPTER_NUMBER.find(part)?.groupValues?.get(1)?.toDouble() ?: if (single) 1.0 else Double.NaN,
            dateUpload = createdAt.toEpochMilliseconds(),
        )
    }
}

class Series(val projects: List<ProjectDto>) {
    val first get() = projects.first()

    val url get() = "/details/${first.projectId}"

    fun hasUrl(url: String) = projects.any { "/details/${it.projectId}" == url }

    val views get() = projects.sumOf { it.views }

    val newest get() = projects.maxOf { it.createdAt }
}

// Project ids grow with creation time, so they settle ties between equal timestamps
fun List<ProjectDto>.toSeries(): List<Series> = sortedWith(compareBy({ it.createdAt }, { it.projectId }))
    .groupBy { it.seriesTitle.lowercase() }
    .values
    .map(::Series)

fun Series.toSManga(baseUrl: String): SManga = first.toSManga(url, baseUrl)

fun Series.toChapters(): List<SChapter> = projects.map { it.toSChapter(projects.size == 1) }
    .sortedWith(compareByDescending<SChapter> { it.number?.takeUnless(Double::isNaN) ?: Double.NEGATIVE_INFINITY }.thenByDescending { it.dateUpload })

private const val SERIES_SEPARATOR = " - "

private val CHAPTER_NUMBER = Regex("""(?:Chapter|Episode|Issue)\s+(\d+)""", RegexOption.IGNORE_CASE)
