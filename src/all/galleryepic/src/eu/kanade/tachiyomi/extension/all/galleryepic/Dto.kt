package eu.kanade.tachiyomi.extension.all.galleryepic

import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy
import kotlinx.serialization.Serializable

const val IMAGE_CDN = "https://static.galleryepic.xyz/image"

interface GalleryDto {
    val createdAt: String
    val cover: String
    val images: List<String>
    fun toSManga(manga: SManga, lang: String): SManga
}

@Serializable
class CosplayDto(
    override val createdAt: String,
    override val cover: String,
    override val images: List<String>,
    private val charactersAndCosers: List<CharactersAndCosersDto>,
) : GalleryDto {
    override fun toSManga(manga: SManga, lang: String): SManga = manga.apply {
        val link = charactersAndCosers.first()
        val coser = link.coser.coserName(lang)
        val character = link.character.characterName(lang)
        val parody = link.character.parody?.parodyName(lang)
        title = buildString {
            append(coser)
            append(" – ")
            append(character)
            append(" Cosplay")
            parody?.let { append(" ($it)") }
        }
        author = coser
        genres = listOfNotNull(parody, character)
        status = SManga.Status.COMPLETED
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
        thumbnailUrl = "$IMAGE_CDN/$cover"
        description = null
        extraInfo = listOf(
            SManga.ExtraInfo("Cosplayer", coser),
            SManga.ExtraInfo("Character", character),
            SManga.ExtraInfo("Published", createdAt.substringBefore('T')),
        )
    }
}

@Serializable
class CharactersAndCosersDto(
    val coser: CoserDto,
    val character: CharacterDto,
)

@Serializable
class CoserDto(
    private val name: String,
    private val nameEnglish: String,
) {
    fun coserName(lang: String) = if (lang == "zh") name else nameEnglish
}

@Serializable
class CharacterDto(
    private val character: String,
    private val characterEnglish: String,
    val parody: ParodyDto? = null,
) {
    fun characterName(lang: String) = if (lang == "zh") character else characterEnglish
}

@Serializable
class ParodyDto(
    private val parody: String,
    private val parodyEnglish: String,
) {
    fun parodyName(lang: String) = if (lang == "zh") parody else parodyEnglish
}

@Serializable
class ParodyListDto(
    val parodies: List<ParodyFilterDto>,
)

@Serializable
class ParodyFilterDto(
    val id: Int,
    val name: String,
)

@Serializable
class AlbumDto(
    override val createdAt: String,
    override val cover: String,
    override val images: List<String>,
    private val title: String,
    private val titleEnglish: String,
    private val serie: SerieDto? = null,
    private val models: List<AlbumModelDto>,
) : GalleryDto {
    override fun toSManga(manga: SManga, lang: String): SManga = manga.apply {
        val albumTitle = if (lang == "zh") title else titleEnglish
        val modelNames = models.map { it.model.modelName(lang) }.filterNot { it == "-" }
        val series = serie?.serieName(lang)?.takeIf { it != "-" }

        this.title = albumTitle
        author = modelNames.joinToString().takeIf { it.isNotEmpty() }
        genres = listOfNotNull(series)
        status = SManga.Status.COMPLETED
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
        thumbnailUrl = "$IMAGE_CDN/$cover"
        description = null
        extraInfo = listOf(
            SManga.ExtraInfo("Model", modelNames),
            SManga.ExtraInfo("Series", series),
            SManga.ExtraInfo("Published", createdAt.substringBefore('T')),
        )
    }
}

@Serializable
class AlbumModelDto(
    val model: ModelDto,
)

@Serializable
class ModelDto(
    private val name: String,
    private val nameEnglish: String,
) {
    fun modelName(lang: String) = if (lang == "zh") name else nameEnglish
}

@Serializable
class SerieDto(
    private val serie: String,
    private val serieEnglish: String,
) {
    fun serieName(lang: String) = if (lang == "zh") serie else serieEnglish
}
