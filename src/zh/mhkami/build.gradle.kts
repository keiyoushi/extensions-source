import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MHkami"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        name = "漫神"
        baseUrl {
            mirrors(
                "https://manshen.mikeno.xyz",
                "https://manshen.kakeno.xyz",
                "https://manshen.rasoya.xyz",
                "https://manshen.ratuno.xyz",
                "https://manshen.tomoya.xyz",
                "https://m.mhkami.com",
                "https://2cycomic.com",
            )
        }
        lang = "zh"
    }

    source {
        name = "野蛮漫画"
        baseUrl = "https://yemancomic.com"
        lang = "zh"
    }

    deeplink {
        path("/book/..*")
        path("/chapter/..*")
    }

    deeplink {
        host("www.yemancomic.com")
        path("/book/..*")
        path("/chapter/..*")
    }
}
