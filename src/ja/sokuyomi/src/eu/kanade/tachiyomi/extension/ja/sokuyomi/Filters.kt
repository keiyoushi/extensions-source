package eu.kanade.tachiyomi.extension.ja.sokuyomi

import eu.kanade.tachiyomi.source.model.Filter

class TagFilter :
    SelectFilter(
        "タグで検索",
        arrayOf(
            "ファンタジー" to "bekjy7191h25mtofziehw4pyes10jlgh",
            "恋愛" to "ad9eoi091zwomz650gssn2ioc1lmhq6j",
            "アクション" to "n6dlagnw3wetf5v0xv3vgpc7vn3hsjle",
            "ロマンス" to "pn6lqqayscod5s9vne32z0r52dohhdwb",
            "ヒューマンドラマ" to "qegmk7mpj1xj884qn61esxvchxm40hc0",
            "学園" to "py6h2fvi9oo3asia99bljz687koysiap",
            "ラブコメ" to "0w5515dk908qk28kfr8e8sa5b80kdhn1",
            "ティーンズラブ" to "h1vkbk952gm1p0biv9lb1im9jzdpcj1s",
            "BL" to "hjeetas4c09fgpcse5wkxa0pfhcleme0",
            "アニメ化" to "uchal80cpytiyhzf0vl5ifb5qf2t09n3",
            "職業・業界" to "gc21jfb3z62bcxjq3m84wncxboz9d2sb",
            "異世界・転生" to "kzrtzyo46ws9a6m90t1w2h33cn4s3wwg",
            "メディア化" to "fjbw27uvqmt3ybwdtsw8lbji7ocy8r93",
            "殿堂入り" to "f7qqmniifu4ryy04b19wzoy5bbkmqaxu",
            "コメディ" to "3hxy4692q60yz43lpqad6a7vit8miaao",
            "ミステリー" to "4i8nn0ncwwkxlkwbx4t38ff9xsz46vox",
            "スポーツ" to "dtjgd6nwyexirj25trnxl2i64enl8e4a",
            "歴史" to "0rx7ql4di5jekuoo7r3viiaj3tamgq1a",
            "サスペンス" to "k9ei4510gkobvvd8joarj3tkcqre2ywl",
            "エッチ" to "lejziydrqwg40q83f1sb8cwcmuag2qf4",
        ),
    )

open class SelectFilter(displayName: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    val value: String
        get() = vals[state].second
}
