import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Kuro Manga"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        lang = "id"
        baseUrl = "https://kuromanga.id"
    }
}
