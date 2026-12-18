import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Area Manga"
    versionCode = 3
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        name = "أريا مانجا"
        lang = "ar"
        baseUrl = "https://ar.kenmanga.com"
    }
}
