package eu.kanade.tachiyomi.extension.id.holotoon

import kotlinx.serialization.Serializable

@Serializable
class ChallengeDto(
    val challenge: Challenge,
    val puzzle: Puzzle?,
)

@Serializable
class Challenge(
    private val id: String,
    val seed: String,
    val difficulty: Int,
    private val timestamp: Long,
    private val signature: String,
)

@Serializable
class GuardRelease(
    private val challenge: Challenge,
    private val nonce: String,
    private val proof: String,
)

@Serializable
class PageTokensRequest(
    private val chapterId: String,
    private val passToken: String? = null,
    private val challenge: Challenge? = null,
    private val nonce: String? = null,
    private val proof: String? = null,
)

@Serializable
class PageTokensDto(
    val pageTokens: Map<Int, PageToken>?,
    val passToken: String?,
    val challenge: Challenge?,
    val puzzle: Puzzle?,
)

@Serializable
class PageToken(
    val url: String,
)
