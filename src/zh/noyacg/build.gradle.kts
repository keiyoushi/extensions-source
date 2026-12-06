import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NoyAcg"
    versionCode = 8
    contentWarning = ContentWarning.MIXED

    source {
        lang = "zh-Hant"
        baseUrl {
            mirrors(
                "https://api.noyteam.online",
                "https://api.noymanga.com",
                "https://api.noy.asia",
            )
        }
    }

    deeplink {
        host("beta.noyteam.online")
        host("noymanga.com")
        path("/manga/..*")
    }
}
