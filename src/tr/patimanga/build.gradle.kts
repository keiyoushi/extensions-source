import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pati Manga"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        lang = "tr"
        baseUrl = "https://www.patimanga.com"
    }
}
