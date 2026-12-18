import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Trend"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        lang = "en"
        baseUrl = "https://mangatrend.org"
    }
}
