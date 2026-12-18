import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Dong Manga"
    versionCode = 1
    contentWarning = ContentWarning.SAFE

    source {
        name = "ดองมังงะ"
        lang = "th"
        baseUrl = "https://dongmanga.com"
    }

    deeplink {
        path("/forum-..*")
    }
}
