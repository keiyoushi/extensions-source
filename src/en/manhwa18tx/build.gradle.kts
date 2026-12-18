import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhwa18TX"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "yiimanga"

    source {
        lang = "en"
        baseUrl = "https://manhwa18tx.com"
    }

    deeplink {
        path("/manhwa/..*")
    }
}
