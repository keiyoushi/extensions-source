package eu.kanade.tachiyomi.extension.en.theblank

import eu.kanade.tachiyomi.source.model.Filter

class SortFilter :
    Filter.Sort(
        "Sort",
        arrayOf("Latest chapter", "Recently updated", "Title"),
        Selection(0, false),
    )

class GenreFilter :
    Filter.Group<Filter.TriState>(
        "Genres",
        GENRES.map { object : Filter.TriState(it) {} },
    ) {
    val included get() = state.filter { it.isIncluded() }.map { it.name.lowercase() }
    val excluded get() = state.filter { it.isExcluded() }.map { it.name.lowercase() }
}

open class CheckBoxGroup(name: String, private val options: List<Pair<String, String>>) :
    Filter.Group<Filter.CheckBox>(
        name,
        options.map { object : Filter.CheckBox(it.first) {} },
    ) {
    val checked get() = state.zip(options).filter { it.first.state }.map { it.second.second }
}

class TypeFilter : CheckBoxGroup("Types", TYPES.map { it to it.lowercase() })

class StatusFilter : CheckBoxGroup("Status", STATUSES)

private val GENRES = listOf(
    "Action", "Adaptation", "Adventure", "Agegap", "Ahjussi", "Ai", "Ajumma", "Alien", "Alpha", "Anal",
    "Animated", "Anthology", "Aunt", "Bald", "Bdsm", "Big breasts", "Big dick", "Bisexual", "Blackmail",
    "Blowjob", "Bondage", "Boys love", "Brother", "Bukkake", "Cheating/infidelity", "Childhood friend",
    "Cohabitation", "College", "Comedy", "Corruption", "Cousin", "Crime", "Cuckhold", "Cultivation",
    "Cunnilingus", "Different world", "Doujinshi", "Drama", "Elf", "Fantasy", "First time", "Folklore",
    "Friends to lovers", "Gender bender", "Guideverse", "Hardcore", "Harem", "Historical", "Horror",
    "Humiliation", "Hypnosis", "Isekai", "Josei", "Love triangle", "Married woman", "Martial arts", "Mature",
    "Milf", "Monsters", "Mother", "Mother and daughter", "Murim", "Mystery", "Noir", "Novel", "Ntr",
    "Office workers", "Old man", "Omegaverse", "Orgy", "Parody", "Psychological", "Raw", "Reincarnation",
    "Revenge", "Robots", "Romance", "School life", "Sci-fi", "Seinen", "Sex friend", "Short story", "Shoujo",
    "Shounen", "Showbiz", "Sister", "Sisters", "Slice of life", "Smut", "Sports", "Stepmother", "Supernatural",
    "Superpower", "Survival", "Suspense", "Swapping", "System", "Teacher", "Threesome", "Thriller",
    "Time travel", "Uncensored", "Vanilla", "Violence", "Wholesome", "Wife", "Workplace",
)

private val TYPES = listOf("Boys love", "Comic", "Doujin", "Josei", "Manga", "Manhwa", "Pornhwa", "Webtoon")

private val STATUSES = listOf(
    "Ongoing" to "ongoing",
    "Finished" to "finished",
    "Dropped" to "dropped",
    "On Hold" to "onhold",
    "Upcoming" to "upcoming",
)
