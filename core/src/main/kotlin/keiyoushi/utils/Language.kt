package keiyoushi.utils

import java.util.Locale

private val ENGLISH_LANGUAGE_TAGS by lazy {
    Locale.getISOLanguages().associate { code ->
        val locale = Locale.forLanguageTag(code)
        locale.getDisplayLanguage(Locale.ENGLISH).lowercase() to locale.toLanguageTag()
    }
}

/**
 * The IETF BCP 47 tag of a language given by its English name (`"Japanese"` → `"ja"`, any case), for
 * `SManga.language` and `SManga.originalLanguage`. Returns `null` for a name that isn't a language.
 */
fun languageTag(englishName: String): String? = ENGLISH_LANGUAGE_TAGS[englishName.trim().lowercase()]

/**
 * The language a comic type implies (`"Manhwa"` → `"ko"`, any case), for `SManga.originalLanguage`.
 * Returns `null` for a type that implies none, or for no type at all.
 */
fun comicTypeLanguage(type: String?): String? = when (type?.trim()?.lowercase()) {
    "manga" -> "ja"
    "manhwa", "manwha" -> "ko"
    "manhua" -> "zh"
    else -> null
}

/** The `SManga.language` of a manga in these languages: the one tag, `"mul"` for several, `null` for none. */
fun Iterable<String>.toMangaLanguage(): String? = distinct().let {
    when (it.size) {
        0 -> null
        1 -> it[0]
        else -> "mul"
    }
}
