import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Speed Manga"
    versionCode = 2
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "th"
        baseUrl = "https://speed-manga.com"
    }
}
