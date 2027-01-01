package eu.kanade.tachiyomi.extension.en.getcomics

import eu.kanade.tachiyomi.source.model.Filter

class CategoryFilter : Filter.Select<String>("Category", CATEGORIES.map { it.first }.toTypedArray()) {
    val selected get() = CATEGORIES[state].second
}

class PublisherFilter : Filter.Select<String>("Publisher", PUBLISHERS.map { it.first }.toTypedArray()) {
    val selected get() = PUBLISHERS[state].second?.toString()
}

// The site's other categories are its blog and news
const val COMIC_CATEGORIES = "2,3,212"

private val CATEGORIES = listOf(
    "All" to null,
    "DC Comics" to "2",
    "Marvel Comics" to "3",
    "Other Comics" to "212",
)

// The tags in the site's menu
private val PUBLISHERS = listOf(
    "All" to null,
    "2000AD" to 1270,
    "Aftershock" to 3283,
    "Antarctic Press" to 1434,
    "Archie" to 819,
    "Aspen" to 5270,
    "Avatar Press" to 333,
    "Black Mask" to 3575,
    "Boom Studios" to 1408,
    "Dynamite" to 314,
    "Europe Comics" to 3751,
    "IDW" to 305,
    "Image Comics" to 215,
    "Lion Forge" to 6220,
    "Oni Press" to 1010,
    "Valiant" to 1816,
    "Vertigo" to 298,
    "Wildstorm" to 1019,
    "Zenescope" to 329,
)

/** A list of links to a week's posts, which every weekly pack has. */
const val WEEKLY_PACK_TAG = 8622

/** Tags for a publisher, a format or a batch of posts. */
val NOT_SERIES = PUBLISHERS.mapNotNull { it.second } + listOf(
    WEEKLY_PACK_TAG,
    176, // DC Week
    1237, // Marvel Week
    1702, // Image Week
    10077, // 0-Day
    10078, // Non 0-Day
    214, // Request
    181, // Marvel Now
    7, // DC Comics
    14, // Marvel Comics
    7191, // Indie Comics
    10171, // DC Black Label
    6680, // Rebellion
    10080, // Mad Cave
    10462, // AWA Studios
    10463, // Upshot
    8820, // Ahoy Comics
    10320, // Ablaze
    3262, // American Mythology Productions
    3331, // Action Labs
    7934, // Scout Comics
    2406, // Fantagraphics Books
    1890, // Humanoids
    361, // Top Cow
    2904, // Cinebook
    10088, // TPB
    10213, // Epic Collection
    12125, // Infinity Comic
    9596, // The Art of
)
