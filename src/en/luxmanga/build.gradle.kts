import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "LuxManga"
    versionCode = 5
    contentWarning = ContentWarning.SAFE

    source {
        baseUrl = "https://luxmanhwa.com"
        lang = "en"
        versionId = 2
    }

    deeplink {
        path("/series/..*")
        path("/reader/..*")
    }
}
