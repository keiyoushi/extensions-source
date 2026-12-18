package eu.kanade.tachiyomi.extension.all.koakuma

import kotlinx.serialization.Serializable

@Serializable
class AnubisPage(
    val rules: AnubisRules,
    val challenge: AnubisChallenge,
)

@Serializable
class AnubisRules(
    val difficulty: Int,
)

@Serializable
class AnubisChallenge(
    val id: String,
    val randomData: String,
)
