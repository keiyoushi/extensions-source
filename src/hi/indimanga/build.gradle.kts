import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "IndiManga"
    theme = "madara"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        lang = "hi"
        baseUrl = "https://indimanga.in"
    }
}
