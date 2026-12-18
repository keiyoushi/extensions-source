import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Rosyscans"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://rosyscans.com"
        lang = "id"
    }
}
