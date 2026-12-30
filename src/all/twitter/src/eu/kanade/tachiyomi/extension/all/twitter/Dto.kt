package eu.kanade.tachiyomi.extension.all.twitter

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseZonedDateTime
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.JsonObject
import org.jsoup.parser.Parser
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Suppress("unused")
@Serializable
class UserVariables(
    private val userId: String,
)

@Suppress("unused")
@Serializable
class ScreenNameVariables(
    @SerialName("screen_name") private val screenName: String,
)

@Suppress("unused")
@Serializable
class MediaVariables(
    private val userId: String,
    private val count: Int,
    private val includePromotedContent: Boolean,
    private val cursor: String?,
)

@Suppress("unused")
@Serializable
class TweetVariables(
    private val tweetId: String,
    private val includePromotedContent: Boolean,
    private val withCommunity: Boolean,
    private val withVoice: Boolean,
)

@Suppress("unused")
@Serializable
abstract class TimelineVariables {
    @EncodeDefault
    @SerialName("__relay_internal__pv__xclientsfeaturesappviewerisloggedinrelayprovider")
    private val viewerIsLoggedIn: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__xclientsfeaturestweetcomponentssupplementaryframeenabledrelayprovider")
    private val supplementaryFrame: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__xclientsfeaturestranslationgroktranslatedpostenabledrelayprovider")
    private val grokTranslatedPost: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__replydownvoteenabledrelayprovider")
    private val replyDownvote: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__xclientsfeaturestweetcomponentspostctapostctafetchenabledrelayprovider")
    private val postCtaFetch: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__xclientsfeaturestweetcomponentsgrokanalyzepostrelayprovider")
    private val grokAnalyzePost: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__xclientsfeaturestranslationnoteautotranslationenabledrelayprovider")
    private val noteAutoTranslation: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__brandpartnerlabelenabledrelayprovider")
    private val brandPartnerLabel: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__brandpartnerreviewenabledrelayprovider")
    private val brandPartnerReview: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__xclientsfeaturestweetcomponentsmediavideochaptersfetchenabledrelayprovider")
    private val videoChaptersFetch: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__brandpartnertaggingenabledrelayprovider")
    private val brandPartnerTagging: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__composerv2enabledrelayprovider")
    private val composerV2: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__xclientsfeaturestweetliveeventpostcontextliveeventpostcontextenabledrelayprovider")
    private val liveEventPostContext: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__xclientsfeaturestweetsportspostcontextenabledrelayprovider")
    private val sportsPostContext: Boolean = false

    @EncodeDefault
    @SerialName("__relay_internal__pv__timelineuserbioautotranslationrelayprovider")
    private val userBioAutoTranslation: Boolean = false
}

@Suppress("unused")
@Serializable
class HomeVariables(
    private val count: Int,
    private val cursor: String?,
) : TimelineVariables()

@Suppress("unused")
@Serializable
class SearchVariables(
    private val rawQuery: String,
    private val product: String,
    private val count: Int,
    private val cursor: String?,
    @EncodeDefault private val querySource: String = "typed_query",
    @EncodeDefault private val withMediaGridTweet: Boolean = false,
) : TimelineVariables()

@Serializable
class UserResponse<T>(
    val user: Result<T>?,
)

@Serializable
class Result<T>(
    val result: T?,
)

@Serializable
class User(
    @SerialName("rest_id") private val id: String,
    private val core: UserCore,
    private val avatar: Avatar?,
    private val location: Location?,
    private val legacy: UserLegacy?,
) {
    fun toSManga() = SManga(
        url = id,
        title = core.name,
        author = "@${core.screenName}",
        thumbnailUrl = avatar?.imageUrl?.replace("_normal.", "."),
        banner = legacy?.bannerUrl,
        description = MarkdownDescription.Builder()
            .description(legacy?.fullDescription)
            .build(),
        externalLinks = listOf(SManga.ExternalLink("Website", legacy?.website)),
        stats = SManga.Stats(followers = legacy?.followersCount),
        extraInfo = listOf(
            SManga.ExtraInfo("Location", location?.location),
            SManga.ExtraInfo("Joined", core.createdAt?.let { ZonedDateTime.parse(it, apiDateFormat).format(dateFormat) }),
        ),
    )
}

@Serializable
class UserCore(
    val name: String,
    @SerialName("screen_name") val screenName: String,
    @SerialName("created_at") val createdAt: String?,
)

@Serializable
class Avatar(
    @SerialName("image_url") val imageUrl: String?,
)

@Serializable
class Location(
    val location: String?,
)

@Serializable
class UserLegacy(
    private val description: String?,
    private val entities: UserEntities?,
    @SerialName("profile_banner_url") val bannerUrl: String?,
    @SerialName("followers_count") val followersCount: Long?,
) {
    val website get() = entities?.url?.urls?.firstOrNull()?.expandedUrl

    val fullDescription get() = entities?.description?.urls.orEmpty().fold(description) { text, link ->
        text?.replace(link.url, link.expandedUrl ?: link.url)
    }
}

@Serializable
class UserEntities(
    val description: LinkEntities?,
    val url: LinkEntities?,
)

@Serializable
class LinkEntities(
    val urls: List<Link>?,
)

@Serializable
class Link(
    val url: String,
    @SerialName("expanded_url") val expandedUrl: String?,
)

@Serializable
class HomeResponse(
    val home: Home,
)

@Serializable
class Home(
    @SerialName("home_timeline_urt") val timeline: Timeline,
)

@Serializable
class SearchResponse(
    @SerialName("search_by_raw_query") val search: Search,
)

@Serializable
class Search(
    @SerialName("search_timeline") val searchTimeline: TimelineResult,
)

@Serializable
class UserMedia(
    val timeline: TimelineResult?,
)

@Serializable
class TimelineResult(
    // left out if the search is refused
    val timeline: Timeline?,
)

@Serializable
class Timeline(
    private val instructions: List<Instruction>,
) {
    private val entries get() = instructions.flatMap { it.entries.orEmpty() + listOfNotNull(it.entry) }.map { it.content }

    val items get() = entries.mapNotNull { it.itemContent } +
        (entries.flatMap { it.items.orEmpty() } + instructions.flatMap { it.moduleItems.orEmpty() }).map { it.item.itemContent }

    val cursor get() = entries.firstOrNull { it.cursorType == "Bottom" }?.value

    val users get() = items.mapNotNull { item ->
        item.userResults?.result ?: item.tweetResults?.content?.parseAs<TweetAuthor>()?.takeIf { it.hasPhotos }?.user
    }

    val tweets get() = items.mapNotNull { it.tweetResults?.tweet }
}

@Serializable
class Instruction(
    val entries: List<Entry>?,
    val entry: Entry?,
    val moduleItems: List<ModuleItem>?,
)

@Serializable
class Entry(
    val content: EntryContent,
)

@Serializable
class EntryContent(
    @JsonNames("cursor_type") val cursorType: String?,
    val value: String?,
    val itemContent: ItemContent?,
    val items: List<ModuleItem>?,
)

@Serializable
class ModuleItem(
    val item: ModuleItemContent,
)

@Serializable
class ModuleItemContent(
    val itemContent: ItemContent,
)

@Serializable
class ItemContent(
    @SerialName("user_results") val userResults: Result<User>?,
    @SerialName("tweet_results") val tweetResults: TweetResult?,
)

@Serializable
class TweetResponse(
    val tweetResult: TweetResult,
)

@Serializable
class TweetResult(
    private val result: JsonObject?,
) {
    val content get() = result?.let { it["tweet"] ?: it }

    val tweet get() = content?.parseAs<Tweet>()
}

@Serializable
class TweetAuthor(
    private val core: TweetCore,
    @SerialName("media_entities2") private val media: List<Media>?,
) {
    val user get() = core.userResults.result

    val hasPhotos get() = media.orEmpty().any { it.type == "photo" }
}

@Serializable
class TweetCore(
    @SerialName("user_results") val userResults: Result<User>,
)

@Serializable
class Tweet(
    @SerialName("rest_id") val id: String,
    private val legacy: TweetLegacy,
) {
    val photos get() = legacy.extendedEntities?.media.orEmpty().filter { it.type == "photo" }

    fun toSChapter(): SChapter? {
        val photo = photos.firstOrNull() ?: return null
        val text = Parser.unescapeEntities(legacy.fullText.replace(LINK_REGEX, ""), false).replace(WHITESPACE_REGEX, " ").trim()
        return SChapter(
            url = id,
            name = text.ifEmpty { "Post #$id" },
            dateUpload = apiDateFormat.tryParseZonedDateTime(legacy.createdAt),
            language = legacy.lang?.takeIf { it.length == 2 }?.let { Locale.forLanguageTag(it).toLanguageTag() },
            thumbnail = SChapter.Thumbnail("${photo.url}?name=orig", photo.size.width.toDouble() / photo.size.height),
            stats = SChapter.Stats(likes = legacy.favoriteCount),
        )
    }
}

private val LINK_REGEX = Regex("""https://t\.co/\w+""")
private val WHITESPACE_REGEX = Regex("""\s+""")
private val apiDateFormat = DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss Z yyyy", Locale.ENGLISH)
private val dateFormat = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)

@Serializable
class TweetLegacy(
    @SerialName("full_text") val fullText: String,
    @SerialName("created_at") val createdAt: String,
    val lang: String?,
    @SerialName("favorite_count") val favoriteCount: Long?,
    @SerialName("extended_entities") val extendedEntities: MediaEntities?,
)

@Serializable
class MediaEntities(
    val media: List<Media>?,
)

@Serializable
class Media(
    val type: String,
    @SerialName("media_url_https") val url: String,
    @SerialName("original_info") val size: MediaSize,
)

@Serializable
class MediaSize(
    val width: Int,
    val height: Int,
)
