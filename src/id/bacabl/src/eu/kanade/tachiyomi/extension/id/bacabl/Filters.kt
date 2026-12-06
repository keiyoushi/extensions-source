package eu.kanade.tachiyomi.extension.id.bacabl

import eu.kanade.tachiyomi.source.model.Filter

open class UriPartFilter(displayName: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

class GenreFilter :
    UriPartFilter(
        "Genre",
        arrayOf(
            Pair("All", ""),
            Pair("BL", "BL"),
            Pair("Yaoi", "Yaoi"),
            Pair("Drama", "Drama"),
            Pair("Romance", "Romance"),
            Pair("Adult", "Adult"),
            Pair("Comedy", "Comedy"),
            Pair("Fantasy", "Fantasy"),
            Pair("Slice of Life", "Slice of Life"),
            Pair("Supernatural", "Supernatural"),
            Pair("Psychological", "Psychological"),
            Pair("Mature Romance", "Mature Romance"),
            Pair("Tragedy", "Tragedy"),
            Pair("Action", "Action"),
            Pair("Mystery", "Mystery"),
            Pair("Dark Ambience", "Dark Ambience"),
            Pair("Low Fantasy", "Low Fantasy"),
            Pair("Crime", "Crime"),
            Pair("Shounen Ai", "Shounen Ai"),
            Pair("LGBTQ+ Themes", "LGBTQ+ Themes"),
            Pair("Sci-Fi", "Sci-Fi"),
            Pair("Horror", "Horror"),
            Pair("Adventure", "Adventure"),
            Pair("Healing", "Healing"),
            Pair("Changed by Love", "Changed by Love"),
            Pair("Coming of Age", "Coming of Age"),
        ),
    )

class TagFilter :
    UriPartFilter(
        "Tag",
        arrayOf(
            Pair("All", ""),
            Pair("Rape", "Rape"),
            Pair("Tragic/Troubled Past", "Tragic/Troubled Past"),
            Pair("Dubious Consent", "Dubious Consent"),
            Pair("Gore", "Gore"),
            Pair("Violence", "Violence"),
            Pair("Drug Abuse/Addiction", "Drug Abuse/Addiction"),
            Pair("Suicide", "Suicide"),
            Pair("Pregnancy", "Pregnancy"),
            Pair("Kidnapping", "Kidnapping"),
            Pair("Drunken Sex", "Drunken Sex"),
            Pair("Asphyxiation", "Asphyxiation"),
            Pair("Rape as a Start of Relationship", "Rape as a Start of Relationship"),
            Pair("Somnophilia", "Somnophilia"),
            Pair("Sexual Harassment", "Sexual Harassment"),
            Pair("Manipulation", "Manipulation"),
            Pair("Torture", "Torture"),
            Pair("Depression", "Depression"),
            Pair("Stockholm Syndrome", "Stockholm Syndrome"),
            Pair("Dead Relative", "Dead Relative"),
            Pair("Drugging", "Drugging"),
            Pair("Incest", "Incest"),
            Pair("Abusive Family", "Abusive Family"),
            Pair("Coercion", "Coercion"),
            Pair("Abuse", "Abuse"),
            Pair("Bestiality", "Bestiality"),
        ),
    )

class YearFilter :
    UriPartFilter(
        "Year",
        arrayOf(
            Pair("All", ""),
            Pair("2026", "2026"),
            Pair("2025", "2025"),
            Pair("2024", "2024"),
            Pair("2023", "2023"),
            Pair("2022", "2022"),
            Pair("2021", "2021"),
            Pair("2020", "2020"),
            Pair("2019", "2019"),
            Pair("2018", "2018"),
            Pair("2017", "2017"),
            Pair("2016", "2016"),
            Pair("2012", "2012"),
            Pair("2006", "2006"),
            Pair("2000", "2000"),
        ),
    )
