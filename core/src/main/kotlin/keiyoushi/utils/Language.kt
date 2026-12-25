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
 * The language a comic type implies (`"Manhwa"` → `"ko"`, any case), for `SManga.originalLanguage`. Knows the
 * spellings of other languages too (`"Манхва"`). Returns `null` for a type that implies none, or for no type at all.
 */
fun comicTypeLanguage(type: String?): String? = when (type?.trim()?.lowercase()) {
    "manga", "mangá", "манга", "مانجا", "مانغا", "มังงะ" -> "ja"
    "manhwa", "manwha", "манхва", "مانهوا", "มังฮวา" -> "ko"
    "manhua", "маньхуа", "مانها", "มังฮัว" -> "zh"
    else -> null
}

/**
 * The language of a manga from a country given by its ISO 3166 code (`"KR"` → `"ko"`, any case), for
 * `SManga.originalLanguage`. Returns `null` for any country but Japan, South Korea, China and Taiwan, or for no code.
 */
fun countryLanguage(code: String?): String? = when (code?.trim()?.lowercase()) {
    "jp" -> "ja"
    "kr" -> "ko"
    "cn" -> "zh"
    "tw" -> "zh-Hant"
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
