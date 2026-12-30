package eu.kanade.tachiyomi.extension.fr.mugiwaranostreaming

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.escapeMarkdown
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
class Catalogue(
    val animes: List<Work>,
    val pagination: Pagination,
    val filters: FilterOptions,
)

@Serializable
class Pagination(
    private val currentPage: Int,
    private val totalPages: Int,
) {
    val hasNext get() = currentPage < totalPages
}

@Serializable
class FilterOptions(
    val types: List<String>,
    val categories: List<String>,
    val themes: List<String>,
)

@Serializable
class SearchResults(
    val results: List<Work>,
)

@Serializable
class Work(
    val slug: String,
    private val anime: String,
    private val carte: String?,
    private val wallpaper: String,
) {
    /** The lists don't have the name of a [version], only the details do. */
    fun toSManga(version: String) = SManga(
        url = "$slug/scans/$version",
        title = if (version == "original") anime else "$anime: ${version.replace('-', ' ')}",
        thumbnailUrl = imageUrl(slug, carte ?: wallpaper),
    )
}

@Serializable
class RelatedWork(
    private val slug: String,
    private val animeName: String,
    private val data: RelatedImages,
) {
    fun toWork() = Work(slug, animeName, data.carte, data.image)
}

@Serializable
class RelatedImages(
    val carte: String?,
    val image: String,
)

@Serializable
class RecentlyAdded(
    val items: List<RecentItem>,
)

@Serializable
class RecentItem(
    private val type: String,
    private val animeName: String,
    private val redirect: String,
    private val affiche: String,
) {
    val isScan get() = type == "scan"

    fun toSManga() = SManga(
        url = redirect.removePrefix("/catalogue/"),
        title = animeName,
        thumbnailUrl = affiche,
    )
}

private fun imageUrl(slug: String, path: String, width: Int = 600): String {
    // The site has a WebP copy of each image in a few widths
    return "https://static.mugiwara-no-streaming.com/w$width/Animes/$slug/${path.removeSuffix(".webp")}.webp"
}

@Serializable
class WorkDetails(
    private val slug: String,
    private val anime: String,
    private val aliases: List<String>,
    private val options: WorkOptions,
    private val category: List<String>,
    private val themes: List<String>,
    private val synopsis: String,
    private val type: String,
) {
    fun toSManga(version: String): SManga {
        val scans = (options.scans ?: error("Cette œuvre n'a pas de scans")).version(version)
        val image = scans.image ?: options.carte ?: options.saisons?.lastOrNull()?.image
        return SManga(
            url = "$slug/scans/$version",
            title = listOfNotNull(anime, scans.title).joinToString(": "),
            altTitles = if (scans.title == null) aliases else emptyList(),
            thumbnailUrl = image?.let { imageUrl(slug, it) },
            banner = options.affiche?.let { imageUrl(slug, it, 1280) },
            originalLanguage = when (type) {
                "Manhwa" -> "ko"
                "Manhua" -> "zh"
                else -> null
            },
            description = synopsis.escapeMarkdown(),
            genres = (listOf(type) + category + themes).distinct(),
        )
    }
}

@Serializable
class WorkOptions(
    val affiche: String?,
    val carte: String?,
    val saisons: List<Season>?,
    @SerialName("SCANS_OPTIONS") val scans: Scans?,
)

@Serializable
class Season(
    val image: String,
)

/** The original scans of a work, with its other [versions], or one of those. Each chapter is a numbered folder. */
@Serializable
class Scans(
    private val slug: String?,
    @SerialName("name") val title: String?,
    val image: String?,
    @SerialName("IMAGE_URL") val name: String?,
    private val pages: Map<String, String>?,
    private val tailles: Map<String, Int>?,
    @SerialName("CHAPITRE_SPECIAUX") private val specialChapters: List<JsonPrimitive>?,
    private val fromZero: Boolean?,
    private val prefix: String?,
    private val enDirect: Boolean?,
    private val versions: List<Scans>?,
) {
    val isDirect get() = enDirect == true

    /** The folders of the scans that have no [name]. */
    val folders get() = pages.orEmpty().entries.associate { (folder, template) ->
        folder.toInt() to Folder(template, tailles!!.getValue(folder))
    }

    private val chapterPrefix get() = prefix ?: "Chapitre"

    // "12 -- Chapitre 12.5" names the folder 13, "12" leaves it without a name
    private val specials by lazy {
        specialChapters.orEmpty().withIndex().associate { (index, special) ->
            val folder = special.content.substringBefore(" -- ").toInt() + 1
            folder to special.content.substringAfter(" -- ", "$chapterPrefix Special ${index + 1}")
        }
    }

    fun version(slug: String) = versions?.find { it.slug == slug } ?: this

    fun numberOf(folder: Int) = folder - (if (fromZero == true) 1 else 0) - specials.keys.count { it < folder }

    fun toSChapter(url: String, folder: Int): SChapter {
        val name = specials[folder] ?: "$chapterPrefix ${numberOf(folder)}"
        val volume = name.removePrefix("Volume ").toIntOrNull()
        return SChapter(
            url = url,
            name = name,
            volume = volume,
            number = if (volume == null) Double.NaN else null,
        )
    }
}

/** The images of a chapter: [template] has the number of the first one, such as `{0001}`. */
class Folder(private val template: String, private val pageCount: Int) {
    val pagePaths: List<String> get() {
        val first = template.substringAfterLast("{").substringBefore("}")
        return List(pageCount) { template.replace("{$first}", "${first.toInt() + it}".padStart(first.length, '0')) }
    }
}

@Serializable
class DirectChapters(
    private val tailles: Map<String, Int>,
    private val enAnglais: List<JsonPrimitive>?,
) {
    /** The numbers of the chapters that are already in French. */
    val numbers get() = (tailles.keys - enAnglais.orEmpty().map { it.content }.toSet()).mapNotNull { it.toIntOrNull() }.toSet()
}

@Serializable
class DirectPages(
    val pages: List<String>,
)
