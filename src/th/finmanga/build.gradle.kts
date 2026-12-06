import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Fin Manga"
    versionCode = 1
    contentWarning = ContentWarning.MIXED
    theme = "mangathemesia"

    source {
        lang = "th"
        baseUrl = "https://www.fin-manga.com"
    }
}
