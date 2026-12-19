package eu.kanade.tachiyomi.extension.fr.mangaplexe

import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.Jsoup

@Serializable
class CategoryDto(
    val id: Int,
    private val count: Int,
    private val description: String,
    @SerialName("_embedded") private val embedded: EmbeddedDto,
) {
    fun toSManga(manga: SManga) = SManga.create().apply {
        url = manga.url
        title = manga.title
        thumbnailUrl = manga.thumbnailUrl
        // A heroine's category sits in her series' one, a theme's in "Porno Hentai"
        genres = listOf(embedded.up.first().name.removeSuffix(" Hentai"))
        description = MarkdownDescription.Builder()
            // The site's descriptions end with the shortcode of its ad block
            .description(Jsoup.parseBodyFragment(this@CategoryDto.description.replace(SHORTCODE, "")).body())
            .build()
        extraInfo = listOf(SManga.ExtraInfo("Images", count.toString()))
        status = SManga.Status.COMPLETED
        updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE
    }

    companion object {
        private val SHORTCODE = Regex("""\[\w+[^\]]*]""")
    }
}

@Serializable
class EmbeddedDto(val up: List<ParentDto>)

@Serializable
class ParentDto(val name: String)

@Serializable
class PostDto(
    @SerialName("date_gmt") val dateGmt: String,
    @SerialName("featured_media") val featuredMedia: Int,
)

@Serializable
class MediaDto(@SerialName("source_url") val sourceUrl: String)
