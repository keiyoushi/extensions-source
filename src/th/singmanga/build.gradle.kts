import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Singmanga"
    versionCode = 2
    contentWarning = ContentWarning.SAFE
    theme = "mangathemesia"

    source {
        name = "SingManga"
        lang = "th"
        baseUrl = "https://www.sing-manga.com"
    }
}
