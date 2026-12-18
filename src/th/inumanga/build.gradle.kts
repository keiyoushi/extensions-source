import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Inu Manga"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://www.inu-manga.net"
        lang = "th"
    }
}
