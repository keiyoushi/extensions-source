import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manga Boomers"
    versionCode = 4
    contentWarning = ContentWarning.MIXED

    source {
        baseUrl = "https://manga-boomers.cz"
        lang = "cs"
    }
}
