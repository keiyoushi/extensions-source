import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Komikmu"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.NSFW

    source {
        baseUrl = "https://komikmu.top"
        lang = "id"
    }
}
