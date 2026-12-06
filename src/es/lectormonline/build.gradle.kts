import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "MangoLibreria"
    versionCode = 6
    contentWarning = ContentWarning.MIXED

    source {
        lang = "es"
        baseUrl = "https://lectorfenix.com"
        versionId = 2

        deeplink {
            path("/comics/..*")
        }
    }
}
