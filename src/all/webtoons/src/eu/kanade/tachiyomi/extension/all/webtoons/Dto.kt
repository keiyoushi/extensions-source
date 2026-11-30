package eu.kanade.tachiyomi.extension.all.webtoons

import kotlinx.serialization.Serializable

typealias EpisodeListResponse = ResultDto<EpisodeList>

@Serializable
class ResultDto<T>(
    val result: T,
)

@Serializable
class EpisodeList(
    val episodeList: List<Episode>,
)

@Serializable
class Episode(
    val episodeTitle: String,
    val viewerLink: String,
    val exposureDateMillis: Long,
    val hasBgm: Boolean = false,
) {
    var chapterNumber = -1f
    var seasonNumber = 1
}

@Serializable
class MotionToonResponse(
    val assets: MotionToonAssets,
)

@Serializable
class MotionToonAssets(
    val images: Map<String, String>,
)

@Serializable
class EpisodeBgm(
    val audioId: String,
    val playImageUrl: String?,
    val stopImageUrl: String?,
)

@Serializable
class PlayTokenResult(
    val playToken: String,
)

@Serializable
class PlayTokenPayload(
    val audioInfo: AudioInfo,
)

@Serializable
class AudioInfo(
    val url: String,
    val expireTime: Long,
)
