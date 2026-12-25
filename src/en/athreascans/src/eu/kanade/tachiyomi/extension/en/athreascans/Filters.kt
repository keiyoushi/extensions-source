package eu.kanade.tachiyomi.extension.en.athreascans

import eu.kanade.tachiyomi.source.model.Filter

class GenreCheckBox(name: String, val value: String) : Filter.CheckBox(name)

class GenreFilter(name: String, genres: List<GenreCheckBox>) : Filter.Group<GenreCheckBox>(name, genres)
