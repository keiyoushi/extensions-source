import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MHkami"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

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

    deeplink {
        path("/book/..*")
    }
}
