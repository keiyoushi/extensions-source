package eu.kanade.tachiyomi.extension.en.batcave

/** A phone's model and Android version, as the app sends them. */
fun randomPhone(): Pair<String, String> = PHONES.flatMap { (versions, models) ->
    // A bare version number gets a fixed list of 24 comics and grey pages
    models.flatMap { model -> versions.map { model to "Android $it" } }
}.random()

private fun galaxy(suffixes: List<String>, vararg models: String) = models.flatMap { model -> suffixes.map { "samsung SM-$model$it" } }

private val FLAGSHIP_SUFFIXES = listOf("B", "U", "U1", "W", "N")
private val MIDRANGE_SUFFIXES = listOf("B", "E")

// Android versions each phone plausibly runs, and the phones as manufacturer and model
private val PHONES = listOf(
    12..15 to galaxy(FLAGSHIP_SUFFIXES, "G991", "G996", "G998"),
    13..16 to galaxy(FLAGSHIP_SUFFIXES, "S901", "S906", "S908"),
    13..16 to galaxy(FLAGSHIP_SUFFIXES, "S911", "S916", "S918"),
    14..16 to galaxy(FLAGSHIP_SUFFIXES, "S921", "S926", "S928"),
    15..16 to galaxy(FLAGSHIP_SUFFIXES, "S931", "S936", "S938"),
    13..16 to galaxy(MIDRANGE_SUFFIXES, "A336", "A346", "A536", "A546"),
    14..16 to galaxy(MIDRANGE_SUFFIXES, "A356", "A556"),
    13..16 to listOf("Google Pixel 6", "Google Pixel 6 Pro", "Google Pixel 6a"),
    13..16 to listOf("Google Pixel 7", "Google Pixel 7 Pro", "Google Pixel 7a"),
    14..16 to listOf("Google Pixel 8", "Google Pixel 8 Pro", "Google Pixel 8a"),
    14..16 to listOf("Google Pixel 9", "Google Pixel 9 Pro", "Google Pixel 9 Pro XL"),
    15..16 to listOf("Google Pixel 9a"),
    12..13 to listOf("Xiaomi 2201117TG", "Xiaomi 2201116SG"),
    13..15 to listOf("Xiaomi 2201123G", "Xiaomi 23021RAA2Y", "Xiaomi 2312DRA50G", "Xiaomi 23049PCD8G"),
    14..16 to listOf("Xiaomi 2211133G", "Xiaomi 23127PN0CG"),
    12..14 to listOf("OnePlus LE2113", "OnePlus LE2123"),
    13..15 to listOf("OnePlus NE2213"),
    13..16 to listOf("OnePlus CPH2449", "OnePlus CPH2493"),
    14..16 to listOf("OnePlus CPH2581"),
    15..16 to listOf("OnePlus CPH2653"),
    13..14 to listOf("motorola moto g84 5G", "motorola moto g54 5G"),
    13..15 to listOf("motorola motorola edge 40", "Nothing A063", "Sony XQ-DQ54"),
    13..16 to listOf("Nothing A065"),
)
