package eu.kanade.tachiyomi.multisrc.libgroup

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.time.Instant

object SiteIdsSerializer : JsonTransformingSerializer<List<Int>>(ListSerializer(Int.serializer())) {
    override fun transformDeserialize(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonArray(element.values.filterIsInstance<JsonPrimitive>())
        else -> element
    }
}

@Serializable
class Data<T>(
    val data: T,
)

@Serializable
class Constants(
    @SerialName("ageRestriction") val ageRestrictions: List<IdLabelSiteType>,
    @SerialName("format") val formats: List<IdNameSiteType>,
    val genres: List<IdNameSiteType>,
    val imageServers: List<ImageServer>,
    @SerialName("scanlateStatus") val scanlateStatuses: List<IdLabelSiteType>,
    @SerialName("status") val titleStatuses: List<IdLabelSiteType>,
    val tags: List<IdNameSiteType>,
    val types: List<IdLabelSiteType>,
) {
    @Serializable
    class IdLabelSiteType(
        val id: Int,
        val label: String,
        @Serializable(with = SiteIdsSerializer::class)
        @SerialName("site_ids") val siteIds: List<Int>,
    )

    @Serializable
    class IdNameSiteType(
        val id: Int,
        val name: String,
        @Serializable(with = SiteIdsSerializer::class)
        @SerialName("site_ids") val siteIds: List<Int>,
    )

    @Serializable
    class ImageServer(
        val id: String,
        val label: String,
        val url: String,
        @Serializable(with = SiteIdsSerializer::class)
        @SerialName("site_ids") val siteIds: List<Int>,
    )

    fun getServer(isServers: String?, siteId: Int): ImageServer = if (!isServers.isNullOrBlank() and (isServers != "auto")) {
        imageServers.first { (it.id == isServers) && it.siteIds.contains(siteId) }
    } else {
        imageServers.first { it.siteIds.contains(siteId) }
    }

    fun getCategories(siteId: Int): List<IdLabelSiteType> = types.filter { it.siteIds.contains(siteId) }
    fun getFormats(siteId: Int): List<IdNameSiteType> = formats.filter { it.siteIds.contains(siteId) }
    fun getGenres(siteId: Int): List<IdNameSiteType> = genres.filter { it.siteIds.contains(siteId) }
    fun getTags(siteId: Int): List<IdNameSiteType> = tags.filter { it.siteIds.contains(siteId) }
    fun getScanlateStatuses(siteId: Int): List<IdLabelSiteType> = scanlateStatuses.filter { it.siteIds.contains(siteId) }
    fun getTitleStatuses(siteId: Int): List<IdLabelSiteType> = titleStatuses.filter { it.siteIds.contains(siteId) }
    fun getAgeRestrictions(siteId: Int): List<IdLabelSiteType> = ageRestrictions.filter { it.siteIds.contains(siteId) }
}

@Serializable
class MangasPageDto(
    val data: List<MangaShort>,
    val meta: MangaPageMeta,
) {
    @Serializable
    class MangaPageMeta(
        @SerialName("has_next_page") val hasNextPage: Boolean,
    )

    fun mapToSManga(isEng: String): List<SManga> = this.data.map { it.toSManga(isEng) }
}

@Serializable
class MangaShort(
    val name: String,
    @SerialName("rus_name") val rusName: String?,
    @SerialName("eng_name") val engName: String?,
    @SerialName("slug_url") val slugUrl: String,
    val cover: Cover,
) {
    @Serializable
    data class Cover(
        val default: String?,
    )

    fun toSManga(isEng: String) = SManga.create().apply {
        title = getSelectedLanguage(isEng, rusName, engName, name)
        thumbnailUrl = cover.default.orEmpty()
        url = "/$slugUrl"
    }
}

@Serializable
class Manga(
    val type: LabelType,
    val ageRestriction: LabelType,
    val rating: Rating,
    val genres: List<NameType>,
    val tags: List<NameType>,
    @SerialName("rus_name") val rusName: String?,
    @SerialName("eng_name") val engName: String?,
    val name: String,
    val cover: MangaShort.Cover,
    val authors: List<NameType>,
    val artists: List<NameType>,
    val status: LabelType,
    val scanlateStatus: LabelType,
    @SerialName("is_licensed") val isLicensed: Boolean,
    val otherNames: List<String>,
    val summary: JsonElement,
) {
    @Serializable
    class LabelType(
        val label: String,
    )

    @Serializable
    class NameType(
        val name: String,
    )

    @Serializable
    class Rating(
        val average: Float,
        val votes: Int,
    )

    fun toSManga(isEng: String): SManga = SManga.create().apply {
        title = getSelectedLanguage(isEng, rusName, engName, name)
        thumbnailUrl = cover.default
        author = authors.joinToString { it.name }
        artist = artists.joinToString { it.name }
        status = parseStatus(isLicensed, scanlateStatus.label, this@Manga.status.label)
        genres = listOf(type.label.ifBlank { "Манга" }, ageRestriction.label) +
            this@Manga.genres.map { it.name.trim() } + tags.map { it.name.trim() }
        originalLanguage = when (type.label.lowercase()) {
            "манга" -> "ja"
            "манхва" -> "ko"
            "маньхуа" -> "zh"
            else -> null
        }
        description = summary.parseSummary()
        altTitles = listOfNotNull(getOppositeLanguage(isEng, rusName, engName)) + otherNames
        rating = SManga.Rating.of(this@Manga.rating.average, max = 10, votes = this@Manga.rating.votes)
            .takeIf { this@Manga.rating.votes > 0 }
    }

    private fun parseStatus(isLicensed: Boolean, statusTranslate: String, statusTitle: String): SManga.Status = when {
        isLicensed -> SManga.Status.LICENSED

        ((statusTranslate == "Завершён") && (statusTitle == "Приостановлен")) || (statusTranslate == "Заморожен") -> SManga.Status.ON_HIATUS

        (statusTranslate == "Заброшен") -> SManga.Status.DROPPED

        (statusTranslate == "Завершён") && (statusTitle == "Выпуск прекращён") -> SManga.Status.CANCELLED

        (statusTranslate == "Продолжается") -> SManga.Status.ONGOING

        (statusTranslate == "Выходит") -> SManga.Status.ONGOING

        (statusTranslate == "Завершён") -> SManga.Status.COMPLETED

        (statusTranslate == "Вышло") -> SManga.Status.PUBLISHING_FINISHED

        else -> when (statusTitle) {
            "Онгоинг" -> SManga.Status.ONGOING
            "Анонс" -> SManga.Status.UPCOMING
            "Завершён" -> SManga.Status.COMPLETED
            "Приостановлен" -> SManga.Status.ON_HIATUS
            "Выпуск прекращён" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }

    // Try to parse summary as a plain text. If error return empty string or raw json string
    private fun JsonElement?.parseSummary(): String = try {
        this?.let { node ->
            buildString {
                extractTextFromNode(node, this)
            }
        }.orEmpty()
    } catch (e: Exception) {
        // Fallback to raw JSON if parsing fails
        this?.toString().orEmpty()
    }

    private fun extractTextFromNode(node: JsonElement, result: StringBuilder) {
        when (node) {
            is JsonObject -> {
                val type = node["type"]?.jsonPrimitive?.content

                when (type) {
                    "text" -> node["text"]?.jsonPrimitive?.content?.let { result.append(it) }
                    "hardBreak" -> result.append("\n")
                    "paragraph" -> {
                        node["content"]?.jsonArray?.forEach { child ->
                            extractTextFromNode(child, result)
                        }
                        result.append("\n")
                    }
                    // Recurse into content array for other node types
                    else -> {
                        node["content"]?.jsonArray?.forEach { child ->
                            extractTextFromNode(child, result)
                        }
                    }
                }
            }
            is JsonArray -> node.forEach { extractTextFromNode(it, result) }
            is JsonPrimitive -> result.append(node.content)
        }
    }
}

private fun getSelectedLanguage(isEng: String, rusName: String?, engName: String?, name: String): String = when {
    isEng == "rus" && rusName.orEmpty().isNotEmpty() -> rusName!!
    isEng == "eng" && engName.orEmpty().isNotEmpty() -> engName!!
    else -> name
}

private fun getOppositeLanguage(isEng: String, rusName: String?, engName: String?): String? = when (isEng) {
    "eng" -> rusName
    "rus" -> engName
    else -> null
}

@Serializable
class Chapter(
    val id: Int,
    @SerialName("branches_count") val branchesCount: Int,
    val branches: List<Branch>,
    val name: String?,
    val number: String,
    val volume: String,
) {
    @Serializable
    class Branch(
        @SerialName("branch_id") val branchId: Int?,
        @SerialName("created_at") val createdAt: String,
        val teams: List<Team>,
        @SerialName("restricted_view") val restrictedView: RestrictedView?,
        val user: User,
    ) {
        @Serializable
        class Team(
            val name: String,
        )

        @Serializable
        class RestrictedView(
            @SerialName("is_open") val isOpen: Boolean,
        )

        @Serializable
        class User(
            val username: String,
        )
    }

    private fun first(branchId: Int? = null): Branch? = runCatching { if (branchId != null) branches.first { it.branchId == branchId } else branches.first() }.getOrNull()

    private fun getTeamName(branchId: Int? = null): String? = runCatching { first(branchId)!!.teams.first().name }.getOrNull()

    private fun getUserName(branchId: Int? = null): String? = runCatching { first(branchId)!!.user.username }.getOrNull()

    private fun getIsMangaOpen(branchId: Int? = null, defaultValue: Boolean = true): Boolean = first(branchId)?.restrictedView?.isOpen ?: defaultValue

    fun toSChapter(slugUrl: String, branchId: Int? = null, isScanUser: Boolean, showPaidChapter: Boolean = false): SChapter? {
        // Return empty SChapter if manga is not open (restricted)
        if (!showPaidChapter && !getIsMangaOpen(branchId)) return null

        return SChapter.create().apply {
            val chapterName = "Том ${this@Chapter.volume}. Глава ${this@Chapter.number}"
            name = if (this@Chapter.name.isNullOrBlank()) chapterName else "$chapterName - ${this@Chapter.name}"
            val branchStr = if (branchId != null) "&branch_id=$branchId" else ""
            url = "/$slugUrl/chapter?$branchStr&volume=${this@Chapter.volume}&number=${this@Chapter.number}"
            scanlators = listOfNotNull(getTeamName(branchId) ?: if (isScanUser) getUserName(branchId) else null)
            dateUpload = Instant.tryParse(first(branchId)?.createdAt)
            volume = this@Chapter.volume.toIntOrNull()
            number = this@Chapter.number.toDouble()
            val locked = !getIsMangaOpen(branchId)
            contentAccess = if (locked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open
            // Apps without tachiyomix 1.7 don't give contentAccess back in getPageList, memo always survives
            memo = buildJsonObject { put("locked", locked) }
        }
    }
}

fun List<Chapter>.getBranchCount(): Int = this.maxOf { chapter -> chapter.branches.size }

@Serializable
class Branch(
    val id: Int,
)

@Serializable
class Pages(
    val pages: List<MangaPage>,
) {
    @Serializable
    class MangaPage(
        val slug: Int,
        val url: String,
    )

    fun toPageList(): List<Page> = pages.map { Page(it.slug, it.url) }
}

@Serializable
class AuthToken(
    private val auth: Auth?,
    private val token: Token?,
) {
    @Serializable
    class Auth(
        val id: Int,
    )

    @Serializable
    class Token(
        val timestamp: Long,
        @SerialName("expires_in") val expiresIn: Long,
        @SerialName("token_type") val tokenType: String,
        @SerialName("access_token") val accessToken: String,
    )

    fun isValid(): Boolean = auth != null && token != null

    fun isExpired(): Boolean {
        val currentTime = System.currentTimeMillis()
        val expiresIn = token!!.timestamp + (token.expiresIn * 1000)
        return expiresIn < currentTime
    }

    fun getToken(): String = "${token!!.tokenType} ${token.accessToken}"

    fun getUserId(): Int = auth!!.id
}
