package eu.kanade.tachiyomi.extension.all.coda

import keiyoushi.source.model.SManga
import keiyoushi.source.model.UpdateStrategy

class Edition(
    val title: String,
    val author: String,
    val artist: String = author,
)

class Work(
    val id: String,
    private val publisher: String,
    private val videoId: String,
    private val ja: Edition,
    private val en: Edition,
    private val zh: Edition,
    val pageCount: Int = 4,
) {
    private val editions get() = listOf(ja, en, zh)

    fun matches(query: String) = editions.any { edition ->
        listOf(edition.title, edition.author, edition.artist).any { it.contains(query, ignoreCase = true) }
    }

    fun toSManga(baseUrl: String, lang: String): SManga {
        val edition = when (lang) {
            "ja" -> ja
            "en" -> en
            else -> zh
        }
        return SManga(
            url = id,
            title = edition.title,
            altTitles = editions.map { it.title },
            thumbnailUrl = "$baseUrl/closed-assets/img/manga_thumb_${id.padStart(2, '0')}.jpg",
            author = edition.author,
            artist = edition.artist,
            status = SManga.Status.COMPLETED,
            originalLanguage = "ja",
            readingMode = SManga.ReadingMode.RightToLeft,
            extraInfo = listOf(SManga.ExtraInfo(if (lang == "en") "Publisher" else "出版社", publisher)),
            externalLinks = listOf(SManga.ExternalLink("YouTube", "https://www.youtube.com/watch?v=$videoId", "ja")),
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
            initialized = true,
        )
    }
}

// Titles and credits as printed on each edition's first page, some left in Japanese; the site has them nowhere else.
// Publishers are from the copyright line of closed.html, videos from /enlightenment/manga/, page counts from
// VIEWER_MANGA_PAGE in the viewer script.
val works = listOf(
    Work(
        id = "1",
        publisher = "Shueisha",
        videoId = "rw8vOmharus",
        ja = Edition("マンガ家勇者よ立ち上がれ！ 海賊版撲滅の戦いは始まったばかり！", "暁月あきら"),
        en = Edition("Stand and Fight, Manga Hero! The Fight to End Online Piracy Has Only Just Begun!", "Akira Akatsuki"),
        zh = Edition("漫画家勇士啊 快站起来！消灭盗版的战斗刚刚开始！", "晓月明"),
    ),
    Work(
        id = "2",
        publisher = "Kodansha",
        videoId = "QO1sBRf3i4g",
        ja = Edition("ノラガミ STOP! 海賊版編", "あだちとか"),
        en = Edition("Noragami: Stop Pirating!", "Adachitoka"),
        zh = Edition("ノラガミ STOP! 盗版", "安达渡嘉"),
    ),
    Work(
        id = "3",
        publisher = "Shogakukan",
        videoId = "DGnY7knwiwc",
        ja = Edition("違法サイトと×野郎", "新井理恵"),
        en = Edition("違法サイトと×野郎", "Rie Arai"),
        zh = Edition("違法サイトと×野郎", "新井理惠"),
    ),
    Work(
        id = "4",
        publisher = "Kodansha",
        videoId = "Crjl6E-Jxkg",
        ja = Edition("高嶺の蘭さん STOP! 海賊版編", "餡蜜"),
        en = Edition("Ran the Peerless Beauty: Stop Pirating!", "Ammitsu"),
        zh = Edition("高岭之兰 STOP! 盗版篇", "馅蜜"),
    ),
    Work(
        id = "5",
        publisher = "Shogakukan",
        videoId = "6vvZyHp6D3M",
        ja = Edition("プリプリちぃちゃん!! ～STOP! 海ぞく版でち～", "篠塚ひろむ"),
        en = Edition("PriPri Chi-chan!! Stop Piracy!", "Hiromu Shinozuka"),
        zh = Edition("プリプリちぃちゃん!! ~STOP! 盗版漫画~", "篠塚宏"),
    ),
    Work(
        id = "6",
        publisher = "Shogakukan",
        videoId = "9x5vDrc7xxA",
        ja = Edition("なんと！でんぢゃらすじーさん ドロボーはダメじゃの巻", "曽山一寿"),
        en = Edition("なんと！でんぢゃらすじーさん \"Theft Is Bad\" Edition", "Kazutoshi Soyama"),
        zh = Edition("なんと！でんぢゃらすじーさん 偷窃行为不可取篇", "曾山一寿"),
    ),
    Work(
        id = "7",
        publisher = "Kadokawa",
        videoId = "t44xxFLPpiU",
        ja = Edition("トリニティセブン 7人の魔書使い 違法行為と禁忌読書", "サイトウケンジ", "奈央晃徳"),
        en = Edition("Trinity Seven: Illegal Actions and Contraindications", "Kenji Saito", "Akinari Nao"),
        zh = Edition("トリニティセブン 违法行为与非法阅读", "齐藤健二", "奈央晃德"),
    ),
    Work(
        id = "8",
        publisher = "Kadokawa",
        videoId = "uPDpDbUTShA",
        ja = Edition("ニーチェ先生～コンビニに、さとり世代の新人が舞い降りた～ ダメ、絶対。", "松駒", "ハシモト"),
        en = Edition("Mr. Nietzsche in the Convenience Store", "Matsukoma", "Hashimoto"),
        zh = Edition("尼采老师 领悟世代降临便利店 绝对不行", "松驹", "hashimoto"),
    ),
    Work(
        id = "9",
        publisher = "Shueisha",
        videoId = "9BiQBWKp2ko",
        ja = Edition("ミタマセキュ霊ティ 特別編「海賊版あっちに行ってく霊」", "鳩胸つるん"),
        en = Edition("Mitama Security Special Chapter: Go A-Rei, Pirates!", "Tsurun Hatomune"),
        zh = Edition("ミタマセキュ霊ティ 特别篇《盗版恶灵给我走开》", "hatomune tsurun"),
    ),
    Work(
        id = "10",
        publisher = "Shueisha",
        videoId = "VtXgSKRjOGk",
        ja = Edition("ドロ刑", "福田秀"),
        en = Edition("Dorokei", "Shu Fukuda"),
        zh = Edition("ドロ刑", "福田秀"),
    ),
    Work(
        id = "11",
        publisher = "Shueisha",
        videoId = "gcCNjttzhQo",
        ja = Edition("GALS!! STOP!!海賊版", "藤井みほな"),
        en = Edition("GALS!! Stop Piracy!!", "Mihona Fujii"),
        zh = Edition("GALS!! STOP!! 盗版", "藤井三穗南"),
    ),
    Work(
        id = "12",
        publisher = "Kodansha",
        videoId = "sRSXinFHt34",
        ja = Edition("金田一少年外伝 特別編「海賊版サイト（利用は間接的に漫画家を）殺人（することになる）事件」", "天樹征丸, 金成陽三郎, さとうふみや", "船津紳平"),
        en = Edition("Young Kindaichi Gaiden Special Edition: Piracy Site (Use Indirectly Leads to the) Murder (of Manga Artists) Case", "Seimaru Amagi, Youzaburou Kanari, Fumiya Sato", "Shinpei Funatsu"),
        // The page misprints 金田一 as 今田一
        zh = Edition("金田一少年外传 特别篇 盗版网站杀人事件（使用盗版网站等于间接谋杀漫画家）", "天树征丸, 金成阳三郎, 佐藤文也", "船津绅平"),
    ),
    Work(
        id = "13",
        publisher = "Kodansha",
        videoId = "11OnNh1PHxY",
        ja = Edition("STOP! 海賊版 ぼくらの手で未来を守れ", "松本ひで吉"),
        en = Edition("Stop Pirating Manga! We Can Protect the Future!", "Hidekichi Matsumoto"),
        zh = Edition("STOP! 盗版 让我们捍卫自己的未来", "松本英吉"),
    ),
    Work(
        id = "14",
        publisher = "Kadokawa",
        videoId = "yAVaC85QywU",
        ja = Edition("ボクらのラブを正しく応援★", "みなみ遥"),
        en = Edition("ボクらのラブを正しく応援★", "Haruka Minami"),
        zh = Edition("ボクらのラブを正しく応援★", "みなみ遥"),
    ),
    Work(
        id = "15",
        publisher = "Kadokawa",
        videoId = "TTy3OjedIuw",
        ja = Edition("ケロロ軍曹 ウマイ侵略、おしえます", "吉崎観音"),
        en = Edition("Keroro Gunso: A Conning Invasion", "Mine Yoshizaki"),
        zh = Edition("ケロロ軍曹 让我来教你如何侵略", "吉崎观音"),
    ),
    Work(
        id = "16",
        publisher = "Shogakukan",
        videoId = "Jw008J6yUV0",
        ja = Edition("重版出来！－出張版－ ABJマークってなあに？", "松田奈緒子"),
        en = Edition("重版出来！ ABJ: What Is It?", "Naoko Mazda"),
        zh = Edition("重版出来！ ABJ这是什么？", "松田奈绪子"),
        pageCount = 3,
    ),
)
