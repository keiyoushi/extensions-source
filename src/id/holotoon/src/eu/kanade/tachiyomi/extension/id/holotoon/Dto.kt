package eu.kanade.tachiyomi.extension.id.holotoon

import kotlinx.serialization.Serializable

@Serializable
class VisitorVerification(
    private val token: String,
    private val returnTo: String,
)

@Serializable
class VisitorVerificationDto(
    val readerPass: String?,
)

@Serializable
class ChallengeDto(
    val challenge: Challenge,
    val puzzle: Puzzle,
    val turnstile: Turnstile?,
)

@Serializable
class Challenge(
    val id: String,
    val seed: String,
    val difficulty: Int,
    private val timestamp: Long,
    private val signature: String,
)

@Serializable
class Puzzle(
    val css: String,
    val html: String,
    val prop: String,
    val mark: String,
)

@Serializable
class Turnstile(
    val siteKey: String,
    val action: String,
)

@Serializable
class ChallengeAnswer(
    private val challenge: Challenge,
    private val nonce: String,
    private val proof: String,
    private val turnstile: String?,
    private val chapterId: String?,
    private val readerPass: String?,
)

@Serializable
class PageTokensRequest(
    private val chapterId: String,
    private val passToken: String?,
    private val readerPass: String?,
)

@Serializable
class PageTokensDto(
    val pageTokens: Map<Int, PageToken>,
    val passToken: String?,
    val readerPass: String?,
)

@Serializable
class PageToken(
    val url: String,
)
