import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga-Neko"
    theme = "mangathemesia"
    versionCode = 0
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://manga-neko.com"
        lang = "th"
    }
}
