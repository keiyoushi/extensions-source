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
    val thumbnail: String?,
    val hasBgm: Boolean = false,
) {
    var chapterNumber = -1.0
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

// An entry of the viewer page's window.__audioProperties__.episodeBgmList: a track and the images it starts and stops on
@Serializable
class EpisodeBgm(
    val audioId: String,
    val playImageUrl: String,
    val stopImageUrl: String,
)

@Serializable
class AudioToken(
    val playToken: String,
)

// playToken, base64-decoded
@Serializable
class PlayToken(
    val audioInfo: AudioInfo,
)

@Serializable
class AudioInfo(
    val url: String,
    val expireTime: Long,
)

// Filter data: genre list path -> genre name, per type
@Serializable
class GenrePaths(
    val originals: Map<String, String>,
    val canvas: Map<String, String>,
)
