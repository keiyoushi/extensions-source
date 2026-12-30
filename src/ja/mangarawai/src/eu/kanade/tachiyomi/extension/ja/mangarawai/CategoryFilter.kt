package eu.kanade.tachiyomi.extension.ja.mangarawai

import eu.kanade.tachiyomi.source.model.Filter

class CategoryFilter : Filter.Select<String>("カテゴリー", CATEGORIES.map { it.first }.toTypedArray()) {
    val path get() = CATEGORIES[state].second
}

// The site has no list of its genres: these are the ones of its series that fill more than one page, largest first
private val GENRES = listOf(
    "コメディ",
    "ファンタジー",
    "アクション",
    "ロマンス",
    "Ecchi",
    "SF・ファンタジー",
    "ギャグ・コメディ",
    "アクション・アドベンチャー",
    "SF.ファンタジー",
    "アドベンチャー",
    "くらし・生活",
    "ドラマ",
    "学園",
    "ハーレム",
    "少年",
    "くらし。生活",
    "エロい",
    "青年",
    "ホラー",
    "恋愛",
    "サスペンス・ミステリー",
    "ドラマ化",
    "ラブコメ",
    "超自然的",
    "ミステリー",
    "異世界",
    "高校生",
    "スポーツ",
    "バトル",
    "冒険",
    "少女マンガ",
    "幽霊・妖怪・モンスター",
    "転生",
    "少女",
    "人情",
    "メディア化",
    "歴史",
    "歴史・時代劇",
    "超能力",
    "アニメ化",
    "百合",
    "家族",
    "格闘技",
    "SF",
    "動物・ペット",
    "hentai",
    "先生",
    "サスペンス",
    "犯罪",
    "ロボット",
)

private val CATEGORIES = listOf("ランキング" to "ranking", "トレンド" to "trending") + GENRES.map { it to "genre/$it/page" }
