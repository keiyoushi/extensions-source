import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Yemancomic"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    libVersion = "1.6"

    source {
        name = "Yemancomic"
        baseUrl = "https://yemancomic.com"
        lang = "zh"
    }

    deeplink {
        path("/book/..*")
        path("/books/..*")
        path("/chapter/..*")
    }
}
