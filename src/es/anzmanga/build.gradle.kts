import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "AnzManga"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
    theme = "mmrcms"

    source {
        lang = "es"
        baseUrl = "https://www.anzmanga25.com"
    }
}
