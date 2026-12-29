package eu.kanade.tachiyomi.extension.ru.mangalove

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

val TYPES = mapOf(
    "ja" to "Манга",
    "ko" to "Манхва",
    "zh" to "Маньхуа",
    "en" to "Авторские комиксы",
)

fun getFilters(data: FilterData?) = FilterList(
    listOfNotNull(
        SortFilter(),
        GenreFilter(),
        data?.let { TagFilter(it.tags) },
        TypeFilter(),
        StatusFilter(),
        AgeFilter(),
        YearFilter(),
        ChapterCountFilter(),
        data?.let { TeamFilter(it.teams) },
    ),
)

interface QueryFilter {
    fun addTo(url: HttpUrl.Builder)
}

abstract class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    QueryFilter {
    override fun addTo(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(parameter, it) }
    }
}

class Option(name: String, val value: String) : Filter.CheckBox(name)

abstract class OptionFilter(
    name: String,
    private val parameter: String,
    options: List<Pair<String, String>>,
) : Filter.Group<Option>(name, options.map { (name, value) -> Option(name, value) }),
    QueryFilter {
    override fun addTo(url: HttpUrl.Builder) = url.addValues(parameter, state.filter { it.state }.map { it.value })
}

class Tag(name: String, val value: String) : Filter.TriState(name)

private fun HttpUrl.Builder.addValues(parameter: String, values: List<String>) {
    if (values.isNotEmpty()) addQueryParameter(parameter, values.joinToString(","))
}

private fun HttpUrl.Builder.addTags(included: String, excluded: String, tags: List<Tag>) {
    addValues(included, tags.filter { it.isIncluded() }.map { it.value })
    addValues(excluded, tags.filter { it.isExcluded() }.map { it.value })
}

class SortFilter :
    SelectFilter(
        "Сортировка",
        "sort",
        listOf(
            "По релевантности" to "relevance",
            "По популярности" to "followedCount",
            "По рейтингу" to "rating",
            "Новое на сайте" to "siteLatest",
        ),
    )

class GenreFilter :
    Filter.Group<Tag>("Жанры", GENRES.map { Tag(it.russianName, it.id ?: it.name) }),
    QueryFilter {
    override fun addTo(url: HttpUrl.Builder) {
        // The few genres without an id go by name, in parameters of their own
        val (withId, named) = state.partition { '-' in it.value }
        url.addTags("included_tags", "excluded_tags", withId)
        url.addTags("included_genres", "excluded_genres", named)
    }
}

class TagFilter(tags: List<TagDto>) :
    Filter.Group<Tag>("Теги", tags.map { Tag(it.name, it.id.toString()) }),
    QueryFilter {
    override fun addTo(url: HttpUrl.Builder) = url.addTags("site_tags", "site_tags_exc", state)
}

class TypeFilter : OptionFilter("Тип", "original_language", TYPES.map { (language, name) -> name to language })

class StatusFilter :
    OptionFilter(
        "Статус",
        "status",
        listOf(
            "Выходит" to "ongoing",
            "Завершено" to "completed",
            "Пауза" to "hiatus,paused",
            "Заброшено" to "dropped",
        ),
    )

class AgeFilter :
    OptionFilter(
        "Возрастной рейтинг",
        "age_rating",
        listOf(
            "0+" to "0",
            "6+" to "6",
            "12+" to "12",
            "16+" to "16",
        ),
    )

class YearFilter :
    OptionFilter(
        "Год выпуска",
        "years",
        listOf(
            "С 2024" to "2024-2099",
            "2020-2023" to "2020-2023",
            "2015-2019" to "2015-2019",
            "2010-2014" to "2010-2014",
            "2000-2009" to "2000-2009",
            "1990-1999" to "1990-1999",
            "До 1990" to "1900-1989",
        ),
    )

class ChapterCountFilter :
    SelectFilter(
        "Количество глав",
        "min_chapters",
        listOf(
            "Любое" to null,
            "Есть главы" to "1",
            "от 10" to "10",
            "от 50" to "50",
            "от 100" to "100",
            "от 200" to "200",
            "от 500" to "500",
        ),
    )

class TeamFilter(teams: List<TeamDto>) : SelectFilter("Команда перевода", "team", listOf("Все" to null) + teams.map { it.name to it.slug })

private class Genre(val name: String, val russianName: String, val id: String? = null)

private val GENRES = listOf(
    Genre("Action", "Экшен / Боевик", "391b0423-d847-456f-aff0-8b0cfc03066b"),
    Genre("Romance", "Романтика", "423e2eae-a7a2-4a8b-ac03-a8351462d71d"),
    Genre("Comedy", "Комедия", "4d32cc48-9f00-4cca-9b5a-a839f0764984"),
    Genre("Drama", "Драма", "b9af3a63-f058-46de-a9a0-e0c13906197a"),
    Genre("Fantasy", "Фэнтези", "cdc58593-87dd-415e-bbc0-2ec27bf404cc"),
    Genre("Horror", "Ужасы", "cdad7e68-1419-41dd-bdce-27753074a640"),
    Genre("Mystery", "Детектив / Мистика", "ee968100-4191-4968-93d3-f82d72be7e46"),
    Genre("Sci-Fi", "Научная фантастика", "256c8bd9-4904-4360-bf4f-508a76d67183"),
    Genre("Slice of Life", "Повседневность", "e5301a23-ebd9-49dd-a0cb-2add944c7fe9"),
    Genre("Sports", "Спорт", "69964a64-2f90-4d33-beeb-f3ed2875eb4c"),
    Genre("Thriller", "Триллер", "07251805-a27e-4d59-b488-f0bfbec15168"),
    Genre("Supernatural", "Сверхъестественное", "eabc5b4c-6aff-42f3-b657-3e90cbd00b75"),
    Genre("Adventure", "Приключения", "87cc87cd-a395-47af-b27a-93258283bbc6"),
    Genre("Historical", "Историческое", "33771934-028e-4cb3-8744-691e866a923e"),
    Genre("Mecha", "Меха", "50880a9d-5440-4732-9afb-8f457127e836"),
    Genre("Music", "Музыка", "f42fbf9e-188a-447b-9fdc-f19dc1e4d685"),
    Genre("Psychological", "Психология", "3b60b75c-a2d7-4860-ab56-05f391bb889c"),
    Genre("School Life", "Школа", "caaa44eb-cd40-4177-b930-79d3ef2afe87"),
    Genre("Seinen", "Сэйнэн"),
    Genre("Shoujo", "Сёдзё"),
    Genre("Shounen", "Сёнэн"),
    Genre("Vampires", "Вампиры", "d7d1730f-6eb0-4ba6-9437-602cac38664c"),
    Genre("Isekai", "Исекай", "ace04997-f6bd-436e-b261-779182193d3d"),
    Genre("Harem", "Гарем", "aafb99c1-7f60-43fa-b75f-fc9502ce29c7"),
    Genre("Reverse Harem", "Обратный гарем", "65761a2a-415e-47f3-bef2-a9dababba7a6"),
    Genre("Martial Arts", "Боевые искусства", "799c202e-7daa-44eb-9cf7-8a3c0441531e"),
    Genre("Tragedy", "Трагедия", "f8f62932-27da-4fe4-8ee1-6779a8c5edba"),
    Genre("Ecchi", "Этти"),
    Genre("Josei", "Дзёсей"),
    Genre("Post-Apocalyptic", "Постапокалиптика", "9467335a-1b83-4497-9231-765337a00b96"),
    Genre("Reincarnation", "Реинкарнация", "0bc90acb-ccc1-44ca-a34a-b9f3a73259d0"),
    Genre("Time Travel", "Путешествия во времени", "292e862b-2d17-4062-90a2-0356caa4ae27"),
    Genre("Zombies", "Зомби", "631ef465-9aba-4afb-b0fc-ea10efe274a8"),
    Genre("Monster Girls", "Монстр-девочки", "dd1f77c5-dea9-4e2b-97ae-224af09caf99"),
    Genre("Monsters", "Монстры", "36fd93ea-e8b8-445e-b836-358f02b3d33d"),
    Genre("Demons", "Демоны", "39730448-9a5f-48a2-85b0-a70db87b1233"),
    Genre("Ghosts", "Призраки", "3bb26d85-09d5-4d2e-880c-c34b974339e9"),
    Genre("Magic", "Магия", "a1f53773-c69a-4ce5-8cab-fffcd90b1565"),
    Genre("Magical Girls", "Магические девочки", "81c836c9-914a-4eca-981a-560dad663e73"),
    Genre("Superhero", "Супергерой", "7064a261-a137-4d3a-8848-2d385de3a99c"),
    Genre("Survival", "Выживание", "5fff9cde-849c-4d78-aab0-0d52b2ee1d25"),
    Genre("Military", "Военное", "ac72833b-c4e9-4878-b9db-6c8a4a99444a"),
    Genre("Police", "Полиция", "df33b754-73a3-4c54-80e6-1a74a8058539"),
    Genre("Crime", "Криминал", "5ca48985-9a9d-4bd8-be29-80dc0303db72"),
    Genre("Mafia", "Мафия", "85daba54-a71c-4554-8a28-9901a8b0afad"),
    Genre("Ninja", "Ниндзя", "489dd859-9b61-4c37-af75-5b18e88daafc"),
    Genre("Samurai", "Самураи", "81183756-1453-4c81-aa9e-f6e1b63be016"),
    Genre("Office Workers", "Офисные работники", "92d6d951-ca5e-429c-ac78-451071cbf064"),
    Genre("Cooking", "Кулинария", "ea2bc92d-1c26-4930-9b7c-d5c0dc1b6869"),
    Genre("Medical", "Медицина", "c8cbe35b-1b2b-4a3f-9c37-db84c4514856"),
    Genre("Video Games", "Видеоигры", "9438db5a-7e2a-4ac0-b39e-e0d95a34b8a8"),
    Genre("Virtual Reality", "Виртуальная реальность", "8c86611e-fab7-4986-9dec-d1a2f44acdd5"),
    Genre("Traditional Games", "Настольные игры", "31932a7e-5b8e-49a6-9f12-2afa39dc544c"),
    Genre("Mahjong", "Маджонг", "cb562697-929f-4d28-9d66-6d3995bf2592"),
    Genre("Philosophical", "Философия", "b1e97889-25b4-4258-b28b-cd7f4d28ea9b"),
    Genre("Award Winning", "Награждённый", "0a39b5a1-b235-4886-a747-1d05d216532d"),
    Genre("Adaptation", "Экранизация", "f4122d1c-3b44-44d0-9936-ff7502c39ad3"),
    Genre("Aliens", "Инопланетяне", "e64f6742-c834-471d-8d72-dd51fc02b835"),
    Genre("Animals", "Животные", "3de8c75d-8ee3-48ff-98ee-e20a65c86451"),
    Genre("Anthology", "Антология", "51d83883-4103-437c-b4b1-731cb73d786c"),
    Genre("Crossdressing", "Кроссдрессинг", "9ab53f92-3eed-4e9b-903a-917c86035ee3"),
    Genre("Delinquents", "Хулиганы", "da2d50ca-3018-4cc0-ac7a-6b7d472a29ea"),
    Genre("Doujinshi", "Додзинси", "b13b2a48-c720-44a9-9c77-39c9979373fb"),
    Genre("Full Color", "Цветная", "f5ba408b-0e7a-484d-8d49-4e9125ac96de"),
    Genre("Gyaru", "Гяру", "fad12b5e-68ba-460e-b933-9ae8318f5b65"),
    Genre("Long Strip", "Длинная полоса", "3e2b8dae-350e-4ab8-a8ce-016e844b9f0d"),
    Genre("Oneshot", "Ваншот", "0234a31e-a729-4e28-9d6a-3f87c4966b9e"),
    Genre("Self-Published", "Самиздат", "891cf039-b895-47f0-9229-bef4c96eccd4"),
    Genre("Web Comic", "Веб-комикс", "e197df38-d0e7-43b5-9b09-2842d0c326dd"),
    Genre("Wuxia", "Уся", "acc803a4-c95a-4c22-86fc-eb6b582d82a2"),
    Genre("Villainess", "Злодейка", "d14322ac-4d6f-4e9b-afd9-629d5f4d8a41"),
    Genre("Gore", "Кровь", "b29d6a3d-1569-4e7a-8caf-7557bc92cd5d"),
)

val RUSSIAN_GENRES = GENRES.associate { it.name to it.russianName }
