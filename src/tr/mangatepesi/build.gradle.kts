import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Tepesi"
    versionCode = 1
    contentWarning = ContentWarning.MIXED

    source {
        lang = "tr"
        baseUrl = "https://mangatepesi.com"
    }

    deeplink {
        path("/manga/..*")
    }
}
