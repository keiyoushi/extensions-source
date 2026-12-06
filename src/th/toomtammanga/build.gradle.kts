import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ToomTam-Manga"
    versionCode = 0
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "th"
        baseUrl = "https://toomtam-manga.com"
    }
}
